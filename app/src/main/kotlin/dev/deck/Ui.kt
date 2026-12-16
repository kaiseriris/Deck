@file:OptIn(ExperimentalFoundationApi::class)

package dev.deck

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private val BgTop = Color(0xFF0C0D0F)
private val BgBottom = Color(0xFF14161A)
private val Accent = Color(0xFFE8A54B)
private val Ink = Color(0xFF1A1408)
private val PanelColor = Color(0xFF1C1F24)
private val Muted = Color(0xFF9A9386)

private sealed interface Screen {
    data object Home : Screen
    data object Browse : Screen
    data object Help : Screen
    data object Setup : Screen
    data class Options(val id: String) : Screen
}

private val HelpSteps = listOf(
    "Welcome to Deck" to
        "Deck is your game shelf. Add a Windows game, then tap its tile to start it.",
    "Install two apps" to
        "Install Termux and Termux:X11 from their GitHub release pages. Do not use the Play Store versions. Open Termux once so it can finish setting up.",
    "Allow Deck to connect" to
        "In Termux, open Settings and turn on Allow external apps. Back in Deck, open Setup and tap Grant access if Android asks. Then tap Install required files and leave Termux open while it works.",
    "Add your game" to
        "Tap Add game, open the folder where your game is stored, and choose its .exe file. Downloads is a good place to start.",
    "Play" to
        "Tap your game's tile. If it does not start, open Setup and use Check setup. Deck will show what is missing."
)

private fun tintFor(title: String): Color =
    Color.hsv((title.hashCode().toLong() and 0x7fffffffL).rem(360).toFloat(), 0.55f, 0.75f)

private fun ago(ms: Long): String {
    val m = (System.currentTimeMillis() - ms) / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 1440 -> "${m / 60} h ago"
        else -> "${m / 1440} d ago"
    }
}

@Composable
fun DeckApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("deck", Context.MODE_PRIVATE) }
    val library = remember { Library(ctx.filesDir) }
    var games by remember { mutableStateOf(library.load()) }
    var engine by remember { mutableStateOf(Engine.read(ctx)) }
    var screen by remember {
        mutableStateOf<Screen>(if (prefs.getBoolean("tutorial_done", false)) Screen.Home else Screen.Help)
    }
    var overlay by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    fun commit(next: List<Game>) {
        games = next
        runCatching { library.save(next) }.onFailure { message = "Could not save the library: ${it.message}" }
    }

    fun play(g: Game) {
        if (Session.running()) {
            message = "A game is already running."
            return
        }
        val runner = prefs.getString("runner", "termux") ?: "termux"
        if (runner == "engine") {
            val pack = engine
            if (pack == null) {
                message = "Install an engine pack from Setup, or switch the runner to Termux."
                screen = Screen.Setup
                return
            }
            try {
                Engine.launch(ctx, pack, g)
                commit(games.map { if (it.id == g.id) it.copy(lastPlayed = System.currentTimeMillis()) else it })
                overlay = true
            } catch (e: Exception) {
                message = e.message ?: "Could not start the game."
            }
            return
        }
        if (!Bridge.installed(ctx, Bridge.TERMUX)) {
            message = "Install Termux first. Setup has the release link."
            screen = Screen.Setup
            return
        }
        try {
            Bridge.launch(ctx, g, prefs.getString("wine", "wine-stable") ?: "wine-stable")
            commit(games.map { if (it.id == g.id) it.copy(lastPlayed = System.currentTimeMillis()) else it })
            overlay = true
        } catch (e: Exception) {
            message = e.message ?: "Could not start Termux."
        }
    }

    fun addGame(f: File) {
        if (games.any { it.exePath == f.absolutePath }) {
            message = "That game is already on your menu."
            screen = Screen.Home
            return
        }
        commit(games + Game.create(f, Device.defaultMode()))
        message = "Added ${f.nameWithoutExtension}. Press A on its tile to play."
        screen = Screen.Home
    }

    val enginePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            busy = "Installing engine, this can take a minute"
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val s = ctx.contentResolver.openInputStream(uri) ?: throw IOException("cannot open that file")
                        s.use { Engine.install(ctx, it) }
                    }
                }
                busy = null
                result.onSuccess {
                    engine = it
                    message = "Engine ready: ${it.name} ${it.version}"
                }.onFailure {
                    message = "Engine install failed: ${it.message}"
                }
            }
        }
    }

    BackHandler(enabled = true) {
        if (overlay) {
            if (!Session.running()) overlay = false
        } else if (screen != Screen.Home) {
            screen = Screen.Home
        }
    }

    LaunchedEffect(message) {
        if (message != null) {
            delay(4500)
            message = null
        }
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(BgTop, BgBottom)))) {
            if (overlay) {
                RunningOverlay(
                    title = games.firstOrNull { it.id == Session.gameId }?.title ?: "game",
                    onStop = {
                        scope.launch(Dispatchers.IO) {
                            if (Session.external) Bridge.stop(ctx) else Engine.stop()
                        }
                    },
                    onClose = { overlay = false }
                )
            } else {
                when (val s = screen) {
                    Screen.Home -> Home(
                        games = games,
                        engine = engine,
                        onPlay = { play(it) },
                        onOptions = { screen = Screen.Options(it.id) },
                        onAdd = { screen = Screen.Browse },
                        onSetup = { screen = Screen.Setup },
                        onHelp = { screen = Screen.Help }
                    )
                    Screen.Browse -> Browser(onPick = { addGame(it) })
                    Screen.Help -> Tutorial(onDone = {
                        prefs.edit().putBoolean("tutorial_done", true).apply()
                        screen = Screen.Home
                    })
                    Screen.Setup -> Setup(
                        games = games,
                        engine = engine,
                        onEngine = { enginePicker.launch(arrayOf("*/*")) },
                        onMessage = { message = it }
                    )
                    is Screen.Options -> {
                        val g = games.firstOrNull { it.id == s.id }
                        if (g == null) {
                            LaunchedEffect(Unit) { screen = Screen.Home }
                        } else {
                            Options(
                                game = g,
                                onChange = { n -> commit(games.map { if (it.id == n.id) n else it }) },
                                onRemove = {
                                    commit(games.filter { it.id != g.id })
                                    screen = Screen.Home
                                },
                                onClose = { screen = Screen.Home }
                            )
                        }
                    }
                }
            }
            (busy ?: message)?.let { Banner(it, Modifier.align(Alignment.BottomCenter)) }
        }
    }
}

