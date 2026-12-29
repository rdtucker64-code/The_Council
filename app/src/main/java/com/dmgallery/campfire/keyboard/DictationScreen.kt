package com.dmgallery.campfire.keyboard

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DictationScreen(
    state: DictationState,
    amplitude: Float,
    onStopClick: () -> Unit,
    onCancelClick: () -> Unit,
    onCommitRawClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()

    // Requirements: Blue in light theme, Red in dark theme, following system theme
    val primaryOrbColor = if (isDark) Color(0xFFF44336) else Color(0xFF2196F3)
    val secondaryOrbColor = if (isDark) Color(0xFFFF8A80) else Color(0xFF90CAF9)
    val glowColor = if (isDark) Color(0x66D32F2F) else Color(0x661976D2)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(290.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Small Stop/Close button in the top-right corner of the keyboard area
            IconButton(
                onClick = {
                    if (state is DictationState.Listening) {
                        onStopClick()
                    } else {
                        onCancelClick()
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (state is DictationState.Listening) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Stop Dictation",
                        tint = primaryOrbColor,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Main Content Area
            when (state) {
                is DictationState.Listening -> {
                    ListeningView(
                        amplitude = amplitude,
                        primaryColor = primaryOrbColor,
                        secondaryColor = secondaryOrbColor,
                        glowColor = glowColor,
                        onStop = onStopClick
                    )
                }

                is DictationState.Transcribing -> {
                    ProgressView(
                        title = "Transcribing Speech",
                        subtitle = "Whisper offline speech-to-text running on-device...",
                        tint = primaryOrbColor
                    )
                }

                is DictationState.Cleaning -> {
                    ProgressView(
                        title = "Polishing Text",
                        subtitle = "LiteRT LLM cleaning fillers and self-corrections...",
                        tint = primaryOrbColor
                    )
                }

                is DictationState.Error -> {
                    ErrorView(
                        kind = state.kind,
                        message = state.message,
                        hasRawTranscript = !state.rawTranscript.isNullOrBlank(),
                        onUseRaw = onCommitRawClick,
                        onDismiss = onCancelClick
                    )
                }

                is DictationState.Committed -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Inserted!",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                is DictationState.Idle -> {
                    // Handled by switching back to KeyboardScreen
                }
            }
        }
    }
}

@Composable
private fun ListeningView(
    amplitude: Float,
    primaryColor: Color,
    secondaryColor: Color,
    glowColor: Color,
    onStop: () -> Unit
) {
    // Smooth animated amplitude response
    val animatedAmplitude by animateFloatAsState(
        targetValue = amplitude.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 80, easing = FastOutSlowInEasing),
        label = "amplitude"
    )

    // Gentle breathing idle pulse
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val idlePulse by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_pulse"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Pulsing Orb
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseRadius = size.minDimension / 4.2f
                val dynamicRadius = baseRadius * idlePulse * (1f + animatedAmplitude * 1.6f)
                val glowRadius = dynamicRadius * (1.3f + animatedAmplitude * 0.8f)

                // Outer glow reacting to voice amplitude
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = center,
                        radius = glowRadius
                    ),
                    radius = glowRadius
                )

                // Inner core orb
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondaryColor, primaryColor),
                        center = center,
                        radius = dynamicRadius
                    ),
                    radius = dynamicRadius
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Listening...",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = "Tap stop or pause for 5 seconds to finish",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ProgressView(
    title: String,
    subtitle: String,
    tint: Color
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            color = tint,
            strokeWidth = 3.dp,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ErrorView(
    kind: VoiceErrorKind,
    message: String,
    hasRawTranscript: Boolean,
    onUseRaw: () -> Unit,
    onDismiss: () -> Unit
) {
    val title = when (kind) {
        VoiceErrorKind.NO_PERMISSION -> "Microphone Permission Needed"
        VoiceErrorKind.MODEL_MISSING -> "Whisper Model Missing"
        VoiceErrorKind.NO_AUDIO_DETECTED -> "No Audio Detected"
        VoiceErrorKind.EMPTY_TRANSCRIPT -> "Empty Transcript"
        VoiceErrorKind.AUDIO_INIT_FAILED -> "Microphone Error"
        VoiceErrorKind.TRANSCRIPTION_FAILED -> "Transcription Error"
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 5
        )
        Spacer(Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(4.dp)
            ) {
                Text("Dismiss", fontSize = 12.sp)
            }
            if (hasRawTranscript) {
                Button(
                    onClick = onUseRaw,
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Insert Raw", fontSize = 12.sp)
                }
            }
        }
    }
}
