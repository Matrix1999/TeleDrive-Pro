package com.drdisagree.teledrive.core.files

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NamedUploadTest {
    @Test fun usesRequestedNameWithoutRenamingSource() = runBlocking {
        val root=Files.createTempDirectory("upload-test").toFile()
        try {
            val source=File(root,"internal-id.bin").apply { writeText("test contents") }
            var sent: File?=null
            val result=namedUpload(source.absolutePath,"Family photo.png",root) { path ->
                sent=File(path)
                assertEquals("Family photo.png",sent!!.name)
                flowOf(sent!!.readText())
            }.single()
            assertEquals("test contents",result)
            assertTrue(source.isFile)
            assertFalse(sent!!.exists())
        } finally { root.deleteRecursively() }
    }
    @Test fun alreadyCorrectNamesUseOriginalPath() = runBlocking {
        val root=Files.createTempDirectory("upload-test").toFile()
        try {
            val source=File(root,"original.txt").apply { writeText("content") }
            assertEquals(source.absolutePath,namedUpload(source.absolutePath,source.name,root) { flowOf(it) }.single())
            assertTrue(source.isFile)
        } finally { root.deleteRecursively() }
    }
}