@Composable
private fun Banner(text: String, modifier: Modifier) {
    Text(
        text,
        fontSize = 15.sp,
        modifier = modifier
            .padding(24.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xF0101A30))
            .padding(horizontal = 20.dp, vertical = 12.dp)
    )
}

@Composable
private fun Home(
    games: List<Game>,
    engine: EnginePack?,
    onPlay: (Game) -> Unit,
    onOptions: (Game) -> Unit,
    onAdd: () -> Unit,
    onSetup: () -> Unit,
    onHelp: () -> Unit
) {
    var focused by remember { mutableIntStateOf(0) }
    val current = games.getOrNull(focused - 1)
    val tint by animateColorAsState(current?.let { tintFor(it.title) } ?: Accent, label = "tint")
    val start = remember { FocusRequester() }
    val startIndex = if (games.isEmpty()) 0 else 1
    LaunchedEffect(Unit) {
        delay(250)
        runCatching { start.requestFocus() }
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(tint.copy(alpha = 0.30f), Color.Transparent), radius = 1400f)
        )
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Deck", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(Device.summary(), fontSize = 13.sp, color = Muted)
                Spacer(Modifier.width(16.dp))
                Button(onClick = onSetup) {
                    Text(if (engine != null) "Setup · ${engine.name}" else "Setup")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onHelp) { Text("Help") }
            }

            LazyRow(
                Modifier.fillMaxWidth().height(330.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(26.dp)
            ) {
                item(key = "add") {
                    Tile("Add game", Accent, "+", if (startIndex == 0) start else null, { focused = 0 }, onAdd, onAdd)
                }
                itemsIndexed(games, key = { _, g -> g.id }) { i, g ->
                    Tile(
                        g.title,
                        tintFor(g.title),
                        g.title.take(1).uppercase(),
                        if (startIndex == i + 1) start else null,
                        { focused = i + 1 },
                        { onPlay(g) },
                        { onOptions(g) }
                    )
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                current?.title ?: "Add a game",
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (current != null) {
                    "${current.mode.label} · ${current.width}x${current.height} · " +
                        (if (current.lastPlayed > 0) "played ${ago(current.lastPlayed)}" else "not played yet")
                } else {
                    "Pick a .exe from your phone and it appears here as a tile."
                },
                fontSize = 16.sp,
                color = Muted
            )
            Spacer(Modifier.height(12.dp))
            Text("A  Play      Y or long-press  Options      B  Back", fontSize = 13.sp, color = Muted)
        }
    }
}

