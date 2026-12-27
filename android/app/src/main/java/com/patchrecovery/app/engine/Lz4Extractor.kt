package com.patchrecovery.app.engine

import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Handles detection and decompression of Samsung `.img.lz4` files.
 */
object Lz4Extractor {
    private val LZ4_FRAME_MAGIC = byteArrayOf(0x04, 0x22, 0x4D, 0x18)

    fun isLz4(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        val header = ByteArray(4)
        FileInputStream(file).use { input ->
            if (input.read(header) < 4) return false
        }
        return header.contentEquals(LZ4_FRAME_MAGIC)
    }

    /**
     * Copies [input] to [output], decompressing LZ4 frames if [input] has LZ4 magic bytes.
     * Returns `true` if LZ4 decompression was performed, `false` if copied raw.
     */
    fun extractOrCopy(input: File, output: File): Boolean {
        val compressed = isLz4(input)
        if (compressed) {
            FileInputStream(input).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    FramedLZ4CompressorInputStream(bis, true).use { lz4In ->
                        FileOutputStream(output).use { fos ->
                            lz4In.copyTo(fos, bufferSize = 64 * 1024)
                        }
                    }
                }
            }
        } else {
            input.copyTo(output, overwrite = true)
        }
        return compressed
    }
}
