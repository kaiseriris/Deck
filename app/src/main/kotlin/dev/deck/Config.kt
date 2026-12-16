package dev.deck

enum class Mode(val label: String, val blurb: String) {
    BATTERY("Battery saver", "Capped at 30 FPS, small picture. Coolest phone, longest play time."),
    BALANCED("Balanced", "Capped at 60 FPS, 720p. Steady and comfortable."),
    MAX_FPS("Max FPS", "No frame cap, fast settings, 540p. Fastest, and the phone gets warm.")
}

data class Res(val w: Int, val h: Int, val label: String)

object Config {
    const val ENGINE_DIR = "engine"
    const val PREFIX_DIR = "prefixes"
    const val LIBRARY_FILE = "library.json"
    const val ENGINE_MANIFEST = "engine.json"
    const val MAX_TAR_ENTRIES = 300_000
    const val LOG_LINES = 30
}

object Profiles {
    val resolutions = listOf(
        Res(854, 480, "480p"),
        Res(960, 540, "540p"),
        Res(1280, 720, "720p"),
        Res(1920, 1080, "1080p")
    )

    fun defaultRes(m: Mode): Res = when (m) {
        Mode.BATTERY -> resolutions[0]
        Mode.BALANCED -> resolutions[2]
        Mode.MAX_FPS -> resolutions[1]
    }

    // [env vars | no build | author heuristic, BOX64_* and DXVK_* names recalled from docs | uncalibrated, not verified live]
    fun env(mode: Mode, showFps: Boolean, width: Int, height: Int): Map<String, String> {
        val m = linkedMapOf("BOX64_NOBANNER" to "1", "BOX64_LOG" to "0")
        when (mode) {
            Mode.BATTERY -> {
                m["DXVK_FRAME_RATE"] = "30"
            }
            Mode.BALANCED -> {
                m["DXVK_FRAME_RATE"] = "60"
                m["BOX64_DYNAREC_FASTNAN"] = "1"
                m["BOX64_DYNAREC_FASTROUND"] = "1"
            }
            Mode.MAX_FPS -> {
                m["DXVK_FRAME_RATE"] = "0"
                m["BOX64_DYNAREC_BIGBLOCK"] = "3"
                m["BOX64_DYNAREC_SAFEFLAGS"] = "0"
                m["BOX64_DYNAREC_FASTNAN"] = "1"
                m["BOX64_DYNAREC_FASTROUND"] = "1"
            }
        }
        if (showFps) m["DXVK_HUD"] = "fps"
        m["DECK_WIDTH"] = width.toString()
        m["DECK_HEIGHT"] = height.toString()
        return m
    }
}
