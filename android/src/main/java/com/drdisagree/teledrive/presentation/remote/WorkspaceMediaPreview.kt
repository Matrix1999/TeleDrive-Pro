package com.drdisagree.teledrive.presentation.remote

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Read-only native previews of a bounded, explicitly requested local cache copy. */
@Composable
internal fun WorkspaceMediaPreview(file: File) {
    if (file.extension == "pdf") {
        var page by remember(file) { mutableIntStateOf(0) }
        var pages by remember(file) { mutableIntStateOf(1) }
        var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
        var error by remember(file) { mutableStateOf(false) }
        LaunchedEffect(file, page) {
            error = false
            try {
                val result = withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            renderer.openPage(page).use { pdf ->
                                val scale = minOf(2f, 1600f / maxOf(pdf.width, pdf.height))
                                val image = Bitmap.createBitmap((pdf.width * scale).toInt().coerceAtLeast(1),
                                    (pdf.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                image.eraseColor(android.graphics.Color.WHITE)
                                pdf.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                image to renderer.pageCount
                            }
                        }
                    }
                }
                bitmap = result.first
                pages = result.second
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = true }
        }
        Column {
            if (error) Text("This PDF could not be previewed. Download it to open separately.")
            else bitmap?.let { Image(it.asImageBitmap(), "PDF page", modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) }
                ?: CircularProgressIndicator()
            Row {
                TextButton(enabled = page > 0, onClick = { page-- }) { Text("Previous") }
                Text("${page + 1}/$pages", modifier = Modifier.padding(12.dp))
                TextButton(enabled = page + 1 < pages, onClick = { page++ }) { Text("Next") }
            }
        }
    } else {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val view = remember(file) { VideoView(context) }
        var ready by remember(file) { mutableStateOf(false) }
        var failed by remember(file) { mutableStateOf(false) }
        DisposableEffect(file, view, lifecycle) {
            val controller = MediaController(context)
            view.setMediaController(controller)
            controller.setAnchorView(view)
            view.setOnPreparedListener { ready = true }
            view.setOnErrorListener { _, _, _ -> failed = true; true }
            view.setVideoURI(Uri.fromFile(file))
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) view.pause()
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer); controller.hide(); view.stopPlayback() }
        }
        Column {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().height(220.dp))
            if (failed) Text("This media format is not supported by the device.")
            else Row {
                TextButton(enabled = ready, onClick = { view.start() }) { Text("Play") }
                TextButton(enabled = ready, onClick = { view.pause() }) { Text("Pause") }
            }
        }
    }
}
