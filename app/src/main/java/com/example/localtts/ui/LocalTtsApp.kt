package com.example.localtts.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.localtts.R
import com.example.localtts.StudioTab
import com.example.localtts.StudioUiState
import com.example.localtts.data.ModelProfile
import com.example.localtts.data.QuickPhrase
import com.example.localtts.data.ReadingHistoryItem
import com.example.localtts.models.PresetModelSource
import com.example.localtts.service.PlaybackController
import com.example.localtts.ui.screens.LibraryScreen
import com.example.localtts.ui.screens.StudioScreen
import com.example.localtts.ui.screens.VoicesScreen

@Composable
fun LocalTtsApp(
    uiState: StudioUiState,
    snackbarHostState: SnackbarHostState,
    onSelectTab: (StudioTab) -> Unit,
    onOpenTtsSettings: () -> Unit,
    onEditorTextChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onStartOrTogglePlayback: () -> Unit,
    onStopPlayback: () -> Unit,
    onPreviousSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onExportShareWav: () -> Unit,
    onExportSaveWav: () -> Unit,
    onSelectSpeaker: (Int) -> Unit,
    onTestSpeaker: (Int) -> Unit,
    onActivateModel: (ModelProfile) -> Unit,
    onDeleteModel: (ModelProfile) -> Unit,
    onUrlChange: (String) -> Unit,
    onDownloadUrl: () -> Unit,
    onDownloadPreset: (PresetModelSource) -> Unit,
    onCancelInstall: () -> Unit,
    onPickFolder: () -> Unit,
    onPickArchive: () -> Unit,
    onHistoryQueryChange: (String) -> Unit,
    onTogglePinnedFilter: () -> Unit,
    onLoadHistory: (ReadingHistoryItem, Boolean) -> Unit,
    onTogglePinHistory: (ReadingHistoryItem) -> Unit,
    onDeleteHistory: (ReadingHistoryItem) -> Unit,
    onClearUnpinnedHistory: () -> Unit,
    onApplyQuickPhrase: (QuickPhrase, Boolean) -> Unit
) {
    LaunchedEffect(uiState.playbackState.errorMessage) {
        val err = uiState.playbackState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        PlaybackController.consumeError()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        modifier = Modifier.navigationBarsPadding(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = uiState.selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tabTitle(tab)
                                    )
                                },
                                label = { Text(tabTitle(tab)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = uiState.selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tabTitle(tab)
                                    )
                                },
                                label = { Text(tabTitle(tab)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(modifier = Modifier.widthIn(max = 680.dp)) {
                        when (uiState.selectedTab) {
                            StudioTab.STUDIO -> StudioScreen(
                                uiState = uiState,
                                onSelectTab = onSelectTab,
                                onOpenTtsSettings = onOpenTtsSettings,
                                onEditorTextChange = onEditorTextChange,
                                onSpeedChange = onSpeedChange,
                                onStartOrTogglePlayback = onStartOrTogglePlayback,
                                onStopPlayback = onStopPlayback,
                                onPreviousSentence = onPreviousSentence,
                                onNextSentence = onNextSentence,
                                onExportShareWav = onExportShareWav,
                                onExportSaveWav = onExportSaveWav
                            )

                            StudioTab.VOICES -> VoicesScreen(
                                uiState = uiState,
                                onSelectSpeaker = onSelectSpeaker,
                                onTestSpeaker = onTestSpeaker,
                                onActivateModel = onActivateModel,
                                onDeleteModel = onDeleteModel,
                                onUrlChange = onUrlChange,
                                onDownloadUrl = onDownloadUrl,
                                onDownloadPreset = onDownloadPreset,
                                onCancelInstall = onCancelInstall,
                                onPickFolder = onPickFolder,
                                onPickArchive = onPickArchive
                            )

                            StudioTab.LIBRARY -> LibraryScreen(
                                uiState = uiState,
                                onQueryChange = onHistoryQueryChange,
                                onTogglePinnedFilter = onTogglePinnedFilter,
                                onLoadHistory = onLoadHistory,
                                onTogglePin = onTogglePinHistory,
                                onDeleteHistory = onDeleteHistory,
                                onClearUnpinned = onClearUnpinnedHistory,
                                onApplyQuickPhrase = onApplyQuickPhrase
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun tabTitle(tab: StudioTab): String = when (tab) {
    StudioTab.STUDIO -> stringResource(R.string.nav_studio)
    StudioTab.VOICES -> stringResource(R.string.nav_voices)
    StudioTab.LIBRARY -> stringResource(R.string.nav_library)
}

private fun tabIcon(tab: StudioTab, selected: Boolean) = when (tab) {
    StudioTab.STUDIO -> if (selected) Icons.Rounded.GraphicEq else Icons.Outlined.GraphicEq
    StudioTab.VOICES -> if (selected) Icons.Rounded.RecordVoiceOver else Icons.Outlined.RecordVoiceOver
    StudioTab.LIBRARY -> if (selected) Icons.Rounded.History else Icons.Outlined.History
}
