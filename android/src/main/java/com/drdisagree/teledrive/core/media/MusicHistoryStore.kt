package com.drdisagree.teledrive.core.media

import android.content.Context
import android.util.AtomicFile
import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

@Serializable
internal data class MusicHistory(
    val queue: List<String> = emptyList(),
    val selected: String? = null,
    val position: Long = 0,
    val recent: List<String> = emptyList(),
    val counts: Map<String, Int> = emptyMap()
)

internal class MusicHistoryStore(private val context: Context, private val cipher: CredentialCipher) {
    private val json = Json { ignoreUnknownKeys = true }
    private fun target(chat: Long) = AtomicFile(File(ProfileRuntime.noBackup(context), "music-$chat.bin"))

    @Synchronized fun read(chat: Long): MusicHistory = runCatching {
        val file = target(chat)
        if (!file.baseFile.exists()) MusicHistory()
        else {
            val clear = cipher.decrypt(file.readFully())
            try { json.decodeFromString<MusicHistory>(clear.decodeToString()) } finally { clear.fill(0) }
        }
    }.getOrDefault(MusicHistory())

    @Synchronized fun save(chat: Long, queue: List<String>, selected: String, position: Long, count: Boolean) {
        val old = read(chat)
        val counts = if (count) old.counts + (selected to ((old.counts[selected] ?: 0).coerceAtMost(Int.MAX_VALUE - 1) + 1)) else old.counts
        val recent = if (count) (listOf(selected) + old.recent).distinct().take(500) else old.recent
        val updated = MusicHistory(queue.take(20_000), selected, position.coerceAtLeast(0),
            recent, counts.entries.sortedByDescending { it.value }.take(5000).associate { it.toPair() })
        val clear = json.encodeToString(updated).encodeToByteArray()
        val encrypted = try { cipher.encrypt(clear) } finally { clear.fill(0) }
        val file = target(chat)
        val stream = file.startWrite()
        try { stream.write(encrypted); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
}
