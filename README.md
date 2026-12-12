<p align="center"><img src="docs/icon-512.png" width="120" alt="SonicMix icon"></p>

# SonicMix: music and video player with 16-band EQ, effects and DJ mode (Android)

**Install:** open the [latest release](../../releases/latest) on your phone, download `SonicMix-vX.Y.Z.apk`, open it, allow "Install unknown apps" for your browser or My Files when asked, then tap **Install**. Every push to `main` builds a new APK automatically (GitHub Actions). Updates install over the old version and keep your presets.

Requires Android 9 or newer. Tested target: Android 14/15/16 (Samsung One UI).

## Features

| Area | What you get |
|---|---|
| **Formats** | MP3, M4A/AAC, MP4, OGG (Vorbis/Opus), FLAC, WAV, AMR, 3GP, MKV, WebM, **AVI**, MPEG-TS, plus internet streams (HTTP/HTTPS, HLS `.m3u8` radio and podcasts). Videos play with picture (tap the picture for full screen). |
| **16-band equalizer** | 25 Hz · 40 · 63 · 100 · 160 · 250 · 400 · 630 · 1 k · 1.6 k · 2.5 k · 4 k · 6.3 k · 10 k · 16 k · **20 kHz**, each ±15 dB in 0.5 dB steps (Android DynamicsProcessing engine). |
| **Bass booster** | Slider 0 to +12 dB (low-shelf on the bands up to about 400 Hz; shown as a dashed line on the EQ). |
| **Balance** | Slider from full left to full right, with a Centre button. |
| **Volume amplifier** | 0 to +12 dB above the normal maximum, with a limiter so the sound does not clip. |
| **Compression** | Evens out loud and quiet passages (night mode, speech, car). |
| **Fast forward / rewind** | −30 s, −10 s, +10 s, +30 s buttons; hold **◀◀ / ▶▶** for continuous scanning (gets faster while held); seek bar; speed 0.5× to 3× with natural pitch; "Skip silence". |
| **Presets** | Music genres (Pop, Rock, Hip-Hop, EDM, Afrobeat/Makossa, Reggae, R&B, Jazz, Classical, Metal, Acoustic, Gospel, Bass/Treble boost, Loudness, Phone speaker). **Film & spatial** (Cinema surround 5.1, 3D height Atmos-style, Wide DTS-style, Action, Dialogue enhance, Night mode, Concert hall, Stadium, Music video). **Speech** (Podcast, Conference/meeting, Lecture, Audiobook, Sermon, Voice clarity, Language learning). |
| **Your own settings** | **U1 to U5** quick slots (long-press to store, tap to load) plus unlimited named presets ("Save as…"). |
| **Global mode** | Switch "Apply to ALL phone sounds": SonicMix attaches its effects to the phone's audio output, so YouTube, Spotify, browser, games and so on are processed too. A notification shows while it is on. |
| **DJ mode** | Two decks (A/B), each loaded from the library, any file (SD card, USB stick, Google Drive), an internet stream, or the main player. Crossfader (smooth or sharp cut), auto-crossfade (4/8/16/32 s), tempo ±50 % with key lock, pitch-bend nudge, tap-tempo BPM, SYNC, CUE points, per-deck volume and Low/Mid/High EQ with kill. |
| **Background** | Keeps playing with the screen off; lock-screen and notification controls; headphone unplug pauses. |

## Limits

* **Dolby Atmos / DTS:** these are licensed decoders that no third-party app may include. SonicMix's film presets *emulate* surround, height and width with Android's virtualizer, EQ and room effects. Real Dolby Atmos on Samsung is under *Settings › Sounds and vibration › Sound quality and effects › Dolby Atmos*, and it works together with SonicMix. Dolby Digital (AC-3/E-AC-3) soundtracks play if the phone has the decoder (Samsung phones do); DTS soundtracks inside videos cannot be decoded.
* **Global mode** depends on the phone. The recommended method, "Music & video apps", processes every app that announces its audio (Spotify, YouTube Music, Samsung Music, VLC, Deezer and most players). The "Output mix" method is experimental: many phones, Samsung included, accept it but do not apply it to music and video. Phone calls are never processed (Android does not allow it without root). The Effects tab shows an **Effect check** listing which engine runs on each player and whether the phone really applied the values.
* **Not supported:** WMA/WMV (Microsoft codecs) and MIDI. Some old AVI files use codecs (DivX 3, MS-MPEG4) that the phone cannot decode; the sound usually still plays.
* The room effect (reverb) applies to SonicMix's own player and the DJ decks, not to other apps.

## Build it yourself

Use JDK 17 and Gradle 8.9, then run `gradle assembleRelease`. Release signing uses two repository secrets: `SONICMIX_KEYSTORE_B64` (the keystore file encoded as base64) and `SONICMIX_KS_PASS` (its password). With these secrets, every build installs as an update over the previous one. Without them, CI signs with a temporary debug key.

## Code map

* `AudioEngine`: current settings; applies them to own players, the global output mix, and announced app sessions.
* `EffectChain`: per-session DynamicsProcessing (16-band EQ, per-channel gain for balance and amplifier, limiter) plus Virtualizer.
* `PlaybackHub` / `PlaybackService`: Media3 ExoPlayer instances, background playback, media notification.
* `GlobalFxService`: foreground service for global mode.
* `MainActivity`: Player, EQ, Effects, DJ and Library tabs. `EqView` is the 16-band fader view.
* `Presets`: built-in presets, user presets, U1–U5 slots.
