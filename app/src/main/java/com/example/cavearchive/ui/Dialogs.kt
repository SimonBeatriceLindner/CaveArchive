package com.cavearchive.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.cavearchive.app.*
import com.cavearchive.app.R
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class UploadDialogJunctionError(
    val firstStation: Boolean = false,
    val survey: Boolean = false,
    val secondStation: Boolean = false
)

class MutableJunctionEntry {
    var id: String by mutableStateOf(UUID.randomUUID().toString())
    var firstStation: String by mutableStateOf("")
    var firstStationSearch: String by mutableStateOf("")
    var selectedSurvey: SurveyInfo? by mutableStateOf(null)
    var secondStation: String by mutableStateOf("")
    var secondStationSearch: String by mutableStateOf("")
    var secondSurveyStations: List<String> by mutableStateOf(emptyList())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageArchivesDialog(
    initialArchives: List<ArchiveConfig>,
    currentFolderUri: Uri?,
    isDbFound: Boolean,
    isSignedIn: Boolean,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onFolderRequest: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (List<ArchiveConfig>) -> Unit,
    onAddLog: (String, Color) -> Unit,
    context: Context
) {
    val scope = rememberCoroutineScope()
    var list by remember(initialArchives) { mutableStateOf(initialArchives) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingArchive by remember { mutableStateOf<ArchiveConfig?>(null) }
    var showQrDisplayDialog by remember { mutableStateOf(false) }
    var qrArchiveToShow by remember { mutableStateOf<ArchiveConfig?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Section 1: Storage Folder
                Text(stringResource(R.string.label_storage_folder), style = MaterialTheme.typography.labelLarge)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = currentFolderUri?.let { getDisplayName(it) } ?: stringResource(R.string.folder_not_selected),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onFolderRequest, shape = RoundedCornerShape(8.dp)) {
                            Text(stringResource(R.string.btn_change))
                        }
                    }
                }

                HorizontalDivider()

