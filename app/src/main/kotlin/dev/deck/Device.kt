package dev.deck

import android.os.Build

object Device {
    enum class Tier { ADRENO_FLAGSHIP, GENERIC }

    // [soc model "SM8650" = Snapdragon 8 Gen 3 | build n/a | recalled, not read from a device | unverified live]
    private const val SOC_SD8_GEN3 = "SM8650"

    // [model prefixes SM-S921 / SM-S926 / SM-S928 = Galaxy S24 / S24+ / S24 Ultra | recalled | unverified live]
    private val S24_MODELS = listOf("SM-S921", "SM-S926", "SM-S928")

    private val soc: String
        get() = if (Build.VERSION.SDK_INT >= 31) (Build.SOC_MODEL ?: "") else ""

    val isS24: Boolean
        get() = S24_MODELS.any { Build.MODEL.startsWith(it) }

    val tier: Tier
        get() = if (soc.equals(SOC_SD8_GEN3, ignoreCase = true)) Tier.ADRENO_FLAGSHIP else Tier.GENERIC

    fun defaultMode(): Mode = if (tier == Tier.ADRENO_FLAGSHIP) Mode.MAX_FPS else Mode.BALANCED

    fun summary(): String {
        val name = "${Build.MANUFACTURER} ${Build.MODEL}"
        val chip = if (soc.isEmpty()) "unknown chip" else soc
        val profile = when (tier) {
            Tier.ADRENO_FLAGSHIP -> "S24 profile on"
            Tier.GENERIC -> "generic profile"
        }
        return "$name · $chip · $profile"
    }
}
