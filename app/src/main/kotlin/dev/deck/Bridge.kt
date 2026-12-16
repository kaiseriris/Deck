package dev.deck

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import java.io.File
import java.io.IOException

object Bridge {
    private val wineCommandPattern = Regex("^~?[/A-Za-z0-9_./ -]{1,120}$")
    const val TERMUX = "com.termux"
    const val X11 = "com.termux.x11"
    const val TERMUX_RELEASES = "https://github.com/termux/termux-app/releases"
    const val X11_RELEASES = "https://github.com/termux/termux-x11/releases"

    // The one line the user pastes into Termux. Termux has no switch for allow-external-apps, it is a
    // line in ~/.termux/termux.properties. The storage request lets Termux write the Deck folder.
    const val ALLOW_LINE =
        "mkdir -p ~/.termux && { grep -q '^allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || " +
            "echo 'allow-external-apps=true' >> ~/.termux/termux.properties; } ; termux-setup-storage"
    const val DXVK_URL =
        "https://github.com/doitsujin/dxvk/releases/download/v2.4.1/dxvk-2.4.1.tar.gz"

    fun deckDir(): File = File(Environment.getExternalStorageDirectory(), "Deck")

    @Suppress("DEPRECATION")
    fun installed(ctx: Context, packageName: String): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)

    fun shQuote(value: String): String {
        if (value.indexOf('\n') >= 0 || value.indexOf('\u0000') >= 0) {
            throw IOException("That text has a newline, so it was not put in the script.")
        }
        return "'" + value.replace("'", "'\\''") + "'"
    }

    fun validWine(command: String): Boolean = wineCommandPattern.matches(command.trim())

    private fun safeId(id: String): String {
        if (!Regex("^[A-Za-z0-9_-]{1,80}$").matches(id)) throw IOException("Bad game id.")
        return id
    }

    private fun script(lines: List<String>): String = lines.joinToString("\n") + "\n"

    fun launchScript(game: Game, wineCommand: String): String {
        val wine = wineCommand.trim()
        if (!validWine(wine)) {
            throw IOException("Wine command can only use letters, numbers, spaces, and . / _ ~ -")
        }
        val id = safeId(game.id)
        val exe = File(game.exePath)
        val dir = exe.parent ?: "/storage/emulated/0"
        val exeArg = if (wine.contains("xow64")) shQuote(exe.name) else shQuote(exe.absolutePath)
        val exports = Profiles.env(game.mode, game.showFps, game.width, game.height).map { (key, value) ->
            "export $key=${shQuote(value)}"
        }
        val root = deckDir().absolutePath
        val lines = mutableListOf(
            "#!/data/data/com.termux/files/usr/bin/bash",
            "# deck-session-marker",
            "set -o pipefail",
            "LOG=${shQuote("$root/last.log")}",
            "mkdir -p ${shQuote(root)} \"\$HOME/.deck/prefixes/$id\" 2>/dev/null || true",
            "if [ ! -w ${shQuote(root)} ]; then LOG=\"\$HOME/deck-last.log\"; fi",
            ": > \"\$LOG\"",
            "exec > >(tee -a \"\$LOG\") 2>&1",
            "echo \$\$ > \"\$HOME/.deck/session.pid\"",
            "trap 'rm -f \"\$HOME/.deck/session.pid\"' EXIT",
            "echo ${shQuote("---- Deck launch ${game.title} ----")}",
            "export DISPLAY=:0",
            "export PULSE_SERVER=127.0.0.1",
            "export WINEPREFIX=\"\$HOME/.deck/prefixes/$id\"",
            "export WINEDEBUG=-all",
            "pulseaudio --start --exit-idle-time=-1 >/dev/null 2>&1 || true",
            "i=0",
            "while [ \"\$i\" -lt 8 ]; do",
            "  if [ -S \"\$PREFIX/tmp/.X11-unix/X0\" ]; then break; fi",
            "  termux-x11 :0 >/dev/null 2>&1 &",
            "  i=\$((i + 1))",
            "  sleep 1",
            "done"
        )
        lines.addAll(exports)
        lines.add("cd ${shQuote(dir)} || exit 1")
        lines.add("$wine $exeArg")
        lines.add("echo \"DECK_EXIT \$?\"")
        return script(lines)
    }

    fun stopScript(): String {
        val pid = "\"\$HOME/.deck/session.pid\""
        return script(
            listOf(
                "#!/data/data/com.termux/files/usr/bin/bash",
                "# deck-stop",
                "if [ -f $pid ]; then",
                "  kill \"\$(cat $pid)\" 2>/dev/null || true",
                "fi",
                "pkill -f '[d]eck-session-marker' 2>/dev/null || true",
                "if command -v box64 >/dev/null 2>&1 && command -v wineserver >/dev/null 2>&1; then",
                "  box64 wineserver -k >/dev/null 2>&1 || true",
                "fi",
                "if command -v wineserver >/dev/null 2>&1; then wineserver -k >/dev/null 2>&1 || true; fi",
                "rm -f $pid",
                "echo stopped"
            )
        )
    }

    fun setupScript(): String {
        val root = shQuote(deckDir().absolutePath)
        val logPath = shQuote("${deckDir().absolutePath}/setup.log")
        return script(
            listOf(
                "#!/data/data/com.termux/files/usr/bin/bash",
                "# deck-setup",
                "PIDF=\"\$HOME/.deck/setup.pid\"",
                "mkdir -p \"\$HOME/.deck\"",
                "if [ -f \"\$PIDF\" ] && kill -0 \"\$(cat \"\$PIDF\")\" 2>/dev/null; then",
                "  echo \"Deck setup is already running in another Termux window. Wait for it to finish.\"",
                "  exit 0",
                "fi",
                "echo \$\$ > \"\$PIDF\"",
                "trap 'rm -f \"\$PIDF\"' EXIT",
                "set -Eeuo pipefail",
                "trap 'code=\$?; echo \"DECK_SETUP_FAILED exit=\$code line=\$LINENO\"; exit \$code' ERR",
                "echo \"Allowing Termux to access your game files...\"",
                "termux-setup-storage",
                "mkdir -p $root \"\$HOME/.deck\"",
                "test -w $root",
                "LOG=$logPath",
                ": > \"\$LOG\"",
                "exec > >(tee -a \"\$LOG\") 2>&1",
                "echo \"DECK_SETUP_RUNNING\"",
                "echo \"Updating Termux packages...\"",
                "pkg update -y",
                "echo \"Enabling the X11 repository...\"",
                "pkg install -y x11-repo",
                "echo \"Refreshing package lists for the new repository...\"",
                "pkg update -y",
                "echo \"Installing display and audio support...\"",
                "pkg install -y termux-x11-nightly pulseaudio curl tar wget",
                "echo \"Enabling the TUR repository...\"",
                "pkg install -y tur-repo",
                "echo \"Refreshing package lists for the new repository...\"",
                "pkg update -y",
                "echo \"Installing the Termux Wine package...\"",
                "if apt-cache show wine-stable >/dev/null 2>&1; then",
                "  pkg install -y wine-stable",
                "elif apt-cache show wine-devel >/dev/null 2>&1; then",
                "  pkg install -y wine-devel",
                "else",
                "  echo \"Wine is not available for this Termux architecture/repository.\"",
                "  echo \"Check that TUR is enabled and that this device uses a supported architecture.\"",
                "  exit 1",
                "fi",
                "echo \"Checking required commands...\"",
                "command -v wine-stable || command -v wine-devel || { echo \"Wine wrapper was not installed.\"; exit 1; }",
                "command -v termux-x11",
                "if command -v box64 >/dev/null 2>&1; then echo \"Box64 found (x86 Windows apps may be supported).\"; else echo \"Box64 is not installed. Native ARM Windows apps only; x86/x64 games need a compatible translation layer.\"; fi",
                "echo \"DECK_SETUP_DONE\"",
                "trap - ERR"
            )
        )
    }

    fun probeScript(): String {
        val out = shQuote("${deckDir().absolutePath}/probe.txt")
        return script(
            listOf(
                "#!/data/data/com.termux/files/usr/bin/bash",
                "# deck-probe",
                "{",
                "  echo \"box64=\$(command -v box64 || echo missing)\"",
                "  echo \"wine=\$(command -v wine-stable || command -v wine-devel || command -v wine || echo missing)\"",
                "  echo \"termux-x11=\$(command -v termux-x11 || echo missing)\"",
                "  if [ -x \"\$HOME/xow64\" ]; then echo \"xow64=\$HOME/xow64\"; else echo \"xow64=missing\"; fi",
                "} > $out 2>&1",
                "echo probed"
            )
        )
    }

    fun xow64InstallScript(): String {
        val log = shQuote("${deckDir().absolutePath}/setup.log")
        return script(
            listOf(
                "#!/data/data/com.termux/files/usr/bin/bash",
                "# deck-xow64-install",
                "set -o pipefail",
                "LOG=$log",
                "mkdir -p ${shQuote(deckDir().absolutePath)} 2>/dev/null || true",
                "exec > >(tee -a \"\$LOG\") 2>&1",
                "cd \"\$HOME\"",
                "wget -O \"\$HOME/xow64\" https://github.com/ar37-rs/xow64-wine/raw/refs/heads/main/xow64",
                "chmod +x \"\$HOME/xow64\"",
                "\"\$HOME/xow64\" install",
                "echo \"DECK_XOW64_DONE\""
            )
        )
    }

    fun turnipScript(): String = script(
        listOf(
            "#!/data/data/com.termux/files/usr/bin/bash",
            "# deck-turnip",
            "\"\$HOME/xow64\" vk=turnip",
            "echo \"DECK_TURNIP_DONE\""
        )
    )

    fun dxvkScript(gameId: String): String {
        val id = safeId(gameId)
        return script(
            listOf(
                "#!/data/data/com.termux/files/usr/bin/bash",
                "# deck-dxvk",
                "set -o pipefail",
                "export WINEPREFIX=\"\$HOME/.deck/prefixes/$id\"",
                "mkdir -p \"\$WINEPREFIX\" \"\$HOME/.deck/cache\"",
                "cd \"\$HOME/.deck/cache\"",
                "curl -fL -o dxvk-2.4.1.tar.gz ${shQuote(DXVK_URL)}",
                "tar -xzf dxvk-2.4.1.tar.gz",
                "mkdir -p \"\$WINEPREFIX/drive_c/windows/system32\"",
                "cp -f dxvk-2.4.1/x64/*.dll \"\$WINEPREFIX/drive_c/windows/system32/\"",
                "printf '%s\\n' 'REGEDIT4' '' '[HKEY_CURRENT_USER\\Software\\Wine\\DllOverrides]' '\"d3d8\"=\"native\"' '\"d3d9\"=\"native\"' '\"d3d10core\"=\"native\"' '\"d3d11\"=\"native\"' '\"dxgi\"=\"native\"' > \"\$HOME/.deck/cache/dxvk.reg\"",
                "if command -v box64 >/dev/null 2>&1; then box64 wineboot -u || true; else wineboot -u || true; fi",
                "if command -v box64 >/dev/null 2>&1; then box64 wine regedit \"\$HOME/.deck/cache/dxvk.reg\"; else wine regedit \"\$HOME/.deck/cache/dxvk.reg\"; fi",
                "echo \"DECK_DXVK_DONE\""
            )
        )
    }

    fun readSetupLog(): String {
        val primary = File(deckDir(), "setup.log")
        val fallback = File("/data/data/com.termux/files/home/deck-setup.log")
        val file = if (primary.isFile) primary else fallback
        if (!file.isFile) return "No setup log yet. Tap Install required files to start."
        return runCatching { Engine.tailLog(file, 80) }.getOrDefault("Could not read the setup log.")
    }

    fun readProbe(): String {
        val file = File(deckDir(), "probe.txt")
        if (!file.isFile) return "No probe yet."
        return runCatching { file.readText().take(2000) }.getOrDefault("Could not read the probe.")
    }

    fun probeStamp(): Long = File(deckDir(), "probe.txt").lastModified()

    fun run(ctx: Context, body: String, background: Boolean = false) {
        if (!installed(ctx, TERMUX)) {
            throw IOException("Termux is not installed. Install the official Termux APK first.")
        }
        if (ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw IOException("Android has not granted Deck permission to run Termux commands. Open Android Settings → Apps → Deck → Permissions and allow Termux command access.")
        }
        // Termux creates the shared Deck folder after its own storage permission is granted.
        val intent = Intent("com.termux.RUN_COMMAND").apply {
            setClassName(TERMUX, "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", body))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", background)
            // Termux reads this extra with getStringExtra(), not getIntExtra().
            putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "Deck setup")
            putExtra("com.termux.RUN_COMMAND_COMMAND_DESCRIPTION", "Run the command requested by Deck.")
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent) else ctx.startService(intent)
        } catch (_: SecurityException) {
            throw IOException("Termux blocked Deck. Open Deck Setup and finish the Connect step: Termux needs one line pasted into it.")
        }
    }

    fun openPackage(ctx: Context, packageName: String) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(packageName)
            ?: throw IOException("That app is not installed.")
        ctx.startActivity(launch)
    }

    fun openUrl(ctx: Context, url: String) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    fun launch(ctx: Context, game: Game, wineCommand: String) {
        run(ctx, launchScript(game, wineCommand), background = true)
        Session.external = true
        Session.externalUntil = System.currentTimeMillis() + 12_000
        Session.process = null
        Session.stopper = null
        Session.gameId = game.id
        Session.log = File(deckDir(), "last.log")
        if (installed(ctx, X11)) runCatching { openPackage(ctx, X11) }
    }

    fun stop(ctx: Context) {
        runCatching { run(ctx, stopScript(), background = true) }
        Session.external = false
        Session.externalUntil = 0L
    }
}
