package dev.deck

import org.json.JSONArray
import java.io.File
import java.io.IOException

class Library(private val dir: File) {
    private val file = File(dir, Config.LIBRARY_FILE)

    fun load(): List<Game> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                runCatching { Game.fromJson(arr.getJSONObject(i)) }.getOrNull()
            }
        }.getOrElse {
            runCatching { file.copyTo(File(dir, Config.LIBRARY_FILE + ".bak"), overwrite = true) }
            emptyList()
        }
    }

    fun save(games: List<Game>) {
        val arr = JSONArray()
        games.forEach { arr.put(it.toJson()) }
        val tmp = File(dir, Config.LIBRARY_FILE + ".tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) throw IOException("could not replace ${file.name}")
    }
}
