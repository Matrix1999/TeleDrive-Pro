<div align="center">

<img src="android/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="120" alt="TeleDrive icon">

# TeleDrive Pro

**Your Telegram-powered personal cloud drive.**

Back up, organize, search, stream, restore and share files from your own private Telegram storage.

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![Windows](https://img.shields.io/badge/Windows-10%2B-0078D4?style=for-the-badge&logo=data:image/svg%2Bxml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCIgZmlsbD0id2hpdGUiPjxwYXRoIGQ9Ik0wIDMuNDQ5IDkuNzUgMi4xdjkuNDUxSDB6bTEwLjk0OS0xLjUwMUwyNCAwdjExLjRIMTAuOTQ5ek0wIDEyLjZoOS43NXY5LjQ1MUwwIDIwLjY5OXptMTAuOTQ5IDBIMjRWMjRsLTEzLjA1MS0xLjgwMXoiLz48L3N2Zz4%3D)](#requirements)
[![Linux](https://img.shields.io/badge/Linux-x86__64-FCC624?style=for-the-badge&logo=linux&logoColor=black)](#requirements)
[![macOS](https://img.shields.io/badge/macOS-Apple%20Silicon-111111?style=for-the-badge&logo=apple&logoColor=white)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Compose%20Multiplatform-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://www.jetbrains.com/compose-multiplatform/)
[![Release](https://img.shields.io/github/v/release/Matrix1999/TeleDrive-Pro?style=for-the-badge&logo=github&logoColor=white&color=1F883D)](https://github.com/Matrix1999/TeleDrive-Pro/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Matrix1999/TeleDrive-Pro/total?style=for-the-badge&logo=github&logoColor=white&color=D97706)](https://github.com/Matrix1999/TeleDrive-Pro/releases)
[![License](https://img.shields.io/badge/license-Apache%202.0-6750A4?style=for-the-badge&logo=apache&logoColor=white)](LICENSE)
<br><br>
</div>

---

## Contents

- [About](#about) · [Features](#features) · [Screenshots](#screenshots)
- [Install](#install) · [Requirements](#requirements) · [Getting started](#getting-started)
- [Public sharing](#share-files-from-android) · [Existing Telegram files](#bringing-existing-files-in)
- [Appearance](#teledrive-pro-appearance) · [Multiple accounts](#multiple-telegram-accounts-android)
- [Security model](#security-model) · [Limitations](#limitations-and-good-to-know)
- [Architecture](#architecture) · [Build from source](#build-from-source) · [Testing](#testing)
- [Changelog](CHANGELOG.md) · [Contributing](#contributing) · [Credits](#credits) · [License](#license)

---

## About

TeleDrive stores your files in a private Telegram channel on your own account.
There is no central TeleDrive account. Android can run a sharing server on your device when you choose to share files. The app keeps a
local index so browsing and search stay fast and work offline.

One Compose Multiplatform codebase ships the Android app and the Windows, Linux
x86_64 and macOS desktop apps. They share the storage engine, encryption,
transfers and the entire UI layer, and all of them browse the same drive.

## Features

### Backup and storage

- **Automatic backup:** recursively watch selected Android folders and supported MediaStore collections; configure backup scheduling, Wi-Fi, charging and exclusion rules.
- **Manual uploads:** upload a single file, several files or an entire folder; import through the Android share sheet.
- **Cloud-only library:** Files, Gallery, collections, recent files and global search display Telegram-backed files. Pending local files remain in the backup queue and Transfers.
- **Original filenames:** preserve provider display names and original extensions when available, including encrypted uploads through protected metadata.
- **Large files:** automatically split files exceeding Telegram's per-document limit into 512 MiB parts and reconstruct them transparently.
- **Duplicate detection:** avoid redundant uploads when matching content hashes are available; forwarded files without a recorded checksum may not be matched.
- **Contacts backup (Android):** export contacts to a vCard and upload it to the active private drive.
- **Original file protection:** backup, cancellation and cloud deletion do not delete original phone files.

### Search, organization and media

- **Global search:** search backed-up filenames across the active drive from the Home or Files search icon, with partial and multiword matching, ASCII case-insensitive matching, file-type filters and bounded 60-file pages.
- **Local search:** cancellable SQLite queries with a 120 ms typing delay; no Telegram request is made while typing. The existing sync pipeline updates the index.
- **File management:** folders, favorites, hidden and archived items, trash, bulk actions, and offline copies.
- **Android music player:** album artwork, embedded playback metadata, audio queue, notification and lock-screen media session, mini-player, shuffle/repeat, speed, sleep timer, playlists, listening history, device volume and supported per-session audio effects (equalizer and 100–200% software gain). Cloud tracks without a remote cover may gain artwork when played; unsupported effects are disabled. Boost can distort audio and does not override hardware safety limits.
- **Media streaming:** play audio and video directly from Telegram, including encrypted files; seek without downloading the entire file first.
- **Previews:** images, text, ZIP contents, and PDFs on Android; supported media also has browser previews.
- **Quick actions:** play, watch, open, download and share directly from search results; open completed transfers and copy or configure their share links.
- **Multiple drives:** separate private Telegram channels for different libraries.
- **Multiple Android accounts:** isolated profiles, sessions, keys, transfer queues and preferences.

### Sharing (Android)

- **LAN and public HTTPS links:** built-in phone-hosted sharing server and native Cloudflare Tunnel connector; no VPS, Termux or root required.
- **One-time setup:** save your own hostname and connector token; reconnect automatically on app opening after sharing recovery.
- **Direct download, browser preview and QR codes:** recipients do not need a Telegram account.
- **Access modes:** unlimited access, view once, single download and preview only; password protection for HTTPS links.
- **Expiry controls:** one hour, 24 hours, seven days, custom date/time, or never expires.
- **Link management:** reuse active links, replace or revoke links, and inspect link status in Settings → Shared links.
- **Recoverable sharing registry:** encrypted link settings and tokens can be recovered on a replacement device using the existing drive and recovery passphrase.

### Cloud management and recovery

| Tool | Purpose |
| --- | --- |
| Backup health | Read-only check of indexed Telegram message identities, sizes and multipart coverage. |
| Restore center | Filter and queue backed-up files for download; estimate required space and optionally match existing local files by SHA-256. |
| Restore all | Queue all indexed cloud files in the active drive for restoration to the phone. |
| Batch rename | Change cloud names using patterns such as `{name}` and `{n}`, without renaming phone originals. |
| Duplicate review | Verify actual remote bytes using SHA-256 before confirmed cloud deletion. |
| Tags | Organize files with encrypted local tags. |
| Audio playlists | Named playlists using the shared Android music playback session; playback can continue in the background. |
| Version history | Independent archived Telegram copies of single-document files; optional automatic retention. |
| Settings sync | Explicit encrypted snapshots of portable preferences, tags and playlists. |
| Private vault | Separately passphrase-encrypted copies, including protected names; locks on backgrounding. |
| Deletion recovery | Persist exact message identities and resume confirmed interrupted cloud deletion operations. |

### Transfer engine

- Parallel uploads and downloads with pause, resume, retry and persistent queues.
- Up to six concurrent transfer slots, with optional adaptive scheduling based on metered networks, CPU and memory headroom.
- Telegram retry-after handling, reconnect retries and resumable completed multipart checkpoints.
- Severe thermal pressure reduces new transfer concurrency to one on Android 10+.
- Transfer history, live backup progress and actions for completed cloud files.

### Privacy and appearance

- Optional AES-256-GCM upload encryption, including names and folder metadata.
- Passphrase-backed recovery keys, platform-wrapped local credentials and encrypted caches.
- Biometric app lock and screenshot blocking within the app.
- Arctic White default theme, additional color palettes, independent home emblems and optional Android launcher aliases.
- Real storage statistics based on the indexed drive, not an invented storage quota.


## Screenshots

<div align="center">
<img src=".github/screenshots/1.png" width="24%" alt="Home"> <img src=".github/screenshots/2.png" width="24%" alt="Files"> <img src=".github/screenshots/3.png" width="24%" alt="Gallery"> <img src=".github/screenshots/4.png" width="24%" alt="Settings">
</div>

## Install

### Android

Download the latest successful **TeleDrive-release-arm64** artifact from [GitHub Actions](https://github.com/Matrix1999/TeleDrive-Pro/actions/workflows/build.yml). Extract the ZIP and install the release APK. Published releases, when available, are listed on the [Releases page](../../releases).

The main Android workflow produces an ARM64 release with R8 code shrinking, obfuscation and resource shrinking, verifies the APK signature and reports the DEX count. It uses configured signing credentials or a temporary CI signing key. Check the included SIGNING.txt before installing.

**Important:** if updating an existing installation, the APK must have the same signing certificate as the installed app. Re-sign temporary-key builds with your original signing key before updating. Do not uninstall the existing app to bypass a signing mismatch.

Other architectures are available through compatible source builds or historical release assets, where provided. The native Cloudflare connector must match the device architecture.

### Desktop

The shared codebase supports Windows 10+, Linux x86_64 and macOS Apple Silicon. Check [Releases](../../releases) for available installers; the main CI workflow currently builds Android ARM64 only. Desktop packaging instructions are below.

### Windows

Download `TeleDrive-<version>.msi` from the [releases page](../../releases) and
run it. It installs per user with no admin prompt, adds Start menu and desktop
shortcuts, and uninstalls from Windows Settings. Your session and settings live
in `%APPDATA%\TeleDrive` and survive reinstalls.

### Linux (x86_64)

Download from the [releases page](../../releases). Everything is included, so
there is nothing else to install.

**AppImage** (most distros from 2022 or later)

1. Download `TeleDrive-<version>-x86_64.AppImage`.
2. Make it executable: right-click → **Properties** → **Allow executing file as
   program**, or `chmod +x TeleDrive-<version>-x86_64.AppImage`.
3. Double-click it.

**.deb** (Ubuntu 24.04, Debian 13 or newer)

```bash
sudo apt install ./teledrive_<version>_amd64.deb
```

Then open TeleDrive from the applications menu.

Your session and settings live in `~/.local/share/TeleDrive`.

### macOS (Apple Silicon)

Download `TeleDrive-<version>.dmg` from the [releases page](../../releases), open
it and drag TeleDrive to Applications. The build is Apple Silicon only, because
the Telegram native library TeleDrive uses has no Intel Mac build.

The app is not signed with an Apple Developer ID, so Gatekeeper blocks it on
first launch. Clear the quarantine flag once and it opens normally from then on:

```bash
xattr -dr com.apple.quarantine /Applications/TeleDrive.app
```

Your session and settings live in `~/Library/Application Support/TeleDrive`.

Media preview works out of the box. Like the Windows build, the app ships its
own copy of libVLC, so there is nothing else to install. If it ever fails to
load, a VLC in `/Applications` is used instead, and failing that the app still
opens, browses, uploads and downloads, with preview falling back to opening the
file in your default application.

## Requirements

- Android 8.0 (API 26) or newer, 64-bit Windows 10+, Linux x86_64, or macOS on
  Apple Silicon
- A Telegram account
- Your own Telegram API credentials, free from
  [my.telegram.org](https://my.telegram.org) under *API development tools*

To get credentials: sign in at [my.telegram.org](https://my.telegram.org), open
*API development tools*, and fill in an app name and short name. Anything
sensible works, and the platform and description do not matter. The page then
shows an **api_id** and an **api_hash**, which is what TeleDrive asks for on
first launch.

You enter the API ID and hash at runtime and they are stored encrypted on
device. They are never bundled into the app, written to logs, or sent anywhere
except Telegram. Using your own credentials avoids sharing the application's API credentials with other users. Telegram's account, API and network limits still apply.

## Getting started

1. Obtain your own Telegram API ID and hash from [my.telegram.org](https://my.telegram.org) → API development tools.
2. Install TeleDrive and enter your credentials.
3. Sign in using your phone number and login code, or the QR sign-in option. On a supported device, Confirm in Telegram can replace QR scanning.
4. Select an existing TeleDrive private channel or create a new drive after discovery completes.
5. Select backup folders if desired, enable automatic backup or upload files manually.
6. For encrypted files and recoverable public sharing, set a recovery passphrase under Security and save the key backup to the selected drive.

### Everyday use

| Task | Where to go |
| --- | --- |
| Upload one file | Files → + → Upload files |
| Upload a folder | Files → + → Upload folder |
| Find a backed-up file | Home or Files → top-right search icon |
| Monitor backup or download | Transfers |
| Open or play a completed upload | Transfers → Play / Open |
| Back up selected folders | Settings → Backup |
| Start a manual scan | Home or Backup settings → Scan now |
| Share a cloud file | File menu → Share link / Copy download link |
| Manage shared links | Settings → Shared links |
| Restore backups | Settings → Restore center |
| Advanced cloud tools | Settings → Cloud tools |

Selecting a backup folder does not add its unuploaded files to the visible cloud library. The app retains local indexing for backup scheduling, and uploaded files appear after a Telegram backup is recorded.

### Backup rules and exclusions

TeleDrive never deletes the original phone files after backup or through
its storage actions. Legacy delete-after-upload preferences are ignored.
Settings → Storage manages Telegram backups only. Temporary app cache and
import staging may still be cleaned; original documents, music, photos and
downloads are not targeted by cloud deletion.

Cancelling a whole backup or all transfers disables automatic backup.
Cancelled backup paths are persistently held, even if transfer history is
cleared. Scan now explicitly releases cancellation holds; ordinary
exclusions, including cloud-deletion exclusions, remain in force.

Use the automatic backup switch on Home or in Backup settings. Manual Scan
now works independently of the switch. Android observes selected directory
trees, audio, image, video and general MediaStore collections. A periodic
15-minute WorkManager sweep covers changes missed by the event watchers;
Android may defer background work. Selected folders, exclusions and
permissions apply to every supported file type, not just pictures.
The Files library, Gallery, collections, and global search show only files with Telegram backups. Local pending files remain in the backup queue and Transfers. Selecting a backup folder does not publish its contents in the cloud library.
Select multiple files or folders and choose Download to phone storage;
Restore all to phone queues all indexed cloud files in the active drive.
Android saves into Downloads/TeleDrive with folder paths. Audio files open
in the existing native player and can stream from Telegram.
Delete Telegram backups only removes remote messages; local files are kept,
known source paths are excluded from rebackup, and cloud-only data is lost.
It requires confirmation and no active transfers.

## Share files from Android

### Initial setup

Use **Settings → Sharing server → Cloudflare setup guide** for the illustrated instructions. Sharing recovery requires a passphrase-recoverable content key, even if Encrypt uploads is disabled.

1. In Security settings, set a recovery passphrase and save the key backup in the selected drive.
2. Choose **Local network** or **Cloudflare domain**.
3. For public sharing, configure your own Cloudflare Tunnel hostname with origin `http://127.0.0.1:8787`.
4. Enter the published hostname and connector token in TeleDrive and connect.
5. Use **Test public HTTPS route** to confirm the configured hostname reaches the phone. This checks routing, not a complete file download.

Local-network links are accessible only to recipients who can reach the phone on its network. Cloudflare links are accessible over the internet while the phone's sharing server and tunnel are available.

### Copying and managing links

Open a backed-up file and choose **Share link**, or use **Copy download link** for quick sharing. Completed Transfers also provide sharing actions. Existing valid links are reused; a newly copied default link lasts 24 hours. Choose **Never expires** to keep a link without a time limit.

| Access setting | Meaning |
| --- | --- |
| Unlimited access | Normal repeated access; default for new links. |
| View once | HTTPS-only; recipient explicitly starts one browser session lasting up to one hour, or until link expiry. Media seeking and range requests are supported within the session. |
| Single download | HTTPS-only; one full download start. Interrupted downloads cannot resume. |
| Preview only | HTTPS-only; disables the direct download endpoint for supported preview formats. |
| Password | Optional HTTPS Basic authentication; username `teledrive`, with a salted PBKDF2 password verifier. |
| Expiration | One hour, 24 hours, seven days, custom date/time, or never. |
| Replace / revoke | Issue a new token or disable the old link; no file deletion. |

View once is not DRM: screenshots, recordings and saving displayed browser content cannot reliably be prevented. The same authorized browser may reopen the view until its session ends. One-time usage counters persist on the original installation and fail closed after recovery to another device. Replace a consumed link explicitly.

Direct downloads use `/s/<token>`; supported previews use `/s/<token>/preview`. Existing `/download` URLs remain valid subject to access rules. QR codes and URLs never contain passwords. A link with no expiry is still revocable and depends on server availability.

**Settings → Shared links** provides active, expired, revoked, unavailable and exhausted-link states, search, copy, QR, editing and revocation. Link mutations require Telegram connectivity and confirmed journal updates.

### Connection and availability

After recovering the encrypted sharing registry, TeleDrive automatically starts a saved Cloudflare setup while the app is visible. Copying a link can also start the connector. Stop server pauses automatic startup; copying or reconnecting explicitly resumes it. Pending revocations block startup until confirmed.

**The phone remains the file origin.** Closing or force-stopping the app, Android background restrictions, network loss, account switching or a powered-off phone can interrupt access. Reopen TeleDrive to recover the connection. No independent Worker/R2 storage backend or automatic boot startup is implemented.

### Recover sharing links on a new Android device

Sharing records are encrypted with the existing passphrase-recoverable content
key, even when file upload encryption is disabled. Under Security settings,
set a recovery passphrase and save its key backup in the selected drive before
creating links. Existing local sharing records are migrated the first time
recovery succeeds. Keep the recovery passphrase somewhere safe.

TeleDrive stores an encrypted, append-only sharing journal in that private
channel. It contains the drive/message/file identities, original tokens,
expiry, revocations and the sharing address mode and hostname. The journal
is hidden from the normal file list. Link creation, expiry changes and
revocation require Telegram connectivity and are confirmed only after upload.

On a replacement phone, sign into the same Telegram account, choose the
existing drive, restore the encryption key with your passphrase in Security
settings, and let sharing recovery finish. If needed, tap **Retry recovery**
in Sharing server. Paste the existing Cloudflare connector token in Sharing server and tap
Connect tunnel. TeleDrive starts its bundled Android-native cloudflared
connector and the local sharing server; no Termux or root is needed. Existing unexpired,
unrevoked links use the original hostname and token, subject to one-time usage safety rules. Local-network links
still depend on the phone's current IP address.

Tunnel credentials are never included in the journal, APK or Git repository.
They are stored only on the current device, encrypted by Android Keystore
and excluded from device backup. The optional in-app tunnel terminal supports
connect, disconnect, status, logs, clear and help. It intentionally does not
expose a general-purpose shell or raw connector output. The foreground service
retries interrupted connections while running; stopping it or signing out
terminates the connector. If Android kills the app, reopen it and reconnect.

For self-builds, run `bash native/build-cloudflared.sh arm64-v8a` using Go 1.26.8
and an Android NDK before assembling the Android APK. CI builds the connector
for the selected APK architectures. Cloudflared is built from the pinned
upstream Apache-2.0 source; its license is packaged in the APK. Each user
configures their own hostname. Share from one active Android host at a time;
stop the old server before transferring the tunnel to a new device. Settings
and link recovery are scoped to the selected drive. Keep the internal
journal documents in the channel; deleting them can invalidate recovery.

Advanced access policies use version 3 sharing journal records. Do not downgrade to an older client after creating these links. Run only one active sharing host per drive.

## Bringing existing files in

Already have files sitting in a channel, a group, or Saved Messages? Forward
them into the drive TeleDrive created and they appear in the app after the next
sync. Forwarding happens on Telegram's servers, so nothing is downloaded or
uploaded again, and files are forwarded without transferring their bytes through your device.

Select the messages in the Telegram app, forward them to your TeleDrive
channel, then pull to refresh in TeleDrive.

What to expect for forwarded files:

- Only messages sent **as documents** are picked up. A photo or video sent the
  normal way was compressed by Telegram into a media message, and those are
  skipped. Forward the original file version instead.
- **Captions are replaced.** TeleDrive stores each file's name, folder and
  flags in the caption, so the first rename, move or trash overwrites whatever
  text the message carried.
- **No checksum is recorded**, since the file is never read locally. Duplicate
  detection cannot match forwarded files, so uploading the same file later
  creates a second copy.
- Files land at the drive root and stay unencrypted, because they were already
  stored that way. Move them into folders in the app afterwards.

## TeleDrive Pro appearance

Fresh installs use Arctic White. Existing saved theme choices are retained.
Open **Settings → Appearance** to select Crimson AMOLED, Arctic White,
Midnight Slate, Ocean Blue, Emerald Green, Royal Violet, Golden Premium,
Rose Pink or the system theme. Themes apply to the native interface and
dialogs; each profile retains its choice. Six scalable home emblems are
available independently of the palette. On Android, the optional launcher
icon button changes the device-wide launcher alias; it does not change
other profiles' in-app emblems.

The Home dashboard shows the real indexed file count, remote bytes and
backup progress, not a fictional cloud-storage quota. Advanced settings
include a high-speed transfer toggle (six parallel slots) and manual
concurrency control. Real speed remains subject to device, network and
Telegram limits.

Imports preserve the provider display name when available. Telegram
document uploads use a temporary correctly named path if needed, leaving
the original source untouched; ordinary uploads with matching names need
no extra copy. Sync can repair previously generic unmanifested names
when Telegram still supplies a meaningful original document name. Files
that were originally saved under a generated name cannot be magically
reconstructed; manual rename remains available.

## Multiple Telegram accounts (Android)

In Settings, select **Add account** to start a separate onboarding flow with
its own Telegram API credentials, login and drive. Once more than one profile
exists, **Switch account** lists the saved profiles and opens the selected
account without logging out. Incomplete setup can also switch back from the
onboarding screen. Existing installations keep their original profile data.
Profiles use separate local databases, preferences, Telegram sessions, wrapped
keys, transfer records and sharing credentials. There is no fixed profile count.
Switching briefly restarts the app to rebuild its single-session graph.
Only the active account's background work and sharing server run; switching
pauses the former account's work and stops its sharing service. When returning
to an account, its persisted transfer queue resumes subject to its settings.

## Security model

| Layer | What is protected |
| --- | --- |
| On device | Room and TDLib databases sealed with a random, platform-wrapped key (Android Keystore, Windows DPAPI, or a local file key on Linux and macOS). Thumbnails and caches AES-GCM encrypted by default. |
| In Telegram | With encryption on, the channel holds only sealed bytes, random file names, encrypted captions and an encrypted folder tree. |
| Key custody | Content keys are random, wrapped by the platform master key, and never leave the device unwrapped. |
| Recovery | The content key is backed up to your channel, sealed with your passphrase (PBKDF2, 310k iterations). Restoring the matching key on a new device unlocks the content encrypted with that key; the separate private vault requires its own passphrase. |

With upload encryption enabled, someone who reads the channel without your key cannot read the encrypted file contents or protected names, but can still observe metadata such as file counts, sizes and timestamps. The passphrase has no reset path, which is the point, so
set a hint when you create it and keep the passphrase out of the hint.

## Limitations and good to know

- **Sharing availability:** a permanent URL is not an always-online hosting service. The phone and native tunnel must be reachable.
- **Search:** matches indexed filenames, not embedded artist/album tags or file contents. FTS5 is not implemented; arbitrary substring searches may still scan the local index. Folder results are bounded separately, and empty folders remain browsable.
- **Private vault:** separate passphrase of at least 12 characters; single-document size and available staging space limits apply. No biometric-only unlock or password reset. Exported copies are decrypted into Downloads.
- **Version history:** single-document files only; existing multipart versions are not supported by version snapshots.
- **Settings sync:** manual snapshot upload and restore only; no automatic merge, login secrets, phone paths or permissions are restored.
- **Backup health:** checks metadata and message coverage, not full file integrity. An unavailable Telegram request is not proof of deletion.
- **Cloud deletion:** requires confirmation and no active transfers; deletes remote data, not phone originals. Cloud-only data can be permanently lost. Resume deletion only when saved message mappings still match.
- **Transfer rates:** subject to Telegram, device and network limits. TDLib does not expose an app-configurable hard byte-rate cap.
- **Background work:** Android can defer scheduled scans. Only the active Android profile runs background work and sharing.
- **File names:** generated or missing original names cannot always be reconstructed. Manual rename is available.
- **Storage capacity:** multipart handling avoids the single-message size cap, but Telegram policies, local storage and account limits still apply.

- A file past Telegram's per-file cap is stored as several messages, so opening
  it in the Telegram app shows the parts rather than the whole file. Only
  TeleDrive puts it back together.
- Streaming authenticates the frames it plays, not the whole file. Downloading
  verifies everything, so use it when integrity matters more than starting fast.
- Telegram cannot rename a document inside a sent message, so a rename updates
  the caption manifest, which is what a rebuild reads.
- Parallel transfers are configurable under Advanced (up to six). Independent
  uploads share that limit and respect Telegram flood waits. Short connection
  gaps can keep an active TDLib upload pending for up to ten minutes when
  metered transfers are allowed; longer gaps are queued for retry. Completed
  files are retained and split uploads resume from confirmed parts (512 MiB
  per part). Single-message uploads can restart after cancellation or process
  death; byte-exact recovery of an unfinished message is not guaranteed.

## Architecture

Kotlin Multiplatform with Clean Architecture and MVVM. The dependency rule is
`presentation -> domain <- data`, with `core` shared by both sides. No TDLib
type leaves `core/telegram`. Almost everything lives in common code; each
platform contributes only what the other cannot share, like workers, the
Keystore, DPAPI or the desktop file-key store, and the app shells.

```text
shared/               # KMP: storage engine, crypto, sync, transfers
├── commonMain/           # core, data, domain
├── jvmCommonMain/        # JVM pieces both apps use
├── androidMain/          # Android logging, MIME types and APK icons
└── desktopMain/          # tdlight client
ui/                   # KMP: every screen, theme and string resource
├── commonMain/           # compose resources
└── jvmCommonMain/        # the entire presentation layer
android/              # Android shell: Keystore, MediaStore, workers, media3 player
desktop/              # Desktop shell: window, tray, ciphers, schedulers, packaging
```

Stack: Kotlin Multiplatform, Coroutines, Compose Multiplatform, Material 3
Expressive, Koin, Room KMP, DataStore, WorkManager, Paging 3, Media3, Coil,
TDLib and tdlight.

## Build from source

```bash
git clone https://github.com/Matrix1999/TeleDrive-Pro.git
cd TeleDrive-Pro
./gradlew :android:installDebug
./gradlew :desktop:run
```

For the Android ARM64 native connector, use Go 1.26.8 and an Android NDK:

```bash
bash native/build-cloudflared.sh arm64-v8a
./gradlew :android:assembleRelease -PandroidArm64Only=true
```

The main GitHub workflow also builds the optional FFmpeg audio decoder. Configure the existing keystore secrets for a reproducible signing certificate; the normal CI workflow can otherwise use a temporary key. The separate standalone Android release workflow supports manual dispatch or `android-v*` tags, verifies a signed ARM64 APK and attaches it with SHA-256 checksums to a release draft; it requires configured signing credentials.

TDLib native libraries come prebuilt on every platform: the
[`tdlibx/td`](https://github.com/tdlibx/td) AAR via JitPack on Android and
[tdlight](https://github.com/tdlight-team/tdlight-java) on desktop (Windows,
Linux and Apple Silicon macOS), so no native toolchain is needed. The build
picks the native matching the host, so a package never carries an unused set.

### Packaging the desktop app

jpackage does the packaging, and the Android Studio runtime does not ship it.
Point the build at a full JDK with a `desktopJavaHome` property in your global
`~/.gradle/gradle.properties`, then:

```bash
./gradlew :desktop:packageMsi           # Windows installer
./gradlew :desktop:packageDebUser       # Linux .deb with system dependencies
./gradlew :desktop:packageAppImage      # Linux AppImage for any distro
./gradlew :desktop:packageDmg           # macOS disk image
./gradlew :desktop:createDistributable  # portable app folder
```

`packageDebUser` produces `desktop/build/deb/teledrive_<version>_amd64.deb`. It
embeds a JVM runtime via jlink and declares its Debian dependencies, so end
users only need `sudo apt install ./teledrive_<version>_amd64.deb`. libVLC is
not bundled on Linux, it is pulled in as a package dependency instead.

`packageAppImage` produces
`desktop/build/appimage/TeleDrive-<version>-x86_64.AppImage` from the same app
folder and bundles the libVLC installed on the build machine along with the
libraries its plugins need. It runs
[`desktop/packaging/linux/build-appimage.sh`](desktop/packaging/linux/build-appimage.sh),
which needs `patchelf`, `desktop-file-utils`, the `libvlc5`, `libvlccore9`,
`vlc-plugin-base` and `vlc-plugin-video-output` packages,
[linuxdeploy](https://github.com/linuxdeploy/linuxdeploy) and
[appimagetool](https://github.com/AppImage/appimagetool). Put the last two on
the `PATH`, or pass `-Plinuxdeploy=/path/to/linuxdeploy` and
`-Pappimagetool=/path/to/appimagetool`. Build on the oldest distro you want to
support, since the bundled libraries set the minimum glibc; release builds use
Ubuntu 22.04.

## Testing

```bash
./gradlew :shared:desktopTest :ui:desktopTest  # Crypto, key backup, sync, backup
                                               # decisions, naming, view models
./gradlew testDebugUnitTest                    # Android query building and DI graph
./gradlew connectedDebugAndroidTest            # Room DAO behaviour on a device
./gradlew :desktop:test                        # Desktop DI graph and platform seams
```

## Changelog

See [CHANGELOG.md](CHANGELOG.md) for version-by-version changes. This README describes the current implementation, not planned features.

## Contributing

Issues and pull requests are welcome. Keep the dependency rule intact, match the
surrounding code style, and add tests for changes in the domain or crypto
packages of `shared/`.

## Credits

TeleDrive Pro is maintained by [Matrix1999](https://github.com/Matrix1999). The project builds on the original [TeleDrive](https://github.com/Mahmud0808/TeleDrive).

## License

[Apache License 2.0](LICENSE).

TDLib is BSL-1.0. The prebuilt Android wrapper (`tdlibx/td`) is Apache-2.0.

---

<div align="center">
<sub>TeleDrive is an independent project, not affiliated with or endorsed by Telegram.</sub>
</div>

## Remote Workspace (Android)

Browse your own SFTP servers, manage projects and transfer selected files or folders. The optional Remote Inbox receives authenticated file offers for local approval. See the [Remote Workspace and signed-release setup](docs/remote-workspace.md) for security, Android scheduling, preview limits and signing requirements.
