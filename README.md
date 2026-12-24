# TeleMusic 🎵

<p align="center">
  <strong>Turn your own private Telegram channel into a full music library</strong><br>
  Built with Jetpack Compose and Material Design 3
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-green?style=for-the-badge&logo=android" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-100%25-purple?style=for-the-badge&logo=kotlin" alt="Kotlin">
  <img src="https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge" alt="GNU GPL v3 License">
</p>

---

<p align="center">
  <img src="assets/screenshot-showcase-3.4.png" alt="TeleMusic Home, Library, Classic Player, Vinyl Player and Lyrics" width="100%">
</p>

---

## ✨ Features

### Your music
- **Telegram** — sync songs from your channels, groups, chats and Saved Messages, or open a chat and pick only the ones you want.
- **YouTube Music** — sign in for your own Home feed, mixes and moods. Search, stream and download songs, albums and playlists.
- **Two-way sync** — likes, playlists, albums and followed artists stay in step with your YouTube account. You choose what syncs.
- **Spotify** — import your playlists and albums.
- **Local files** — import the audio files already on your phone.

### Player
- **Classic** — full-width artwork, animated covers and a moving background in the cover's colours.
- **Vinyl** — the song plays on a spinning record with a moving tonearm. Turn the record with your finger to seek.
- **Queue** — reorder it, swipe a song to play it next, or pick from You Might Like.
- **Sleep timer**, song info, and a mini player that opens into the full player.

### Lyrics
- **Synced lyrics** — line by line, or word by word when available.
- **Seven lyrics sources**, with timing you can adjust for each song.
- **Translation**, right-to-left Arabic, and cards to share your favourite lines.

### Sound
- **Lossless** — FLAC and ALAC playback, and automatic lossless upgrades through Addons.
- **Bit-perfect** output for USB DACs, and Signal Path to show what happens to the sound.
- **Equalizer** — ten bands with ready-made sounds. Each output keeps its own.
- **Crossfade** from 1 to 12 seconds, and **Volume Normalization**.

### Library
- **One list** for playlists, artists and albums, as a list or a grid, with filters and pins.
- **Edit Info** — change a song's title, artist, album and cover.
- **Find Artwork** — covers from iTunes, Deezer and YouTube Music, or your own picture.
- **Select several songs** to play, download, like or add to a playlist.
- **Backup** — save your songs, playlists, covers and lyrics to Telegram and restore them any time.

### Offline and data
- **Downloads** — keep songs on your phone, in a folder you choose, and share them as files.
- **Offline Mode** — uses no internet and plays only what's on your phone.
- **Data Saver** — plays the smallest YouTube format on mobile data.
- **Storage** — set a limit for the streaming cache and clear it when you like.

### Around your phone
- **Android Auto** with voice, Bluetooth and lock screen controls.
- **Home-screen widgets** in three sizes.
- **Dark, Light or System** theme, eight app icons, and the app's font or your phone's.
- **Connection** — choose the DNS, or use a proxy for Telegram.

<p align="center">
  <img src="assets/screenshot-showcase-3.4-settings.png" alt="Player styles, Equalizer, Audio Quality, Data Saver and Offline Mode" width="100%">
</p>

---

## 🛠️ Tech Stack

| Category | Technology |
|---|---|
| **Language** | Kotlin |
| **UI** | Jetpack Compose + Material 3 |
| **Playback** | Media3 (ExoPlayer + MediaSession) |
| **Telegram** | [TDLib](https://github.com/tdlib/td) |
| **Database** | Room |
| **Networking** | Retrofit + OkHttp |
| **Images** | Coil |
| **Async** | Coroutines + Flow |

---

## 🚀 Getting Started

**Install:** download the APK from [Releases](https://github.com/abn3li/TeleMusic/releases/latest). Requires Android 8.0 or newer.

**Telegram:** get a free `api_id` and `api_hash` from [my.telegram.org](https://my.telegram.org) → API Development Tools. In the app, open Settings → Telegram, enter them, sign in and pick what to sync.

**YouTube Music and Spotify:** sign in from the same Accounts card in Settings. Both are optional.

**Build it yourself:** see [BUILDING.md](BUILDING.md).

---

## 💬 Community

Questions and support: [t.me/telemusicco](https://t.me/telemusicco)

---

## 📄 License

Copyright (c) 2026 abn3li.

TeleMusic's original code is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, version 3 only (`GPL-3.0-only`).

It is distributed without any warranty; see [LICENSE](LICENSE) and [COPYING](COPYING) for the full terms. Original TeleMusic code has a narrow [additional permission to link OpenSSL](OPENSSL_PERMISSION) for the Telegram library. Third-party components retain their own licenses; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Release builds also create a matching corresponding-source archive. See [BUILDING.md](BUILDING.md).

Earlier releases remain under the license terms distributed with them.
