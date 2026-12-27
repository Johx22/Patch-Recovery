package com.patchrecovery.app.domain

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.patchrecovery.app.engine.AvbSigner
import com.patchrecovery.app.engine.Lz4Extractor
import com.patchrecovery.app.engine.MagiskBootRunner
import com.patchrecovery.app.engine.OdinTarPackager
import com.patchrecovery.app.engine.PatchException
import com.patchrecovery.app.engine.RecoveryHexPatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class ImageType(val displayName: String, val partitionName: String, val defaultFileName: String) {
    AUTO("Auto-detect", "recovery", "recovery.img"),
    RECOVERY("Recovery (recovery.img)", "recovery", "recovery.img"),
    VENDOR_BOOT("Vendor Boot (vendor_boot.img)", "vendor_boot", "vendor_boot.img")
}

data class PatchProgress(
    val stepIndex: Int,
    val totalSteps: Int = 6,
    val title: String,
    val logLine: String,
    val result: PatchResult? = null
)

data class PatchResult(
    val detectedType: ImageType,
    val matchedRules: List<String>,
    val replacementCount: Int,
    val avbSigned: Boolean,
    val outputImgPath: String,
    val outputTarMd5Path: String,
    val outputImgUri: Uri?,
    val outputTarMd5Uri: Uri?
)

class PatchRepository(private val context: Context) {

