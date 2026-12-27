package com.patchrecovery.app.engine

/**
 * Applies Samsung fastbootd ENG-mode bypass hex patches to `system/bin/recovery`.
 */
object RecoveryHexPatcher {

    data class HexPatchRule(
        val id: String,
        val fromHex: String,
        val toHex: String,
        val note: String = ""
    ) {
        val fromBytes: ByteArray = hexToBytes(fromHex)
        val toBytes: ByteArray = hexToBytes(toHex)
    }

    data class Result(
        val patchedBytes: ByteArray,
        val matchedRuleIds: List<String>,
        val replacementCount: Int
    )

    val RULES: List<HexPatchRule> = listOf(
        HexPatchRule("rule_01", "e10313aaf40300aa6ecc009420010034", "e10313aaf40300aa6ecc009420010035", "Fixed missing 20010035"),
        HexPatchRule("rule_02", "eec3009420010034", "eec3009420010035"),
        HexPatchRule("rule_03", "3ad3009420010034", "3ad3009420010035"),
        HexPatchRule("rule_04", "50c0009420010034", "50c0009420010035"),
        HexPatchRule("rule_05", "080109aae80000b4", "080109aae80000b5"),
        HexPatchRule("rule_06", "20f0a6ef38b1681c", "20f0a6ef38b9681c"),
        HexPatchRule("rule_07", "23f03aed38b1681c", "23f03aed38b9681c"),
        HexPatchRule("rule_08", "20f09eef38b1681c", "20f09eef38b9681c"),
        HexPatchRule("rule_09", "26f0ceec30b1681c", "26f0ceec30b9681c"),
        HexPatchRule("rule_10", "24f0fcee30b1681c", "24f0fcee30b9681c"),
        HexPatchRule("rule_11", "27f02eeb30b1681c", "27f02eeb30b9681c"),
        HexPatchRule("rule_12", "b4f082ee28b1701c", "b4f082ee28b9701c", "Fixed 70c1 typo -> 701c"),
        HexPatchRule("rule_13", "9ef0f4ec28b1701c", "9ef0f4ec28b9701c"),
        HexPatchRule("rule_14", "9ef00ced28b1701c", "9ef00ced28b9701c"),
        HexPatchRule("rule_15", "2001597ae0000054", "2001597ae1000054", "ccmp + b.eq -> b.ne"),
        HexPatchRule("rule_16", "2001597ac0000054", "2001597ac1000054", "ccmp + b.eq -> b.ne"),
        HexPatchRule("rule_17", "9ef0fcec28b1701c", "9ef0fcec28b9701c", "Fixed fced typo -> fcec + b9"),
        HexPatchRule("rule_18", "9ef00ced28b1701c", "9ef00ced28b9701c"),
        HexPatchRule("rule_19", "24f0f2ea30b1681c", "24f0f2ea30b9681c"),
        HexPatchRule("rule_20", "e0031f2a8e000014", "200080528e000014", "mov w0, wzr -> mov w0, #1"),
        HexPatchRule("rule_21", "41010054a0020012f44f48a9", "4101005420008052f44f48a9")
    )

    fun patch(input: ByteArray, rules: List<HexPatchRule> = RULES): Result {
        val data = input.copyOf()
        val matchedIds = mutableListOf<String>()
        var totalReplacements = 0

        for (rule in rules) {
            require(rule.fromBytes.size == rule.toBytes.size) {
                "Rule ${rule.id} has mismatched hex lengths"
            }
            val count = replaceAll(data, rule.fromBytes, rule.toBytes)
            if (count > 0) {
                matchedIds += rule.id
                totalReplacements += count
            }
        }

        return Result(
            patchedBytes = data,
            matchedRuleIds = matchedIds,
            replacementCount = totalReplacements
        )
    }

    private fun replaceAll(haystack: ByteArray, needle: ByteArray, replacement: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return 0
        var count = 0
        var i = 0
        val limit = haystack.size - needle.size
        while (i <= limit) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) {
                System.arraycopy(replacement, 0, haystack, i, replacement.size)
                count++
                i += needle.size
            } else {
                i++
            }
        }
        return count
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex string must have even length: $hex" }
        return ByteArray(clean.length / 2) { idx ->
            clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }
}
