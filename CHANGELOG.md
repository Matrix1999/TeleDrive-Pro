# Changelog

Notable TeleDrive Pro changes, newest first. This history summarizes documented changes and verified repository commits; it is not an exhaustive historical release ledger. For usage and current limitations, see [README.md](README.md).

## 1.10.0

- Added Android Remote Workspace with independently pinned SSH host keys, encrypted server profiles, file navigation, search/sort, favorites and confirmed file management.
- Added persistent SFTP file and folder transfers with resumable partial files, verified final copies, progress and pause/retry controls.
- Added native bounded text, image, PDF and media previews; explicit UTF-8 text editing retains an original backup.
- Added optional Remote Inbox companion with foreground WebSocket offers, opt-in scheduled background discovery and locally approved resumable downloads.
- Added opt-in automatic GitHub release publication gated on the owner's signing certificate and monotonic version checks. See [Remote Workspace and release setup](docs/remote-workspace.md).

## 1.9.9

- Reconnect the existing Cloudflare sharing server automatically after registry recovery. Transient launch failures retry, with recovery and connectivity notifications; explicit pause and revocation checks remain enforced.

## 1.9.8

- Added dedicated Android music player, Media3 background service and shared queue, media notification controls, mini-player, album art cache, audio effects, sleep timer, playlists and local encrypted listening history.
- Added software gain up to 200% on supported audio outputs. Cloud-only art without a Telegram thumbnail is cached when available during playback.
- Original files and Telegram backups are unchanged.

## 1.9.7

- Removed the redundant Home search card; retained the toolbar search icon and existing search engine.

## 1.9.6

