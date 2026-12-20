# Musitra 🎧

**Offline music player — Tractor Ultras edition (Bayraqchilar).**
Everything runs on your device. No internet permission, no accounts, no tracking.

![Musitra](assets/logo.png)

## Features

- **Library** — Songs, Albums, Artists, Genres, Folders, Favorites, Recent, Most Played
- **Playlists** — unlimited local playlists; add via long-press anywhere
- **Now Playing** — six Ultra designs (Pulse circle, Hi-Res card, Vinyl turntable, Moonlight, Neon Triangle, Ultra mist) with a live spectrum, switchable from the style menu; seek bar, shuffle & repeat (off / all / one), Next Song card, favorites
- **Play queue** — reorder-free queue view: tap to jump, long-press to remove, "play next" from anywhere
- **Crossfade** — smooth 4-second fade between tracks (toggle in Settings)
- **Gapless playback** — pre-rolled seamless track handover (toggle in Settings)
- **Playback speed** — 0.5× – 2.0×, applies to the current track immediately
- **Offline lyrics** — reads `.lrc` files sitting next to your songs, synced line highlight,
  tap a line to seek, auto-scroll toggle
- **Tag editor** — fix title / artist / album right in the app (MediaStore metadata)
- **Folder exclusion** — hide noisy folders (voice notes, recordings) from the library
- **Backup & restore** — export/import favorites, playlists, play stats and exclusions as JSON
- **Set as ringtone** — long-press any song
- **Professional equalizer** — device EQ bands with presets, **Bass Boost**, **Virtualizer**,
  and **Audio Boost** (LoudnessEnhancer up to +6 dB) — effects apply to headphones, Bluetooth
  and external speaker systems (effects chain attaches to the player's audio session)
- **Live waveform visualizer** (optional, needs microphone permission, on-device only)
- **Home-screen widgets** — three sizes: 1×1 (art + play), 4×1 (compact transport), 4×2 (full with progress)
- **Sleep timer** — 15 / 30 / 45 / 60 / 90 minutes
- **4 themes** — Ultras Red, Amber, AMOLED Black, Light
- **Background playback** — foreground service with notification controls, lockscreen media session,
  headset & Bluetooth buttons, audio-focus aware (pauses on navigation prompts, resumes after)
- **Play stats** — favorites, recents and most-played are learned locally over time

## Build

```bash
gradle -p android assembleRelease
```

Releases are built automatically by GitHub Actions on every tag (`v*`). Feature branches also build APK artifacts for validation.

## Tech

Pure Android (Java) — no third-party dependencies, `minSdk 24`, `targetSdk 34`.

Musitra v1.9.0 · Built for Tractor Ultras — Bayraqchilar

> v1.9.0: Now Playing rebuilt from scratch around a single canvas stage — six new Ultra designs (Pulse, Hi-Res Card, Vinyl with animated tonearm, Moonlight, Neon Triangle, Ultra), real FFT spectrum, immersive status bar, Next Song card and a unified style/actions menu.

> v1.4.0: redesigned Now Playing interface, persistent presentation modes (Classic Ultra, Immersive, Spectrum, Lyrics, Vinyl, Artwork Cinema, Minimal, Dynamic Glow, Waveform), live FFT spectrum and waveform rendering, animated vinyl and artwork glow, service-confirmed transport state, and feature-branch APK builds.

> v1.2.0: media-style notification & lockscreen controls (with seekbar and album art),
> shuffle + repeat off/all/one persisted between sessions, correct album-art URIs,
> smooth accurate progress everywhere (mini player now shows a progress bar),
> auto-resume after navigation prompts, auto-skip broken files, and a refreshed
> modern UI (card lists, rounded art, circular play button).
> v1.1.1 fix: on Android 14 the app crashed with `SecurityException` right after
> granting permissions (context-registered receivers now use `RECEIVER_NOT_EXPORTED`).
> App renamed to **Musitra**. The package id `ir.mozitara.player` is unchanged, so
> installing v1.2.0 updates any previous version in place.
