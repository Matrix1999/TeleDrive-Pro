package com.drdisagree.teledrive.core.accounts

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.AtomicFile
import androidx.work.ListenableWorker
import androidx.work.WorkRequest
import com.drdisagree.teledrive.core.telegram.TelegramUser
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class AccountProfile(val id: String, val name: String, val subtitle: String)
internal data class ProfileList(val active: String, val accounts: List<AccountProfile>)

/** The primary profile retains the original on-disk paths, including existing login and keys. */
internal class AccountProfiles(context: Context) {
    private val registry = AtomicFile(File(context.noBackupFilesDir, "account-profiles.json"))

    fun read(): ProfileList = synchronized(lock) {
        if (!registry.baseFile.exists() && !File(registry.baseFile.path + ".bak").exists()) {
            return@synchronized ProfileList(PRIMARY, listOf(AccountProfile(PRIMARY, "Account 1", "Existing profile")))
        }
        val json = JSONObject(registry.readFully().decodeToString())
        val entries = json.getJSONArray("accounts")
        val accounts = (0 until entries.length()).map { i ->
            val entry = entries.getJSONObject(i)
            AccountProfile(entry.getString("id"), entry.getString("name"), entry.optString("subtitle"))
        }
        require(accounts.isNotEmpty() && accounts.all { validId(it.id) } &&
            accounts.map { it.id }.distinct().size == accounts.size && accounts.any { it.id == PRIMARY })
        val active = json.getString("active")
        require(accounts.any { it.id == active })
        ProfileList(active, accounts)
    }

    fun add(): String = synchronized(lock) {
        val state = read()
        val id = UUID.randomUUID().toString()
        write(state.copy(accounts = state.accounts + AccountProfile(id, "Account ${state.accounts.size + 1}", "Not linked yet")))
        id
    }

    fun select(id: String) = synchronized(lock) {
        val state = read()
        require(state.accounts.any { it.id == id })
        write(state.copy(active = id))
    }

    fun identify(id: String, user: TelegramUser) = synchronized(lock) {
        val state = read()
        val name = listOf(user.firstName, user.lastName).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { user.username ?: "Telegram account" }
        val subtitle = user.username?.let { "@$it" } ?: user.phoneNumber.takeLast(4).let { "Telegram · ••••$it" }
        val updated = state.accounts.map { if (it.id == id) it.copy(name = name, subtitle = subtitle) else it }
        if (updated != state.accounts) write(state.copy(accounts = updated))
    }

    private fun write(state: ProfileList) {
        val json = JSONObject().put("active", state.active).put("accounts", JSONArray().apply {
            state.accounts.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("subtitle", it.subtitle)) }
        })
        val stream = registry.startWrite()
        try {
            stream.write(json.toString().encodeToByteArray())
            registry.finishWrite(stream)
        } catch (e: Exception) {
            registry.failWrite(stream)
            throw e
        }
    }

    companion object {
        private val lock = Any()
        const val PRIMARY = "primary"
        fun validId(id: String): Boolean = id == PRIMARY ||
            runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
    }
}

/** Immutable account identity for the lifetime of the main process. */
internal object ProfileRuntime {
    lateinit var id: String
        private set
    @Volatile var switching = false
        private set

    fun initialize(context: Context) { id = AccountProfiles(context).read().active }
    fun beginSwitch() { switching = true }
    fun isHelperProcess(context: Context): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
        else File("/proc/self/cmdline").readText().substringBefore('\u0000')
        return name == context.packageName + ":account_switch"
    }

    private fun directory(root: File): File =
        if (id == AccountProfiles.PRIMARY) root else File(root, "profiles/$id").apply { mkdirs() }
    fun files(context: Context) = directory(context.filesDir)
    fun cache(context: Context) = directory(context.cacheDir)
    fun noBackup(context: Context) = directory(context.noBackupFilesDir)
    fun externalCache(context: Context) = context.externalCacheDir?.let(::directory)
    fun name(base: String): String = if (id == AccountProfiles.PRIMARY) base else "$base-$id"
    fun workName(base: String) = name(base)
    fun tag() = "teledrive-profile:$id"
    fun accepts(tags: Set<String>): Boolean = !switching && ownsWork(id, tags)

    internal fun ownsWork(profile: String, tags: Set<String>): Boolean {
        val owners = tags.filter { it.startsWith("teledrive-profile:") }
        return if (owners.isEmpty()) profile == AccountProfiles.PRIMARY
        else owners.size == 1 && owners.first() == "teledrive-profile:$profile"
    }
}

internal fun <B : WorkRequest.Builder<B, *>> B.forProfile(): B = addTag(ProfileRuntime.tag())
internal fun ListenableWorker.belongsToActiveProfile(): Boolean = ProfileRuntime.accepts(tags)
internal fun profileWorkName(name: String): String = ProfileRuntime.workName(name)
