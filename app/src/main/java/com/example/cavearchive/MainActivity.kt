package com.cavearchive.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncDisabled
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.ClickableText
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.cavearchive.app.ui.theme.CaveArchiveTheme
import com.microsoft.identity.client.AuthenticationCallback
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.IPublicClientApplication
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.exception.MsalException
import com.microsoft.graph.serviceclient.GraphServiceClient
import com.microsoft.kiota.authentication.AccessTokenProvider
import com.microsoft.kiota.authentication.AllowedHostsValidator
import com.microsoft.kiota.authentication.BaseBearerTokenAuthenticationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.coroutines.resume
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.io.File as JFile

data class LogMessage(val text: String, val color: Color, val time: String)
data class ArchiveConfig(
    val id: Int = 0,
    val name: String,
    val url: String,
    val isAutoDownload: Boolean = false,
    val repositoryType: RepositoryType = RepositoryType.ONEDRIVE,
    val ftpUsername: String = "",
    val ftpPassword: String = "",
    val isLightMode: Boolean = false
)
data class SurveyInfo(val id: Int, val name: String)

sealed class ActiveDialog {
    object Info : ActiveDialog()
    object Wipe : ActiveDialog()
    object ManageArchives : ActiveDialog()
    object Upload : ActiveDialog()
    object OneDriveNotice : ActiveDialog()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        enableEdgeToEdge()
        setContent {
            CaveArchiveTheme {
                MainScreen()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Request notification permission if needed (handled in UI for simplicity or here)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val downloadName = getString(R.string.channel_name)
            val downloadDescription = getString(R.string.channel_description)
            val downloadChannel = NotificationChannel("download_channel", downloadName, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = downloadDescription
            }
            notificationManager.createNotificationChannel(downloadChannel)

            val syncChannel = NotificationChannel("sync_channel", "Sync Notifications", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Upload and sync status notifications"
            }
            notificationManager.createNotificationChannel(syncChannel)
        }
    }
}

