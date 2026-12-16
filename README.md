# Deck

Console-style launcher for Windows `.exe` games on Android.  
Tiles, controller navigation, per-game performance profiles (Galaxy S24 defaults), and an in-app tutorial.

Deck does **not** ship a full Windows compatibility layer. It launches whatever engine pack (or Termux bridge) you install. This keeps the APK small and lets you use the latest Box64 / Wine / DXVK / Turnip builds from the community.

## Quick start (recommended path)

### 1. Build & install the Deck APK

- Push this repo (or run the **Build Deck APK** workflow by hand).
- Download the `deck-debug-apk` artifact.
- Sideload on your phone.  
  `targetSdk` is intentionally 28 so the app can execute binaries from its private storage. Do **not** publish this build to Play Store as-is.

Local build (optional):

```bash
./gradlew assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

### 2. Engine: Termux bridge (Route A – recommended)

This is the fastest way to something that actually runs games on a Galaxy S24 / Adreno 750.

1. Install from F-Droid or the official GitHub releases:
   - [Termux](https://github.com/termux/termux-app/releases)
   - [Termux:X11](https://github.com/termux/termux-x11/releases)
2. Open Termux and install a ready-made stack. Good options in 2025–2026:
   - **Box64Droid** (simple scripts) – https://ilya114.github.io/Box64Droid/
   - **XoW64-Wine** (Termux glibc + Box64 + Wine WoW64) – https://github.com/ar37-rs/xow64-wine
   - **Mobox / termux-box** style installers
3. Once Wine + Box64 + Turnip + DXVK work from Termux:X11, create a thin bridge so Deck can start a game.

Example `engine.json` that Deck expects (place inside a `.tar.gz` and install via the app, or copy the folder to `files/engine/`):

```json
{
  "name": "Termux-Bridge",
  "version": "1",
  "launch": ["/system/bin/sh", "{root}/start.sh", "{exe}"],
  "stop": ["/system/bin/sh", "{root}/stop.sh"],
  "env": {
    "WINEPREFIX": "{prefix}"
  }
}
```

Your `start.sh` (inside the engine pack) is responsible for:

- Starting Termux:X11 if needed
- Setting `DISPLAY`, `VK_ICD_FILENAMES`, `BOX64_*`, `DXVK_*`
- Running `box64 wine "{exe}"` (or the equivalent for your chosen stack)
- Optionally using `am start` / Termux intents so the game appears in the X11 activity

Deck already injects:

- `DECK_WIDTH` / `DECK_HEIGHT`
- `DXVK_FRAME_RATE` / `DXVK_HUD`
- `BOX64_*` flags from the selected performance profile (Battery / Balanced / Max FPS)

### 3. Engine: fully bundled pack (Route B)

Everything lives inside Deck’s private storage. You must supply:

- arm64 glibc rootfs
- Box64 build
- x86_64 Wine (WoW64 preferred)
- DXVK + Turnip (Adreno 750) driver
- A working display server solution (the hard part)

Provide links to the exact prebuilts you want and the first on-device log. Deck’s `Engine` class already extracts a `.tar.gz` that contains `engine.json` at the top level and runs the `launch` command list.

## Project layout

```
app/src/main/kotlin/dev/deck/
  Config.kt     – paths, FPS presets, BOX64/DXVK env helpers
  Device.kt     – S24 / SM8650 detection (unverified on real hardware)
  Engine.kt     – tar.gz install, process launch/stop, log tail
  Model.kt      – Game data class
  Store.kt      – JSON library persistence
  Ui.kt         – Compose UI (tiles, options, help, browse)
  MainActivity.kt
```

## Status

- UI and library management are complete.
- Engine pack extraction and process launching are implemented.
- **Never compiled or run on a real device in this workspace.**  
  FPS presets and S24 detection values are heuristics – calibrate after the first successful run.
- Display server + input bridge are **outside** this APK by design (Termux:X11 + Input Bridge is the practical path).

## License / credits

Deck itself is a thin launcher. The heavy lifting (Box64, Wine, Mesa/Turnip, DXVK, Termux) belongs to their respective upstream projects. Respect their licenses when you distribute engine packs.

---

**Next steps for you**

1. Run the GitHub Actions workflow and install the APK.
2. Choose Route A and get a working `box64 wine notepad.exe` (or a simple game) inside Termux:X11.
3. Write the 20–40 line `start.sh` / `stop.sh` that Deck will call, package it as a `.tar.gz` with `engine.json`, and install it from the app.
4. Reply with the first `last_run.log` (Deck writes it) or any crash so we can tighten the profiles and env vars.

This is the same architecture GameHub / Winlator-style launchers use under the hood – a polished frontend that drives a separate compatibility stack.