@Composable
private fun Tile(
    label: String,
    tint: Color,
    glyph: String,
    requester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, label = "scale")
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.width(170.dp).scale(scale), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(170.dp, 230.dp)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(tint, tint.copy(alpha = 0.35f))))
                .border(if (focused) 3.dp else 0.dp, Color.White, shape)
                .let { if (requester != null) it.focusRequester(requester) else it }
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocus()
                }
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && e.key == Key.ButtonA) {
                        onClick()
                        true
                    } else if (e.type == KeyEventType.KeyUp && e.key == Key.ButtonY) {
                        onMenu()
                        true
                    } else {
                        false
                    }
                }
                .combinedClickable(onClick = onClick, onLongClick = onMenu),
            contentAlignment = Alignment.Center
        ) {
            Text(glyph, fontSize = 72.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(label, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ListRow(text: String, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Text(
        text,
        fontSize = 18.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (f) Accent.copy(alpha = 0.35f) else PanelColor)
            .onFocusChanged { f = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyUp && e.key == Key.ButtonA) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    )
}

@Suppress("DEPRECATION")
private fun storageRoot(): File = Environment.getExternalStorageDirectory()

@Suppress("DEPRECATION")
private fun downloadsOrRoot(root: File): File {
    val d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    return if (d.isDirectory) d else root
}

@Composable
private fun Browser(onPick: (File) -> Unit) {
    val ctx = LocalContext.current
    val root = remember { storageRoot() }
    var dir by remember { mutableStateOf(downloadsOrRoot(root)) }
    var tick by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }

    LaunchedEffect(Unit) {
        if (ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ask.launch(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            )
        }
    }

    val listing = remember(dir, tick) { dir.listFiles() }
    val entries = remember(listing) {
        (listing ?: emptyArray())
            .filter { !it.name.startsWith(".") && (it.isDirectory || it.name.endsWith(".exe", ignoreCase = true)) }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Pick the game's .exe", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(dir.path, fontSize = 13.sp, color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val up = dir.parentFile
                if (dir != root && up != null) dir = up
            }) { Text("Up") }
            OutlinedButton(onClick = { tick++ }) { Text("Refresh") }
            if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
                OutlinedButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    )
                }) { Text("Allow all files") }
            }
        }
        if (listing == null) {
            Text("Can't read this folder. Allow file access, then press Refresh.", color = Muted)
        } else if (entries.isEmpty()) {
            Text("Nothing here. Open a folder, or put the game in Downloads.", color = Muted)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.path }) { f ->
                ListRow(if (f.isDirectory) "DIR  ${f.name}" else "EXE  ${f.name}") {
                    if (f.isDirectory) dir = f else onPick(f)
                }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Accent else PanelColor,
            contentColor = if (selected) Ink else Color.White
        )
    ) { Text(label) }
}

