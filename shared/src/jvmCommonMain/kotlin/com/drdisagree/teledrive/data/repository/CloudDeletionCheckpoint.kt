package com.drdisagree.teledrive.data.repository

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CloudDeletionCheckpoint(
    val chatId: Long,
    val pending: Map<String, List<Long>>,
    val total: Int,
    val removed: Int = 0
)

/** Atomic, profile-local journal. Never automatically resumes destructive work. */
class CloudDeletionCheckpointStore(private val storage: com.drdisagree.teledrive.core.files.AppStoragePaths) {
    private val directory: File get() = File(storage.filesDir, "deletion-checkpoints")
    private fun file(chat: Long) = File(directory, "cloud-deletion-$chat.json")
    fun read(chat: Long): CloudDeletionCheckpoint? {
        val source = file(chat)
        if (!source.exists()) return null
        return Json.decodeFromString<CloudDeletionCheckpoint>(source.readText()).also {
            require(it.chatId == chat && it.pending.values.all { messages -> messages.isNotEmpty() && messages.none { message -> message == 0L } })
        }
    }
    fun write(value: CloudDeletionCheckpoint) {
        check(directory.isDirectory || directory.mkdirs())
        val target = file(value.chatId)
        val temp = File.createTempFile("deletion-", ".tmp", directory)
        try {
            temp.outputStream().use { stream ->
                stream.write(Json.encodeToString(CloudDeletionCheckpoint.serializer(), value).toByteArray())
                stream.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }
    fun clear(chat: Long) { val target = file(chat); check(!target.exists() || target.delete()) }
}
