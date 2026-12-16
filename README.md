# Deck

Console launcher for Windows `.exe` games on Android. Tiles, a controller, and per-game profiles with Galaxy S24 defaults.

Deck does not ship Wine, Box64, DXVK, or Turnip. Those are huge, they go stale, and a display server has to be proven on your phone. Deck drives two runners:

- **Termux bridge (default).** Play sends a bash script to Termux with `RUN_COMMAND` and opens Termux:X11. You turn on **Allow external apps** in Termux once.
- **Engine pack.** A `.tar.gz` with `engine.json` at the top. Deck extracts it and runs the `launch` command. Use this when you already have a rootfs you trust.

## Install the APK

Push to `main`, or run **Build Deck APK** by hand. Download the `deck-debug-apk` artifact and sideload it.

`targetSdk` is 28 on purpose so a sideloaded build can still read the shared storage layout and exec an engine pack from its private files. Do not ship this target to the Play Store as-is.

Local: `./gradlew assembleDebug` (wrapper pinned to Gradle 8.9).  
Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Termux bridge

1. Install [Termux](https://github.com/termux/termux-app/releases) and [Termux:X11](https://github.com/termux/termux-x11/releases) from GitHub. Skip the Play Store build of Termux.
2. In Termux: Settings, turn on **Allow external apps**.
3. In Deck: Setup, then **Install runner**. Accept the storage prompt.
4. The installer asks Termux for `termux-x11-nightly`, `pulseaudio`, and, if the repos have them, `box64` and `wine`.
5. If wine is missing, **Install community Wine (xow64)** runs the third-party installer from [ar37-rs/xow64-wine](https://github.com/ar37-rs/xow64-wine). Deck does not vendor that script. After it finishes, set the wine command to `~/xow64 r`. On a Galaxy S24 (Adreno 750), **Use Turnip driver** runs `~/xow64 vk=turnip`.
6. Add the game's `.exe`. Play opens Termux:X11. Logs land in `/storage/emulated/0/Deck/last.log`.

DXVK is optional and pinned to [2.4.1](https://github.com/doitsujin/dxvk/releases/download/v2.4.1/dxvk-2.4.1.tar.gz). Newer DXVK wants Vulkan features most phone drivers do not have. The button installs it into that game's Wine prefix.

Wine command allows only letters, numbers, spaces, and `. / _ ~ -`, so a tile path cannot turn into a second shell command.

## Engine pack

```json
{
  "name": "MyEngine",
  "version": "1",
  "launch": ["/system/bin/sh", "{root}/start.sh", "{exe}"],
  "stop": ["/system/bin/sh", "{root}/stop.sh"],
  "env": { "WINEPREFIX": "{prefix}" }
}
```

`stop` and `env` are optional. Placeholders: `{root}` `{exe}` `{dir}` `{prefix}` `{width}` `{height}`.

`start.sh` has to bring up the display itself. Deck also sets `DECK_WIDTH`, `DECK_HEIGHT`, `DXVK_FRAME_RATE`, `DXVK_HUD`, and `BOX64_*` from the game's profile.

## What is not inside this APK

A blind copy of Box64, Wine, DXVK, and Turnip would be a guess, and it still needs a display server tested on your S24. The bridge is the part that can actually start once those tools are installed.

Profiles and the S24 chip check (`SM8650`, `SM-S921` / `SM-S926` / `SM-S928`) are starting points, not a benchmark.

## Layout

```
app/src/main/kotlin/dev/deck/
  Bridge.kt    Termux scripts, RUN_COMMAND, X11
  Config.kt    paths and BOX64 / DXVK profiles
  Device.kt    S24 / SM8650 detection
  Engine.kt    engine-pack extract, launch, stop, log tail
  Model.kt     Game
  Store.kt     library JSON
  Ui.kt        shelf, setup, options, help
  MainActivity.kt
```
