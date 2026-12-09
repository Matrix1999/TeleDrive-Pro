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

/** Background discovery only. A locally approved transfer is the sole path to saving files. */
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
            val count = store.cacheOffers(config, offers)
            if (count > 0) notifications.notifyRemoteInbox(count)
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (runAttemptCount < 3) Result.retry() else Result.success() }
    }
}

internal object RemoteInboxSchedule {
    fun update(context: Context, enabled: Boolean) {
        if (ProfileRuntime.switching) return
        val manager = WorkManager.getInstance(context)
        val name = profileWorkName("remote-inbox-discovery")
        if (!enabled) { manager.cancelUniqueWork(name); return }
        val request = PeriodicWorkRequestBuilder<RemoteInboxPollWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .forProfile().build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
