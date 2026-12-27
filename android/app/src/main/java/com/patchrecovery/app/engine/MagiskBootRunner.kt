package com.patchrecovery.app.engine

import java.io.File

class PatchException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Executes `libmagiskboot.so` inside an isolated working directory.
 */
class MagiskBootRunner(private val magiskBootBinary: File) {

    data class ExecResult(
        val exitCode: Int,
        val output: String
    )

    fun unpack(workDir: File, imageFile: File): ExecResult =
        run(workDir, "unpack", imageFile.absolutePath)

    fun cpioExtract(workDir: File, cpioPath: String, targetInCpio: String, outFile: File): ExecResult =
        run(workDir, "cpio", cpioPath, "extract $targetInCpio ${outFile.absolutePath}")

    fun cpioAdd(workDir: File, cpioPath: String, modeOctal: String, targetInCpio: String, srcFile: File): ExecResult =
        run(workDir, "cpio", cpioPath, "add $modeOctal $targetInCpio ${srcFile.absolutePath}")

    fun repack(workDir: File, origImageFile: File, outImageFile: File): ExecResult =
        run(workDir, "repack", origImageFile.absolutePath, outImageFile.absolutePath)

    private fun run(workDir: File, vararg args: String): ExecResult {
        if (!magiskBootBinary.exists()) {
            throw PatchException(
                "Missing native magiskboot binary at ${magiskBootBinary.absolutePath}."
            )
        }
        val cmd = listOf(magiskBootBinary.absolutePath) + args
        val process = ProcessBuilder(cmd)
            .directory(workDir)
            .redirectErrorStream(true)
            .start()

        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            throw PatchException(
                "magiskboot ${args.firstOrNull().orEmpty()} failed (exit $exitCode): $output"
            )
        }
        return ExecResult(exitCode, output)
    }
}
