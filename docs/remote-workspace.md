# Remote Workspace (Android)

Open Settings and choose **Remote Workspace**. Add a server with its hostname, SSH
port, username, and a trusted OpenSSH SHA-256 host-key fingerprint obtained
independently from your provider or an existing trusted session. Authenticate with
a password or private key and optional passphrase. Test and save verifies the host
key and authenticates before storing credentials. Each active Telegram profile has
a separate encrypted local server list. Changing the server identity requires
entering credentials again. There is no shell, terminal, command execution, port
forwarding, password guessing, or externally triggered VPS management.

## Files and projects

Navigate to the authenticated account's home or root, use clickable breadcrumbs,
filter the current folder, sort, show hidden files, and save project favorites.
The compact default list uses muted folder icons, permissions beneath the name,
and size/date at the right. Search expands on demand. A screen-scoped verified
SFTP connection is reused for fresh directory listings and closed when leaving
the workspace; uploads/downloads and mutations keep their own connections.
A stale transport is retried once on read only; no stale listing cache is used.
Select individual files or folders, upload/download batches and folders, create
folders, rename, copy, move, or permanently delete a confirmed selection. Recursive
deletion lists the selected tree before confirmation and checks that the selection
has not changed. Copy/move/delete are foreground user actions; if a batch fails
some operations may have completed. Symlinks and special files are not traversed
or transferred. Ambiguous wildcard paths and invalid provider filenames are rejected.

Preview small UTF-8 text and common images natively; edit text only after explicit
confirmation. A saved edit preserves the original file in a sibling backup and
checks that its bytes did not change. New edited files are owned by the authenticated
account and preserve ordinary permission bits, not ownership or special mode bits.
PDF and common audio/video previews use temporary app-private copies (32 MiB PDF,
128 MiB media; supported codecs depend on the phone). Larger files can be downloaded.
Text previews are limited to 512 KiB and images to 12 MiB.

## Compress a folder to the phone

From a folder's action menu select **ZIP to phone** (DEFLATE) or **7z to phone**
(LZMA2). Reuse the existing authorized destination, or select another phone
folder. The selected tree is inspected and its regular-file bytes streamed via
SFTP into an archive in app cache, then copied and read back before publication.
Nested and empty directories are retained; unsupported names, symlinks and
special files are rejected. Source metadata is checked before/after reads and
the tree is rechecked before publication. No VPS archive or shell is needed.
The original files remain unchanged. Existing destination archives are not
intentionally overwritten. This is a cancelable foreground operation, not a
resumable background archive job. The original file bytes still cross the
network; compression saves destination space, not SFTP bandwidth. Allow enough
free phone storage for the archive and its destination copy.

## Persistent transfers

Android's document picker grants access to explicitly selected phone folders/files.
Transfers save an encrypted per-profile manifest, completed-item cursor and a
private staged partial file. WorkManager retains approved jobs through process
restarts and network interruptions. For upload, the device first snapshots the
selected source into private storage; a remote partial is checked against the
local prefix before resuming, then read back before publication. Downloads compare
a partial prefix against the original server file, verify source size and modification
time, and check the destination copy before publication. A completion checkpoint
allows recovery of an already published matching file. Folder plans are bounded
to 2,000 entries and 32 levels per batch, including empty directories.
The queue shows transfer phase, actual byte progress, rate and estimated network
transfer time, pause/resume and completed-record removal. Large transfers use a
bounded size/heap-aware SFTP request window (16–128 requests). This is a heuristic,
not a throughput guarantee; network loss, latency and the server still matter.

Staging requires free space in addition to the destination copy. Known existing
files are never intentionally overwritten. Remote SFTP rename and Android document
providers cannot guarantee atomic no-clobber behavior against another writer
racing the final rename; avoid concurrent writers targeting the same name.
Android may defer workers, restrict foreground-service runtime, or stop them when
force-stopped. A canceled or quota-blocked job can be resumed from Transfers.
A hard crash may leave a clearly named temporary file on the server or provider;
review it before removing it. No guarantee of instant background execution is made.

## SFTP Auto Receive (no companion)

