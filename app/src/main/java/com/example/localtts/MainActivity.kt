package com.example.localtts

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localtts.engine.SystemTtsHelper
import com.example.localtts.ui.LocalTtsApp
import com.example.localtts.ui.theme.LocalTtsTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: TtsStudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            LocalTtsTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }
                val uiScope = rememberCoroutineScope()
                var hasPromptedNotification by rememberSaveable { mutableStateOf(false) }

                val pickDirLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) viewModel.importFromSafFolder(uri)
                }

                val pickArchiveLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) viewModel.importFromSafArchive(uri)
                }

                val createWavLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("audio/wav")
                ) { uri ->
                    if (uri != null) viewModel.completeSaveWavToUri(uri)
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    // Start playback regardless of grant status; service plays audio either way
                    viewModel.startOrTogglePlayback()
                }

                LaunchedEffect(Unit) {
                    viewModel.effects.collect { effect ->
                        when (effect) {
                            is OneShotEffect.ShareWavIntent -> {
                                runCatching { startActivity(effect.intent) }
                                    .onFailure {
                                        snackbarHostState.showSnackbar("Không tìm thấy ứng dụng hỗ trợ chia sẻ tệp WAV")
                                    }
                            }
                            is OneShotEffect.LaunchSaveWavDocument -> {
                                runCatching { createWavLauncher.launch(effect.suggestedFileName) }
                                    .onFailure {
                                        snackbarHostState.showSnackbar("Thiết bị không hỗ trợ trình chọn tệp để lưu WAV")
                                    }
                            }
                            is OneShotEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
                        }
                    }
                }

                LocalTtsApp(
                    uiState = uiState,
                    snackbarHostState = snackbarHostState,
                    onSelectTab = viewModel::selectTab,
                    onOpenTtsSettings = ::openSystemTtsSettings,
                    onEditorTextChange = viewModel::updateEditorText,
                    onSpeedChange = viewModel::updateSpeed,
                    onStartOrTogglePlayback = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasPromptedNotification &&
                            ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            hasPromptedNotification = true
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.startOrTogglePlayback()
                        }
                    },
                    onStopPlayback = viewModel::stopPlayback,
                    onPreviousSentence = viewModel::previousSentence,
                    onNextSentence = viewModel::nextSentence,
                    onExportShareWav = viewModel::exportWavAndShare,
                    onExportSaveWav = viewModel::exportWavAndSave,
                    onSelectSpeaker = viewModel::selectSpeaker,
                    onTestSpeaker = viewModel::testSpeakerSample,
                    onActivateModel = viewModel::activateModel,
                    onDeleteModel = viewModel::deleteModel,
                    onUrlChange = viewModel::updateUrlInput,
                    onDownloadUrl = { viewModel.downloadFromUrl() },
                    onDownloadPreset = viewModel::downloadPreset,
                    onCancelInstall = viewModel::cancelDownload,
                    onPickFolder = {
                        runCatching { pickDirLauncher.launch(null) }
                            .onFailure {
                                uiScope.launch {
                                    snackbarHostState.showSnackbar("Thiết bị không hỗ trợ chọn thư mục (SAF)")
                                }
                            }
                    },
                    onPickArchive = {
                        runCatching { pickArchiveLauncher.launch(arrayOf("*/*")) }
                            .onFailure {
                                uiScope.launch {
                                    snackbarHostState.showSnackbar("Thiết bị không hỗ trợ trình chọn tệp nén")
                                }
                            }
                    },
                    onHistoryQueryChange = viewModel::updateHistoryQuery,
                    onTogglePinnedFilter = viewModel::toggleHistoryPinnedFilter,
                    onLoadHistory = viewModel::loadHistoryItem,
                    onTogglePinHistory = viewModel::togglePinHistory,
                    onDeleteHistory = viewModel::deleteHistoryItem,
                    onClearUnpinnedHistory = viewModel::clearUnpinnedHistory,
                    onApplyQuickPhrase = viewModel::applyQuickPhrase
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemDefaultStatus()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val extracted = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        if (!extracted.isNullOrBlank()) {
            viewModel.handleIncomingSharedText(extracted)
        }
    }

    private fun openSystemTtsSettings() {
        try {
            startActivity(SystemTtsHelper.buildOpenTtsSettingsIntent())
        } catch (_: Exception) {
            try {
                startActivity(SystemTtsHelper.buildFallbackAccessibilityIntent())
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    getString(R.string.error_cannot_open_settings),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
}
