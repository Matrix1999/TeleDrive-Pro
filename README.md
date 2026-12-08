<p align="right">English · <a href="README.id.md">Bahasa Indonesia</a> · <a href="README.es.md">Español</a> · <a href="README.it.md">Italiano</a> · <a href="README.pt-BR.md">Português (Brasil)</a> · <a href="README.ru.md">Русский</a> · <a href="README.zh-CN.md">简体中文</a></p>

<div align="center">

<img src="android/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="120" alt="TeleDrive icon">

# TeleDrive Pro

Back up and browse your files using a private Telegram channel as storage.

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
- **Install**: [Windows](#windows) · [Linux (x86_64)](#linux-x86_64) · [macOS (Apple Silicon)](#macos-apple-silicon) · [Android](#android)
- [Requirements](#requirements) · [Getting started](#getting-started) · [Packaging the desktop app](#packaging-the-desktop-app)
- [Bringing existing files in](#bringing-existing-files-in) · [Good to know](#good-to-know)
- [Architecture](#architecture) · [Security model](#security-model) · [Testing](#testing)
- [Contributing](#contributing) · [License](#license)

---

## About

TeleDrive stores your files in a private Telegram channel on your own account.
There is no central TeleDrive account. Android can run a sharing server on your device when you choose to share files. The app keeps a
local index so browsing and search stay fast and work offline.

One Compose Multiplatform codebase ships the Android app and the Windows, Linux
x86_64 and macOS desktop apps. They share the storage engine, encryption,
transfers and the entire UI layer, and all of them browse the same drive.

## Features

- **Glacier Light**: icy surfaces, cobalt controls, and a short animated paper-plane logo on Android and desktop
- **Android browser sharing**: share backed-up files by LAN or a configured Cloudflare domain, with previews, downloads, expiry controls, and revocation
- **Android contacts backup**: export contacts to a vCard file and upload it to the selected private drive on demand
- **Custom backup folders**: browse for additional folders during Android setup or in Backup settings. TeleDrive scans selected folders recursively
- **Drive setup**: reuse an existing Telegram drive via concurrent discovery; explicitly create a new drive only after a completed empty lookup

- **Automatic backup**: chosen folders upload on their own, with schedules and exclusion patterns, plus Wi-Fi and charging rules on Android
- **No file size limit**: a 20 GB video is one file in the app, whatever Telegram caps a message at
- **Encryption**: optional AES-256-GCM for file bodies, names, captions and the folder tree
- **File management**: folders, favorites, hidden and archived items, trash and bulk actions
- **Streaming**: video and audio play straight from Telegram with seeking, encrypted files included
- **Previews**: images, text and ZIP contents open inline, and PDFs too on Android
- **Multiple drives**: separate channels for personal, work or photos on one account
- **Sharing**: files arrive from the Android share sheet, and identical bytes are never uploaded twice
- **Transfers**: parallel queue with pause and resume that survives reboots
- **Recovery**: reinstall, sign in, enter your passphrase, and the whole drive is back
- **Device security**: biometric app lock, screenshot blocking and an encrypted local cache

## Screenshots

<div align="center">
<img src=".github/screenshots/1.png" width="24%" alt="Home"> <img src=".github/screenshots/2.png" width="24%" alt="Files"> <img src=".github/screenshots/3.png" width="24%" alt="Gallery"> <img src=".github/screenshots/4.png" width="24%" alt="Settings">
</div>

## Install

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

### Android

For the latest ARM64 debug APK, open the newest successful run under [GitHub Actions](https://github.com/Matrix1999/TeleDrive-Pro/actions/workflows/build.yml) and download the **TeleDrive-android-arm64** artifact. Extract the ZIP to install the APK.

Grab an APK from the [releases page](../../releases). Builds are split per CPU
architecture, so pick the one that matches your device:

| APK | Use it when |
| --- | --- |
| `TeleDrive-<version>-arm64-v8a-release.apk` | Almost every phone from the last several years |
| `TeleDrive-<version>-armeabi-v7a-release.apk` | Older 32-bit devices |
| `TeleDrive-<version>-x86_64-release.apk` | 64-bit emulators and x86 Chromebooks |
| `TeleDrive-<version>-x86-release.apk` | 32-bit x86, rare outside older emulators |
| `TeleDrive-<version>-universal-release.apk` | You are unsure, or sideloading somewhere unusual |

The universal one carries every architecture at once, so prefer a specific build
unless you need the fallback. Most of that size is TDLib, the official Telegram
library the app is built on.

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
except Telegram. Because they are yours rather than shared, your usage is never
pooled with anyone else's, and a rate limit on someone else cannot affect you.

## Getting started

```bash
git clone https://github.com/Matrix1999/TeleDrive-Pro.git
cd TeleDrive-Pro
./gradlew :android:installDebug  # Android
./gradlew :desktop:run           # Windows, Linux and macOS desktop
```

Then in the app:

1. Enter your API ID and hash.
2. Sign in, either by phone number and login code, or by choosing **Sign in by
   QR code**. If Telegram is installed on the same device, the QR step offers a
   **Confirm in Telegram** button instead, so nothing needs scanning.
3. Choose the folders to back up.
4. Optionally enable **Encrypt uploads** and set a recovery passphrase.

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

## Phone file protection and cancellation

TeleDrive never deletes the original phone files after backup or through
its storage actions. Legacy delete-after-upload preferences are ignored.
Settings → Storage manages Telegram backups only. Temporary app cache and
import staging may still be cleaned; original documents, music, photos and
downloads are not targeted by cloud deletion.

Cancelling a whole backup or all transfers disables automatic backup.
Cancelled backup paths are persistently held, even if transfer history is
cleared. Scan now explicitly releases cancellation holds; ordinary
exclusions, including cloud-deletion exclusions, remain in force.

## Automatic backup, cloud browsing and restoration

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

## Share files from Android

Open **Settings → Sharing server → Cloudflare setup guide** for the illustrated
beginner instructions. The guide includes the dashboard, passphrase setup,
the connector token, published hostname and a copyable local origin URL.
Choose one of two address modes.

- **Local network** shows the phone's LAN address. Anyone with a share link and
  access to the same network can open it.
- **Cloudflare domain** uses your own HTTPS hostname. Point a Cloudflare Tunnel
  connector running on the phone to `http://127.0.0.1:8787` and enter its published
  hostname in TeleDrive. The phone and tunnel need to be online for the links to work.

Start the server, then open **Share link** from a backed-up file's preview menu
or single-file selection in Files or Gallery. Choose an expiry in hours or
**Never expires**, create the link, and copy it. The same menu changes the
expiry or revokes the link. **Copy link** copies a direct download URL
(`/s/<token>`, with no download suffix); **Copy preview link** opens the
optional browser preview for supported media. Existing `/download` URLs
remain valid. Recipients do not need Telegram accounts.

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
unrevoked links use the original hostname and token. Local-network links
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

## Bringing existing files in

Already have files sitting in a channel, a group, or Saved Messages? Forward
them into the drive TeleDrive created and they appear in the app after the next
sync. Forwarding happens on Telegram's servers, so nothing is downloaded or
uploaded again, and files of any size come across in seconds.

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

## Security model

| Layer | What is protected |
| --- | --- |
| On device | Room and TDLib databases sealed with a random, platform-wrapped key (Android Keystore, Windows DPAPI, or a local file key on Linux and macOS). Thumbnails and caches AES-GCM encrypted by default. |
| In Telegram | With encryption on, the channel holds only sealed bytes, random file names, encrypted captions and an encrypted folder tree. |
| Key custody | Content keys are random, wrapped by the platform master key, and never leave the device unwrapped. |
| Recovery | The content key is backed up to your channel, sealed with your passphrase (PBKDF2, 310k iterations). Restoring it on a new device unlocks everything. |

Someone who reads the channel without your key learns only the file count,
sizes and timestamps. The passphrase has no reset path, which is the point, so
set a hint when you create it and keep the passphrase out of the hint.

## Good to know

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

## Testing

```bash
./gradlew :shared:desktopTest :ui:desktopTest  # Crypto, key backup, sync, backup
                                               # decisions, naming, view models
./gradlew testDebugUnitTest                    # Android query building and DI graph
./gradlew connectedDebugAndroidTest            # Room DAO behaviour on a device
./gradlew :desktop:test                        # Desktop DI graph and platform seams
```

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

## TeleDrive Pro 1.9: cloud management

- **Settings → Shared links** lists active, expired, revoked, unavailable and quota-exhausted links for the selected drive. Search, edit, copy, display a QR code or revoke a link without deleting its file.
- File sharing accepts a custom local expiry date/time and an optional password (Cloudflare HTTPS only, username `teledrive`). Password verifiers use salted PBKDF2; plaintext passwords are not stored. Changing access rules creates a new random URL and revokes the previous token. Never use an older sharing host after creating protected links; protected records use the version-2 journal format and older clients cannot recover that format safely.
- New and updated links have unlimited downloads. Previously restricted links stay protected until their owner explicitly saves a replacement unlimited URL; the old token is revoked. Run only one sharing host per drive. Passwords are not included in QR codes or copied URLs.
- **Settings → Backup health** checks indexed Telegram message identities, sizes and multipart coverage. It is a read-only metadata scan, not an end-to-end content hash verification; unavailable requests are not evidence that a message was deleted.
- **Settings → Restore center** filters the active cloud index by folder tree, category and modification date, estimates required/available space and queues downloads into Android Downloads/TeleDrive. Optional local SHA-256 matching skips verified identical originals. Existing files are preserved; use Transfers for actual progress.
- **Settings → Advanced → Adaptive transfer engine** adjusts the configured parallel slot ceiling for metered networks, CPU count and JVM memory headroom. Telegram retry-after delays gate new transfer attempts; this does not measure actual bandwidth or temperature.
- **Sharing server → Test public HTTPS route** checks a random per-server challenge through the configured hostname to confirm it reaches this phone's origin. It does not download a shared file.

## TeleDrive Pro 1.9.1: Cloud tools

- New shares have unlimited downloads. Older limited links retain their original rules until explicitly replaced.
- **Settings → Cloud tools**: cloud-only batch rename (with {name} and {n} patterns), duplicate review with SHA-256 verification of actual remote bytes before confirmed deletion, local encrypted tags and named audio playlists with continuous playback while the screen is open, and version history. Version snapshots are independent archived Telegram copies of single-document files. Enable automatic retention in Advanced; existing multipart versions are not supported by the new version snapshot engine. Download older versions without overwriting live files.
- **Settings sync** in Cloud tools: explicitly upload/restore portable preferences, tags and playlists as an encrypted snapshot in the selected private drive. Requires the existing recovery key and its backup. No login secrets, local phone paths or permissions are restored. No automatic merge or background sync.
- **Deletion recovery**: a profile-local checkpoint records exact message identities, including multipart IDs; resume only with confirmation and unchanged mappings. A stale or ambiguous checkpoint must be discarded and the drive reviewed. Original phone files are never deleted by this tool.
- **Private vault**: separately passphrase-encrypted copies of backed-up files, including encrypted names, stored as internal Telegram documents. The original files are not made private or deleted by copying. Unlock with a separate 12-character-or-longer passphrase; closing the screen or backgrounding locks it. Exported copies are decrypted into Downloads. Vault copies must fit the account's single-document size cap and available encrypted staging space. No biometric-only unlock or password recovery.
- **Thermal protection**: reduce new transfer concurrency to one on severe Android thermal pressure (Android 10+). Metered-network and parallel-slot controls remain available. TDLib does not expose an app-configurable hard upload/download byte-rate cap.
- **Android standalone release** workflow: manually dispatch, or push an android-v* tag, to build a signed ARM64 APK using the existing repository keystore secrets, verify its signature and attach the standalone APK and SHA-256 checksums to a release draft. No replacement key is generated.


### One-time Cloudflare sharing setup (1.9.3)

Configure your domain and connector token once. After the encrypted sharing registry is recovered, TeleDrive automatically starts the saved Cloudflare sharing configuration while the app is visible. Existing saved tokens migrate without re-entry. The file menu's Copy download link action starts the connector if necessary and copies the public URL directly; the Shared links manager does the same for Copy and QR. Existing valid tokens and expiration rules are preserved. A newly copied link still defaults to 24 hours; use Share link → Never expires for a persistent URL.

Stop server pauses automatic startup until you explicitly copy a public link or reconnect. Failed revocations block automatic and manual startup until their tombstones are confirmed. Switching accounts stops the previous server without forgetting its connection preference. The phone remains the origin: no VPS or external runtime, and downloads require the phone to be online. Android can stop services or force-stop apps; reopen TeleDrive to resume. Automatic boot startup is not enabled.


### 1.9.5: Transfer playback and link access modes

Completed Transfers entries open the existing file preview/player. Copy link and Share actions use the selected drive's verified cloud file. Cancelled, failed and unavailable files cannot be shared from transfer history.

Unlimited access remains the default. Optional HTTPS-only modes include preview-only (direct download route disabled), view once (a recipient explicitly opens a browser session valid for up to one hour, with range/seek support), and single download (one full download start, no byte-range resume). A viewing session is bound to a secure cookie on that browser; it may be reopened in that session until it expires. These modes cannot stop screenshots, recordings, or a recipient saving bytes displayed in a browser. One-time counters persist on the original installation and fail closed on recovery to a different phone. Replace a consumed link explicitly to issue a new URL. Advanced policies use version 3 encrypted recovery records; do not downgrade after creating them.

Quick expiry choices: one hour, 24 hours, seven days, custom date/time, and never expires. Existing links keep their access policy until explicitly updated.

The main Android CI builds an R8-minified and resource-shrunk release APK, uses configured signing secrets or a temporary signing key, verifies the signature and reports the DEX count and size. It does not fall back to debug. A signing certificate mismatch prevents an in-place upgrade; do not uninstall the existing app to work around it.


### 1.9.6: Global cloud-file search

Search all backed-up filenames from the Home search card or the Files search icon. Multiple whitespace-separated terms match independently, case-insensitively for ASCII, with literal wildcard escaping. Search uses cancellable, debounced SQLite queries and bounded pages of 60 files, plus one lookahead row. It does not download files, scan Telegram while typing, change filename metadata, or require a database migration. Hidden files remain excluded and archived files are searchable. Folders remain browsable even when empty; their file counts exclude local-only files. The local index is updated by the existing sync and upload pipeline. Search does not yet index embedded media tags or use FTS5; arbitrary substring matching may still require a local table scan. Open/play/watch, download and sharing actions are available on search results.
