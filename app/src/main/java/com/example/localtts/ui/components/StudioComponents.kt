package com.example.localtts.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.localtts.R
import com.example.localtts.engine.EngineRuntimeState
import com.example.localtts.models.ModelInstallState
import com.example.localtts.ui.theme.SuccessGreenContainerDark
import com.example.localtts.ui.theme.SuccessGreenContainerLight
import com.example.localtts.ui.theme.SuccessGreenDark
import com.example.localtts.ui.theme.SuccessGreenLight
import java.util.Locale

@Composable
fun StudioStatusHeader(
    engineState: EngineRuntimeState,
    activeSpeakerId: Int,
    speakerLabels: Map<Int, String>,
    isSystemDefaultTts: Boolean,
    onOpenVoicesTab: () -> Unit,
    onOpenTtsSettings: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val profile = engineState.activeProfile
    val speakerLabel = speakerLabels[activeSpeakerId]
        ?: stringResource(R.string.status_active_speaker, activeSpeakerId)

    val gradient = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        )
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .background(gradient)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Text(
                        text = stringResource(R.string.screen_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.86f)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onOpenTtsSettings)
                        .testTag("header_tts_settings_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.cd_settings_icon),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isSystemDefaultTts) {
                                stringResource(R.string.system_tts_default_ok)
                            } else {
                                stringResource(R.string.action_open_tts_settings)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Active voice & engine status pill
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onOpenVoicesTab)
                    .testTag("active_voice_pill"),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val badgeColor = when {
                        engineState.isLoaded -> if (isDark) SuccessGreenDark else SuccessGreenLight
                        engineState.lastError != null -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    Icon(
                        imageVector = when {
                            engineState.isLoaded -> Icons.Rounded.RecordVoiceOver
                            engineState.lastError != null -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.CheckCircle
                        },
                        contentDescription = stringResource(R.string.cd_status_icon),
                        tint = badgeColor,
                        modifier = Modifier.size(20.dp)
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                engineState.isLoaded && profile != null -> "${profile.displayName} • $speakerLabel"
                                engineState.lastError != null -> stringResource(R.string.status_error, engineState.lastError)
                                else -> stringResource(R.string.status_empty)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (profile != null && engineState.isLoaded) {
                            Text(
                                text = "${profile.sampleRate} Hz • ${stringResource(R.string.status_model_speakers, profile.speakerCount)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (engineState.isLoaded) {
                            if (isDark) SuccessGreenContainerDark else SuccessGreenContainerLight
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    ) {
                        Text(
                            text = if (engineState.isLoaded) {
                                stringResource(R.string.status_loaded)
                            } else {
                                stringResource(R.string.nav_voices)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (engineState.isLoaded) {
                                if (isDark) SuccessGreenDark else SuccessGreenLight
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnimatedWaveformBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "waveform")
    val phase1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar1"
    )
    val phase2 by transition.animateFloat(
        initialValue = 0.95f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar2"
    )
    val phase3 by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar3"
    )

    val activeColor = MaterialTheme.colorScheme.primary
    val accentColor = MaterialTheme.colorScheme.secondary

    Canvas(modifier = modifier.height(24.dp)) {
        val barCount = 9
        val spacing = size.width / (barCount * 2f)
        val barWidth = spacing
        val phases = listOf(phase1, phase2, phase3, phase1 * 0.85f, phase2, phase3, phase1, phase2 * 0.9f, phase3)

        for (i in 0 until barCount) {
            val factor = if (isPlaying) phases[i] else 0.2f
            val h = (size.height * factor).coerceAtLeast(4.dp.toPx())
            val x = i * (barWidth + spacing) + spacing / 2f
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = if (i % 3 == 1) accentColor else activeColor,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun ModelInstallProgressCard(
    installState: ModelInstallState,
    onCancel: () -> Unit
) {
    if (installState is ModelInstallState.Idle || installState is ModelInstallState.Completed) return

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("install_progress_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val label = when (installState) {
                    is ModelInstallState.Resolving -> stringResource(R.string.download_resolving)
                    is ModelInstallState.Downloading -> {
                        val mb = installState.bytesDownloaded / (1024.0 * 1024.0)
                        if (installState.progressPercent != null) {
                            "${stringResource(R.string.download_progress, installState.progressPercent)} (${String.format(Locale.US, "%.1f", mb)} MB)"
                        } else {
                            stringResource(R.string.download_progress_bytes, "${String.format(Locale.US, "%.1f", mb)} MB")
                        }
                    }
                    is ModelInstallState.Extracting -> stringResource(R.string.download_extracting)
                    is ModelInstallState.Validating -> stringResource(R.string.download_validating)
                    is ModelInstallState.Failed -> installState.errorMessage
                    else -> ""
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (installState is ModelInstallState.Failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_cancel_download),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            when (installState) {
                is ModelInstallState.Downloading -> {
                    if (installState.progressPercent != null) {
                        LinearProgressIndicator(
                            progress = { installState.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                is ModelInstallState.Resolving,
                is ModelInstallState.Extracting,
                is ModelInstallState.Validating -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                else -> Unit
            }
        }
    }
}
