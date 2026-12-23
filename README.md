<div align="center">

# File Commander

**Ultra-fast Android file organizer with direct filesystem moves, Quick Settings tile, auto empty-folder cleanup, and a BYOK Gemini AI plan-review organizer.**

[![Platform](https://img.shields.io/badge/Platform-Android%2012%2B%20(API%2031%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Language-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![AI](https://img.shields.io/badge/AI-Google%20Gemini%20(BYOK)-8E75B2?style=for-the-badge&logo=googlegemini&logoColor=white)](https://ai.google.dev)
[![Build](https://img.shields.io/badge/Build-GitHub%20Actions-2088FF?style=for-the-badge&logo=githubactions&logoColor=white)](https://github.com/danishbaig734-ui/File-commander/actions)

Created by **[Danish Baig](https://github.com/danishbaig734-ui)** · **Pixel Softwares**

[Download Latest Release](https://github.com/danishbaig734-ui/File-commander/releases) · [View Source](https://github.com/danishbaig734-ui/File-commander) · [Report an Issue](https://github.com/danishbaig734-ui/File-commander/issues)

</div>

---

## ✨ Features

- **⚡ Fast Direct Filesystem Engine** — Built on `java.nio.file` for blazing-fast local moves and renames without slow SAF `DocumentFile` overhead.
- **🎛️ Instant Manual Triggers** — Run organization from the in-app **Run** button or directly from the **Quick Settings Tile** backed by a `fileManagement` foreground service.
- **🗂️ Rule-Based Automatic Organization** — Create rules with one-tap extension presets (**Photos**, **Videos**, **Music**, **PDF**, **Text**, **Archives**, **APK**) plus custom extension chips.
- **🚀 Ready Out of the Box** — Default starter rules are automatically seeded on first launch for the `Download` folder.
- **🔀 Smart Conflict Handling** — Choose per-rule behavior when a target file already exists: **Skip**, **Overwrite**, or **Rename** (`name (1).ext`).
- **🧹 Auto Empty-Folder Cleanup** — Automatically prunes empty source subdirectories after moves complete.
- **💾 Rule Backup & Restore** — Export and import your rules anytime as clean JSON files.
- **🗑️ Safe Trash & Recovery** — Moved-to-trash files are stored inside `<root>/.filecommander_trash` with a `manifest.json` log, allowing per-item or per-run **Restore**, **Undo**, and confirmed **Empty Trash**.
- **🤖 AI Organize Chat Tab** — Pick a folder, describe how you want it organized in plain English, and let Gemini generate a structured plan using **metadata-only payloads**. Review, uncheck, rename, reassign unrecognized files, or trash items before applying a single change.
- **🔐 Bring Your Own Key (BYOK)** — Your Gemini API key is stored locally on-device and is never logged or transmitted anywhere except to Google's Gemini API when you trigger a request.
- **🛡️ FolderGuard Protection** — Blocks unsafe working paths across the app, including filesystem/storage roots and restricted Android directories (`Android/data` and `Android/obb`).

---

## 📱 Screenshots

| Home | Rules | AI Chat | Plan Review | Trash |
| :---: | :---: | :---: | :---: | :---: |
| ![Home Screenshot](docs/screenshots/home.png) | ![Rules Screenshot](docs/screenshots/rules.png) | ![AI Chat Screenshot](docs/screenshots/ai-chat.png) | ![Plan Review Screenshot](docs/screenshots/plan-review.png) | ![Trash Screenshot](docs/screenshots/trash.png) |

> *Replace the placeholder paths in `docs/screenshots/` with captured emulator/device PNGs.*

---

## 🚀 Download & Install

1. **Download the APK**
   Grab the latest signed release APK from **[GitHub Releases](https://github.com/danishbaig734-ui/File-commander/releases)**.
2. **Install on Android 12+ (API 31+)**
   Enable *"Install unknown apps"* for your browser or file manager if prompted, then install the APK.
3. **Grant First-Launch Permissions**
   - **All Files Access** (`MANAGE_EXTERNAL_STORAGE`) — required for direct filesystem moves.
   - **Notifications** (`POST_NOTIFICATIONS`) — shows real-time progress and completion summaries.
4. **Optional: Disable Battery Optimization**
   Exclude File Commander from battery optimization if you run large multi-gigabyte batch operations in the background.

---

## 🤖 How AI Organize Works (BYOK)

File Commander puts you in full control of every AI-suggested file operation:

1. **Configure Your Key**
   Open the **AI** tab → tap **Settings** → paste your Google Gemini API key (default model: `gemini-2.5-flash`).
2. **Choose a Folder & Give an Instruction**
   Select a valid folder (protected paths are blocked automatically) and describe your goal in plain English — for example:
   > *"Move all marksheets into Important/Marksheets and clean junk names"*
3. **Privacy-First Metadata Payloads**
   Only file metadata (**names, sizes, and timestamps**) is sent to Gemini — file contents are **not** uploaded by default.
4. **Review Before Applying**
   Inspect the generated plan, uncheck unwanted actions, rename outputs, assign unrecognized files, or mark junk items for trash.
5. **Apply Safely**
   Tap **Apply** to execute the approved plan in the foreground service. Any trashed files are moved to `.filecommander_trash` where they can be restored or permanently deleted at any time.

---

## ⚙️ Permissions

| Permission | Purpose |
| :--- | :--- |
| `MANAGE_EXTERNAL_STORAGE` | Required for fast direct `java.nio.file` moves, renames, folder cleanup, and Trash operations. |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_FILE_MANAGEMENT` | Keeps file operations running reliably in the background and while the screen is off. |
| `POST_NOTIFICATIONS` | Displays live progress updates, cancellation controls, and completion summaries. |
| `WAKE_LOCK` | Prevents the CPU from sleeping mid-batch during active moves. |
| `INTERNET` | Used only for checking GitHub Releases for updates and calling the Gemini API when triggered by the user. |

---

## 🛠️ Tech Stack

- **Language & Architecture** — Kotlin, Coroutines, `StateFlow`, MVVM / `ViewModel`, Navigation Compose
- **UI & Design** — Jetpack Compose, Material 3, edge-to-edge layouts, adaptive navigation (`NavigationBar` / `NavigationRail`)
- **Storage & Serialization** — Jetpack DataStore, `kotlinx.serialization`
- **File & AI Engine** — `java.nio.file`, PDFBox-Android, OkHttp
- **System Integration** — Foreground Service (`fileManagement`), Quick Settings `TileService`

---

## 🔨 Building & CI

### GitHub Actions CI/CD

Every push to `main` automatically builds both **Debug** and **Signed Release** artifacts (`APK` and `AAB`) via GitHub Actions.

Release signing reads the following **GitHub Repository Secrets**:

| Secret | Description |
| :--- | :--- |
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded release keystore file (`.keystore` / `.jks`). |
| `RELEASE_STORE_PASSWORD` | Password for the release keystore. |
| `RELEASE_KEY_PASSWORD` | Password for the signing key inside the keystore. |
| `RELEASE_KEY_ALIAS` | Alias name for the signing key. |

### Local Build

```bash
# Build Debug APK
./gradlew assembleDebug

# Build Release APK (requires signing environment variables)
./gradlew assembleRelease

# Run local unit tests
./gradlew :app:testDebugUnitTest
```

---

## 👤 Credits

- **Developer:** [Danish Baig](https://github.com/danishbaig734-ui)
- **Brand:** Pixel Softwares
- **Repository:** [github.com/danishbaig734-ui/File-commander](https://github.com/danishbaig734-ui/File-commander)

<div align="center">

*Made with Kotlin, Jetpack Compose & Gemini · © 2026 Pixel Softwares*

</div>
