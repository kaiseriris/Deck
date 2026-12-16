package dev.deck

import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Game(
    val id: String,
    val title: String,
    val exePath: String,
    val mode: Mode,
    val width: Int,
    val height: Int,
    val showFps: Boolean,
    val addedAt: Long,
    val lastPlayed: Long
) {
    fun withMode(m: Mode): Game {
        val r = Profiles.defaultRes(m)
        return copy(mode = m, width = r.w, height = r.h)
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("exe", exePath)
        .put("mode", mode.name)
        .put("w", width)
        .put("h", height)
        .put("fps", showFps)
        .put("added", addedAt)
        .put("played", lastPlayed)

    companion object {
        fun fromJson(o: JSONObject): Game = Game(
            id = o.getString("id"),
            title = o.getString("title"),
            exePath = o.getString("exe"),
            mode = runCatching { Mode.valueOf(o.getString("mode")) }.getOrDefault(Mode.BALANCED),
            width = o.optInt("w", 1280),
            height = o.optInt("h", 720),
            showFps = o.optBoolean("fps", false),
            addedAt = o.optLong("added", 0L),
            lastPlayed = o.optLong("played", 0L)
        )

        fun create(exe: File, mode: Mode): Game {
            val r = Profiles.defaultRes(mode)
            val title = exe.nameWithoutExtension.replace('_', ' ').replace('-', ' ').trim().ifEmpty { "Game" }
            return Game(
                id = UUID.randomUUID().toString(),
                title = title,
                exePath = exe.absolutePath,
                mode = mode,
                width = r.w,
                height = r.h,
                showFps = false,
                addedAt = System.currentTimeMillis(),
                lastPlayed = 0L
            )
        }
    }
}
