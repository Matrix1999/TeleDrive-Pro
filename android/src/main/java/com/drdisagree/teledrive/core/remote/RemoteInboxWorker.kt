package com.drdisagree.teledrive.core.remote

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.accounts.belongsToActiveProfile
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request

class RemoteInboxWorker(context: Context, params: WorkerParameters,
    private val cipher: CredentialCipher, private val notifications: AppNotifications
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!belongsToActiveProfile()) return@withContext Result.failure()
        val localId = inputData.getString("localId") ?: return@withContext Result.failure()
        val store = RemoteInboxStore(applicationContext, cipher)
        val job = runCatching { store.job(localId) }.getOrNull() ?: return@withContext Result.failure()
        if (!job.offer.valid() || !job.config.valid() || !store.authorized(job)) {
            store.remove(localId)
            return@withContext Result.failure()
        }
        val offer = job.offer
        if (store.delivered(localId)) { store.remove(localId); return@withContext Result.success() }
        fun retryLimited() = if (runAttemptCount < 8) Result.retry() else Result.failure()
        if (offer.size - store.part(localId).length() > store.part(localId).parentFile!!.usableSpace) {
            return@withContext Result.failure(workDataOf("message" to "Not enough temporary storage"))
        }
        val part = store.part(localId)
        try {
            notifications.createChannels()
            setForeground(foreground(offer.name))
            if (part.length() > offer.size) part.delete()
            val offset = part.length()
            if (offset < offer.size) {
                val request = Request.Builder().url(job.config.endpoint("files", offer.id))
                    .header("Authorization", "Bearer ${job.config.token}")
                    .header("Accept-Encoding", "identity").apply {
                        if (offset > 0) header("Range", "bytes=$offset-")
                    }.build()
                RemoteInboxProtocol.http.newCall(request).execute().use { response ->
                    if (response.code == 401 || response.code == 403 || response.code == 404) {
                        store.remove(localId)
                        return@withContext Result.failure()
                    }
                    if (response.code != 200 && response.code != 206) throw IOException("Download unavailable")
                    val append = response.code == 206
                    if (append && response.header("Content-Range") !=
                        "bytes $offset-${offer.size - 1}/${offer.size}") {
                        part.delete(); return@withContext retryLimited()
                    }
                    RandomAccessFile(part, "rw").use { output ->
                        if (!append) output.setLength(0)
                        output.seek(if (append) offset else 0L)
                        val buffer = ByteArray(128 * 1024)
                        requireNotNull(response.body).byteStream().use { stream ->
                            var nextCheck = output.filePointer
                            while (true) {
                                ensureActive()
                                if (isStopped || !belongsToActiveProfile()) throw kotlinx.coroutines.CancellationException()
                                if (output.filePointer >= nextCheck) {
                                    if (!store.authorized(job)) throw kotlinx.coroutines.CancellationException()
                                    nextCheck = output.filePointer + 4L * 1024 * 1024
                                }
                                val n = stream.read(buffer)
                                if (n < 0) break
                                if (output.filePointer + n > offer.size) {
                                    output.setLength(0); throw SecurityException("Unexpected file size")
                                }
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                }
            }
            if (part.length() != offer.size) return@withContext retryLimited()
            if (RemoteInboxProtocol.digest(part) != offer.sha256) {
                store.remove(localId)
                return@withContext Result.failure(workDataOf("message" to "File verification failed"))
            }
            ensureActive()
            if (!belongsToActiveProfile() || !store.authorized(job)) return@withContext Result.failure()
            val folder = destinationFolder(applicationContext, job)
            val temporaryName = "TeleDrive-$localId.partial"
            // An unfinished provider copy is not published under the final name.
            require(folder.findFile(temporaryName) == null) { "Remove the interrupted temporary file or select another folder." }
            val document = requireNotNull(folder.createFile("application/octet-stream", temporaryName))
            try {
                require(document.name == temporaryName) { "Destination changed the temporary file name" }
                requireNotNull(applicationContext.contentResolver.openOutputStream(document.uri, "w")).use { out ->
                    part.inputStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            ensureActive()
                            if (!store.authorized(job) || !belongsToActiveProfile()) throw kotlinx.coroutines.CancellationException()
                            val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n)
                        }
                    }
                }
                require(document.length() == offer.size)
                ensureActive()
                require(belongsToActiveProfile() && store.authorized(job))
                require(folder.findFile(offer.name) == null) { "Destination already exists" }
                require(document.renameTo(offer.name) && document.name == offer.name)
            } catch (e: Exception) {
                document.delete()
                throw e
            }
            store.markDelivered(localId)
            store.remove(localId)
            notifications.notifyBackupResult("Remote file received", offer.name)
            Result.success(workDataOf("message" to "Verified and saved"))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: IOException) {
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.failure(workDataOf("message" to "Transfer stopped. Check your folder and connection."))
        }
    }

    private fun foreground(name: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, AppNotifications.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Receiving approved remote file")
            .setContentText(name).setOngoing(true).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        val notificationId = 18000 + (id.hashCode() and 0x3fffffff)
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(notificationId, notification)
    }
}