@Composable
private fun Options(game: Game, onChange: (Game) -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(40.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(game.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Performance mode", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Mode.entries.forEach { m -> Choice(m.label, game.mode == m) { onChange(game.withMode(m)) } }
        }
        Text(game.mode.blurb, fontSize = 14.sp, color = Muted)
        Text("Picture size", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Profiles.resolutions.forEach { r ->
                Choice(r.label, game.width == r.w && game.height == r.h) {
                    onChange(game.copy(width = r.w, height = r.h))
                }
            }
        }
        Text("Smaller picture means higher FPS. These values are starting points, tune them per game.", fontSize = 14.sp, color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Show FPS counter", fontSize = 18.sp)
            Switch(checked = game.showFps, onCheckedChange = { onChange(game.copy(showFps = it)) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onClose) { Text("Done") }
            OutlinedButton(onClick = onRemove) { Text("Remove from menu") }
        }
        Text("Remove only takes the tile off the menu. Your game files and saves are not touched.", fontSize = 13.sp, color = Muted)
    }
}

@Composable
private fun Tutorial(onDone: () -> Unit) {
    var i by remember { mutableIntStateOf(0) }
    val (title, body) = HelpSteps[i]
    val primary = remember { FocusRequester() }
    LaunchedEffect(i) {
        delay(100)
        runCatching { primary.requestFocus() }
    }
    Column(Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.Center) {
        Text("${i + 1} of ${HelpSteps.size}", fontSize = 14.sp, color = Muted)
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Text(body, fontSize = 20.sp, lineHeight = 30.sp)
        Spacer(Modifier.height(32.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (i > 0) OutlinedButton(onClick = { i-- }) { Text("Back") }
            if (i < HelpSteps.lastIndex) {
                Button(onClick = { i++ }, modifier = Modifier.focusRequester(primary)) { Text("Next") }
            } else {
                Button(onClick = onDone, modifier = Modifier.focusRequester(primary)) { Text("Got it") }
            }
            OutlinedButton(onClick = onDone) { Text("Skip") }
        }
    }
}

@Composable
private fun RunningOverlay(title: String, onStop: () -> Unit, onClose: () -> Unit) {
    var alive by remember { mutableStateOf(Session.running()) }
    var tail by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            alive = Session.running()
            tail = withContext(Dispatchers.IO) { Engine.tailLog(Session.log, Config.LOG_LINES) }
            delay(1000)
        }
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xEE070B16)).padding(40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(if (alive) "Playing: $title" else "Stopped: $title", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            if (alive) "The game is running. Press Stop to end it." else "The game has ended. The engine's last output is below.",
            fontSize = 15.sp,
            color = Muted
        )
        Text(
            tail.ifEmpty { "(no output yet)" },
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onStop, enabled = alive) { Text("Stop") }
            OutlinedButton(onClick = onClose, enabled = !alive) { Text("Close") }
        }
    }
}

