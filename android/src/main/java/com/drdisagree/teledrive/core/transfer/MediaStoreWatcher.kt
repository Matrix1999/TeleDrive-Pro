package com.drdisagree.teledrive.core.transfer

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.domain.model.BackupTrigger
import com.drdisagree.teledrive.domain.repository.BackupRepository
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TelegramAuthRepository
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first

/** Observe indexed media AND ordinary files in selected directory trees. Periodic
 * WorkManager sweeps cover unindexed files, missed events and process death. */
class MediaStoreWatcher(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val backupRepository: Lazy<BackupRepository>,
    private val channels: Lazy<ChannelRepository>,
    private val auth: Lazy<TelegramAuthRepository>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val events = Channel<Unit>(Channel.CONFLATED)
    private val watchers = mutableListOf<FileObserver>()
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) { events.trySend(Unit) }
    }
    fun start() {
        WATCHED.forEach { uri ->
            runCatching { context.contentResolver.registerContentObserver(uri, true, observer) }
                .onFailure { SafeLog.w(TAG, "Could not observe storage collection", it) }
        }
        scope.launch {
            var watched = emptySet<String>()
            try {
                while (isActive) {
                    val prefs = settingsRepository.preferences.first()
                    val chat = prefs.storageChatId
                    val roots = if (prefs.autoBackupEnabled && prefs.instantBackupEnabled && chat != null)
                        channels.value.activeBackupFolders(chat) else emptySet()
                    if (roots != watched) {
                        rebuild(roots)
                        watched = roots
                        if (roots.isNotEmpty()) events.trySend(Unit)
                    }
                    // Refresh directory watches after new subdirectories appear.
                    val changed = withTimeoutOrNull(60_000L) { events.receive() } != null
                    if (changed) {
                        delay(2_000)
                        while (events.tryReceive().isSuccess) {}
                    }
                    val current = settingsRepository.preferences.first()
                    val currentChat = current.storageChatId
                    if (current.autoBackupEnabled && current.instantBackupEnabled && currentChat != null &&
                        auth.value.authState.first() == TelegramAuthState.Ready) {
                        val activeRoots = channels.value.activeBackupFolders(currentChat)
                        if (changed || activeRoots != watched) {
                            rebuild(activeRoots)
                            watched = activeRoots
                            val result = try { backupRepository.value.startBackup(BackupTrigger.AUTOMATIC) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { SafeLog.w(TAG, "Storage scan failed", e); null }
                            if (result is com.drdisagree.teledrive.core.common.AppResult.Failure &&
                                result.error == com.drdisagree.teledrive.core.common.AppError.BackupAlreadyRunning) {
                                delay(10_000)
                                events.trySend(Unit)
                            }
                        }
                    }
                }
            } finally { clearWatches() }
        }
    }

    @Suppress("DEPRECATION")
    private fun rebuild(roots: Set<String>) {
        clearWatches()
        val visited = hashSetOf<String>()
        val pending = ArrayDeque<File>()
        roots.mapNotNull { runCatching { File(it).canonicalFile }.getOrNull() }.forEach { pending.add(it) }
        val mask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.CREATE or FileObserver.MOVED_FROM
        while (pending.isNotEmpty() && watchers.size < MAX_WATCHES && visited.size < MAX_WATCHES * 2) {
            val dir = pending.removeFirst()
            val canonical = runCatching { dir.canonicalPath }.getOrNull() ?: continue
            if (dir.absolutePath != canonical || !visited.add(canonical) || !dir.isDirectory || !dir.canRead()) continue
            val watcher = if (Build.VERSION.SDK_INT >= 29) object : FileObserver(dir, mask) {
                override fun onEvent(event: Int, path: String?) { events.trySend(Unit) }
            } else object : FileObserver(dir.absolutePath, mask) {
                override fun onEvent(event: Int, path: String?) { events.trySend(Unit) }
            }
            runCatching { watcher.startWatching(); watchers.add(watcher) }
            dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach { pending.add(it) }
        }
    }
    private fun clearWatches() {
        watchers.forEach { runCatching { it.stopWatching() } }
        watchers.clear()
    }
    fun stop() {
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
        scope.cancel()
    }
    private companion object {
        const val TAG = "StorageWatcher"
        const val MAX_WATCHES = 2048
        val WATCHED = listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Files.getContentUri("external"))
    }
}
