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
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localtts.engine.SystemTtsHelper
import com.example.localtts.ui.LocalTtsApp
import com.example.localtts.ui.theme.LocalTtsTheme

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
                            is OneShotEffect.ShareWavIntent -> startActivity(effect.intent)
                            is OneShotEffect.LaunchSaveWavDocument -> createWavLauncher.launch(effect.suggestedFileName)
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
                            ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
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
                    onPickFolder = { pickDirLauncher.launch(null) },
                    onPickArchive = { pickArchiveLauncher.launch(arrayOf("*/*")) },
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
