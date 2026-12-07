package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.accounts.ProfileRuntime
import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.update

internal object TunnelConsole {
    private val _status = MutableStateFlow("Disconnected")
    val status = _status.asStateFlow()
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines = _lines.asStateFlow()

    fun status(value: String) { _status.value = value }
    // Only app-authored diagnostic messages enter this buffer. Never raw subprocess output.
    fun log(message: String) { _lines.update { (it + message).takeLast(80) } }
    fun clear() { _lines.value = emptyList() }
}

/** Owns only the bundled connector; no shell, external runtime, root or downloaded executables. */
internal class NativeTunnel(private val context: Context) : AutoCloseable {
    private val lock = Any()
    private var child: Process? = null
    @Volatile private var closed = false

    suspend fun run(token: String) {
        val executable = File(context.applicationInfo.nativeLibraryDir, "libcloudflared.so")
        if (!executable.canExecute()) {
            TunnelConsole.status("Connector not installed")
            TunnelConsole.log("This APK does not contain an executable cloudflared for this device.")
            return
        }
        var retry = 1L
        while (currentCoroutineContext().isActive && !closed) {
            var process: Process? = null
            try {
                TunnelConsole.status("Connecting")
                TunnelConsole.log("Starting native Cloudflare connector.")
                val home = File(ProfileRuntime.noBackup(context), "cloudflared").apply { mkdirs() }
                val builder = ProcessBuilder(executable.absolutePath, "tunnel", "--no-autoupdate",
                    "--loglevel", "info", "run").directory(home).redirectErrorStream(true)
                builder.environment().apply {
                    remove("TUNNEL_TOKEN_FILE")
                    put("TUNNEL_TOKEN", token)
                    put("HOME", home.absolutePath)
                    put("TMPDIR", ProfileRuntime.cache(context).absolutePath)
                    put("PATH", "/system/bin:/system/xbin")
                }
                synchronized(lock) {
                    if (closed) return
                    process = builder.start()
                    child = process
                }
                val running = requireNotNull(process)
                val connections = mutableSetOf<String>()
                running.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (closed) break
                        // Do not expose arbitrary logs, URLs, process arguments or credentials.
                        val index = CONNECTION_INDEX.find(line)?.groupValues?.get(1)
                        when {
                            "Registered tunnel connection" in line -> {
                                if (index != null) connections.add(index)
                                retry = 1
                                TunnelConsole.status("Connected to Cloudflare")
                                TunnelConsole.log("Cloudflare edge connection registered.")
                            }
                            "Unregistered tunnel connection" in line ||
                                "Connection terminated" in line -> {
                                if (index != null) connections.remove(index) else connections.clear()
                                if (connections.isEmpty()) TunnelConsole.status("Reconnecting")
                                TunnelConsole.log("An edge connection closed.")
                            }
                            "Retrying connection" in line -> {
                                if (connections.isEmpty()) TunnelConsole.status("Reconnecting")
                                TunnelConsole.log("Connector is retrying the network connection.")
                            }
                            "Unauthorized" in line || "Invalid tunnel token" in line ||
                                "invalid tunnel token" in line -> {
                                TunnelConsole.log("Cloudflare rejected the credentials. Check the connector token.")
                            }
                        }
                    }
                }
                if (!closed) TunnelConsole.log("Connector exited (code ${running.waitFor()}).")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!closed) TunnelConsole.log("Native connector could not start or lost its connection.")
            } finally {
                synchronized(lock) {
                    if (child === process) child = null
                    process?.destroyForcibly()
                }
            }
            if (closed) break
            TunnelConsole.status("Reconnecting")
            TunnelConsole.log("Restarting connector in $retry seconds.")
            delay(retry * 1000)
            retry = (retry * 2).coerceAtMost(60)
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            // Force the child to exit so a blocked output read unblocks; no orphan connector.
            child?.destroyForcibly()
            child = null
        }
        TunnelConsole.status("Disconnected")
        TunnelConsole.log("Connector stopped.")
    }

    private companion object {
        val CONNECTION_INDEX = Regex("""\bconnIndex=(\d+)""")
    }
}