- Added Home search entry points, quick result actions and multiword partial filename matching.
- Replaced unbounded search result loading with 60-file database pages and a 120 ms typing delay.
- Restricted the visible file library, gallery, recent files, collections, preview navigation and search to Telegram-backed files.
- Preserved local backup queues, original filenames and phone originals.
- Retained optimized ARM64 release builds. [Build 47962119713](https://github.com/Matrix1999/TeleDrive-Pro/actions/runs/47962119713) completed successfully.

## 1.9.5

- Added Play/Open, Copy link and Share actions to completed transfers.
- Added one-session view once, single-download and preview-only policies, alongside unlimited sharing.
- Added quick expiry presets and version 3 encrypted sharing records.
- Switched the primary CI APK to R8-optimized release mode with resource shrinking, signature verification and DEX reporting.
- Allowed temporary signing when configured signing secrets are absent, so maintainers can re-sign the APK themselves.
- Verified CI output: one DEX (9,486,992 uncompressed bytes), compared with the prior 32-DEX debug build. [Build 47952616703](https://github.com/Matrix1999/TeleDrive-Pro/actions/runs/47952616703).

## 1.9.4

- Improved HTTP file delivery by reading actual file bytes before committing the response headers.
- Added exact-length TDLib range reads with a validated local-cache fallback and encrypted frame checks.
- Added delivery failure diagnostics and retryable pre-header errors.
- No change to existing tunnel configuration. Physical-device download verification is separate from build validation.

## 1.9.3

Configure your domain and connector token once. After the encrypted sharing registry is recovered, TeleDrive automatically starts the saved Cloudflare sharing configuration while the app is visible. Existing saved tokens migrate without re-entry. The file menu's Copy download link action starts the connector if necessary and copies the public URL directly; the Shared links manager does the same for Copy and QR. Existing valid tokens and expiration rules are preserved. A newly copied link still defaults to 24 hours; use Share link → Never expires for a persistent URL.

Stop server pauses automatic startup until you explicitly copy a public link or reconnect. Failed revocations block automatic and manual startup until their tombstones are confirmed. Switching accounts stops the previous server without forgetting its connection preference. The phone remains the origin: no VPS or external runtime, and downloads require the phone to be online. Android can stop services or force-stop apps; reopen TeleDrive to resume. Automatic boot startup is not enabled.

## 1.9.2

- Added real progress indicators and elapsed time for sharing recovery, tunnel startup and link copying.

## 1.9.1

- At this version, new shares had unlimited downloads. Older limited links retain their original rules until explicitly replaced.
- **Settings → Cloud tools**: cloud-only batch rename (with {name} and {n} patterns), duplicate review with SHA-256 verification of actual remote bytes before confirmed deletion, local encrypted tags and named audio playlists with continuous playback while the screen is open, and version history. Version snapshots are independent archived Telegram copies of single-document files. Enable automatic retention in Advanced; existing multipart versions are not supported by the new version snapshot engine. Download older versions without overwriting live files.
- **Settings sync** in Cloud tools: explicitly upload/restore portable preferences, tags and playlists as an encrypted snapshot in the selected private drive. Requires the existing recovery key and its backup. No login secrets, local phone paths or permissions are restored. No automatic merge or background sync.
- **Deletion recovery**: a profile-local checkpoint records exact message identities, including multipart IDs; resume only with confirmation and unchanged mappings. A stale or ambiguous checkpoint must be discarded and the drive reviewed. Original phone files are never deleted by this tool.
- **Private vault**: separately passphrase-encrypted copies of backed-up files, including encrypted names, stored as internal Telegram documents. The original files are not made private or deleted by copying. Unlock with a separate 12-character-or-longer passphrase; closing the screen or backgrounding locks it. Exported copies are decrypted into Downloads. Vault copies must fit the account's single-document size cap and available encrypted staging space. No biometric-only unlock or password recovery.
- **Thermal protection**: reduce new transfer concurrency to one on severe Android thermal pressure (Android 10+). Metered-network and parallel-slot controls remain available. TDLib does not expose an app-configurable hard upload/download byte-rate cap.
- **Android standalone release** workflow: manually dispatch, or push an android-v* tag, to build a signed ARM64 APK using the existing repository keystore secrets, verify its signature and attach the standalone APK and SHA-256 checksums to a release draft. No replacement key is generated.

## 1.9.0

- **Settings → Shared links** lists active, expired, revoked, unavailable and quota-exhausted links for the selected drive. Search, edit, copy, display a QR code or revoke a link without deleting its file.
- File sharing accepts a custom local expiry date/time and an optional password (Cloudflare HTTPS only, username `teledrive`). Password verifiers use salted PBKDF2; plaintext passwords are not stored. Changing access rules creates a new random URL and revokes the previous token. Never use an older sharing host after creating protected links; protected records use the version-2 journal format and older clients cannot recover that format safely.
- At this version, new and updated links were documented as having unlimited downloads; later versions changed the available access modes. Previously restricted links stay protected until their owner explicitly saves a replacement unlimited URL; the old token is revoked. Run only one sharing host per drive. Passwords are not included in QR codes or copied URLs.
- **Settings → Backup health** checks indexed Telegram message identities, sizes and multipart coverage. It is a read-only metadata scan, not an end-to-end content hash verification; unavailable requests are not evidence that a message was deleted.
- **Settings → Restore center** filters the active cloud index by folder tree, category and modification date, estimates required/available space and queues downloads into Android Downloads/TeleDrive. Optional local SHA-256 matching skips verified identical originals. Existing files are preserved; use Transfers for actual progress.
- **Settings → Advanced → Adaptive transfer engine** adjusts the configured parallel slot ceiling for metered networks, CPU count and JVM memory headroom. Telegram retry-after delays gate new transfer attempts; this does not measure actual bandwidth or temperature.
- **Sharing server → Test public HTTPS route** checks a random per-server challenge through the configured hostname to confirm it reaches this phone's origin. It does not download a shared file.

## 1.8.3

- Improved existing-drive discovery with concurrent sources, a bounded discovery budget and conservative handling of uncertain results.
- Kept Arctic White as the default appearance.

## 1.8.2

- Changed the Android application ID to `com.teledrive.pro`. Existing installations under the previous application ID do not automatically transfer their app data.

---

Earlier functionality and credits are documented in the README and [repository history](../../commits/master).
