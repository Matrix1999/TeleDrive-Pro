package com.drdisagree.teledrive.core.sharing

import com.drdisagree.teledrive.core.media.MediaSourceFactory
import com.drdisagree.teledrive.core.common.SafeLog
import java.io.IOException
import com.drdisagree.teledrive.domain.repository.FileRepository
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking

internal class ShareHttpServer(
    private val store: ShareStore,
    private val files: FileRepository,
    private val sources: MediaSourceFactory,
    private val listener: ServerSocket,
    private val healthChallenge: String = java.util.UUID.randomUUID().toString()
) : AutoCloseable {
    private val servedChat = store.activeChat
    private val httpsMode = store.cloudflare
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private val workers = ThreadPoolExecutor(0, 8, 30, TimeUnit.SECONDS, SynchronousQueue())
    private val readers = Array(8) { Any() }

    fun accept() {
        while (!listener.isClosed) {
            val client = runCatching { listener.accept() }.getOrNull() ?: return
            clients.add(client)
            try {
                workers.execute {
                    try {
                        client.use { serve(it) }
                    } catch (_: Exception) {
                        // Disconnected clients and interrupted transfers close the response.
                    } finally {
                        clients.remove(client)
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                clients.remove(client)
                runCatching {
                    respond(client.getOutputStream(), "503 Service Unavailable", headers = listOf("Retry-After" to "5"))
                }
                client.close()
            }
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 5_000
        val request = readRequest(client.getInputStream().buffered()) ?: return
        val output = BufferedOutputStream(client.getOutputStream())
        if (!request.post && request.path == "/health/$healthChallenge") {
            val body = "TeleDrive:$healthChallenge".toByteArray(Charsets.US_ASCII)
            respond(output, "200 OK", body.size.toLong(), listOf("Content-Type" to "text/plain"))
            if (!request.head) output.write(body)
            output.flush()
            return
        }
        val match = ROUTE.matchEntire(request.path)
        val token = match?.groupValues?.get(1)
        val link = token?.let(store::active)?.takeIf { it.chatId == servedChat }
        if (match == null || link == null) {
            page(output, request.head, "404 Not Found", "Link unavailable",
                "<p>This link has expired, was revoked, or is unavailable.</p>")
            return
        }
        if (link.policy.passwordProtected) {
            if (!httpsMode || !store.cloudflare) {
                page(output, request.head, "403 Forbidden", "HTTPS required", "<p>Protected links require the HTTPS sharing server.</p>")
                return
            }
            val password = request.authorization?.takeIf { it.startsWith("Basic ", ignoreCase = true) }
                ?.let { runCatching { String(Base64.getDecoder().decode(it.substring(6)), Charsets.UTF_8) }.getOrNull() }
                ?.takeIf { it.substringBefore(':') == "teledrive" }
                ?.substringAfter(':')?.toCharArray()
            val allowed = password?.let { try { link.policy.verify(it) } finally { it.fill('\u0000') } } ?: false
            if (!allowed) {
                respond(output, "401 Unauthorized", headers = listOf("WWW-Authenticate" to "Basic realm=\"TeleDrive ${link.token.take(12)}\", charset=\"UTF-8\""))
                return
            }
        }
        val file = runBlocking { files.getFile(link.fileId) }
        if (file == null || !link.matches(file)) {
            respond(output, "404 Not Found")
            return
        }
        val policy = link.policy
        val preview = file.mimeType.lowercase().takeIf { it in PREVIEW_TYPES && (!policy.allowDownload || policy.maxDownloads == 0) }
        val action = match.groupValues[2].ifEmpty { if (policy.allowDownload && !policy.restricted) "download" else "preview" }
        if ((policy.restricted || !policy.allowDownload) && (!httpsMode || !store.cloudflare)) {
            respond(output, "403 Forbidden"); return
        }
        if (!policy.allowDownload && preview == null) {
            page(output, request.head, "415 Unsupported Media Type", "Preview unavailable", "<p>This format is not supported in the browser.</p>")
            return
        }
        val cookieName = "td_view_$token"
        val secret = request.cookie?.split(';')?.map { it.trim() }
            ?.firstOrNull { it.substringBefore('=') == cookieName }?.substringAfter('=')
        val session = store.sessionValid(link, secret)
        if (request.post) {
            if (action != "open" || !policy.requiresSession ||
                (request.origin != store.domain && request.fetchSite != "same-origin")) {
                respond(output, "403 Forbidden"); return
            }
            val claimed = if (session) secret else store.claimViewSession(link)
            if (claimed == null) {
                page(output, false, "410 Gone", "Already viewed", "<p>This one-time session has already been claimed.</p>")
                return
            }
            respond(output, "303 See Other", headers = listOf(
                "Location" to "/s/$token/preview",
                "Set-Cookie" to "$cookieName=$claimed; Path=/s/$token; Secure; HttpOnly; SameSite=Strict; Max-Age=3600"))
            return
        }
        if (action == "open") { respond(output, "405 Method Not Allowed"); return }
        if (policy.requiresSession && !session) {
            if (action == "view" || action == "download") { respond(output, "403 Forbidden"); return }
            val remaining = store.remaining(link) ?: 0
            if (remaining == 0) page(output, request.head, "410 Gone", "Already viewed", "<p>This viewing session has already been claimed.</p>")
            else page(output, request.head, "200 OK", file.name,
                "<p>One viewing session. Opening starts a session lasting up to one hour.</p><form method='post' action='/s/$token/open'><button type='submit'>Open once</button></form>")
            return
        }
        if (action == "preview") {
            if (policy.accessMode == ShareAccessMode.SINGLE_DOWNLOAD && store.remaining(link) == 0) {
                page(output, request.head, "410 Gone", "Already downloaded", "<p>This single-download link has been used.</p>")
                return
            }
            val player = when {
                preview?.startsWith("image/") == true -> "<img src='/s/$token/view' alt=''>"
                preview?.startsWith("audio/") == true -> "<audio controls preload='metadata' src='/s/$token/view'></audio>"
                preview?.startsWith("video/") == true -> "<video controls preload='metadata' src='/s/$token/view'></video>"
                preview == "application/pdf" -> "<iframe title='PDF preview' src='/s/$token/view'></iframe>"
                else -> ""
            }
            val download = if (policy.allowDownload) "<p><a href='/s/$token/download'>Download</a></p>" else ""
            page(output, request.head, "200 OK", file.name, "<p>${file.sizeBytes} bytes</p>$player$download")
            return
        }
        if ((!policy.allowDownload && action != "view") || (action == "view" && preview == null)) {
            respond(output, "403 Forbidden"); return
        }
        // TDLib range requests for the same message share its download state.
        synchronized(readers[(link.messageId.hashCode() and Int.MAX_VALUE) % readers.size]) {
            if (store.active(link.token) != link) {
                respond(output, "404 Not Found")
                return
            }
            if (link.policy.maxDownloads > 0 && !policy.requiresSession && (request.range != null || action == "view")) {
                page(output, request.head, "403 Forbidden", "Full download required",
                    "<p>Download-limited links require a full download without range requests or streaming.</p>")
                return
            }
            if (!policy.requiresSession && (store.remaining(link) ?: 1) <= 0) {
                page(output, request.head, "403 Forbidden", "Download limit reached", "<p>Ask the owner for a replacement link.</p>")
                return
            }
            val inline = action == "view" && preview != null
            val encoded = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20").replace("*", "%2A")
            val disposition = if (inline) "inline" else "attachment"
            var responseStarted = false
            try {
                runBlocking {
                    val size = file.sizeBytes
                    require(size >= 0)
                    val range = request.range?.let { value -> parseRange(value, size) }
                    if (request.range != null && range == null) {
                        responseStarted = true
                        respond(output, "416 Range Not Satisfiable", headers = listOf("Content-Range" to "bytes */$size"))
                        return@runBlocking
                    }
                    val start = range?.first ?: 0
                    val end = range?.last ?: size - 1
                    val headers = buildList {
                        add("Content-Type" to if (inline) requireNotNull(preview) else "application/octet-stream")
                        add("Content-Disposition" to "$disposition; filename*=UTF-8''$encoded")
                        add("Accept-Ranges" to if (link.policy.maxDownloads > 0 && !policy.requiresSession) "none" else "bytes")
                        if (range != null) add("Content-Range" to "bytes $start-$end/$size")
                    }
                    val length = (end - start + 1).coerceAtLeast(0)
                    val status = if (range == null) "200 OK" else "206 Partial Content"
                    // HEAD must not start and immediately cancel an underlying Telegram download.
                    if (request.head) {
                        responseStarted = true
                        respond(output, status, length, headers)
                        return@runBlocking
                    }
                    val source = sources.sourceFor(file) ?: throw IOException("Source unavailable")
                    source.use {
                        check(it.size() == size) { "Remote size differs from indexed size" }
                        // Do not advertise success until actual bytes can be retrieved.
                        val first = if (length == 0L) ByteArray(0) else
                            it.read(start, minOf(256L * 1024, length).toInt()).also { bytes ->
                                if (bytes.isEmpty() || bytes.size > length) throw IOException("Invalid initial file read")
                            }
                        if (store.active(link.token) != link || (if (policy.requiresSession) !store.sessionValid(link, secret) else !store.claimDownload(link))) {
                            responseStarted = true
                            respond(output, "403 Forbidden")
                            return@runBlocking
                        }
                        responseStarted = true
                        respond(output, status, length, headers)
                        output.write(first)
                        output.flush()
                        var position = start + first.size
                        while (position <= end && !client.isClosed && store.active(link.token) == link && (!policy.requiresSession || store.sessionValid(link, secret))) {
                            val count = minOf(256L * 1024, end - position + 1).toInt()
                            val bytes = it.read(position, count)
                            if (bytes.isEmpty() || bytes.size > count) throw IOException("Invalid file read")
                            output.write(bytes)
                            output.flush()
                            position += bytes.size
                        }
                    }
                }
            } catch (e: Exception) {
                // Log only the exception type, never tokens, filenames, paths or raw TDLib messages.
                SafeLog.w("ShareHttpServer", "File delivery failed (${e.javaClass.simpleName}); responseStarted=$responseStarted")
                if (!responseStarted && !client.isClosed) {
                    respond(output, "503 Service Unavailable", headers = listOf("Retry-After" to "10"))
                }
            }
        }
    }

    private fun page(output: OutputStream, head: Boolean, status: String, name: String, body: String) {
        val safeName = name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val html = """<!doctype html><html lang="en"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>$safeName · TeleDrive</title>
            <style>
            body{font:1rem system-ui;background:#eff5ff;color:#101d36;margin:0;padding:24px}
            main{max-width:720px;margin:7vh auto;background:#f8fbff;padding:24px;border-radius:24px;overflow-wrap:anywhere}
            img,video,audio,iframe{display:block;max-width:100%;margin:24px auto}
            iframe{width:100%;height:65vh;border:0}a{display:inline-block;background:#004ce8;color:#ffffff;padding:12px 22px;border-radius:24px;font-weight:700}
            </style><main><p>TeleDrive</p><h1>$safeName</h1>$body</main></html>""".toByteArray()
        respond(output, status, html.size.toLong(), listOf("Content-Type" to "text/html; charset=utf-8"))
        if (!head) output.write(html)
        output.flush()
    }

    private fun respond(output: OutputStream, status: String, size: Long = 0,
                        headers: List<Pair<String, String>> = emptyList()) {
        val response = buildString {
            append("HTTP/1.1 $status\r\nConnection: close\r\nContent-Length: $size\r\n")
            append("Cache-Control: private, no-store\r\nReferrer-Policy: no-referrer\r\n")
            append("X-Content-Type-Options: nosniff\r\nX-Frame-Options: SAMEORIGIN\r\n")
            append("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; media-src 'self'; frame-src 'self'; frame-ancestors 'self'; form-action 'self'\r\n")
            headers.forEach { (name, value) -> append("$name: $value\r\n") }
            append("\r\n")
        }
        output.write(response.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun readRequest(input: InputStream): Request? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        val line = readLine(input, deadline)?.split(' ') ?: return null
        if (line.size != 3 || line[0] !in setOf("GET", "HEAD", "POST")) return null
        var range: String? = null
        var authorization: String? = null
        var cookie: String? = null
        var origin: String? = null
        var fetchSite: String? = null
        repeat(64) {
            val header = readLine(input, deadline) ?: return null
            if (header.isEmpty()) return Request(line[0] == "HEAD", line[1], range, authorization, line[0] == "POST", cookie, origin, fetchSite)
            if (header.substringBefore(':').equals("Cookie", ignoreCase = true)) {
                cookie = listOfNotNull(cookie, header.substringAfter(':').trim()).joinToString("; ")
            } else if (header.substringBefore(':').equals("Origin", ignoreCase = true)) {
                origin = header.substringAfter(':').trim()
            } else if (header.substringBefore(':').equals("Sec-Fetch-Site", ignoreCase = true)) {
                fetchSite = header.substringAfter(':').trim()
            } else if (header.substringBefore(':').equals("Range", ignoreCase = true)) {
                range = header.substringAfter(':').trim()
            } else if (header.substringBefore(':').equals("Authorization", ignoreCase = true)) {
                if (authorization != null) return null
                authorization = header.substringAfter(':').trim()
            }
        }
        return null
    }

    private fun readLine(input: InputStream, deadline: Long): String? {
        val line = StringBuilder()
        while (line.length < 4096 && System.nanoTime() < deadline) {
            when (val byte = input.read()) {
                -1 -> return null
                10 -> return line.toString().removeSuffix("\r")
                else -> line.append(byte.toChar())
            }
        }
        return null
    }

    override fun close() {
        listener.close()
        workers.shutdownNow()
        clients.forEach { runCatching { it.close() } }
    }

    private data class Request(val head: Boolean, val path: String, val range: String?, val authorization: String?, val post: Boolean, val cookie: String?, val origin: String?, val fetchSite: String?)

    companion object {
        internal val ROUTE = Regex("/s/([a-f0-9]{32})(?:/(view|download|preview|open))?")
        internal val PREVIEW_TYPES = setOf("image/jpeg", "image/png", "image/gif", "image/webp",
            "image/avif", "audio/mpeg", "audio/mp4", "audio/ogg", "audio/wav", "audio/flac",
            "video/mp4", "video/webm", "video/ogg", "application/pdf")

        internal fun parseRange(value: String, size: Long): LongRange? {
            if (size <= 0) return null
            val match = Regex("bytes=([0-9]*)-([0-9]*)").matchEntire(value) ?: return null
            val (first, last) = match.destructured
            if (first.isEmpty()) {
                val suffix = last.toLongOrNull()?.takeIf { it > 0 } ?: return null
                return (size - suffix).coerceAtLeast(0)..(size - 1)
            }
            val start = first.toLongOrNull() ?: return null
            val end = if (last.isEmpty()) size - 1 else last.toLongOrNull() ?: return null
            return (start..minOf(end, size - 1)).takeUnless { it.isEmpty() }
        }
    }
}