In Remote Workspace, create and enter a dedicated outgoing subfolder (not the
server root or login home). From the workspace overflow menu choose Auto Receive
from this folder, select a dedicated writable phone folder, and confirm once.
This saves an encrypted grant tied to the existing SSH host fingerprint, server
identity and exact destination. WorkManager checks on its normal 15-minute
periodic schedule; Check Auto Receive now requests an immediate check. While the
app is visible, it also requests a check once per minute. While the explicitly
started sharing service is running, it requests additional checks approximately
every 20 seconds using the existing SFTP receive grant. This stops with the
sharing service; Android still controls actual worker start times. The workspace status strip
shows the last scan result or error. Local authorization is saved even when the
network is temporarily unavailable; the worker validates the canonical source and
rejects the login home before scanning.
No additional service, domain, certificate, pairing token or port is needed.

Only non-hidden regular files directly in that outgoing folder are eligible.
New explicit authorizations permit 1 byte to 2 GiB; existing authorizations retain
their original 512 MiB limit until disabled and explicitly enabled again. Stage completed files with a temporary hidden filename and then rename
to the intended final name. The existing resumable transfer queue verifies source
metadata and destination bytes. Files are not overwritten, executed or removed from
the server. At most ten pending automatic transfers and five new jobs per scan;
each scan examines at most 2,000 entries. Keep the outgoing folder small. Disable
Auto Receive revokes authorization and pauses unfinished automatic jobs. A changed
server identity invalidates the grant. Android may defer checks or transfers; this
is background pull, not guaranteed instant push. Existing files already in the
outgoing directory are eligible when authorization is granted.

## Direct file references (zero-copy VPS staging)

From an active workspace, navigate to a dedicated project or media directory and
choose **Allow direct requests from this folder**. This expands the existing
receive grant to that specific directory and descendants; the destination and
saved SSH login are unchanged. The filesystem root and login home cannot be
added. Up to 16 roots may be approved. Adding a root also explicitly permits
files up to 2 GiB. No repeated phone folder picker or per-file confirmation is
needed within approved roots.

The existing outgoing directory also accepts hidden, small reference records
named `.teledrive-request-<UUID>.path`. The record contains exactly one absolute
path to a regular file inside an approved source root, optionally followed by a
newline. A record is metadata only; no duplicate payload is needed. Publish
the record only when the original source is stable. Unknown roots, hidden
source paths, symlinks and invalid filenames are rejected. Source parent
canonicalization and the regular-file/size/mtime checks still apply. The
destination filename is the original basename. Requests never execute commands,
change remote files, or overwrite existing local files. Keep records small and
remove old request records on the VPS when no longer needed. The existing
background scheduling limitations remain. Disable Auto Receive to revoke all
source roots.

## Remote Inbox (optional HTTPS companion)

The optional companion uses authenticated HTTPS/WSS. While the Inbox screen is open,
offers arrive via the WebSocket. Enable background checks to retain new offer metadata
and receive notifications through WorkManager (15-minute minimum, actual timing
controlled by Android). Manual approval remains the default. Optional Auto Receive
requires an explicit local folder selection and confirmation, bound to the saved HTTPS
server and pairing secret. Only flat offers up to 512 MiB are eligible; at most ten
pending requests are allowed. Disable Auto Receive to revoke the grant. Transfers
verify file size and SHA-256, are visible and cancelable, and never execute files.
New server identities require fresh authorization. Android scheduling may delay delivery.
The companion exposes only locally staged objects, not the VPS filesystem.
Ordinary SFTP requires no companion. Neither remote feature adds Firebase, Cloudflare,
D1 or R2.

## Signed releases

The master Build workflow prepares the release candidate and runs tests. Automatic
publication is disabled by default. The repository owner must configure the existing
application signing key via Actions secrets KEYSTORE (base64 keystore),
KEYSTORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD, set RELEASE_CERT_SHA256 to the
installed app's signer certificate SHA-256 digest (public fingerprint), and explicitly
enable TELEDRIVE_AUTO_PUBLISH_SIGNED_RELEASES=true in Actions variables.
Never paste a private key or its passwords into chat or commit them to Git.
The publish job refuses temporary-key builds, mismatched certificates, wrong package,
versions/checksums and older master commits. Each new version is published with its
APK and checksum assets under a vX.Y.Z tag after the required build succeeds.
Existing releases are not replaced. The existing in-app update checker discovers
published GitHub releases and opens their release page. Android installs updates
only when the application ID and signing certificate match the installed app and the
version code is newer. No silent installation or signature bypass is implemented.
