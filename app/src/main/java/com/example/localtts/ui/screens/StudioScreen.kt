package com.example.localtts.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.localtts.R
import com.example.localtts.StudioTab
import com.example.localtts.StudioUiState
import com.example.localtts.data.QuickPhrases
import com.example.localtts.service.PlaybackStatus
import com.example.localtts.ui.components.AnimatedWaveformBars
import com.example.localtts.ui.components.StudioStatusHeader
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    onSelectTab: (StudioTab) -> Unit,
    onOpenTtsSettings: () -> Unit,
    onEditorTextChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onStartOrTogglePlayback: () -> Unit,
    onStopPlayback: () -> Unit,
    onPreviousSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onExportShareWav: () -> Unit,
    onExportSaveWav: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showExportMenu by remember { mutableStateOf(false) }
    val playback = uiState.playbackState

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StudioStatusHeader(
            engineState = uiState.engineState,
            activeSpeakerId = uiState.settings.activeSpeakerId,
            speakerLabels = uiState.speakerLabels,
            isSystemDefaultTts = uiState.isSystemDefaultTts,
            onOpenVoicesTab = { onSelectTab(StudioTab.VOICES) },
            onOpenTtsSettings = onOpenTtsSettings
        )

        // Active playback deck
        AnimatedVisibility(visible = playback.isActive) {
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_playback_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (playback.status == PlaybackStatus.PAUSED) {
                                stringResource(
                                    R.string.playback_paused_label,
                                    playback.currentSentenceIndex + 1,
                                    playback.totalSentences.coerceAtLeast(1)
                                )
                            } else {
                                stringResource(
                                    R.string.playback_sentence_progress,
                                    playback.currentSentenceIndex + 1,
                                    playback.totalSentences.coerceAtLeast(1)
                                )
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        AnimatedWaveformBars(
                            isPlaying = playback.status == PlaybackStatus.PLAYING,
                            modifier = Modifier.width(72.dp)
                        )
                    }

                    val progress = if (playback.totalSentences > 0) {
                        (playback.currentSentenceIndex + 1).toFloat() / playback.totalSentences.toFloat()
                    } else 0f
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (playback.currentSentenceText.isNotBlank()) {
                        Text(
                            text = "“${playback.currentSentenceText}”",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = onPreviousSentence,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.notif_action_prev)
                            )
                        }

                        Button(
                            onClick = onStartOrTogglePlayback,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (playback.status == PlaybackStatus.PAUSED) {
                                    Icons.Rounded.PlayArrow
                                } else {
                                    Icons.Rounded.Pause
                                },
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (playback.status == PlaybackStatus.PAUSED) {
                                        R.string.action_resume
                                    } else {
                                        R.string.action_pause
                                    }
                                )
                            )
                        }

                        FilledTonalIconButton(
                            onClick = onNextSentence,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.notif_action_next)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = onStopPlayback,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("stop_playback_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = stringResource(R.string.cd_stop_icon),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }

        // Text Editor Card
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.studio_editor_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(
                            R.string.studio_char_count,
                            uiState.editorText.length,
                            uiState.sentenceCount
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = uiState.editorText,
                    onValueChange = onEditorTextChange,
                    placeholder = { Text(stringResource(R.string.preview_text_hint)) },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preview_text_input"),
                    shape = MaterialTheme.shapes.small
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = {
                            clipboard.getText()?.text?.let { pasted ->
                                if (pasted.isNotBlank()) onEditorTextChange(pasted)
                            }
                        },
                        label = { Text(stringResource(R.string.action_paste_text)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )

                    if (uiState.editorText.isNotEmpty()) {
                        AssistChip(
                            onClick = { onEditorTextChange("") },
                            label = { Text(stringResource(R.string.action_clear_text)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = stringResource(R.string.cd_clear_text_icon),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    TextButton(onClick = { onSelectTab(StudioTab.LIBRARY) }) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_quick_phrases))
                    }
                }

                // Inline quick phrase chips for immediate 1-tap tryout
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    QuickPhrases.builtIn.take(3).forEach { phrase ->
                        FilterChip(
                            selected = uiState.editorText == phrase.text,
                            onClick = { onEditorTextChange(phrase.text) },
                            label = {
                                Text(
                                    text = phrase.category,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        )
                    }
                }
            }
        }

        // Speed & Action Control Deck
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = stringResource(R.string.cd_speed_icon),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.speed_section_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1fx", uiState.settings.speechSpeed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("speed_value_badge")
                        )
                    }
                }

                Slider(
                    value = uiState.settings.speechSpeed,
                    onValueChange = onSpeedChange,
                    valueRange = 0.5f..2.0f,
                    steps = 14,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speed_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.8f, 1.0f, 1.2f, 1.5f).forEach { presetSpeed ->
                        val selected = kotlin.math.abs(uiState.settings.speechSpeed - presetSpeed) < 0.05f
                        FilterChip(
                            selected = selected,
                            onClick = { onSpeedChange(presetSpeed) },
                            label = {
                                Text(
                                    text = String.format(Locale.US, "%.1fx", presetSpeed),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onStartOrTogglePlayback,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("speak_toggle_button"),
                        shape = MaterialTheme.shapes.small,
                        colors = if (playback.status == PlaybackStatus.PLAYING) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        }
                    ) {
                        Icon(
                            imageVector = when (playback.status) {
                                PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> Icons.Rounded.Pause
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(R.string.cd_speak_icon)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (playback.status) {
                                PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> stringResource(R.string.action_pause)
                                PlaybackStatus.PAUSED -> stringResource(R.string.action_resume)
                                PlaybackStatus.IDLE -> stringResource(R.string.action_speak)
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Box {
                        FilledTonalButton(
                            onClick = { showExportMenu = true },
                            enabled = !uiState.exportProgress.isExporting,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("export_wav_button"),
                            shape = MaterialTheme.shapes.small
                        ) {
                            if (uiState.exportProgress.isExporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${uiState.exportProgress.currentSentence}/${uiState.exportProgress.totalSentences}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_export_wav),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_share_option)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.IosShare, contentDescription = null)
                                },
                                onClick = {
                                    showExportMenu = false
                                    onExportShareWav()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_save_option)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null)
                                },
                                onClick = {
                                    showExportMenu = false
                                    onExportSaveWav()
                                }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
