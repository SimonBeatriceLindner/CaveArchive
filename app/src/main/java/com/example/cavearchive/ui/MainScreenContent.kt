package com.cavearchive.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cavearchive.app.ActiveDialog
import com.cavearchive.app.ArchiveConfig
import com.cavearchive.app.LogMessage
import com.cavearchive.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreenContent(
    logs: List<LogMessage>,
    selectedFolderUri: Uri?,
    selectedArchive: ArchiveConfig?,
    isDbFound: Boolean,
    activeDialog: ActiveDialog?,
    appVersion: String,
    isSignedIn: Boolean,

    isDownloading: Boolean,
    isDownloadStopping: Boolean,
    wipeAllData: Boolean,
    archiveToWipe: ArchiveConfig?,
    archives: List<ArchiveConfig>,
    showMenu: Boolean,

    onShowMenuChange: (Boolean) -> Unit,
    onActiveDialogChange: (ActiveDialog?) -> Unit,
    onWipeAllDataChange: (Boolean) -> Unit,
    onArchiveToWipeChange: (ArchiveConfig?) -> Unit,
    onSelectedArchiveChange: (ArchiveConfig) -> Unit,

    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onStartDownload: () -> Unit,
    onSaveArchives: (List<ArchiveConfig>) -> Unit,
    onWipeData: () -> Unit,
    onStopDownload: () -> Unit,
    onClearLogs: () -> Unit,
    onCopyLogs: () -> Unit,
    onFolderRequest: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSetDontShowOneDriveNotice: (Boolean) -> Unit,
    onAddLog: (String, Color) -> Unit,
    context: Context,
    scope: CoroutineScope
) {
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) listState.animateScrollToItem(logs.size - 1)
    }

    if (activeDialog == ActiveDialog.Info) {
        AlertDialog(
            onDismissRequest = { onActiveDialogChange(null) },
            title = { Text(stringResource(R.string.app_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.info_developer))
                    Text(stringResource(R.string.info_version, appVersion))
                    Text(stringResource(R.string.info_email))
                    Text(
                        text = "simon.beatrice.lindner@gmail.com",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onOpenUrl("mailto:simon.beatrice.lindner@gmail.com") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onActiveDialogChange(null) }) { Text(stringResource(R.string.btn_ok)) }
            }
        )
    }

    if (activeDialog == ActiveDialog.Wipe) {
        AlertDialog(
            onDismissRequest = { onActiveDialogChange(null) },
            title = { Text(stringResource(R.string.wipe_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.wipe_confirmation))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = wipeAllData, onCheckedChange = { onWipeAllDataChange(it) })
                        Text(stringResource(R.string.wipe_all_data), modifier = Modifier.clickable { onWipeAllDataChange(!wipeAllData) })
                    }

                    if (!wipeAllData) {
                        var expanded by remember { mutableStateOf(false) }
                        Text(stringResource(R.string.wipe_select_archive), style = MaterialTheme.typography.labelLarge)
                        Box {
                            Button(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(archiveToWipe?.name ?: stringResource(R.string.select_archive), maxLines = 1, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                archives.forEach { arch ->
                                    DropdownMenuItem(text = { Text(arch.name) }, onClick = {
                                        onArchiveToWipeChange(arch)
                                        expanded = false
                                    })
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.wipe_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onWipeData() }
                ) { Text(stringResource(R.string.btn_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { onActiveDialogChange(null) }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    if (activeDialog == ActiveDialog.ManageArchives) {
        ManageArchivesDialog(
            initialArchives = archives,
            currentFolderUri = selectedFolderUri,
            isDbFound = isDbFound,
            isSignedIn = isSignedIn,
            onLogin = { onLogin() },
            onLogout = { onLogout() },
            onFolderRequest = { onFolderRequest() },
            onDismiss = { onActiveDialogChange(null) },
            onSave = { newList ->
                onSaveArchives(newList)
            },
            onAddLog = { t, c -> onAddLog(t, c) },
            context = context
        )
    }

    if (activeDialog == ActiveDialog.Upload) {
        UploadDialog(
            context = context,
            localFolderUri = selectedFolderUri,
            selectedArchive = selectedArchive,
            onDismiss = { onActiveDialogChange(null) },
            onLog = { t, c -> onAddLog(t, c) },
            externalScope = scope
        )
    }

    if (activeDialog == ActiveDialog.OneDriveNotice) {
        OneDriveNoticeDialog(
            onDismiss = { dontShowAgain ->
                if (dontShowAgain) {
                    onSetDontShowOneDriveNotice(true)
                }
                onActiveDialogChange(null)
            }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_title),
                        style = MaterialTheme.typography.headlineLarge,
                        fontSize = 32.sp
                    )
                },
                actions = {
                    IconButton(onClick = { onShowMenuChange(true) }) {
                        Icon(Icons.Default.MoreVert, contentDescription = null)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { onShowMenuChange(false) }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_wipe_data)) },
                            onClick = { onShowMenuChange(false); onActiveDialogChange(ActiveDialog.Wipe) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_site)) },
                            onClick = {
                                onShowMenuChange(false)
                                onOpenUrl("http://www.cavearchive.it/")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_info)) },
                            onClick = { onShowMenuChange(false); onActiveDialogChange(ActiveDialog.Info) }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.main_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))

                if (isDownloading) {
                    CircularProgressIndicator()
                    val status = if (isDownloadStopping) stringResource(R.string.status_stopping) else stringResource(R.string.status_downloading)
                    Text(status, modifier = Modifier.padding(top = 8.dp))
                    if (!isDownloadStopping) {
                        Button(
                            onClick = {
                                onStopDownload()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.padding(top = 8.dp)
                        ) { Text(stringResource(R.string.btn_stop_download)) }
                    }
                }
            }

            Box(modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black, RoundedCornerShape(8.dp))
                .padding(8.dp)) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(logs) { log ->
                        Text("[${log.time}] ${log.text}", color = log.color, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    }
                }
                Column(
                    modifier = Modifier.align(Alignment.BottomEnd),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    IconButton(
                        onClick = { onCopyLogs() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.desc_copy_console),
                            tint = Color.Gray.copy(alpha = 0.7f)
                        )
                    }
                    IconButton(
                        onClick = { onClearLogs() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatPaint,
                            contentDescription = stringResource(R.string.desc_clear_console),
                            tint = Color.Gray.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.label_configuration), style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        var expanded by remember { mutableStateOf(false) }
                        Box(modifier = Modifier.weight(1f)) {
                            Button(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = selectedArchive?.name ?: stringResource(R.string.select_archive),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Start,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = null
                                    )
                                }
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                archives.forEach { arch ->
                                    DropdownMenuItem(text = { Text(arch.name) }, onClick = {
                                        onSelectedArchiveChange(arch)
                                        expanded = false
                                    })
                                }
                            }
                        }
                        IconButton(onClick = { onActiveDialogChange(ActiveDialog.ManageArchives) }) {
                            Icon(Icons.Default.Settings, contentDescription = null)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.label_folder, selectedFolderUri?.let { getDisplayName(it) } ?: stringResource(R.string.folder_not_selected)),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onActiveDialogChange(ActiveDialog.Upload) },
                            enabled = isSignedIn,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.menu_upload),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Button(
                            onClick = { onStartDownload() },
                            enabled = isDbFound && selectedArchive != null && selectedArchive.url.isNotBlank() && !isDownloading,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.btn_download),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
