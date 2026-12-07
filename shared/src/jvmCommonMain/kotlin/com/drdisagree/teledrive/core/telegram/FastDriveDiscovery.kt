package com.drdisagree.teledrive.core.telegram

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Search results and chat-list pages are consumed as they arrive. A slow source
 * cannot discard another source's verified drives. Empty is returned only after
 * both authoritative chat lists have been exhausted and validation succeeded.
 */
class FastDriveDiscovery(
    private val budgetMs: Long = 18_000,
    private val graceMs: Long = 2_500,
    private val parallelism: Int = 8
) {
    data class Source(
        val exhaustive: Boolean = false,
        val scan: suspend (suspend (List<Long>) -> Unit) -> Boolean
    )

    suspend fun find(
        sources: List<Source>,
        validate: suspend (Long) -> StorageChannel?
    ): List<StorageChannel> = coroutineScope {
        val found = ConcurrentHashMap<Long, StorageChannel>()
        val checked = ConcurrentHashMap.newKeySet<Long>()
        val validationFailed = AtomicBoolean(false)
        val complete = ConcurrentHashMap.newKeySet<Int>()
        val permits = Semaphore(parallelism)
        val signal = Channel<Unit>(Channel.CONFLATED)
        val jobs = sources.mapIndexed { index, source ->
            launch {
                try {
                    val exhausted = source.scan { ids ->
                        ids.distinct().chunked(parallelism).forEach { batch ->
                            coroutineScope {
                                batch.map { id ->
                                    async {
                                        if (!checked.add(id)) return@async
                                        try {
                                            permits.withPermit {
                                                validate(id)?.let {
                                                    found[id] = it
                                                    signal.trySend(Unit)
                                                }
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            validationFailed.set(true)
                                            checked.remove(id)
                                        }
                                    }
                                }.awaitAll()
                            }
                        }
                    }
                    if (exhausted) complete.add(index)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // This source is incomplete, not evidence of an empty account.
                } finally {
                    signal.trySend(Unit)
                }
            }
        }
        var allSourcesFinished = false
        try {
            withTimeoutOrNull(budgetMs) {
                while (jobs.any { !it.isCompleted } && found.isEmpty()) {
                    // A final completion signal can arrive immediately before the job completes.
                    withTimeoutOrNull(100) { signal.receive() }
                }
                if (found.isNotEmpty()) {
                    withTimeoutOrNull(graceMs) {
                        while (jobs.any { !it.isCompleted }) {
                            withTimeoutOrNull(100) { signal.receive() }
                        }
                    }
                }
            }
            allSourcesFinished = jobs.all { it.isCompleted }
        } finally {
            jobs.forEach { it.cancel() }
            jobs.joinAll()
            signal.close()
        }
        val results = found.values.sortedWith(compareByDescending<StorageChannel> { it.documentCount }.thenBy { it.chatId })
        if (results.isNotEmpty()) return@coroutineScope results
        val required = sources.indices.filter { sources[it].exhaustive }
        if (allSourcesFinished && required.isNotEmpty() && complete.containsAll(required) && !validationFailed.get()) {
            return@coroutineScope emptyList()
        }
        throw TelegramException(408, "Drive discovery incomplete. Telegram is still syncing or unavailable. Retry before creating a drive.")
    }
}

/** Short, cancellation-safe requests. Never hammer Telegram after FLOOD_WAIT. */
suspend fun <T : Any> discoveryRequest(block: suspend () -> T): T {
    var last: TelegramException? = null
    for (timeout in listOf(2_500L, 4_500L)) {
        try {
            return withTimeoutOrNull(timeout) { block() }
                ?: throw TelegramException(408, "Drive discovery request timed out")
        } catch (e: TelegramException) {
            if (e.code != 408 && e.code != 500 && e.code != 503) throw e
            last = e
            if (timeout == 2_500L) delay(250)
        }
    }
    throw last ?: TelegramException(408, "Drive discovery request timed out")
}