    fun patchImage(sourceUri: Uri, selectedType: ImageType): Flow<PatchProgress> = flow {
        val workDir = File(context.cacheDir, "work_${UUID.randomUUID()}")
        workDir.mkdirs()

        try {
            val sourceName = queryDisplayName(sourceUri) ?: "input.img"
            emit(PatchProgress(1, title = "Ingesting image", logLine = "Reading $sourceName..."))

            val inputFile = File(workDir, "input.bin")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(inputFile).use { output -> input.copyTo(output) }
            } ?: throw PatchException("Unable to open the selected file.")

            val freeSpace = context.cacheDir.usableSpace
            if (freeSpace < inputFile.length() * 3L) {
                throw PatchException("Not enough free storage. Please free at least ${(inputFile.length() * 3L) / (1024 * 1024)} MB.")
            }

            val rawImage = File(workDir, "r.img")
            val wasLz4 = Lz4Extractor.extractOrCopy(inputFile, rawImage)
            emit(
                PatchProgress(
                    1,
                    title = "Ingesting image",
                    logLine = if (wasLz4) "Decompressed LZ4 image (${rawImage.length() / (1024 * 1024)} MB)." else "Loaded raw image (${rawImage.length() / (1024 * 1024)} MB)."
                )
            )

            emit(PatchProgress(2, title = "Unpacking image", logLine = "Running magiskboot unpack..."))
            val magiskBoot = MagiskBootRunner(File(context.applicationInfo.nativeLibraryDir, "libmagiskboot.so"))
            magiskBoot.unpack(workDir, rawImage)

            val ramdiskRelPath = resolveRamdiskPath(workDir)
                ?: throw PatchException("No supported recovery ramdisk found. Make sure this is a Samsung recovery or vendor_boot image.")

            val resolvedType = when {
                selectedType != ImageType.AUTO -> selectedType
                ramdiskRelPath.startsWith("vendor_ramdisk") || sourceName.contains("vendor_boot", ignoreCase = true) -> ImageType.VENDOR_BOOT
                else -> ImageType.RECOVERY
            }
            emit(
                PatchProgress(
                    2,
                    title = "Unpacking image",
                    logLine = "Detected ${resolvedType.displayName} (ramdisk: $ramdiskRelPath)."
                )
            )

            emit(PatchProgress(3, title = "Patching recovery binary", logLine = "Extracting system/bin/recovery..."))
            val recoveryBin = File(workDir, "recovery.bin")
            magiskBoot.cpioExtract(workDir, ramdiskRelPath, "system/bin/recovery", recoveryBin)
            if (!recoveryBin.exists() || recoveryBin.length() == 0L) {
                throw PatchException("system/bin/recovery was not found inside $ramdiskRelPath.")
            }

            val patchResult = RecoveryHexPatcher.patch(recoveryBin.readBytes())
            if (patchResult.replacementCount == 0) {
                throw PatchException(
                    "None of the ${RecoveryHexPatcher.RULES.size} known Samsung fastbootd patterns matched this binary. " +
                        "Your device may use a new variant."
                )
            }
            recoveryBin.writeBytes(patchResult.patchedBytes)
            magiskBoot.cpioAdd(workDir, ramdiskRelPath, "0755", "system/bin/recovery", recoveryBin)
            emit(
                PatchProgress(
                    3,
                    title = "Patching recovery binary",
                    logLine = "Applied ${patchResult.replacementCount} patch(es) (${patchResult.matchedRuleIds.joinToString()})."
                )
            )

            emit(PatchProgress(4, title = "Repacking image", logLine = "Running magiskboot repack..."))
            val patchedImage = File(workDir, "r-patched.img")
            magiskBoot.repack(workDir, rawImage, patchedImage)

            val shouldSignAvb = resolvedType == ImageType.RECOVERY
            if (shouldSignAvb) {
                emit(PatchProgress(5, title = "Signing with AVB v2", logLine = "Appending SHA256_RSA4096 hash footer..."))
                val keyPair = AvbSigner.loadOrCreateKeyPair(File(context.filesDir, "keys"))
                AvbSigner.addHashFooter(
                    imageFile = patchedImage,
                    partitionName = "recovery",
                    targetPartitionSize = rawImage.length(),
                    keyPair = keyPair
                )
            } else {
                emit(PatchProgress(5, title = "AVB signing", logLine = "Skipped AVB footer for vendor_boot (matches workflow)."))
            }

            emit(PatchProgress(6, title = "Packaging Odin .tar.md5", logLine = "Building USTAR archive & MD5 trailer..."))
            val tarMd5Name = "fastbootd-${resolvedType.partitionName}.tar.md5"
            val tempTarMd5 = File(workDir, tarMd5Name)
            OdinTarPackager.packageToTarMd5(
                imageFile = patchedImage,
                entryName = resolvedType.defaultFileName,
                outputTarMd5 = tempTarMd5
            )

            val (savedImgPath, savedImgUri) = saveToDownloads(patchedImage, "patched-${resolvedType.defaultFileName}", "application/octet-stream")
            val (savedTarPath, savedTarUri) = saveToDownloads(tempTarMd5, tarMd5Name, "application/x-tar")

            val finalResult = PatchResult(
                detectedType = resolvedType,
                matchedRules = patchResult.matchedRuleIds,
                replacementCount = patchResult.replacementCount,
                avbSigned = shouldSignAvb,
                outputImgPath = savedImgPath,
                outputTarMd5Path = savedTarPath,
                outputImgUri = savedImgUri,
                outputTarMd5Uri = savedTarUri
            )

            emit(
                PatchProgress(
                    6,
                    title = "Complete",
                    logLine = "Saved $tarMd5Name to Downloads/PatchRecovery/.",
                    result = finalResult
                )
            )
        } finally {
            workDir.deleteRecursively()
        }
    }.flowOn(Dispatchers.IO)

    fun exportVbmetaDisabled(): Pair<String, Uri?> {
        val tempFile = File(context.cacheDir, "vbmeta_disabled_R.tar")
        context.assets.open("vbmeta_disabled_R.tar").use { input ->
            FileOutputStream(tempFile).use { output -> input.copyTo(output) }
        }
        return try {
            saveToDownloads(tempFile, "vbmeta_disabled_R.tar", "application/x-tar")
        } finally {
            tempFile.delete()
        }
    }

    private fun resolveRamdiskPath(workDir: File): String? {
        val candidates = listOf(
            "vendor_ramdisk/recovery.cpio",
            "vendor_ramdisk_recovery.cpio",
            "ramdisk.cpio"
        )
        return candidates.firstOrNull { File(workDir, it).exists() }
    }

    private fun queryDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return null
    }

    private fun saveToDownloads(source: File, fileName: String, mimeType: String): Pair<String, Uri?> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PatchRecovery")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw PatchException("Failed to create output file $fileName in Downloads.")
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Downloads/PatchRecovery/$fileName" to uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "PatchRecovery"
            )
            dir.mkdirs()
            val dest = File(dir, fileName)
            source.copyTo(dest, overwrite = true)
            dest.absolutePath to Uri.fromFile(dest)
        }
    }
}
