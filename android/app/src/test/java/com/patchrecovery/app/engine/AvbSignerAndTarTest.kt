package com.patchrecovery.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AvbSignerAndTarTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `avb signer appends valid AVBf footer and AVB0 header`() {
        val img = tempFolder.newFile("r-patched.img")
        val originalSize = 16384L
        img.writeBytes(ByteArray(originalSize.toInt()) { 0x11 })

        val keyPair = AvbSigner.loadOrCreateKeyPair(tempFolder.newFolder("keys"))
        AvbSigner.addHashFooter(
            imageFile = img,
            partitionName = "recovery",
            targetPartitionSize = originalSize,
            keyPair = keyPair
        )

        val bytes = img.readBytes()
        assertTrue(bytes.size > originalSize)

        val footer = ByteBuffer.wrap(bytes, bytes.size - 64, 64).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(4).also { footer.get(it) }
        assertEquals("AVBf", String(magic, Charsets.US_ASCII))
        footer.int // major
        footer.int // minor
        assertEquals(originalSize, footer.long)
        val vbmetaOffset = footer.long
        val vbmetaMagic = String(bytes.copyOfRange(vbmetaOffset.toInt(), vbmetaOffset.toInt() + 4), Charsets.US_ASCII)
        assertEquals("AVB0", vbmetaMagic)
    }

    @Test
    fun `odin tar packager writes tar with md5 trailer`() {
        val img = tempFolder.newFile("recovery.img").apply { writeBytes(ByteArray(4096) { 0x22 }) }
        val tarMd5 = tempFolder.newFile("fastbootd-recovery.tar.md5")

        OdinTarPackager.packageToTarMd5(img, "recovery.img", tarMd5)

        val content = tarMd5.readBytes()
        val tail = String(content.copyOfRange(content.size - 64, content.size), Charsets.US_ASCII)
        assertTrue(tail.contains("fastbootd-recovery.tar\n"))
    }
}
