# Deck

Console-style launcher for Windows PC games on Android.

**Deck** gives you a GameHub-like front end: Steam login, library grid with covers, local install linking, performance profiles, and one-tap launch through an engine pack (Box64 / Wine / Termux bridge).

## What it does

- **Steam login** — official Steam page in a WebView; session cookies detected
- **Steam library** — covers + playtime via Steam Web API (free personal API key)
- **Add to Deck** — import a Steam title, then point at the local `.exe` you already own
- **Browse storage** — add any Windows `.exe` from device storage
- **Profiles** — Battery / Balanced / Max FPS (S24-oriented defaults)
- **Engine pack** — install a `.tar.gz` with `engine.json` + start scripts; Deck launches it

## What it does **not** do

Deck does **not** download game files from Steam’s CDN. You supply the Windows install (copied from PC, drive, etc.). The engine pack supplies Wine/Box64/display.

## Build the APK

GitHub Actions: push to `main` or run **Build Deck APK** manually.  
Artifact: `deck-debug-apk` → `app-debug.apk`

```bash
./gradlew assembleDebug
```

`targetSdk` is **28** on purpose so the app can execute engine binaries from app storage. Sideload only — not for Play Store as-is.

## First-run checklist

1. Install the APK  
2. **Settings** → paste a free [Steam Web API key](https://steamcommunity.com/dev/apikey)  
3. **Steam** → Login → Done → Refresh  
4. Tap a game to add it → **Options** → set local `.exe` path  
5. **Settings** → install your engine `.tar.gz`  
6. Play  

## Engine pack format

Top-level `engine.json` inside a `.tar.gz`:

```json
{
  "name": "Termux-Bridge",
  "version": "1",
  "launch": ["/system/bin/sh", "{root}/start.sh", "{exe}"],
  "stop": ["/system/bin/sh", "{root}/stop.sh"],
  "env": { "WINEPREFIX": "{prefix}" }
}
```

Placeholders: `{root}` `{exe}` `{dir}` `{prefix}` `{width}` `{height}`.  
Deck also sets `DECK_WIDTH`, `DECK_HEIGHT`, `DXVK_*`, `BOX64_*` from the profile.

## Branding

App name: **Deck** · package `dev.deck` · dark navy + cyan accent.

## Status

UI + Steam library + local library + engine launch path are implemented.  
Calibrate FPS presets on your device after the first successful run.
