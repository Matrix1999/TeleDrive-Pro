package com.drdisagree.teledrive.core.remote

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.accounts.belongsToActiveProfile
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import com.jcraft.jsch.ChannelSftp
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.*

class WorkspaceTransferWorker(context: Context, params: WorkerParameters,
    private val cipher: CredentialCipher, private val notifications: AppNotifications
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val key = inputData.getString("id") ?: return@withContext Result.failure()
        if (!belongsToActiveProfile()) return@withContext Result.failure()
        val queue = WorkspaceQueue(applicationContext, cipher)
        var batch = runCatching { queue.read(key) }.getOrNull() ?: return@withContext Result.failure()
        if (batch.index == batch.items.size) return@withContext Result.success()
        val profiles = WorkspaceProfiles(applicationContext, cipher)
        val profile = profiles.list().firstOrNull { it.id == batch.profileId && it.identity() == batch.identity }
            ?: return@withContext Result.failure(workDataOf("message" to "Server changed or was removed"))
        val receiveStore = SftpReceiveStore(applicationContext, cipher)
        if (!receiveStore.authorized(batch)) return@withContext Result.failure(workDataOf("message" to "Auto Receive authorization changed"))
        val lockFile = File(queue.part(key).parentFile, "$key.lock")
        RandomAccessFile(lockFile, "rw").use { lock ->
            val lease = runCatching { lock.channel.tryLock() }.getOrNull() ?: return@withContext Result.retry()
            lease.use {
                batch = queue.read(key)
                if (batch.index == batch.items.size) return@withContext Result.success()
                val coroutine = currentCoroutineContext()
                var lastGrantCheck = 0L
                fun stop() {
                    coroutine.ensureActive()
                    if (isStopped || !belongsToActiveProfile()) throw CancellationException()
                    if (batch.receiveGrantId != null) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (lastGrantCheck == 0L || now - lastGrantCheck >= 1000L) {
                            require(receiveStore.authorized(batch)) { "Auto Receive authorization revoked" }
                            lastGrantCheck = now
                        }
                    }
                }
                fun verifyProfile() {
                    stop()
                    require(receiveStore.authorized(batch)) { "Auto Receive authorization revoked" }
                    require(profiles.list().any { it.copy(label = profile.label, favorites = profile.favorites) == profile }) { "Saved server changed" }
                }
                fun save(value: WorkspaceBatch) { queue.write(value); batch = value }
                try {
                    notifications.createChannels()
                    try { setForeground(foreground(batch, 0, 0)) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        save(batch.copy(message = "Android deferred background transfer; reopen the app or retry"))
                        return@withContext if (runAttemptCount < 8) Result.retry() else Result.failure()
                    }
                    while (batch.index < batch.items.size) {
                        verifyProfile()
                        val item = batch.items[batch.index]
                        save(batch.copy(message = "Transferring ${item.relative}"))
                        val part = queue.part(key)
                        val ready = queue.ready(key)
                        // One staged file per batch, with the completed-item cursor persisted
                        // before the next item begins. Stale staged data is never reused.
                        if (ready.exists() && ready.readText() != batch.index.toString()) {
                            queue.cleanPart(key)
                        }
                        var last = 0L
                        var lastBytes = 0L
                        var phase = ""
                        fun progress(bytes: Long, stage: String = "Transfer") {
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (phase != stage || last == 0L || bytes < lastBytes) {
                                phase = stage
                                last = now
                                lastBytes = bytes
                                setProgressAsync(workDataOf("bytes" to bytes, "total" to item.size,
                                    "file" to item.relative, "phase" to stage, "rate" to 0L))
                                setForegroundAsync(foreground(batch, bytes, item.size))
                            } else if (now - last >= 1000 || bytes == item.size) {
                                val rate = ((bytes - lastBytes).coerceAtLeast(0) * 1000.0 / (now - last).coerceAtLeast(1)).toLong()
                                last = now
                                lastBytes = bytes
                                setProgressAsync(workDataOf("bytes" to bytes, "total" to item.size,
                                    "file" to item.relative, "phase" to stage, "rate" to rate))
                                setForegroundAsync(foreground(batch, bytes, item.size))
                            }
                        }
                        val client = SftpWorkspace(profile)
                        if (batch.upload) {
                            val uri = Uri.parse(item.uri)
                            val grant = Uri.parse(batch.tree.ifBlank { item.uri })
                            require(applicationContext.contentResolver.persistedUriPermissions.any {
                                it.uri == grant && it.isReadPermission
                            }) { "Local permission revoked" }
                            if (item.directory) {
                                client.useConnection { workspaceCreateDirectory(it, item.remote) }
                            } else {
                                if (!ready.exists()) {
                                    // Snapshot the locally selected document before any remote write.
                                    part.delete()
                                    require(item.size <= part.parentFile!!.usableSpace)
                                    val doc = requireNotNull(DocumentFile.fromSingleUri(applicationContext, uri))
                                    require(doc.isFile && doc.length() == item.size &&
                                        (item.modified == 0L || doc.lastModified() == item.modified))
                                    requireNotNull(applicationContext.contentResolver.openInputStream(uri)).use { input ->
                                        FileOutputStream(part).use { out ->
                                            workspaceCopy(input, out, ::stop) { require(it <= item.size); progress(it, "Preparing") }
                                            out.fd.sync()
                                        }
                                    }
                                    require(part.length() == item.size)
                                    ready.writeText(batch.index.toString())
                                }
                                require(part.length() == item.size)
                                progress(0, "Connecting")
                                client.useConnection(item.size) { sftp ->
                                    workspaceDirectory(sftp, WorkspacePath.parent(item.remote))
                                    val temp = WorkspacePath.child(WorkspacePath.parent(item.remote), ".teledrive-$key-${batch.index}.partial")
                                    val final = workspaceAttributes(sftp, item.remote)
                                    if (final != null && batch.publishing) {
                                        require(final.isReg && !final.isLink && final.size == part.length())
                                        sftp.get(item.remote).use { remote ->
                                            part.inputStream().use { local -> workspacePrefix(remote, local, part.length(), ::stop) }
                                        }
                                    } else {
                                        workspaceAbsent(sftp, item.remote)
                                        val attrs = workspaceAttributes(sftp, temp)
                                        val offset = attrs?.size ?: 0L
                                        if (attrs != null) {
                                            require(attrs.isReg && !attrs.isLink && offset <= part.length())
                                            progress(0, "Checking resume")
                                            sftp.get(temp).use { remote ->
                                                part.inputStream().use { local -> workspacePrefix(remote, local, offset, ::stop) }
                                            }
                                        }
                                        if (offset < part.length() || attrs == null) {
                                            part.inputStream().use { input ->
                                                var left = offset
                                                while (left > 0) { val n = input.skip(left); require(n > 0); left -= n }
                                                progress(offset)
                                                sftp.put(temp, if (attrs == null) ChannelSftp.OVERWRITE else ChannelSftp.APPEND).use { out ->
                                                    workspaceCopy(input, out, ::stop) { progress(offset + it) }
                                                }
                                            }
                                        }
                                        require(workspaceAttributes(sftp, temp)?.size == part.length())
                                        progress(0, "Verifying upload")
                                        sftp.get(temp).use { remote ->
                                            part.inputStream().use { local -> workspacePrefix(remote, local, part.length(), ::stop) }
                                        }
                                        verifyProfile()
                                        workspaceAbsent(sftp, item.remote)
                                        save(batch.copy(publishing = true))
                                        sftp.rename(temp, item.remote)
                                    }
                                }
                            }
                        } else {
                            val tree = Uri.parse(batch.tree)
                            require(applicationContext.contentResolver.persistedUriPermissions.any {
                                it.uri == tree && it.isWritePermission && it.isReadPermission
                            }) { "Destination permission revoked" }
                            var target = requireNotNull(DocumentFile.fromTreeUri(applicationContext, tree))
                            val segments = item.relative.split('/')
                            for (name in if (item.directory) segments else segments.dropLast(1)) {
                                target = target.findFile(name) ?: requireNotNull(target.createDirectory(name))
                                require(target.isDirectory && target.canWrite() && target.name == name)
                            }
                            if (!item.directory) {
                                val name = segments.last()
                                if (!ready.exists()) {
                                    // The checkpoint file belongs to this item only.
                                    val checkpoint = File(part.parentFile, "$key.download-index")
                                    if (!checkpoint.exists() || checkpoint.readText() != batch.index.toString()) {
                                        part.delete()
                                        checkpoint.writeText(batch.index.toString())
                                    }
                                    require(part.length() <= item.size && item.size - part.length() <= part.parentFile!!.usableSpace)
                                    progress(0, "Connecting")
                                    client.useConnection(item.size) { sftp ->
                                        workspaceDirectory(sftp, WorkspacePath.parent(item.remote))
                                        fun verifySource() {
                                            val a = requireNotNull(workspaceAttributes(sftp, item.remote))
                                            require(a.isReg && !a.isLink && a.size == item.size && a.mTime.toLong() == item.modified)
                                        }
                                        verifySource()
                                        val offset = part.length()
                                        if (offset > 0) {
                                            progress(0, "Checking resume")
                                            sftp.get(item.remote).use { remote ->
                                                part.inputStream().use { local -> workspacePrefix(remote, local, offset, ::stop) }
                                            }
                                        }
                                        if (offset < item.size || !part.exists()) {
                                            progress(offset)
                                            sftp.get(item.remote, null, offset).use { input ->
                                                FileOutputStream(part, true).use { out ->
                                                    workspaceCopy(input, out, ::stop) { require(offset + it <= item.size); progress(offset + it) }
                                                    out.fd.sync()
                                                }
                                            }
                                        }
                                        verifySource()
                                    }
                                    require(part.length() == item.size)
                                    ready.writeText(batch.index.toString())
                                }
                                progress(0, "Saving and verifying")
                                val final = target.findFile(name)
                                if (final != null && batch.publishing) {
                                    require(final.isFile && final.length() == item.size)
                                    requireNotNull(applicationContext.contentResolver.openInputStream(final.uri)).use { input ->
                                        part.inputStream().use { local -> workspacePrefix(input, local, item.size, ::stop) }
                                    }
                                } else {
                                    require(final == null) { "Destination already exists" }
                                    // Delete only the exact temporary document previously recorded by this job.
                                    if (batch.temporaryUri.isNotEmpty()) {
                                        val prior = target.listFiles().firstOrNull { it.uri.toString() == batch.temporaryUri }
                                        if (prior != null) require(prior.delete())
                                        save(batch.copy(temporaryUri = ""))
                                    }
                                    val tempName = "TeleDrive-$key-${batch.index}.partial"
                                    require(target.findFile(tempName) == null)
                                    val temp = requireNotNull(target.createFile("application/octet-stream", tempName))
                                    require(temp.name == tempName)
                                    save(batch.copy(temporaryUri = temp.uri.toString()))
                                    requireNotNull(applicationContext.contentResolver.openOutputStream(temp.uri, "w")).use { output ->
                                        part.inputStream().use { input -> workspaceCopy(input, output, ::stop) }
                                    }
                                    require(temp.length() == item.size)
                                    requireNotNull(applicationContext.contentResolver.openInputStream(temp.uri)).use { input ->
                                        part.inputStream().use { local -> workspacePrefix(input, local, item.size, ::stop) }
                                    }
                                    verifyProfile()
                                    require(target.findFile(name) == null)
                                    save(batch.copy(publishing = true))
                                    require(temp.renameTo(name) && temp.name == name)
                                }
                            }
                        }
                        verifyProfile()
                        // Cursor first, then discard the old partial. The index marker
                        // prevents a crash between these two writes from mixing files.
                        save(batch.copy(index = batch.index + 1, publishing = false, temporaryUri = "", message = "Completed ${batch.index + 1}/${batch.items.size}"))
                        queue.cleanPart(key)
                        File(queue.part(key).parentFile, "$key.download-index").delete()
                    }
                    notifications.notifyBackupResult("Remote Workspace transfer completed", "${batch.items.size} items saved")
                    Result.success()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    save(batch.copy(message = "Connection interrupted; resume available"))
                    if (runAttemptCount < 8) Result.retry() else Result.failure()
                } catch (e: com.jcraft.jsch.SftpException) {
                    val retryable = e.id in setOf(ChannelSftp.SSH_FX_CONNECTION_LOST, ChannelSftp.SSH_FX_NO_CONNECTION)
                    save(batch.copy(message = if (retryable) "Connection interrupted; resume available" else "SFTP operation blocked; check permissions and destination"))
                    if (retryable && runAttemptCount < 8) Result.retry() else Result.failure()
                } catch (_: com.jcraft.jsch.JSchException) {
                    save(batch.copy(message = "SSH connection failed; verify credentials and server"))
                    if (runAttemptCount < 3) Result.retry() else Result.failure()
                } catch (_: Exception) {
                    save(batch.copy(message = "Transfer blocked; check permissions, changed files, existing destinations or storage"))
                    Result.failure()
                }
            }
        }
    }
    private fun foreground(batch: WorkspaceBatch, bytes: Long, total: Long): ForegroundInfo {
        val percent = if (total > 0) (bytes.toDouble() / total * 100).toInt().coerceIn(0, 100) else 0
        val n = NotificationCompat.Builder(applicationContext, AppNotifications.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(if (batch.upload) "Uploading to VPS" else "Downloading from VPS")
            .setContentText("${batch.index + 1}/${batch.items.size} · ${batch.items.getOrNull(batch.index)?.relative.orEmpty()}")
            .setProgress(100, percent, total == 0L).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, "Pause", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)).build()
        val notificationId = 22000 + (id.hashCode() and 0x3fffffff)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(notificationId, n)
    }
}
