package dev.deck

import android.content.Context
import android.os.Environment
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

data class EnginePack(
    val name: String,
    val version: String,
    val root: File,
    val launch: List<String>,
    val stop: List<String>,
    val env: Map<String, String>
)

object Session {
    @Volatile var process: Process? = null
    @Volatile var gameId: String? = null
    @Volatile var log: File? = null
    @Volatile var stopper: ProcessBuilder? = null
    @Volatile var external: Boolean = false
    @Volatile var externalUntil: Long = 0L

    fun running(): Boolean {
        if (external) {
            val pid = File(Environment.getExternalStorageDirectory(), "Deck/session.pid")
            if (pid.isFile) return true
            return System.currentTimeMillis() < externalUntil
        }
        return process?.isAlive == true
    }
}

object Engine {
    fun read(ctx: Context): EnginePack? = parse(File(ctx.filesDir, Config.ENGINE_DIR))

    private fun strings(a: JSONArray): List<String> = List(a.length()) { a.getString(it) }

    private fun parse(root: File): EnginePack? {
        val f = File(root, Config.ENGINE_MANIFEST)
        if (!f.isFile) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val launch = strings(o.getJSONArray("launch"))
            require(launch.isNotEmpty())
            val env = LinkedHashMap<String, String>()
            o.optJSONObject("env")?.let { e ->
                val keys = e.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    env[k] = e.getString(k)
                }
            }
            EnginePack(
                name = o.optString("name", "Engine"),
                version = o.optString("version", "?"),
                root = root,
                launch = launch,
                stop = o.optJSONArray("stop")?.let { strings(it) } ?: emptyList(),
                env = env
            )
        }.getOrNull()
    }

    private fun purge(f: File) {
        val p = f.toPath()
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) f.listFiles()?.forEach { purge(it) }
        Files.deleteIfExists(p)
    }

    private fun extract(src: InputStream, root: File) {
        val rootPath = root.toPath().toRealPath()
        TarArchiveInputStream(GZIPInputStream(BufferedInputStream(src, 1 shl 16))).use { tar ->
            var count = 0
            while (true) {
                val e = (tar.nextEntry as? TarArchiveEntry) ?: break
                if (++count > Config.MAX_TAR_ENTRIES) throw IOException("pack has too many entries")
                val target = rootPath.resolve(e.name).normalize()
                if (!target.startsWith(rootPath)) throw IOException("unsafe path in pack: ${e.name}")
                if (e.isDirectory) {
                    Files.createDirectories(target)
                    continue
                }
                val parent = target.parent
                Files.createDirectories(parent)
                if (!parent.toRealPath().startsWith(rootPath)) throw IOException("unsafe path in pack: ${e.name}")
                when {
                    e.isSymbolicLink -> {
                        Files.deleteIfExists(target)
                        Files.createSymbolicLink(target, Paths.get(e.linkName))
                    }
                    e.isLink -> {
                        val from = rootPath.resolve(e.linkName).normalize()
                        if (!from.startsWith(rootPath)) throw IOException("unsafe link in pack: ${e.name}")
                        Files.copy(from, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                    else -> {
                        FileOutputStream(target.toFile()).use { out -> tar.copyTo(out) }
                        if ((e.mode and 73) != 0) target.toFile().setExecutable(true, false)
                    }
                }
            }
        }
    }

    fun install(ctx: Context, src: InputStream): EnginePack {
        val fresh = File(ctx.filesDir, Config.ENGINE_DIR + ".new")
        val live = File(ctx.filesDir, Config.ENGINE_DIR)
        purge(fresh)
        fresh.mkdirs()
        try {
            extract(src, fresh)
            parse(fresh) ?: throw IOException(
                "engine.json must sit at the top of the pack and contain a non-empty \"launch\" list."
            )
            purge(live)
            if (!fresh.renameTo(live)) throw IOException("could not move the engine into place")
            return parse(live) ?: throw IOException("engine unreadable after install")
        } catch (e: ZipException) {
            purge(fresh)
            throw IOException("Engine pack must be a .tar.gz file.")
        } catch (e: Exception) {
            purge(fresh)
            throw e
        }
    }

    fun launch(ctx: Context, pack: EnginePack, g: Game) {
        val exe = File(g.exePath)
        if (!exe.isFile) throw IOException("Game file not found: ${exe.path}")
        val dir = exe.absoluteFile.parentFile ?: throw IOException("Game has no folder: ${exe.path}")
        val prefix = File(ctx.filesDir, "${Config.PREFIX_DIR}/${g.id}")
        prefix.mkdirs()

        val vars = mapOf(
            "{root}" to pack.root.absolutePath,
            "{exe}" to exe.absolutePath,
            "{dir}" to dir.absolutePath,
            "{prefix}" to prefix.absolutePath,
            "{width}" to g.width.toString(),
            "{height}" to g.height.toString()
        )
        fun sub(s: String): String = vars.entries.fold(s) { acc, kv -> acc.replace(kv.key, kv.value) }

        val cmd = pack.launch.map { sub(it) }
        if (!File(cmd[0]).exists()) throw IOException("Engine file missing: ${cmd[0]}")

        val log = File(ctx.filesDir, "last_run.log")
        val pb = ProcessBuilder(cmd)
            .directory(dir)
            .redirectErrorStream(true)
            .redirectOutput(log)
        val env = pb.environment()
        pack.env.forEach { (k, v) -> env[k] = sub(v) }
        Profiles.env(g.mode, g.showFps, g.width, g.height).forEach { (k, v) -> env[k] = sub(v) }

        val stopper = if (pack.stop.isEmpty()) null else {
            ProcessBuilder(pack.stop.map { sub(it) }).directory(dir).redirectErrorStream(true).also { it.environment().putAll(env) }
        }

        val p = pb.start()
        Session.external = false
        Session.externalUntil = 0L
        Session.log = log
        Session.gameId = g.id
        Session.stopper = stopper
        Session.process = p
    }

    fun stop() {
        Session.external = false
        Session.externalUntil = 0L
        runCatching { Session.stopper?.start()?.waitFor() }
        Session.process?.destroyForcibly()
    }

    fun tailLog(f: File?, lines: Int): String {
        if (f == null || !f.isFile) return ""
        return runCatching {
            RandomAccessFile(f, "r").use { r ->
                val len = r.length()
                val start = maxOf(0L, len - 8192L)
                r.seek(start)
                val buf = ByteArray((len - start).toInt())
                r.readFully(buf)
                String(buf, Charsets.UTF_8).lines().takeLast(lines).joinToString("\n")
            }
        }.getOrDefault("")
    }
}