                // Section 2: Shared OneDrive Account Login
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Shared OneDrive Account", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = if (isSignedIn) "Connected" else "Not connected",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSignedIn) Color.Green else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isSignedIn) {
                        OutlinedButton(
                            onClick = onLogout,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(stringResource(R.string.menu_logout))
                        }
                    } else {
                        Button(onClick = onLogin, shape = RoundedCornerShape(8.dp)) {
                            Text("Login")
                        }
                    }
                }

                HorizontalDivider()

                // Section 3: Archives List
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.label_drive_archives), style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { editingArchive = null; showAddDialog = true }, enabled = isDbFound) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.btn_add_archive))
                    }
                }

                if (!isDbFound) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFFFFF3CD),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFEEBA))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFF856404),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.notice_select_folder_first),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF856404)
                            )
                        }
                    }
                }

                val archivesLazyListState = rememberLazyListState()
                LazyColumn(
                    state = archivesLazyListState,
                    modifier = Modifier
                        .heightIn(max = 200.dp)
                        .padding(end = 6.dp)
                        .drawVerticalScrollbar(archivesLazyListState)
                ) {
                    items(list.size) { i ->
                        val arch = list[i]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = arch.name,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = arch.repositoryType.name,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (arch.isAutoDownload) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                        ) {
                                            Text(
                                                text = "AUTO-DOWNLOAD",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (arch.isLightMode) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = Color(0xFFFFF3CD)
                                        ) {
                                            Text(
                                                text = "LIGHT MODE",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF856404),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Row {
                                IconButton(onClick = {
                                    qrArchiveToShow = arch
                                    showQrDisplayDialog = true
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.QrCode,
                                        contentDescription = "Mostra QR Code",
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                IconButton(onClick = { editingArchive = arch; showAddDialog = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit Archive",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_ok)) }
        }
    )

    if (showAddDialog) {
        ArchiveEditorDialog(
            editingArchive = editingArchive,
            onDismiss = { showAddDialog = false },
            onSave = { newArch ->
                val updated = list.toMutableList()
                if (editingArchive != null) {
                    val idx = updated.indexOf(editingArchive)
                    if (idx >= 0) updated[idx] = newArch
                } else {
                    updated.add(newArch)
                }
                list = updated
                onSave(updated)
                showAddDialog = false
            },
            onDelete = { archToDelete ->
                if (archToDelete.id > 0 && currentFolderUri != null) {
                    scope.launch {
                        val (success, msg) = wipeManagedData(
                            context = context,
                            localFolderUri = currentFolderUri,
                            archiveId = archToDelete.id,
                            onLog = { text, color -> onAddLog(text, color) }
                        )
                        if (success) {
                            val updatedList = list.filter { it.id != archToDelete.id }
                            list = updatedList
                            onSave(updatedList)
                        } else {
                            onAddLog("Errore durante il wipe dell'archivio: $msg", Color.Red)
                        }
                    }
                } else {
                    val updatedList = list.filter { it != archToDelete }
                    list = updatedList
                    onSave(updatedList)
                }
                showAddDialog = false
            },
            onShowQr = {
                qrArchiveToShow = editingArchive
                showQrDisplayDialog = true
            }
        )
    }

    if (showQrDisplayDialog && qrArchiveToShow != null) {
        ArchiveQrCodeDialog(
            archive = qrArchiveToShow!!,
            context = context,
            onDismiss = {
                showQrDisplayDialog = false
                qrArchiveToShow = null
            }
        )
    }
}

@Composable
fun ArchiveEditorDialog(
    editingArchive: ArchiveConfig?,
    onDismiss: () -> Unit,
    onSave: (ArchiveConfig) -> Unit,
    onDelete: ((ArchiveConfig) -> Unit)? = null,
    onShowQr: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(editingArchive?.name ?: "") }
    var url by remember { mutableStateOf(editingArchive?.url ?: "") }
    var isAutoDownload by remember { mutableStateOf(editingArchive?.isAutoDownload ?: false) }
    var isLightMode by remember { mutableStateOf(editingArchive?.isLightMode ?: false) }
    var repositoryType by remember { mutableStateOf(editingArchive?.repositoryType ?: RepositoryType.ONEDRIVE) }
    var ftpUsername by remember { mutableStateOf(editingArchive?.ftpUsername ?: "") }
    var ftpPassword by remember { mutableStateOf(editingArchive?.ftpPassword ?: "") }

    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.contents != null) {
            val scannedText = result.contents
            try {
                val json = JSONObject(scannedText)
                if (json.has("n")) name = json.getString("n")
                if (json.has("u")) url = json.getString("u")
                if (json.has("t")) {
                    try {
                        repositoryType = RepositoryType.valueOf(json.getString("t"))
                    } catch (_: Exception) {}
                }
                if (json.has("f_u")) ftpUsername = json.getString("f_u")
                if (json.has("f_p")) ftpPassword = json.getString("f_p")
                if (json.has("l")) isLightMode = json.getBoolean("l")
            } catch (_: Exception) {
                if (scannedText.startsWith("http://") || scannedText.startsWith("https://") || scannedText.startsWith("ftp://")) {
                    url = scannedText
                    if (scannedText.startsWith("ftp://")) {
                        repositoryType = RepositoryType.FTP
                    }
                } else {
                    name = scannedText
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (editingArchive != null) stringResource(R.string.dialog_edit_archive) else stringResource(R.string.dialog_new_archive))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (editingArchive != null && onShowQr != null) {
                        IconButton(onClick = onShowQr) {
                            Icon(
                                imageVector = Icons.Default.QrCode,
                                contentDescription = "Show QR Code",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    if (editingArchive == null) {
                        IconButton(
                            onClick = {
                                val options = ScanOptions()
                                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    .setPrompt("Scan Archive QR Code")
                                    .setBeepEnabled(true)
                                    .setOrientationLocked(true)
                                qrScanLauncher.launch(options)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = "Scan QR Code",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.label_name)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)

                Text("Repository Type", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = repositoryType == RepositoryType.ONEDRIVE, onClick = { repositoryType = RepositoryType.ONEDRIVE }, label = { Text("OneDrive") })
                    FilterChip(selected = repositoryType == RepositoryType.FTP, onClick = { repositoryType = RepositoryType.FTP }, label = { Text("FTP") })
                }

                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text(if (repositoryType == RepositoryType.ONEDRIVE) stringResource(R.string.label_drive_url) else "FTP Server Host / Path") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

                if (repositoryType == RepositoryType.FTP) {
                    var isPasswordVisible by remember { mutableStateOf(false) }
                    Text("FTP Account Credentials", style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(value = ftpUsername, onValueChange = { ftpUsername = it }, label = { Text("FTP Username") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(
                        value = ftpPassword,
                        onValueChange = { ftpPassword = it },
                        label = { Text("FTP Password") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = if (isPasswordVisible) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                Icon(
                                    imageVector = if (isPasswordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (isPasswordVisible) "Hide password" else "Show password"
                                )
                            }
                        }
                    )
                } else {
                    Text("OneDrive archives use the shared Microsoft account saved in main settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isAutoDownload, onCheckedChange = { isAutoDownload = it })
                    Column(modifier = Modifier.clickable { isAutoDownload = !isAutoDownload }) {
                        Text("Auto Download")
                        Text(
                            "One download every 30 minutes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isLightMode, onCheckedChange = { isLightMode = it })
                    Column(modifier = Modifier.clickable { isLightMode = !isLightMode }) {
                        Text("Lightweight Mode")
                        Text(
                            "Excludes photos, audio, 2D drawings and splays.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (editingArchive != null && onDelete != null) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Delete Archive", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                            Text("Press and hold 5s to delete", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HoldToDeleteTrashButton {
                            onDelete(editingArchive)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(ArchiveConfig(
                        id = editingArchive?.id ?: 0,
                        name = name,
                        url = url,
                        isAutoDownload = isAutoDownload,
                        repositoryType = repositoryType,
                        ftpUsername = ftpUsername,
                        ftpPassword = ftpPassword,
                        isLightMode = isLightMode
                    ))
                },
                enabled = name.isNotBlank() && url.isNotBlank()
            ) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}

@Composable
fun ArchiveQrCodeDialog(
    archive: ArchiveConfig,
    context: Context,
    onDismiss: () -> Unit
) {
    val qrCodeBitmap = remember(archive) {
        generateQrCode(archive)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share Archive") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Scan this QR code from another device to import configuration.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )

                if (qrCodeBitmap != null) {
                    Image(
                        bitmap = qrCodeBitmap.asImageBitmap(),
                        contentDescription = "QR Code",
                        modifier = Modifier.size(200.dp)
                    )
                } else {
                    Text("Error generating QR Code", color = MaterialTheme.colorScheme.error)
                }

                Text(
                    text = archive.name,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.btn_ok))
            }
        },
        dismissButton = {
            if (qrCodeBitmap != null) {
                OutlinedButton(
                    onClick = { shareQrCodeImage(context, qrCodeBitmap, archive.name) }
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share")
                }
            }
        }
    )
}

fun generateQrCode(archive: ArchiveConfig): Bitmap? {
    try {
        val json = JSONObject().apply {
            put("v", 1)
            put("n", archive.name)
            put("u", archive.url)
            put("t", archive.repositoryType.name)
            if (archive.repositoryType == RepositoryType.FTP) {
                put("f_u", archive.ftpUsername)
            }
            if (archive.isLightMode) put("l", true)
        }

        val content = json.toString()
        val writer = com.google.zxing.qrcode.QRCodeWriter()
        val bitMatrix = writer.encode(content, com.google.zxing.BarcodeFormat.QR_CODE, 512, 512)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap.setPixel(x, y, if (bitMatrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
        }
        return bitmap
    } catch (e: Exception) {
        e.printStackTrace()
        return null
    }
}

@Composable
fun HoldToDeleteTrashButton(
    holdDurationMs: Long = 5000L,
    onDeleteConfirmed: () -> Unit
) {
    var progress by remember { mutableFloatStateOf(0f) }
    var isPressed by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            val startTime = System.currentTimeMillis()
            while (isPressed && progress < 1f) {
                val elapsed = System.currentTimeMillis() - startTime
                progress = (elapsed.toFloat() / holdDurationMs).coerceIn(0f, 1f)
                if (progress >= 1f) {
                    onDeleteConfirmed()
                    break
                }
                delay(16)
            }
        } else {
            progress = 0f
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    }
                )
            }
    ) {
        if (isPressed || progress > 0f) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(44.dp),
                color = Color.Red,
                strokeWidth = 3.5.dp,
                trackColor = Color.Red.copy(alpha = 0.2f)
            )
        }
        Icon(
            imageVector = Icons.Default.Delete,
            contentDescription = "Delete (Hold 5s)",
            tint = Color.Red,
            modifier = Modifier.size(24.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadDialog(
    context: Context,
    localFolderUri: Uri?,
    selectedArchive: ArchiveConfig?,
    onDismiss: () -> Unit,
    onLog: (String, Color) -> Unit,
    externalScope: CoroutineScope
) {
    var uploadType by remember { mutableStateOf("survey") }
    var surveys by remember { mutableStateOf(emptyList<SurveyInfo>()) }
    var selectedSurvey by remember { mutableStateOf<SurveyInfo?>(null) }
    var newName by remember { mutableStateOf("") }
    var hasGeopoint by remember { mutableStateOf(false) }

    var isBranchMode by remember { mutableStateOf(false) }

    var demFileUri by remember { mutableStateOf<Uri?>(null) }
    var demFileName by remember { mutableStateOf("") }

    val junctions = remember { mutableStateListOf<MutableJunctionEntry>() }

    var firstSurveyStations by remember { mutableStateOf(emptyList<String>()) }
    var archiveSurveys by remember { mutableStateOf(emptyList<SurveyInfo>()) }

    var isUploading by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var nameError by remember { mutableStateOf(false) }
    val junctionErrors = remember { mutableStateMapOf<Int, UploadDialogJunctionError>() }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            uri?.let {
                demFileUri = it
                demFileName = getDisplayName(it)
            }
        }
    )

    val availableUploadSurveys = remember(surveys, archiveSurveys) {
        val archiveIds = archiveSurveys.map { it.id }.toSet()
        val archiveNames = archiveSurveys.map { it.name.lowercase() }.toSet()
        surveys.filter { s -> s.id !in archiveIds && s.name.lowercase() !in archiveNames }
    }

    LaunchedEffect(Unit) {
        localFolderUri?.let { uri ->
            surveys = loadSurveysFromDb(context, uri)
        }
    }

    LaunchedEffect(availableUploadSurveys) {
        if (selectedSurvey == null || selectedSurvey !in availableUploadSurveys) {
            selectedSurvey = availableUploadSurveys.firstOrNull()
            selectedSurvey?.let { s -> newName = "${s.name}(CaveArchive)" }
        }
    }

    LaunchedEffect(selectedArchive) {
        localFolderUri?.let { uri ->
            selectedArchive?.let { arch ->
                archiveSurveys = loadArchiveSurveysFromDb(context, uri, arch.id)
            }
        }
    }

    LaunchedEffect(selectedSurvey) {
        localFolderUri?.let { uri ->
            selectedSurvey?.let { s ->
                newName = "${s.name}(CaveArchive)"
                val result = loadStationsAndGeopointFromDb(context, uri, s.id)
                firstSurveyStations = result.stations
                hasGeopoint = result.hasGeopoint
            }
        }
    }

    LaunchedEffect(hasGeopoint, archiveSurveys.size) {
        if (archiveSurveys.isEmpty()) {
            isBranchMode = false
        } else if (!hasGeopoint) {
            isBranchMode = true
        }
    }

    LaunchedEffect(isBranchMode) {
        if (!isBranchMode) {
            junctions.clear()
        } else if (junctions.isEmpty()) {
            junctions.add(MutableJunctionEntry())
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        title = { Text(stringResource(R.string.upload_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        FilterChip(
                            selected = uploadType == "survey",
                            onClick = { uploadType = "survey" },
                            label = { Text(stringResource(R.string.option_upload_survey)) }
                        )
                        FilterChip(
                            selected = uploadType == "dem",
                            onClick = { uploadType = "dem" },
                            label = { Text(stringResource(R.string.option_upload_dem)) }
                        )
                    }
                }

                if (uploadType == "survey") {
                    item {
                        var expanded by remember { mutableStateOf(false) }
                        Text(stringResource(R.string.label_select_survey), style = MaterialTheme.typography.labelMedium)
                        Box {
                            Button(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        selectedSurvey?.name ?: stringResource(R.string.label_select_survey), 
                                        maxLines = 1, 
                                        textAlign = TextAlign.Start,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                if (availableUploadSurveys.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("No new local survey available", color = Color.Gray) },
                                        onClick = { expanded = false }
                                    )
                                } else {
                                    availableUploadSurveys.forEach { survey ->
                                        DropdownMenuItem(
                                            text = { Text(survey.name) },
                                            onClick = {
                                                selectedSurvey = survey
                                                newName = "${survey.name}(CaveArchive)"
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = {
                                newName = it
                                nameError = it.isBlank()
                            },
                            label = { Text(stringResource(R.string.label_new_name)) },
                            modifier = Modifier.fillMaxWidth(),
                            isError = nameError,
                            supportingText = { if (nameError) Text("Name cannot be empty") }
                        )
                        Spacer(Modifier.height(4.dp))
                        if (hasGeopoint) {
                            Text(
                                "✓ Coordinates (geopoints) detected and will be included automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF4CAF50)
                            )
                        } else {
                            Text(
                                "⚠ No coordinates found. You must join this survey to an existing branch.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    item {
                        val canToggleBranch = hasGeopoint && archiveSurveys.isNotEmpty()
                        
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = isBranchMode, 
                                onCheckedChange = { if (canToggleBranch) isBranchMode = it },
                                enabled = canToggleBranch
                            )
                            Text(stringResource(R.string.option_join_branch), modifier = Modifier.clickable { 
                                if (canToggleBranch) isBranchMode = !isBranchMode 
                            })
                        }
                    }

                    if (archiveSurveys.isEmpty()) {
                        item {
                            if (hasGeopoint) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF9C4)), // Light yellow background
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = "Info",
                                            tint = Color(0xFFF57F17) // Darker yellow/orange icon
                                        )
                                        Text(
                                            text = "This archive is new or unsynchronized. Since this survey has coordinates, it will be uploaded as the starting point of the archive.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Black
                                        )
                                    }
                                }
                            } else {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = "Warning",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "This archive is new or unsynchronized. You must upload a survey containing Geopoints first to start the archive.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isBranchMode) {
                        itemsIndexed(junctions) { index, entry ->
                            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text(stringResource(R.string.label_junction_number, index + 1), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                        IconButton(onClick = { junctions.removeAt(index); junctionErrors.remove(index) }, modifier = Modifier.size(24.dp)) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.desc_remove_junction), tint = MaterialTheme.colorScheme.error)
                                        }
                                    }

                                    val err = junctionErrors[index] ?: UploadDialogJunctionError()

                                    StationDropdown(
                                        label = stringResource(R.string.label_first_junction),
                                        stations = firstSurveyStations,
                                        selectedStation = entry.firstStation,
                                        searchQuery = entry.firstStationSearch,
                                        isError = err.firstStation,
                                        onSearchChange = { entry.firstStationSearch = it },
                                        onStationSelected = {
                                            entry.firstStation = it
                                            junctionErrors[index] = (junctionErrors[index] ?: UploadDialogJunctionError()).copy(firstStation = false)
                                        }
                                    )

                                    var surveyExpanded by remember { mutableStateOf(false) }
                                    Box {
                                        OutlinedButton(
                                            onClick = { surveyExpanded = true },
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            shape = RoundedCornerShape(4.dp),
                                            colors = if (err.survey) ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.outlinedButtonColors()
                                        ) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text(entry.selectedSurvey?.name ?: stringResource(R.string.label_survey_to_connect), maxLines = 1)
                                                Icon(Icons.Default.ArrowDropDown, null)
                                            }
                                        }
                                        DropdownMenu(expanded = surveyExpanded, onDismissRequest = { surveyExpanded = false }) {
                                            archiveSurveys.forEach { s ->
                                                DropdownMenuItem(
                                                    text = { Text(s.name) },
                                                    onClick = {
                                                        entry.selectedSurvey = s
                                                        entry.secondStation = ""
                                                        surveyExpanded = false
                                                        junctionErrors[index] = (junctionErrors[index] ?: UploadDialogJunctionError()).copy(survey = false)
                                                        externalScope.launch {
                                                            localFolderUri?.let { uri ->
                                                                entry.secondSurveyStations = loadStationsAndGeopointFromDb(context, uri, s.id).stations
                                                                entry.secondStation = entry.secondSurveyStations.firstOrNull() ?: ""
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    StationDropdown(
                                        label = stringResource(R.string.label_second_junction),
                                        stations = entry.secondSurveyStations,
                                        selectedStation = entry.secondStation,
                                        searchQuery = entry.secondStationSearch,
                                        isError = err.secondStation,
                                        onSearchChange = { entry.secondStationSearch = it },
                                        onStationSelected = {
                                            entry.secondStation = it
                                            junctionErrors[index] = (junctionErrors[index] ?: UploadDialogJunctionError()).copy(secondStation = false)
                                        }
                                    )
                                }
                            }
                        }

                        item {
                            TextButton(onClick = { junctions.add(MutableJunctionEntry()) }) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.btn_add_junction))
                            }
                        }
                    }
                } else if (uploadType == "dem") {
                    item {
                        Button(
                            onClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (demFileUri != null) stringResource(R.string.btn_select_file) else stringResource(R.string.label_select_dem))
                        }
                        if (demFileUri != null) {
                            Text(stringResource(R.string.dem_file_selected, demFileName), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (uploadType == "survey") {
                        val survey = selectedSurvey
                        if (survey != null) {
                            if (newName.isBlank()) {
                                nameError = true
                                externalScope.launch { listState.animateScrollToItem(1) }
                                return@Button
                            }

                            var hasError = false
                            val validatedJunctions = mutableListOf<JunctionData>()

                            if (isBranchMode) {
                                junctions.forEachIndexed { index, j ->
                                    val jErr = UploadDialogJunctionError(
                                        firstStation = j.firstStation.isBlank(),
                                        survey = j.selectedSurvey == null,
                                        secondStation = j.secondStation.isBlank()
                                    )
                                    if (jErr.firstStation || jErr.survey || jErr.secondStation) {
                                        junctionErrors[index] = jErr
                                        hasError = true
                                    } else {
                                        validatedJunctions.add(JunctionData(j.firstStation, j.selectedSurvey!!.name, j.secondStation))
                                    }
                                }
                            }

                            if (hasError) {
                                externalScope.launch {
                                    val firstErrIndex = junctions.indices.firstOrNull { junctionErrors.containsKey(it) }
                                    if (firstErrIndex != null) listState.animateScrollToItem(4 + firstErrIndex)
                                }
                            } else {
                                onDismiss()
                                val junctionsJson = JSONArray().apply {
                                    validatedJunctions.forEach { j ->
                                        put(JSONObject().apply {
                                            put("firstStation", j.firstStation)
                                            put("secondStation", j.secondStation)
                                            put("otherSurveyName", j.otherSurveyName)
                                        })
                                    }
                                }

                                val uploadWorkRequest = OneTimeWorkRequestBuilder<UploadWorker>()
                                    .setConstraints(
                                        Constraints.Builder()
                                            .setRequiredNetworkType(NetworkType.CONNECTED)
                                            .build()
                                    )
                                    .setInputData(
                                        workDataOf(
                                            UploadWorker.KEY_ARCHIVE_ID to selectedArchive!!.id,
                                            UploadWorker.KEY_ARCHIVE_NAME to selectedArchive.name,
                                            UploadWorker.KEY_ARCHIVE_URL to selectedArchive.url,
                                            UploadWorker.KEY_REPOSITORY_TYPE to selectedArchive.repositoryType.name,
                                            UploadWorker.KEY_FTP_USERNAME to selectedArchive.ftpUsername,
                                            UploadWorker.KEY_FTP_PASSWORD to selectedArchive.ftpPassword,
                                            UploadWorker.KEY_SURVEY_ID to survey.id,
                                            UploadWorker.KEY_SURVEY_NAME to survey.name,
                                            UploadWorker.KEY_NEW_NAME to newName,
                                            UploadWorker.KEY_JUNCTIONS_JSON to junctionsJson.toString(),
                                            UploadWorker.KEY_UPLOAD_TYPE to "survey"
                                        )
                                    )
                                    .build()

                                WorkManager.getInstance(context).enqueue(uploadWorkRequest)
                                onLog("Upload accodato per $newName. Si avvierà non appena sarà disponibile la connessione di rete.", Color.Cyan)
                            }
                        }
                    } else {
                        if (demFileUri != null && selectedArchive != null) {
                            val ext = demFileName.split(".").last().lowercase()
                            if (ext == "asc" || ext == "asci" || ext == "ascii" || ext == "zip") {
                                onDismiss()
                                val uploadWorkRequest = OneTimeWorkRequestBuilder<UploadWorker>()
                                    .setConstraints(
                                        Constraints.Builder()
                                            .setRequiredNetworkType(NetworkType.CONNECTED)
                                            .build()
                                    )
                                    .setInputData(
                                        workDataOf(
                                            UploadWorker.KEY_ARCHIVE_ID to selectedArchive.id,
                                            UploadWorker.KEY_ARCHIVE_NAME to selectedArchive.name,
                                            UploadWorker.KEY_ARCHIVE_URL to selectedArchive.url,
                                            UploadWorker.KEY_REPOSITORY_TYPE to selectedArchive.repositoryType.name,
                                            UploadWorker.KEY_FTP_USERNAME to selectedArchive.ftpUsername,
                                            UploadWorker.KEY_FTP_PASSWORD to selectedArchive.ftpPassword,
                                            UploadWorker.KEY_UPLOAD_TYPE to "dem",
                                            UploadWorker.KEY_NEW_NAME to demFileName,
                                            UploadWorker.KEY_DEM_FILE_URI to demFileUri.toString(),
                                            UploadWorker.KEY_DEM_FILE_NAME to demFileName
                                        )
                                    )
                                    .build()

                                WorkManager.getInstance(context).enqueue(uploadWorkRequest)
                                onLog("Upload DEM accodato per $demFileName. Si avvierà non appena sarà disponibile la connessione di rete.", Color.Cyan)
                            } else {
                                Toast.makeText(context, "Invalid file extension. Please select .asc, .asci, .ascii or .zip", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                },
                enabled = (uploadType == "survey" && selectedSurvey != null && !(archiveSurveys.isEmpty() && !hasGeopoint)) || (uploadType == "dem" && demFileUri != null)
            ) {
                Text(stringResource(R.string.btn_upload))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isUploading) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}

@Composable
fun StationDropdown(
    label: String,
    stations: List<String>,
    selectedStation: String,
    searchQuery: String,
    isError: Boolean,
    onSearchChange: (String) -> Unit,
    onStationSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val filteredStations = remember(stations, searchQuery) {
        if (searchQuery.isEmpty()) stations.take(50)
        else stations.filter { it.contains(searchQuery, ignoreCase = true) }.take(50)
    }

    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            shape = RoundedCornerShape(4.dp),
            colors = if (isError) ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.outlinedButtonColors()
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(selectedStation.ifBlank { label }, maxLines = 1)
                Icon(Icons.Default.ArrowDropDown, null)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.fillMaxWidth(0.8f).heightIn(max = 300.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                placeholder = { Text(stringResource(R.string.hint_search_station)) },
                singleLine = true
            )
            filteredStations.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s) },
                    onClick = {
                        onStationSelected(s)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun OneDriveNoticeDialog(onDismiss: (Boolean) -> Unit) {
    var dontShowAgain by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { onDismiss(dontShowAgain) },
        title = { Text(stringResource(R.string.onedrive_notice_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.onedrive_notice_message),
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = dontShowAgain, onCheckedChange = { dontShowAgain = it })
                    Text(stringResource(R.string.onedrive_notice_dont_show_again), modifier = Modifier.clickable { dontShowAgain = !dontShowAgain })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(dontShowAgain) }) { Text(stringResource(R.string.btn_ok)) }
        }
    )
}
