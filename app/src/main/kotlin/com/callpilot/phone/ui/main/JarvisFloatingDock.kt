package com.callpilot.phone.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme

/**
 * Shared floating-to-horizontal-hero Jarvis Self Call launcher.
 * - On Recent / Contacts / Keypad tabs (`isOnJarvisTab == false`): floats as an animated compact AI pill at BottomStart.
 * - When navigating to the Jarvis tab (`isOnJarvisTab == true`): animates smoothly downward and expands across full
 *   width into a large horizontal button with a concise live status phrase.
 */
@Composable
fun JarvisFloatingDock(
    assistantName: String,
    activeMode: AssistantMode,
    isOnJarvisTab: Boolean,
    voiceName: String,
    attentionCount: Int,
    pendingSchedulesCount: Int,
    onSelfCallClick: () -> Unit,
    modifier: Modifier = Modifier,
    isCallActive: Boolean = false,
    activeExpiresAtMs: Long = 0L,
    visible: Boolean = true,
) {
    val cleanName = assistantName.trim().ifEmpty { "Jarvis" }
    val pulse by rememberInfiniteTransition(label = "jarvis_dock_pulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_scale",
    )

    val transition = updateTransition(targetState = isOnJarvisTab, label = "jarvis_dock_morph")
    val springSpecDp = spring<androidx.compose.ui.unit.Dp>(
        dampingRatio = 0.80f,
        stiffness = Spring.StiffnessMediumLow,
    )
    val dockHeight by transition.animateDp(
        transitionSpec = { springSpecDp },
        label = "dock_height",
    ) { expanded -> if (expanded) 68.dp else 54.dp }

    val cornerRadius by transition.animateDp(
        transitionSpec = { springSpecDp },
        label = "dock_corner",
    ) { expanded -> if (expanded) 22.dp else 28.dp }

    val bottomMargin by transition.animateDp(
        transitionSpec = { springSpecDp },
        label = "dock_bottom_margin",
    ) { expanded -> if (expanded) 10.dp else 18.dp }

    val shadowElevation by transition.animateDp(
        transitionSpec = { springSpecDp },
        label = "dock_shadow",
    ) { expanded -> if (expanded) 4.dp else 9.dp }

    val horizontalInfoPhrase = buildJarvisDockInfoPhrase(
        activeMode = activeMode,
        voiceName = voiceName,
        attentionCount = attentionCount,
        pendingSchedulesCount = pendingSchedulesCount,
        isCallActive = isCallActive,
        activeExpiresAtMs = activeExpiresAtMs,
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.92f, animationSpec = tween(160)),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = bottomMargin),
            contentAlignment = Alignment.BottomStart,
        ) {
            val expandedWidth = maxWidth
            val targetWidth by transition.animateDp(
                transitionSpec = { springSpecDp },
                label = "dock_width",
            ) { expanded -> if (expanded) expandedWidth else 128.dp }

            Surface(
                onClick = onSelfCallClick,
                shape = RoundedCornerShape(cornerRadius),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = shadowElevation,
                border = BorderStroke(
                    1.dp,
                    if (isCallActive) RelayTheme.colors.success else Color.White.copy(alpha = 0.22f),
                ),
                modifier = Modifier
                    .width(targetWidth)
                    .height(dockHeight)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (isOnJarvisTab) {
                            "Self Call (AI) with $cleanName: $horizontalInfoPhrase"
                        } else {
                            "Self Call (AI) with $cleanName"
                        }
                    },
            ) {
                AnimatedContent(
                    targetState = isOnJarvisTab,
                    transitionSpec = {
                        fadeIn(tween(180, delayMillis = 50)) togetherWith fadeOut(tween(110))
                    },
                    label = "jarvis_dock_content",
                ) { expanded ->
                    if (!expanded) {
                        // Floating compact pill across dialer/contacts/recent tabs
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .graphicsLayer {
                                        scaleX = pulse
                                        scaleY = pulse
                                    }
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = 0.24f),
                                                Color.White.copy(alpha = 0.12f),
                                            ),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = cleanName,
                                style = RelayTextTokens.titleMd.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (attentionCount > 0 || isCallActive) {
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isCallActive) RelayTheme.colors.success else Color(0xFFFBBF24),
                                        ),
                                )
                            }
                        }
                    } else {
                        // Expanded wide horizontal hero button anchored below on Jarvis tab
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .graphicsLayer {
                                        scaleX = pulse
                                        scaleY = pulse
                                    }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "Talk & Chat with $cleanName",
                                    style = RelayTextTokens.titleMd.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = horizontalInfoPhrase,
                                    style = RelayTextTokens.bodySm,
                                    color = Color.White.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.18f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Call,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Self Call (AI)",
                                        style = RelayTextTokens.labelSm.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun buildJarvisDockInfoPhrase(
    activeMode: AssistantMode,
    voiceName: String,
    attentionCount: Int,
    pendingSchedulesCount: Int,
    isCallActive: Boolean,
    activeExpiresAtMs: Long = 0L,
): String {
    val cleanVoice = voiceName.trim().substringBefore(" ").ifEmpty { "Charon" }
    val nowMs = System.currentTimeMillis()
    val modeLabelWithTimer = if (activeMode != AssistantMode.OFF && activeExpiresAtMs > nowMs) {
        "${activeMode.label} (${com.callpilot.phone.ai.ModeScheduleManager.formatRemainingShort(activeExpiresAtMs, nowMs)})"
    } else {
        activeMode.label
    }
    return when {
        isCallActive -> "Live Self Call active • Tap to resume voice & chat"
        attentionCount > 0 -> "$modeLabelWithTimer • $attentionCount urgent • $cleanVoice voice & chat"
        pendingSchedulesCount > 0 -> "$modeLabelWithTimer • $pendingSchedulesCount scheduled • $cleanVoice ready"
        else -> "$modeLabelWithTimer mode • $cleanVoice voice"
    }
}
