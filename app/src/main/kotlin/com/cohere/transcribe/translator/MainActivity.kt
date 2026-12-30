package com.cohere.transcribe.translator

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.service.LiveSubtitleService
import com.cohere.transcribe.translator.ui.CohereTranslateTheme
import com.cohere.transcribe.translator.ui.MainScreen
import com.cohere.transcribe.translator.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var permissionPermanentlyDenied by mutableStateOf(false)
    private var hasOverlayPermission by mutableStateOf(false)
    private var hasRecordPermission by mutableStateOf(false)
    private var pendingLiveStartAfterPermission = false
    private var pendingExportContent: String? = null
    private var pendingExportIsTxt: Boolean = false

    private val exportDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val content = pendingExportContent
        val isTxt = pendingExportIsTxt
        pendingExportContent = null
        pendingExportIsTxt = false
        if (uri != null && content != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    val bytes = if (isTxt) {
                        com.cohere.transcribe.core.SubtitleExporter.encodeForFile(
                            content,
                            com.cohere.transcribe.core.SubtitleExportFormat.TXT
                        )
                    } else {
                        content.toByteArray(Charsets.UTF_8)
                    }
                    out.write(bytes)
                } ?: error("無法開啟寫入串流")
            }.onSuccess {
                Toast.makeText(this, "✓ 已儲存匯出檔案", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this, "匯出失敗：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val recordPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasRecordPermission = granted
        if (granted) {
            permissionPermanentlyDenied = false
            if (pendingLiveStartAfterPermission) {
                pendingLiveStartAfterPermission = false
                continueLiveSubtitleStart()
            } else {
                viewModel.toggleRecording()
            }
        } else {
            pendingLiveStartAfterPermission = false
            val shouldShow = ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.RECORD_AUDIO
            )
            permissionPermanentlyDenied = !shouldShow
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // Proceed with live subtitles even if notifications are denied (service still runs)
        continueLiveSubtitleStart()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, LiveSubtitleService::class.java).apply {
                action = LiveSubtitleService.ACTION_START_SYSTEM_AUDIO
                putExtra(LiveSubtitleService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(LiveSubtitleService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            viewModel.reportUiError("已取消全系統音訊授權；您也可以改選「麥克風收音」")
        }
    }

    private val mediaPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importMediaFile(uri)
        }
    }

    private val modelFolderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importLocalFolder(uri)
        }
    }

    private val ggufFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importLocalQwenGguf(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        refreshPermissionFlags()
        setContent {
            val uiState by viewModel.uiState.collectAsState()
            CohereTranslateTheme(themeMode = uiState.themeMode) {
                MainScreen(
                    viewModel = viewModel,
                    onRequestRecordPermissionAndToggle = ::handleRecordButton,
                    onStartOrStopLiveSubtitles = ::handleLiveSubtitleToggle,
                    onRequestOverlayPermission = ::openOverlaySettings,
                    onOpenAppSettings = ::openAppSettings,
                    onPickMediaFile = {
                        mediaPickerLauncher.launch(arrayOf("audio/*", "video/*"))
                    },
                    onPickLocalModelFolder = {
                        modelFolderPickerLauncher.launch(null)
                    },
                    onPickLocalQwenGguf = {
                        ggufFilePickerLauncher.launch(arrayOf("*/*"))
                    },
                    onSaveExportFile = { filename, content ->
                        pendingExportContent = content
                        pendingExportIsTxt = filename.lowercase().endsWith(".txt")
                        exportDocumentLauncher.launch(filename)
                    },
                    permissionPermanentlyDenied = permissionPermanentlyDenied,
                    hasOverlayPermission = hasOverlayPermission,
                    hasRecordPermission = hasRecordPermission
                )
            }
        }
        maybeHandleSystemAudioSwitchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        maybeHandleSystemAudioSwitchIntent(intent)
    }

    private fun maybeHandleSystemAudioSwitchIntent(incoming: Intent?) {
        if (incoming?.getBooleanExtra(EXTRA_REQUEST_SYSTEM_AUDIO_SWITCH, false) != true) return
        incoming.removeExtra(EXTRA_REQUEST_SYSTEM_AUDIO_SWITCH)
        if (viewModel.uiState.value.activeLoadedVariant == null && !viewModel.uiState.value.senseVoiceState.isLoaded) {
            viewModel.reportUiError("請先在「模型與效能」下載並載入 Cohere Transcribe 2.0 或 SenseVoice-Small 模型")
            return
        }
        viewModel.setLiveCaptureSource(LiveCaptureSource.SYSTEM_PLAYBACK)
        refreshPermissionFlags()
        continueLiveSubtitleStart()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionFlags()
    }

    private fun refreshPermissionFlags() {
        hasRecordPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasRecordPermission) {
            permissionPermanentlyDenied = false
        }
        hasOverlayPermission = Settings.canDrawOverlays(this)
    }

    private fun handleRecordButton() {
        if (viewModel.uiState.value.isRecording) {
            viewModel.stopRecording()
            return
        }
        if (hasRecordPermission) {
            permissionPermanentlyDenied = false
            viewModel.toggleRecording()
        } else {
            pendingLiveStartAfterPermission = false
            recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun handleLiveSubtitleToggle() {
        val state = viewModel.uiState.value
        if (state.liveOverlayState.isRunning) {
            val stopIntent = Intent(this, LiveSubtitleService::class.java).apply {
                action = LiveSubtitleService.ACTION_STOP
            }
            startService(stopIntent)
            return
        }
        if (state.activeLoadedVariant == null && !state.senseVoiceState.isLoaded) {
            viewModel.reportUiError("請先在「模型與效能」下載並載入 Cohere Transcribe 2.0 或 SenseVoice-Small 模型")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            hasOverlayPermission = false
            viewModel.reportUiError("請先開啟「顯示在其他應用程式上層」懸浮視窗權限，才能在所有 App 上層顯示即時字幕")
            openOverlaySettings()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        continueLiveSubtitleStart()
    }

    private fun continueLiveSubtitleStart() {
        val source = viewModel.uiState.value.liveCaptureSource
        // Stop in-app recording if running so AudioRecord isn't contended
        if (viewModel.uiState.value.isRecording) {
            viewModel.stopRecording()
        }
        if (!hasRecordPermission) {
            pendingLiveStartAfterPermission = true
            recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (source == LiveCaptureSource.SYSTEM_PLAYBACK) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                viewModel.reportUiError("全系統音訊內錄需要 Android 10 (API 29) 以上版本，請改選「麥克風收音」")
                return
            }
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                mpm.createScreenCaptureIntent()
            }
            mediaProjectionLauncher.launch(captureIntent)
        } else {
            val intent = Intent(this, LiveSubtitleService::class.java).apply {
                action = LiveSubtitleService.ACTION_START_MICROPHONE
            }
            ContextCompat.startForegroundService(this, intent)
        }
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startActivity(intent)
    }

    companion object {
        const val EXTRA_REQUEST_SYSTEM_AUDIO_SWITCH = "extra_request_system_audio_switch"
    }
}
