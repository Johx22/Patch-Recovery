package com.patchrecovery.app.engine

import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream

class Lz4ExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `decompresses lz4 frame file`() {
        val payload = "ANDROID!_TEST_RECOVERY_IMAGE_PAYLOAD".repeat(100).toByteArray()
        val lz4File = tempFolder.newFile("recovery.img.lz4")
        FileOutputStream(lz4File).use { fos ->
            FramedLZ4CompressorOutputStream(fos).use { lz4Out ->
                lz4Out.write(payload)
            }
        }

        val outFile = tempFolder.newFile("r.img")
        val wasLz4 = Lz4Extractor.extractOrCopy(lz4File, outFile)

        assertTrue(wasLz4)
        assertArrayEquals(payload, outFile.readBytes())
    }

    @Test
    fun `copies raw non-lz4 file unchanged`() {
        val payload = "ANDROID!_RAW_IMAGE".toByteArray()
        val rawFile = tempFolder.newFile("recovery.img").apply { writeBytes(payload) }
        val outFile = tempFolder.newFile("r.img")

        val wasLz4 = Lz4Extractor.extractOrCopy(rawFile, outFile)

        assertFalse(wasLz4)
        assertArrayEquals(payload, outFile.readBytes())
    }
}
