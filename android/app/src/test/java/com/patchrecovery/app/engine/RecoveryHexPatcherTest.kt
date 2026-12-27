package com.patchrecovery.app.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryHexPatcherTest {

    @Test
    fun `all 21 rules have matching from and to byte lengths`() {
        for (rule in RecoveryHexPatcher.RULES) {
            assertEquals(
                "Rule ${rule.id} length mismatch",
                rule.fromBytes.size,
                rule.toBytes.size
            )
        }
    }

    @Test
    fun `patches known pattern and reports matched rule`() {
        val prefix = byteArrayOf(0x01, 0x02, 0x03)
        val target = RecoveryHexPatcher.hexToBytes("e10313aaf40300aa6ecc009420010034")
        val suffix = byteArrayOf(0x04, 0x05)
        val input = prefix + target + suffix

        val result = RecoveryHexPatcher.patch(input)
        val expected = prefix + RecoveryHexPatcher.hexToBytes("e10313aaf40300aa6ecc009420010035") + suffix

        assertEquals(1, result.replacementCount)
        assertEquals(listOf("rule_01"), result.matchedRuleIds)
        assertArrayEquals(expected, result.patchedBytes)
    }

    @Test
    fun `returns zero replacements when no pattern matches`() {
        val input = ByteArray(128) { 0xAA.toByte() }
        val result = RecoveryHexPatcher.patch(input)

        assertEquals(0, result.replacementCount)
        assertTrue(result.matchedRuleIds.isEmpty())
    }
}
