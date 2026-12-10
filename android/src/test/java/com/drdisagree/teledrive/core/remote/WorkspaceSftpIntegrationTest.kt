package com.drdisagree.teledrive.core.remote

import com.jcraft.jsch.ChannelSftp
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.UUID
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.Assert.*
import org.junit.Test

/** A loopback-only SFTP fixture with an isolated temporary filesystem, never a real VPS. */
class WorkspaceSftpIntegrationTest {
    @Test fun requestBudgetIsBounded() {
        assertEquals(16, workspaceBulkRequests(0, Long.MAX_VALUE))
        assertEquals(32, workspaceBulkRequests(8L * 1024 * 1024, 256L * 1024 * 1024))
        assertEquals(128, workspaceBulkRequests(1024L * 1024 * 1024, 256L * 1024 * 1024))
        assertEquals(16, workspaceBulkRequests(Long.MAX_VALUE, 32L * 1024 * 1024))
    }
    @Test fun actualSftpRoundTrip() {
        val tmp = Files.createTempDirectory("workspace-sftp-test").toFile()
        val root = tmp.resolve("files").apply { mkdir() }
        root.resolve("projects").mkdir()
        root.resolve("projects/nested").mkdir()
        root.resolve("projects/nested/sample.txt").writeText("hello")
        root.resolve("destination").mkdir()
        val secret = UUID.randomUUID().toString()
        val keys = SimpleGeneratorHostKeyProvider(tmp.resolve("host-key").toPath()).apply {
            algorithm = "RSA"
            keySize = 2048
        }
        val server = SshServer.setUpDefaultServer().apply {
            host = "127.0.0.1"
            port = 0
            keyPairProvider = keys
            setPasswordAuthenticator { user, password, _ -> user == "fixture" && password == secret }
            fileSystemFactory = VirtualFileSystemFactory(root.toPath())
            subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        }
        try {
            server.start()
            val pin = KeyUtils.getFingerPrint(keys.loadKeys(null).first().public)
            val profile = WorkspaceProfile(label = "Local test fixture", host = "127.0.0.1", port = server.port,
                user = "fixture", fingerprint = pin, password = secret)
            val client = SftpWorkspace(profile)
            assertTrue(profile.valid())
            assertEquals("/", client.home())
            val browser = WorkspaceBrowser()
            try {
                val (home, entries) = browser.home(profile)
                assertEquals("/", home)
                assertTrue(entries.any { it.name == "projects" && it.folder })
                assertTrue(browser.list(profile, "/projects").any { it.name == "nested" })
                assertTrue(browser.list(profile, "/projects/nested").any { it.name == "sample.txt" })
                browser.disconnect()
                assertTrue(browser.list(profile, "/").any { it.name == "destination" })
            } finally { browser.close() }
            assertTrue(runCatching { browser.list(profile, "/") }.isFailure)
            assertTrue(client.list("/").any { it.name == "projects" && it.folder })
            assertTrue(runCatching {
                SftpWorkspace(profile.copy(fingerprint = PinnedWorkspaceHostKey.fingerprint(byteArrayOf(1)))).home()
            }.isFailure)

            val ops = WorkspaceFileOps(profile)
            val path = "/projects/nested/sample.txt"
            val original = ops.readPreview(path, WorkspaceFileOps.TEXT_LIMIT) {}
            assertArrayEquals("hello".toByteArray(), original)
            val backup = ops.saveText(path, original, "updated") {}
            assertEquals("updated", root.resolve(path.removePrefix("/")).readText())
            assertEquals("hello", root.resolve(backup.removePrefix("/")).readText())
            assertTrue(runCatching { ops.saveText(path, original, "stale edit") {} }.isFailure)

            client.useConnection { sftp ->
                val partial = "/destination/resume.part"
                sftp.put(partial, ChannelSftp.OVERWRITE).use { it.write("abc".toByteArray()) }
                sftp.get(partial).use { workspacePrefix(it, "abcdef".byteInputStream(), 3, {}) }
                sftp.put(partial, ChannelSftp.APPEND).use { it.write("def".toByteArray()) }
                assertEquals(6L, sftp.stat(partial).size)
                val tail = ByteArrayOutputStream()
                sftp.get(partial, null, 3L).use { workspaceCopy(it, tail, {}) }
                assertEquals("def", tail.toString("UTF-8"))
            }

            val payload = ByteArray(8 * 1024 * 1024).also { java.util.Random(42).nextBytes(it) }
            client.useConnection(payload.size.toLong()) { sftp ->
                assertEquals(workspaceBulkRequests(payload.size.toLong(), Runtime.getRuntime().maxMemory()), sftp.bulkRequests)
                val path = "/destination/large-roundtrip.bin"
                sftp.put(path, ChannelSftp.OVERWRITE).use { out ->
                    payload.inputStream().use { workspaceCopy(it, out, {}) }
                }
                val received = ByteArrayOutputStream()
                sftp.get(path).use { workspaceCopy(it, received, {}) }
                assertArrayEquals(payload, received.toByteArray())
            }

            root.resolve("projects/empty").mkdir()
            val zipArchive = tmp.resolve("projects.zip")
            ops.archive("/", "projects", WorkspaceArchiveFormat.ZIP, zipArchive, {})
            java.util.zip.ZipFile(zipArchive).use { zip ->
                assertTrue(zip.getEntry("projects/empty/").isDirectory)
                assertEquals("updated", zip.getInputStream(zip.getEntry("projects/nested/sample.txt")).bufferedReader().use { it.readText() })
            }
            val sevenArchive = tmp.resolve("projects.7z")
            ops.archive("/", "projects", WorkspaceArchiveFormat.SEVEN_Z, sevenArchive, {})
            org.apache.commons.compress.archivers.sevenz.SevenZFile(sevenArchive).use { seven ->
                var found = false
                var empty = false
                while (true) {
                    val entry = seven.nextEntry ?: break
                    if (entry.name == "projects/empty") empty = entry.isDirectory
                    if (entry.name == "projects/nested/sample.txt") {
                        val bytes = ByteArray(7)
                        var count = 0
                        while (count < bytes.size) {
                            val n = seven.read(bytes, count, bytes.size - count)
                            assertTrue(n > 0)
                            count += n
                        }
                        assertEquals("updated", bytes.decodeToString())
                        found = true
                    }
                }
                assertTrue(found && empty)
            }
            ops.copy("/", listOf("projects"), "/destination", tmp) {}
            assertEquals("updated", root.resolve("destination/projects/nested/sample.txt").readText())
            assertTrue(runCatching { ops.copy("/", listOf("projects"), "/destination", tmp) {} }.isFailure)
            ops.move("/destination/projects/nested", listOf("sample.txt"), "/destination") {}
            assertEquals("updated", root.resolve("destination/sample.txt").readText())
            val plan = ops.inspect("/destination", listOf("projects")) {}
            assertTrue(plan.any { it.folder })
            ops.deleteConfirmed("/destination", listOf("projects"), plan) {}
            assertFalse(root.resolve("destination/projects").exists())
            assertTrue(root.resolve("projects/nested/sample.txt").exists())
        } finally {
            runCatching { server.stop(true) }
            tmp.deleteRecursively()
        }
    }
}
