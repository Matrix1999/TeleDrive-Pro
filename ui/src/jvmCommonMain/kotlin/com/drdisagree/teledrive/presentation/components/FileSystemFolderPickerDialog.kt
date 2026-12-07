package com.drdisagree.teledrive.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.common_create
import com.drdisagree.teledrive.resources.common_folder_name
import com.drdisagree.teledrive.resources.common_no_subfolders
import com.drdisagree.teledrive.resources.common_one_level
import com.drdisagree.teledrive.resources.files_new_folder
import com.drdisagree.teledrive.resources.picker_folder_create_failed
import com.drdisagree.teledrive.resources.picker_folder_unreadable
import com.drdisagree.teledrive.resources.picker_folder_unreadable_hint
import com.drdisagree.teledrive.resources.picker_internal_storage
import com.drdisagree.teledrive.resources.picker_select_this_folder
import com.drdisagree.teledrive.resources.picker_title_select_folder
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import androidx.compose.runtime.rememberUpdatedState
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FileSystemFolderPickerDialog(
    rootPath: String,
    listSubfolders: suspend (String) -> FolderListResult,
    createSubfolder: (suspend (parentPath: String, name: String) -> Boolean)? = null,
    onRequestAccess: (() -> Unit)? = null,
    onConfirmMultiple: ((List<String>) -> Unit)? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val multiple = onConfirmMultiple != null
    var currentPath by remember { mutableStateOf(rootPath) }
    var query by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var indexed by remember { mutableStateOf<List<LocalFolderItem>?>(null) }
    var skipped by remember { mutableStateOf(false) }
    var revision by remember { mutableStateOf(0) }
    val latestList by rememberUpdatedState(listSubfolders)
    val global = showAll || query.isNotBlank()
    LaunchedEffect(global, revision, rootPath) {
        if (global && indexed == null) {
            val result = withContext(Dispatchers.IO) {
                val pending = ArrayDeque<String>()
                val seen = hashSetOf<String>()
                val found = arrayListOf<LocalFolderItem>()
                var inaccessible = false
                val root = File(rootPath).canonicalFile
                pending.add(rootPath)
                while (pending.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val path = pending.removeFirst()
                    val canonical = runCatching { File(path).canonicalFile }.getOrNull() ?: continue
                    if (canonical != root && !canonical.path.startsWith(root.path + File.separator)) continue
                    if (!seen.add(canonical.path)) continue
                    when (val listing = latestList(path)) {
                        is FolderListResult.Success -> listing.items.forEach { item ->
                            val target = runCatching { File(item.path).canonicalFile }.getOrNull()
                            if (target != null && target.path.startsWith(root.path + File.separator) &&
                                target.path == canonical.path + File.separator + item.name) {
                                found.add(item)
                                pending.add(item.path)
                            }
                        }
                        FolderListResult.Unreadable -> inaccessible = true
                    }
                }
                found.sortedWith(compareBy<LocalFolderItem> { it.name.lowercase() }.thenBy { it.path }) to inaccessible
            }
            indexed = result.first
            skipped = result.second
        }
    }
    fun navigate(path: String) {
        currentPath = path
        query = ""
        showAll = false
    }
    fun toggle(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }
    var resultState by remember {
        mutableStateOf<FolderListResult>(
            FolderListResult.Success(
                emptyList()
            )
        )
    }
    var loading by remember { mutableStateOf(true) }
    var naming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(currentPath, revision) {
        loading = true
        resultState = latestList(currentPath)
        loading = false
    }

    val parentPath = remember(currentPath, rootPath) {
        val trimmed = currentPath.trimEnd('/')
        val rootTrimmed = rootPath.trimEnd('/')
        if (trimmed.isEmpty() || trimmed == rootTrimmed) null
        else {
            val idx = trimmed.lastIndexOf('/')
            if (idx <= 0) "/" else trimmed.substring(0, idx)
        }
    }

    val quickChips = remember(rootPath) {
        val base = rootPath.trimEnd('/')
        val candidates = listOf(
            QuickFolderChip(label = "", path = base, isHome = true),
            QuickFolderChip(label = "Download", path = "$base/Download"),
            QuickFolderChip(label = "Documents", path = "$base/Documents"),
            QuickFolderChip(label = "DCIM", path = "$base/DCIM"),
            QuickFolderChip(label = "Pictures", path = "$base/Pictures")
        )
        candidates.filter { it.isHome || File(it.path).exists() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().backspaceUp(parentPath?.let { path -> { navigate(path) } }),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (parentPath != null) {
                    IconButton(onClick = { navigate(parentPath) }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_one_level)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    if (multiple) "Select folders" else stringResource(Res.string.picker_title_select_folder),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f)
                )
                if (createSubfolder != null && !global && !loading && resultState is FolderListResult.Success) {
                    IconButton(onClick = { naming = true }) {
                        Icon(
                            Icons.Filled.CreateNewFolder,
                            contentDescription = stringResource(Res.string.files_new_folder)
                        )
                    }
                }
            }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.weight(1f)) {
                    if (quickChips.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickChips.forEach { chip ->
                                FilterChip(
                                    selected = !global && currentPath == chip.path,
                                    onClick = { navigate(chip.path) },
                                    label = {
                                        Text(
                                            if (chip.isHome) stringResource(Res.string.picker_internal_storage)
                                            else chip.label
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (chip.isHome) Icons.Filled.Home else if (chip.label == "Download") Icons.Filled.SystemUpdateAlt else Icons.Filled.Folder,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    Text(
                        text = if (global) "All accessible folders" else currentPath,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        label = { Text("Search all folders") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().dpadExit()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(showAll, { showAll = !showAll }, label = { Text("All folders") })
                        TextButton(onClick = { indexed = null; revision++ }) { Text("Refresh") }
                    }
                    val visibleResult = if (global) FolderListResult.Success(indexed.orEmpty().filter {
                        val q = query.trim()
                        it.name.contains(q, ignoreCase = true) ||
                            it.path.removePrefix(rootPath).contains(q, ignoreCase = true)
                    }) else resultState
                    val visibleItems = (visibleResult as? FolderListResult.Success)?.items.orEmpty()
                    val allSelected = visibleItems.isNotEmpty() && visibleItems.all { it.path in selected }
                    if (multiple) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${selected.size} selected", modifier = Modifier.weight(1f))
                            TextButton(enabled = visibleItems.isNotEmpty() && (!global || indexed != null) && !loading,
                                onClick = {
                                    val paths = visibleItems.map { it.path }.toSet()
                                    selected = if (allSelected) selected - paths else selected + paths
                                }) { Text(if (allSelected) "Deselect all" else "Select all") }
                        }
                        if (selected.isNotEmpty() && global) TextButton(onClick = { selected = emptySet() }) { Text("Clear selection") }
                    }
                    if (global && indexed == null) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text("Scanning accessible folders…")
                    }
                    if (global && skipped) Text("Some protected folders could not be read.")
                    when (val res = visibleResult) {
                        is FolderListResult.Unreadable -> {
                            Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = stringResource(Res.string.picker_folder_unreadable),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(Res.string.picker_folder_unreadable_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        is FolderListResult.Success -> {
                            val subfolders = res.items
                            if (subfolders.isEmpty() && !loading && (!global || indexed != null)) {
                                Text(
                                    text = stringResource(Res.string.common_no_subfolders),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(vertical = 16.dp)
                                )
                            } else {
                                val listState = remember(currentPath, global, query) { LazyListState() }
                                val keyboard = rememberKeyboardCollection(listState)
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.keyboardCollection(keyboard, subfolders.size)
                                    ) {
                                        itemsIndexed(subfolders, key = { _, it -> it.path }) { index, item ->
                                            Row(
                                                modifier = Modifier
                                                    .keyboardCollectionItem(keyboard, index)
                                                    .fillMaxWidth()
                                                    .clickable(role = Role.Button) {
                                                        navigate(item.path)
                                                    }
                                                    .padding(vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (multiple) Checkbox(
                                                    checked = item.path in selected,
                                                    onCheckedChange = { toggle(item.path) }
                                                )
                                                Icon(
                                                    imageVector = Icons.Filled.Folder,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(item.name, style = MaterialTheme.typography.bodyLarge,
                                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    if (global) Text(item.path.removePrefix(rootPath),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                    ScrollEdgeFade(
                                        visible = listState.canScrollBackward,
                                        top = true,
                                        modifier = Modifier.align(Alignment.TopCenter)
                                    )
                                    ScrollEdgeFade(
                                        visible = listState.canScrollForward,
                                        top = false,
                                        modifier = Modifier.align(Alignment.BottomCenter)
                                    )
                                }
                            }
                        }
                    }

                    if (onRequestAccess != null && (resultState is FolderListResult.Unreadable || (global && skipped))) {
                        TextButton(onClick = onRequestAccess) { Text("Manage storage access") }
                    }
                    if (multiple && !global && resultState is FolderListResult.Success && !loading) {
                        TextButton(onClick = { toggle(currentPath) }) {
                            Text(if (currentPath in selected) "Deselect this folder" else "Add this folder")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onDismiss) { Text(stringResource(Res.string.common_cancel)) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (multiple) onConfirmMultiple?.invoke(selected.toList().sorted())
                            else onConfirm(currentPath)
                        },
                        enabled = if (multiple) selected.isNotEmpty() else !loading && resultState is FolderListResult.Success && !global
                    ) {
                        Text(if (multiple) "Select ${selected.size} folders" else stringResource(Res.string.picker_select_this_folder))
                    }
                }
            }
        }
    }

    if (naming && createSubfolder != null) {
        var name by remember { mutableStateOf("") }
        var createError by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text(stringResource(Res.string.files_new_folder)) },
            text = {
                FocusRingHost {
                    Column {
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                createError = false
                            },
                            label = { Text(stringResource(Res.string.common_folder_name)) },
                            isError = createError,
                            supportingText = if (createError) {
                                { Text(stringResource(Res.string.picker_folder_create_failed)) }
                            } else null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().dpadExit()
                        )
                    }
                }
            },
            confirmButton = {
                FocusRingHost {
                    Button(
                        onClick = {
                            scope.launch {
                                val ok = createSubfolder(currentPath, name.trim())
                                if (ok) {
                                    indexed = null
                                    revision++
                                    naming = false
                                } else {
                                    createError = true
                                }
                            }
                        },
                        enabled = name.isNotBlank(),
                        shapes = ButtonDefaults.shapes()
                    ) { Text(stringResource(Res.string.common_create)) }
                }
            },
            dismissButton = {
                FocusRingHost {
                    OutlinedButton(
                        onClick = { naming = false },
                        shapes = ButtonDefaults.shapes()
                    ) { Text(stringResource(Res.string.common_cancel)) }
                }
            }
        )
    }
}

@Composable
private fun ScrollEdgeFade(
    visible: Boolean,
    top: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val container = MaterialTheme.colorScheme.surfaceContainerHigh
        val colors = if (top) {
            listOf(container, Color.Transparent)
        } else {
            listOf(Color.Transparent, container)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(Brush.verticalGradient(colors))
        )
    }
}
