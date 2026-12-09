package com.drdisagree.teledrive.core.remote

import android.content.Context
import androidx.work.*
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.accounts.belongsToActiveProfile
import com.drdisagree.teledrive.core.accounts.forProfile
import com.drdisagree.teledrive.core.accounts.profileWorkName
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Discover offers and queue only locally authorized automatic deliveries. */
class RemoteInboxPollWorker(context: Context, params: WorkerParameters,
    private val cipher: CredentialCipher, private val notifications: AppNotifications
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!belongsToActiveProfile()) return@withContext Result.success()
        val store = RemoteInboxStore(applicationContext, cipher)
        val config = store.config()?.takeIf { store.backgroundEnabled() } ?: return@withContext Result.success()
        try {
            val offers = mutableListOf<RemoteOffer>()
            var after = ""
            for (pageIndex in 0 until 5) {
                ensureActive()
                if (!belongsToActiveProfile() || config != store.config() || !store.backgroundEnabled()) return@withContext Result.success()
                val url = config.endpoint("offers").newBuilder().addQueryParameter("after", after).build()
                val req = Request.Builder().url(url).header("Authorization", "Bearer ${config.token}").build()
                val page = RemoteInboxProtocol.http.newCall(req).execute().use { response ->
                    if (response.code == 401 || response.code == 403) return@withContext Result.success()
                    if (!response.isSuccessful) return@withContext Result.retry()
                    val body = requireNotNull(response.body)
                    val bytes = body.byteStream().use { input ->
                        val buffer = ByteArray(4096)
                        val out = java.io.ByteArrayOutputStream()
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(out.size() + n <= 512 * 1024)
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                    RemoteInboxProtocol.json.decodeFromString<List<RemoteOffer>>(bytes.decodeToString())
                }
                require(page.size <= 100 && page.all { it.valid() })
                if (page.isEmpty()) break
                require(page.first().id > after && page.zipWithNext().all { it.first.id < it.second.id })
                offers += page
                after = page.last().id
                if (page.size < 100) break
            }
            ensureActive()
            if (!belongsToActiveProfile()) return@withContext Result.success()
            for (offer in offers) {
                ensureActive()
                if (!belongsToActiveProfile()) return@withContext Result.success()
                RemoteInboxSchedule.receiveAutomatically(applicationContext, store, config, offer)
            }
            val count = store.cacheOffers(config, offers)
            if (count > 0) notifications.notifyRemoteInbox(count)
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (runAttemptCount < 3) Result.retry() else Result.success() }
    }
}

internal object RemoteInboxSchedule {
    fun receiveAutomatically(context: Context, store: RemoteInboxStore, config: RemoteInboxConfig, offer: RemoteOffer): Boolean {
        if (ProfileRuntime.switching) return false
        val id = store.approveAutomatically(config, offer) ?: return false
        try {
            val request = OneTimeWorkRequestBuilder<RemoteInboxWorker>()
                .setInputData(workDataOf("localId" to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .forProfile().build()
            WorkManager.getInstance(context).enqueueUniqueWork(profileWorkName("remote-inbox:$id"), ExistingWorkPolicy.KEEP, request)
            return true
        } catch (e: Exception) {
            store.remove(id)
            throw e
        }
    }

    fun revokeAutomatic(context: Context, store: RemoteInboxStore) {
        store.disableAutoReceive()
        val manager = WorkManager.getInstance(context)
        store.pending().forEach { id ->
            if (runCatching { store.job(id).autoGrantId != null }.getOrDefault(false)) {
                manager.cancelUniqueWork(profileWorkName("remote-inbox:$id"))
            }
        }
    }

    fun checkNow(context: Context) {
        if (ProfileRuntime.switching) return
        val request = OneTimeWorkRequestBuilder<RemoteInboxPollWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .forProfile().build()
        WorkManager.getInstance(context).enqueueUniqueWork(profileWorkName("remote-inbox-discovery-now"), ExistingWorkPolicy.KEEP, request)
    }

    fun update(context: Context, enabled: Boolean) {
        if (ProfileRuntime.switching) return
        val manager = WorkManager.getInstance(context)
        val name = profileWorkName("remote-inbox-discovery")
        if (!enabled) { manager.cancelUniqueWork(name); manager.cancelUniqueWork(profileWorkName("remote-inbox-discovery-now")); return }
        val request = PeriodicWorkRequestBuilder<RemoteInboxPollWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .forProfile().build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
