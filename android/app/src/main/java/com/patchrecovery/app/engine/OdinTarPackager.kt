package com.patchrecovery.app.engine

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Packages an image into a USTAR `.tar` and appends the Odin-compatible `md5sum -t` trailer.
 */
object OdinTarPackager {

    fun packageToTarMd5(
        imageFile: File,
        entryName: String,
        outputTarMd5: File
    ) {
        val tarFile = File(outputTarMd5.parentFile, outputTarMd5.name.removeSuffix(".md5"))
        FileOutputStream(tarFile).use { fos ->
            BufferedOutputStream(fos).use { bos ->
                TarArchiveOutputStream(bos).use { tarOut ->
                    tarOut.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    val entry = TarArchiveEntry(imageFile, entryName).apply {
                        mode = 0b110_100_100 // 0644
                    }
                    tarOut.putArchiveEntry(entry)
                    FileInputStream(imageFile).use { fis ->
                        fis.copyTo(tarOut, bufferSize = 64 * 1024)
                    }
                    tarOut.closeArchiveEntry()
                    tarOut.finish()
                }
            }
        }

        val md5Hex = computeMd5Hex(tarFile)
        val trailer = "$md5Hex  ${tarFile.name}\n".toByteArray(Charsets.US_ASCII)
        FileOutputStream(tarFile, true).use { appendOut ->
            appendOut.write(trailer)
        }

        if (outputTarMd5.exists()) outputTarMd5.delete()
        check(tarFile.renameTo(outputTarMd5)) {
            "Failed to rename ${tarFile.name} to ${outputTarMd5.name}"
        }
    }

    private fun computeMd5Hex(file: File): String {
        val md = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
