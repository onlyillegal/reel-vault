# ReelVault

A personal, offline, Instagram-Reels-style short-form video vault for Android built with Kotlin + Jetpack Compose (`minSdk 26`, `targetSdk 35`), styled in pure AMOLED pitch-black `#000000` and Apple-inspired Liquid Glass surfaces.

## Key Features
- **Strictly Two Categories (SFW & NSFW):** Zero clutter, zero fake social counters, zero text labels on the floating 3-icon Liquid Glass dock.
- **Add-First Launch:** Every cold launch opens on the center **Add** screen with one-tap clipboard detection and instant category queuing.
- **Gallery-Invisible Storage:** Downloads and thumbnails live exclusively in app-private storage (`filesDir/vault/sfw/` and `filesDir/vault/nsfw/`) with `.nomedia` and backup exclusions. Zero writes to `MediaStore`, `DCIM`, or `Movies` unless explicitly exported.
- **Explicit Save to Gallery:** Copy individual clips (or multi-selected batches in 3-column grid mode) into `Movies/ReelVault/` via `MediaStore` `IS_PENDING` without storage permissions.
- **Extraction Engine:** Powered by `youtubedl-android` (`library` + `ffmpeg`) behind a clean `VideoExtractor` interface, with one-tap nightly `yt-dlp` updates and an in-app WebView session login / Netscape cookie exporter.
- **Share Sheet & Direct Share:** Translucent `ShareReceiverActivity` overlay (`ACTION_SEND`) plus two `ShortcutInfoCompat` Direct Share targets.
- **Reels-Grade Playback:** Single pooled Media3 `ExoPlayer` instance with cached thumbnail pre-frame overlay, tap-to-mute, right-edge hold for `2×` speed, double-tap favorite, scrubbable bar, Loop / Auto-Next toggle, Frame PNG export, and `.m4a` audio extraction.
- **NSFW Privacy Hardening:** Mandatory confirmation gate (+ optional Biometric / Device PIN prompt), dynamic `FLAG_SECURE` whenever NSFW confirmation, feed, grid, or export prompts are active, and automatic lock on `ON_STOP`.

## Automated APK Builds
Every push to `main` triggers [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml), which compiles, verifies the signature, and uploads `reel-vault-debug-apk` as a downloadable GitHub Actions artifact.
