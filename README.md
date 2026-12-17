# Soundboard+

A client-side **Fabric** soundboard for **Minecraft** that mixes your sounds straight into your voice chat, so people around you hear them.

Works with **Simple Voice Chat**, **Plasmo Voice**, or neither. Without a voice chat it plays locally, so it still works in singleplayer.

**[Download on Modrinth](https://modrinth.com/mod/soundboardplus)** · **[Source](https://github.com/wolmics/SoundboardPlus)** · **[Report an issue](https://github.com/wolmics/SoundboardPlus/issues)**

**Supported:** Windows and Linux. **macOS is not supported.**

![The Soundboard+ main window](screenshots/main_menu.png)

---

## Features

- **Others hear it** — sounds are mixed into your voice chat audio, with separate volumes for others and for yourself.
- **Your own library** — MP3 files, categories, favourites, search, sorting and renaming.
- **Hotkeys** — one key per sound to play and stop it.
- **Full player** — seek, pause, loop, and overlap sounds or let each one cut off the last.
- **Built-in downloads** — paste a link or search YouTube by title. The required tools install themselves.
- **Customisable** — movable, resizable window, seven themes plus your own colour, and adjustable corner radius.

---

## Requirements

| Requirement | Notes |
| --- | --- |
| **Operating system** | Windows or Linux (macOS is not supported) |
| **Minecraft** | 1.21.11 - 26.4 |
| **Fabric Loader** | 0.20.1 or newer |
| **Fabric API** | Required |
| **Fabric Language Kotlin** | Required |
| **Simple Voice Chat** | Optional |
| **Plasmo Voice** | Optional |
| **ModMenu** | Optional |

### Multiplayer

Soundboard+ only needs to be installed on your client. For others to hear your sounds, the server must run Simple Voice Chat or Plasmo Voice, and listeners need the matching voice chat mod.

Some servers do not allow soundboards. Check the server rules before using it.

---

## Getting started

1. Put Soundboard+, Fabric API and Fabric Language Kotlin into your `mods` folder. Add a voice chat mod and ModMenu if you like.
2. Start the game once so the folders are created.
3. Join a world or server and press **`J`** to open the soundboard.

### Add sounds

- **Paste a link** — click the download button, paste a URL and press **Download**. Many sites are supported via [yt-dlp](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md).
- **Search** — type a title instead and press **Search**. Nothing downloads until you pick a result.
- **Use your own files** — put `.mp3` files in `soundboard/` or one of its subfolders and press **`F5`**. The **Folder** button in the download dialog opens the directory.

Downloads are saved to the selected category, or to the library root while the **All** tab is active.

| | |
| --- | --- |
| ![The download popover](screenshots/download_menu.png) | ![Search results in the download popover](screenshots/download_search.png) |
| **Paste a link** | **Search by title** |

### Play sounds

- **Double-click** a sound, click its **▶** button, or select it and press **`Space`**.
- To stop one sound, press again or click **■** on its row.
- To stop **all** sounds, click **■** in the player strip at the bottom.
- Drag the progress bar to seek. Looping is remembered per sound.
- Click the **♪** chip to set the volumes:
  - **Player** — how loud others hear your sounds
  - **Local** — how loud you hear them

![A sound playing with the player strip filled in](screenshots/play_sounds.png)

### Organise

- **Create a category** with **`+`**, then drag sounds onto its tab. Each category is a folder inside `soundboard/`.
- **Rename** by right-clicking a sound, typing and pressing **`Enter`**. The file is renamed too.
- **Favourite** with **☆** to pin a sound to the top.
- **Sort** by A–Z, recently added or most played.
- **Delete a sound** with the trash button in the player strip.
- **Delete a category** by selecting it and pressing **`Backspace`**.

> **Warning:** Deleting a category also permanently deletes its folder and **all sound files inside it**. This cannot be undone.

![A custom category tab with its own sounds](screenshots/different_categorys.png)

![Deleting a category behind a confirmation](screenshots/delete_category.gif)

### Hotkeys

Select a sound, click the key chip in the player strip (`-` means unbound) and press a key. `Esc` clears it. In game, the key plays the sound and pressing it again stops it. Sound hotkeys are ignored while any GUI is open.

---

## Controls

| Key | Where | Action |
| --- | --- | --- |
| **`J`** | In game | Open the soundboard |
| **`H`** | In game | Pause or resume all playback |
| Your hotkey | In game | Play or stop that sound |
| Arrow keys | Soundboard | Select a sound |
| **`Space`** | Soundboard | Play or stop the selected sound |
| **`F5`** | Soundboard | Rescan the sound folder |
| **`Backspace`** | Soundboard | Delete the selected category (asks first) |
| **`Esc`** | Setting a hotkey | Clear the hotkey |

`J` and `H` can be rebound in *Options → Controls → Key Binds* under **Soundboard+**.

---

## Settings and appearance

Open settings with the **☰** button in the title bar, or through ModMenu.

| Setting | Default | What it does |
| --- | --- | --- |
| **Play While Muted** | On | Sounds still play while your microphone is muted |
| **No overlapping sounds** | Off | A new sound stops whatever is currently playing |
| **Show Progress Bar** | On | Shows the progress bar |
| **Save Last Category & Page** | On | Reopens the category you last used |
| **Stereo Playback** | On | Plays sounds in stereo for you. Plasmo Voice players hear stereo too when the server and client allow stereo capture. Simple Voice Chat players hear mono. |

Open appearance with the **🎨** button. Pick one of seven accent presets or your own colour (colour picker or hex code), and set the corner radius from 0 to 12 px. Changes apply live.

![Switching themes in the appearance overlay](screenshots/style.gif)

Drag the title bar to move the window and the bottom-right corner to resize it. Position and size are remembered.

![Dragging and resizing the soundboard](screenshots/move_window.gif)

---

## Download tools

Soundboard+ installs these into `.minecraft/soundboard-dependencies/`, so you don't need to set anything up. An internet connection is required, and your first download may take longer while missing tools are fetched.

| Tool | What it is for | Source |
| --- | --- | --- |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Downloads audio and searches YouTube | Official stable release |
| [FFmpeg](https://github.com/BtbN/FFmpeg-Builds) | Converts downloads to MP3 | BtbN builds |
| [Deno](https://github.com/denoland/deno) | JavaScript runtime for YouTube's player challenges; without it, fewer formats are available | Official release |

Tools are checked on each launch and updated in the background. To turn this off, set `autoUpdateDependencies` to `false` in the config.

Under *Settings → Debug* you can:

- see each tool's version and update state
- update or uninstall a tool, or switch yt-dlp to Nightly
- set a custom path to your own binary (never overwritten by auto-update)
- open the yt-dlp logs
- choose the audio decoder: Automatic, Simple Voice Chat or JLayer

---

## Files and folders

| Path | Contents |
| --- | --- |
| `soundboard/` | Your MP3 library; each subfolder is a category |
| `soundboard-dependencies/` | yt-dlp, FFmpeg, Deno and `yt-dlp.log` |
| `config/soundboardplus.json` | Settings, volumes, categories and sound metadata |
| `config/soundboardplus_theme.txt` | Selected theme and corner radius |

---

## Troubleshooting

Something not working? [Open an issue ticket](https://github.com/wolmics/SoundboardPlus/issues).

---

## Legal notice

Soundboard+ **does not host, index, or provide any media files**. The download feature uses third-party tools to fetch content from external websites.

**You are responsible** for ensuring that you have the **right to download, store, and use any content** you access through this feature. Downloading or redistributing copyrighted material without permission **may violate copyright law and the terms of service** of the respective platform.

yt-dlp, FFmpeg and Deno have their own licenses. Soundboard+ does not modify or redistribute their source code; it downloads their release binaries at runtime.

Soundboard+ is provided as-is, without any warranty. Use the download feature at your own risk.

---

## License

GPL-3.0. See [LICENSE.txt](LICENSE.txt).