private const val PREFS_NAME = "CaveArchivePrefs"
private const val KEY_FOLDER_URI = "selected_folder_uri"
private const val KEY_ARCHIVE_URL = "archive_url"
private const val KEY_BACKGROUND_DOWNLOAD = "background_sync_enabled"
private const val KEY_DONT_SHOW_ONEDRIVE_NOTICE = "dont_show_onedrive_notice"

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val sharedPrefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var activeDialog by mutableStateOf<ActiveDialog?>(
        if (!sharedPrefs.getBoolean(KEY_DONT_SHOW_ONEDRIVE_NOTICE, false)) ActiveDialog.OneDriveNotice else null
    )
    var wipeAllData by mutableStateOf(true)
    var archiveToWipe by mutableStateOf<ArchiveConfig?>(null)
    var showMenu by mutableStateOf(false)
    var isBackgroundDownloadEnabled by mutableStateOf(sharedPrefs.getBoolean(KEY_BACKGROUND_DOWNLOAD, false))

    var archives by mutableStateOf(emptyList<ArchiveConfig>())
    var selectedArchive by mutableStateOf<ArchiveConfig?>(null)

    var isDownloading by mutableStateOf(false)
    var downloadJob by mutableStateOf<Job?>(null)
    var msalApp: ISingleAccountPublicClientApplication? = null
    var isSignedIn by mutableStateOf(false)
    var isDbFound by mutableStateOf(false)

    val logs = mutableStateListOf<LogMessage>()

    var selectedFolderUri by mutableStateOf<Uri?>(sharedPrefs.getString(KEY_FOLDER_URI, null)?.toUri())

    val appVersion: String = try {
        val pInfo = application.packageManager.getPackageInfo(application.packageName, 0)
        pInfo.versionName ?: "Unknown"
    } catch (e: Exception) {
        "Unknown"
    }

    init {
        viewModelScope.launch {
            // Load persisted logs on startup on IO dispatcher
            val persistedLogs = AppLogBus.readAndClearLogs(application)
            val parsedLogs = withContext(Dispatchers.IO) {
                persistedLogs.filter { it.isNotBlank() }.map { line ->
                    val match = Regex("""^\[(\d{2}:\d{2}:\d{2})]\s*(.*)""").matchEntire(line)
                    if (match != null) {
                        LogMessage(match.groupValues[2], Color.LightGray, match.groupValues[1])
                    } else {
                        LogMessage(line, Color.LightGray, "")
                    }
                }.takeLast(500)
            }
            logs.addAll(parsedLogs)
            while (logs.size > 500) {
                logs.removeAt(0)
            }
            // Listen to real-time logs
            AppLogBus.logs.collect { msg ->
                addLog(msg.text, msg.color) // addLog handles time prefix internally
            }
        }
    }

    private fun getString(resId: Int, vararg args: Any): String {
        return getApplication<Application>().getString(resId, *args)
    }

    fun addLog(text: String, color: Color = Color.White) {
        val currentTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        if (logs.size >= 500) {
            logs.removeAt(0)
        }
        logs.add(LogMessage(text, color, currentTime))
    }

    fun updateLog(text: String, color: Color = Color.White) {
        if (logs.isNotEmpty()) {
            val last = logs.last()
            logs[logs.size - 1] = last.copy(text = text, color = color)
        } else {
            addLog(text, color)
        }
    }

    fun setFolderUri(uri: Uri) {
        sharedPrefs.edit { putString(KEY_FOLDER_URI, uri.toString()) }
        selectedFolderUri = uri
        addLog(getString(R.string.log_folder_set), Color.Green)
    }

    fun refreshFolderContent(context: Context) {
        val uri = selectedFolderUri ?: return
        viewModelScope.launch {
            try {
                // Perform DB check on IO dispatcher
                val found = withContext(Dispatchers.IO) {
                    val parent = DocumentFile.fromTreeUri(context, uri)
                    parent?.findFile("distox14.sqlite") != null
                }
                
                isDbFound = found
                
                if (isDbFound) {
                    // Heavily IO-bound tasks on IO dispatcher
                    withContext(Dispatchers.IO) {
                        migrateJsonToDb(context, uri)
                    }
                    val loaded = withContext(Dispatchers.IO) {
                        loadSettings(context, uri)
                    }
                    archives = loaded
                    addLog(getString(R.string.log_loaded_archives, loaded.size), Color.Gray)

                    val lastUrl = sharedPrefs.getString(KEY_ARCHIVE_URL, "")
                    selectedArchive = loaded.find { it.url == lastUrl } ?: loaded.firstOrNull()
                    
                    selectedArchive?.let { 
                        sharedPrefs.edit { putString(KEY_ARCHIVE_URL, it.url) }
                    }
                    
                    if (selectedArchive == null || selectedArchive?.url?.isBlank() == true) {
                        addLog(getString(R.string.log_download_disabled_no_url), Color.Yellow)
                    }
                } else {
                    archives = emptyList()
                    selectedArchive = null
                    addLog(getString(R.string.log_download_disabled_no_db), Color.Red)
                }
            } catch (e: Exception) {
                addLog(getString(R.string.log_error_loading_folder, e.localizedMessage ?: ""), Color.Red)
                isDbFound = false
            }
        }
    }

    fun saveAndRefreshArchives(context: Context, newList: List<ArchiveConfig>) {
        val uri = selectedFolderUri ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                saveSettingsSuspend(context, uri, newList)
            }
            val loaded = withContext(Dispatchers.IO) {
                loadSettings(context, uri)
            }
            archives = loaded
            
            // Gestione scheduling automatica: se almeno uno ha auto-sync, attiva WorkManager
            if (loaded.any { it.isAutoDownload }) {
                scheduleBackgroundSync()
            } else {
                cancelBackgroundSync()
            }
            
            val currentSel = selectedArchive
            val updatedSel = loaded.find {
                (currentSel?.id != 0 && currentSel?.id != null && it.id == currentSel.id) || it.url == currentSel?.url
            } ?: loaded.firstOrNull()

            selectedArchive = updatedSel
            updatedSel?.let { 
                sharedPrefs.edit { putString(KEY_ARCHIVE_URL, it.url) }
            }
        }
    }

    fun startSync(context: Context) {
        val archive = selectedArchive ?: return
        val uri = selectedFolderUri ?: return
        if (archive.id <= 0) {
            addLog(getString(R.string.log_error_archive_id), Color.Red)
            return
        }

        downloadJob = viewModelScope.launch {
            try {
                isDownloading = true
                addLog(getString(R.string.log_download_started), Color.Cyan)
                val (res, msg, updates) = downloadOneDriveFolder(context, msalApp, archive, uri, ::addLog, ::updateLog)
                isDownloading = false
                addLog(msg, if (res) Color.Green else Color.Red)
            } catch (t: Throwable) {
                isDownloading = false
                if (t is kotlinx.coroutines.CancellationException) {
                    addLog(getString(R.string.log_download_stopped), Color.Yellow)
                } else {
                    addLog(getString(R.string.log_error_general, t.localizedMessage ?: ""), Color.Red)
                }
            } finally {
                downloadJob = null
                isDownloading = false
            }
        }
    }

    fun wipeData(context: Context) {
        val uri = selectedFolderUri ?: return
        val targetId = if (wipeAllData) null else archiveToWipe?.id
        if (wipeAllData || (targetId != null && targetId > 0)) {
            activeDialog = null
            viewModelScope.launch {
                val (success, msg) = wipeManagedData(context, uri, targetId, ::addLog)
                addLog(msg, if (success) Color.Green else Color.Red)
            }
        } else if (targetId == 0) {
            addLog(getString(R.string.log_wipe_id_error), Color.Red)
        }
    }

    fun initMsal(context: Context) {
        if (msalApp != null) return
        try {
            PublicClientApplication.createSingleAccountPublicClientApplication(
                context.applicationContext,
                R.raw.msal_config,
                object : IPublicClientApplication.ISingleAccountApplicationCreatedListener {
                    override fun onCreated(application: ISingleAccountPublicClientApplication) {
                        msalApp = application
                        try {
                            application.getCurrentAccountAsync(object : ISingleAccountPublicClientApplication.CurrentAccountCallback {
                                override fun onAccountLoaded(activeAccount: IAccount?) {
                                    viewModelScope.launch(Dispatchers.Main) {
                                        isSignedIn = (activeAccount != null)
                                    }
                                }

                                override fun onAccountChanged(priorAccount: IAccount?, currentAccount: IAccount?) {
                                    viewModelScope.launch(Dispatchers.Main) {
                                        isSignedIn = (currentAccount != null)
                                    }
                                }

                                override fun onError(exception: MsalException) {
                                    viewModelScope.launch(Dispatchers.Main) {
                                        isSignedIn = false
                                    }
                                }
                            })
                        } catch (e: Exception) {
                            e.printStackTrace()
                            viewModelScope.launch(Dispatchers.Main) {
                                isSignedIn = false
                            }
                        }
                    }

                    override fun onError(exception: MsalException) {
                        viewModelScope.launch(Dispatchers.Main) {
                            addLog("MSAL Init Error: ${exception.message}", Color.Red)
                        }
                    }
                }
            )
        } catch (e: Exception) {
            e.printStackTrace()
            viewModelScope.launch(Dispatchers.Main) {
                addLog("MSAL Init Exception: ${e.localizedMessage}", Color.Red)
            }
        }
    }

    fun loginOneDrive(activity: android.app.Activity) {
        val app = msalApp
        if (app == null) {
            addLog(getString(R.string.log_msal_not_initialized), Color.Red)
            return
        }

        app.getCurrentAccountAsync(object : ISingleAccountPublicClientApplication.CurrentAccountCallback {
            override fun onAccountLoaded(activeAccount: IAccount?) {
                if (activeAccount != null) {
                    isSignedIn = true
                    addLog(getString(R.string.log_onedrive_login_success), Color.Green)
                } else {
                    startSignIn(app, activity)
                }
            }

            override fun onAccountChanged(priorAccount: IAccount?, currentAccount: IAccount?) {
                isSignedIn = (currentAccount != null)
            }

            override fun onError(exception: MsalException) {
                startSignIn(app, activity)
            }
        })
    }

    private fun startSignIn(app: ISingleAccountPublicClientApplication, activity: android.app.Activity) {
        val scopes = arrayOf("Files.ReadWrite.All", "User.Read")
        app.signIn(activity, null, scopes, object : AuthenticationCallback {
            override fun onSuccess(authenticationResult: IAuthenticationResult) {
                isSignedIn = true
                addLog(getString(R.string.log_onedrive_login_success), Color.Green)
            }

            override fun onError(exception: MsalException) {
                addLog(getString(R.string.log_onedrive_login_error, exception.message ?: ""), Color.Red)
            }

            override fun onCancel() {
                addLog(getString(R.string.log_login_cancelled), Color.Yellow)
            }
        })
    }

    fun logout(context: Context) {
        showMenu = false
        val app = msalApp
        if (app != null) {
            app.signOut(object : ISingleAccountPublicClientApplication.SignOutCallback {
                override fun onSignOut() {
                    isSignedIn = false
                    addLog(getString(R.string.log_logged_out), Color.Yellow)
                }

                override fun onError(exception: MsalException) {
                    addLog(getString(R.string.log_error_general, exception.message ?: ""), Color.Red)
                }
            })
        } else {
            isSignedIn = false
            addLog(getString(R.string.log_logged_out), Color.Yellow)
        }
    }

    fun setDontShowOneDriveNotice(dontShowAgain: Boolean) {
        sharedPrefs.edit { putBoolean(KEY_DONT_SHOW_ONEDRIVE_NOTICE, dontShowAgain) }
    }

    fun toggleBackgroundDownload() {
        val newState = !isBackgroundDownloadEnabled
        sharedPrefs.edit { putBoolean(KEY_BACKGROUND_DOWNLOAD, newState) }
        isBackgroundDownloadEnabled = newState
        if (newState) {
            scheduleBackgroundSync()
        } else {
            cancelBackgroundSync()
        }
    }

    private fun scheduleBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<DownloadWorker>(30, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(getApplication())
            .enqueueUniquePeriodicWork(
                "CaveArchiveSync",
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
    }

    private fun cancelBackgroundSync() {
        WorkManager.getInstance(getApplication()).cancelUniqueWork("CaveArchiveSync")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.initMsal(context)
    }

    LaunchedEffect(viewModel.selectedFolderUri) {
        viewModel.refreshFolderContent(context)
    }

    LaunchedEffect(viewModel.selectedArchive) {
        if (viewModel.isDbFound && (viewModel.selectedArchive == null || viewModel.selectedArchive?.url?.isBlank() == true)) {
            viewModel.addLog(context.resources.getString(R.string.log_download_disabled_no_selection), Color.Yellow)
        }
    }

    // Richiesta permesso notifiche (Android 13+)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            viewModel.addLog("Notification permission denied. Background sync status won't be shown.", Color.Yellow)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            viewModel.setFolderUri(uri)
        }
    }

    com.cavearchive.app.ui.MainScreenContent(
        logs = viewModel.logs,
        selectedFolderUri = viewModel.selectedFolderUri,
        selectedArchive = viewModel.selectedArchive,
        isDbFound = viewModel.isDbFound,
        activeDialog = viewModel.activeDialog,
        appVersion = viewModel.appVersion,
        isSignedIn = viewModel.isSignedIn,
        isDownloading = viewModel.isDownloading,
        isDownloadStopping = viewModel.downloadJob?.isCancelled == true,
        wipeAllData = viewModel.wipeAllData,
        archiveToWipe = viewModel.archiveToWipe,
        showMenu = viewModel.showMenu,
        archives = viewModel.archives,
        onActiveDialogChange = { viewModel.activeDialog = it },
        onSetDontShowOneDriveNotice = { dontShow -> viewModel.setDontShowOneDriveNotice(dontShow) },
        onWipeAllDataChange = { viewModel.wipeAllData = it },
        onArchiveToWipeChange = { viewModel.archiveToWipe = it },
        onShowMenuChange = { viewModel.showMenu = it },
        onSelectedArchiveChange = { arch ->
            viewModel.selectedArchive = arch
            if (arch != null) {
                val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                sharedPrefs.edit { putString(KEY_ARCHIVE_URL, arch.url) }
            }
        },
        onFolderRequest = { folderLauncher.launch(null) },
        onStartDownload = { viewModel.startSync(context) },
        onSaveArchives = { newList ->
            viewModel.saveAndRefreshArchives(context, newList)
        },
        onWipeData = { viewModel.wipeData(context) },
        onLogout = { viewModel.logout(context) },
        onStopDownload = { viewModel.downloadJob?.cancel() },
        onClearLogs = { viewModel.logs.clear() },
        onCopyLogs = {
            val content = viewModel.logs.joinToString("\n") { "[${it.time}] ${it.text}" }
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Console Logs", content)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(context, context.resources.getString(R.string.toast_logs_copied), Toast.LENGTH_SHORT).show()
        },
        onAddLog = { t, c -> viewModel.addLog(t, c) },
        onOpenUrl = { url ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        },
        onLogin = {
            activity?.let { viewModel.loginOneDrive(it) }
        },
        context = context,
        scope = scope
    )
}