@Composable
private fun Setup(
    games: List<Game>,
    engine: EnginePack?,
    onEngine: () -> Unit,
    onMessage: (String) -> Unit
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("deck", Context.MODE_PRIVATE) }
    var wine by remember { mutableStateOf(prefs.getString("wine", "wine-stable") ?: "wine-stable") }
    var runner by remember { mutableStateOf(prefs.getString("runner", "termux") ?: "termux") }
    var probe by remember { mutableStateOf(Bridge.readProbe()) }
    var setupLog by remember { mutableStateOf(Bridge.readSetupLog()) }
    var advanced by remember { mutableStateOf(false) }
    var fileAccessGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager())
    }
    var permissionGranted by remember {
        mutableStateOf(ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED)
    }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        onMessage(if (granted) "Deck can now request commands from Termux." else "Android did not grant Deck access. You can try again here.")
    }
    val termux = Bridge.installed(ctx, Bridge.TERMUX)
    val x11 = Bridge.installed(ctx, Bridge.X11)

    LaunchedEffect(Unit) {
        while (true) {
            permissionGranted = ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED
            fileAccessGranted = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
            setupLog = withContext(Dispatchers.IO) { Bridge.readSetupLog() }
            probe = withContext(Dispatchers.IO) { Bridge.readProbe() }
            delay(1500)
        }
    }

    fun send(body: String, sent: String) {
        try {
            if (!permissionGranted) {
                onMessage("First tap Grant Deck access.")
                return
            }
            Bridge.run(ctx, body)
            onMessage(sent)
        } catch (e: Exception) {
            onMessage(e.message ?: "Termux could not start the command.")
        }
    }

    Column(
        Modifier.fillMaxSize().padding(32.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Let's get Deck ready", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Do these three things once. After that, you can come straight back here to check things.", color = Muted, fontSize = 15.sp)

        if (Build.VERSION.SDK_INT >= 30 && !fileAccessGranted) {
            Text("Allow Deck to access your game files", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = {
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    )
                }.onFailure { onMessage(it.message ?: "Could not open file access settings.") }
            }) { Text("Allow file access") }
            Text("Android needs this so Deck can find your games and read the Termux setup log.", color = Muted, fontSize = 14.sp)
        }

        Text("1. Install the two apps", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { Bridge.openUrl(ctx, Bridge.TERMUX_RELEASES) }) { Text(if (termux) "Termux installed ✓" else "Get Termux") }
            OutlinedButton(onClick = { Bridge.openUrl(ctx, Bridge.X11_RELEASES) }) { Text(if (x11) "X11 installed ✓" else "Get Termux:X11") }
        }
        Text("Install the APKs from those release pages, then open Termux once.", color = Muted, fontSize = 14.sp)

        Text("2. Let Deck connect to Termux", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        if (!termux) {
            Text("Termux is not installed yet. Install it above, then return here.", color = Color(0xFFE8A54B))
        } else if (!permissionGranted) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { permissionRequest.launch("com.termux.permission.RUN_COMMAND") }) { Text("Grant Deck access") }
                OutlinedButton(onClick = {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                    }.onFailure { onMessage(it.message ?: "Could not open Android app settings.") }
                }) { Text("Android app settings") }
            }
            Text("If Android does not show a permission pop-up, open Deck's app settings and allow the Termux command permission under Permissions or Additional permissions.", color = Muted, fontSize = 14.sp)
        } else {
            Text("Android access is allowed ✓", color = Color(0xFF9CCB8A))
            Text("One more setting: in Termux, open Settings and turn on Allow external apps.", color = Muted, fontSize = 14.sp)
            OutlinedButton(onClick = {
                runCatching { Bridge.openPackage(ctx, Bridge.TERMUX) }
                    .onFailure { onMessage(it.message ?: "Could not open Termux.") }
            }) { Text("Open Termux settings") }
        }

        Text("3. Install the files Deck needs", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Button(
            onClick = { send(Bridge.setupScript(), "Setup opened in Termux. Accept the storage permission prompt, then leave Termux open while it installs.") },
            enabled = termux && permissionGranted
        ) { Text("Install required files") }
        Text("This can take a while and needs an internet connection. Do not close Termux until it finishes.", color = Muted, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { send(Bridge.probeScript(), "Check started in Termux.") }, enabled = termux && permissionGranted) { Text("Run check") }
            OutlinedButton(onClick = { setupLog = Bridge.readSetupLog(); probe = Bridge.readProbe() }) { Text("Refresh status") }
        }
        Text(
            when {
                setupLog.contains("DECK_SETUP_DONE") -> "Setup finished successfully."
                setupLog.contains("DECK_SETUP_FAILED") -> "Setup stopped because a command failed. See the last lines below."
                setupLog.contains("DECK_SETUP_RUNNING") -> "Setup is running. Keep Termux open."
                else -> "Setup has not run yet."
            },
            color = if (setupLog.contains("DECK_SETUP_FAILED")) Color(0xFFE8A54B) else Muted,
            fontSize = 14.sp
        )
        Text(setupLog, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Muted)
        Text("Diagnostics", fontWeight = FontWeight.SemiBold)
        Text(probe, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Muted)

        Text("Optional settings", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        OutlinedButton(onClick = { advanced = !advanced }) {
            Text(if (advanced) "Hide advanced settings" else "Show advanced settings")
        }
        if (advanced) {
            Text("Runner", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Termux", runner == "termux") {
                    runner = "termux"
                    prefs.edit().putString("runner", "termux").apply()
                }
                Choice("Engine pack", runner == "engine") {
                    runner = "engine"
                    prefs.edit().putString("runner", "engine").apply()
                }
            }
            Text(if (engine != null) "Installed engine: ${engine.name} ${engine.version}" else "No engine pack installed.", color = Muted, fontSize = 14.sp)
            OutlinedButton(onClick = onEngine) { Text(if (engine != null) "Replace engine pack" else "Install engine pack") }
            OutlinedTextField(
                value = wine,
                onValueChange = {
                    wine = it
                    prefs.edit().putString("wine", it).apply()
                },
                singleLine = true,
                label = { Text("Wine command") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Muted,
                    cursorColor = Accent,
                    focusedLabelColor = Accent,
                    unfocusedLabelColor = Muted
                )
            )
            Text("Default: wine-stable (ARM Windows apps). x86/x64 games need a compatible translation layer.", color = Muted, fontSize = 14.sp)
            OutlinedButton(onClick = {
                send(Bridge.xow64InstallScript(), "xow64 install command sent. Keep Termux open and follow its output.")
            }, enabled = termux && permissionGranted) { Text("Install community Wine (xow64)") }
            OutlinedButton(onClick = {
                send(Bridge.turnipScript(), "Turnip command sent to Termux.")
            }, enabled = termux && permissionGranted) { Text("Use Turnip driver") }
            Text("DXVK 2.4.1 is pinned for compatibility with older mobile GPUs.", color = Muted, fontSize = 14.sp)
            games.forEach { game ->
                OutlinedButton(onClick = {
                    send(Bridge.dxvkScript(game.id), "DXVK command sent for ${game.title}. Keep Termux open.")
                }, enabled = termux && permissionGranted) { Text("Install DXVK for ${game.title}") }
            }
        }
    }
}