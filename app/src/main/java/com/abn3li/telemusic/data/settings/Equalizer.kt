package com.abn3li.telemusic.data.settings

/** The equalizer's ten bands and how far each one goes, up or down. */
object EqualizerBands {
    val frequencies = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    const val MAX_DB = 12f
}

/** The ready-made sounds, one gain in dB per band. */
enum class EqualizerPreset(val label: String, val gains: List<Float>) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    BASS("Bass", listOf(7f, 6.5f, 5f, 3f, 1f, 0f, 0f, 0f, 0.5f, 1f)),
    VOCAL("Vocal", listOf(-4f, -3f, -1.5f, 0f, 2f, 4f, 4.5f, 3.5f, 1.5f, 0f)),
    TREBLE("Treble", listOf(0f, 0f, 0f, -0.5f, 0f, 1f, 2.5f, 4.5f, 6f, 7f)),
    LOUD("Loud", listOf(6f, 5f, 3f, 0f, -1.5f, -1f, 0f, 2.5f, 4.5f, 5.5f))
}

/** One output's sound. Without a [preset] it's the one drawn by hand, which stays while a preset is chosen. */
data class EqualizerSettings(
    val enabled: Boolean = false,
    val preset: EqualizerPreset? = EqualizerPreset.FLAT,
    val custom: List<Float>? = null
) {
    val gains: List<Float> get() = preset?.gains ?: custom ?: EqualizerPreset.FLAT.gains
    val label: String get() = preset?.label ?: "Custom"

    /** Whether it changes the music at all. */
    val changesSound: Boolean get() = enabled && gains.any { it != 0f }

    internal fun encode(): String = listOf(if (enabled) "1" else "0", preset?.name.orEmpty(), custom?.joinToString(",").orEmpty()).joinToString("|")

    internal companion object {
        fun decode(text: String): EqualizerSettings {
            val parts = text.split('|')
            val custom = parts.getOrNull(2)?.split(',')?.mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
                ?.map { it.coerceIn(-EqualizerBands.MAX_DB, EqualizerBands.MAX_DB) }
                ?.takeIf { it.size == EqualizerBands.frequencies.size }
            val preset = EqualizerPreset.entries.firstOrNull { it.name == parts.getOrNull(1) }
            return EqualizerSettings(parts[0] == "1", preset ?: if (custom == null) EqualizerPreset.FLAT else null, custom)
        }
    }
}
