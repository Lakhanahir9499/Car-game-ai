package com.example.game.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.game.model.BodyKitType
import com.example.game.model.CarPaint
import com.example.game.model.ControlMode
import com.example.game.model.GamePhase
import com.example.game.model.HudSnapshot
import com.example.game.model.SuspensionMode
import com.example.game.model.TimeOfDay
import com.example.ui.theme.BrakeAmber
import com.example.ui.theme.CrashFlashCream
import com.example.ui.theme.GlassButtonIdle
import com.example.ui.theme.GlassButtonPressed
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import com.example.ui.theme.NearMissGreen
import com.example.ui.theme.NightBorder
import com.example.ui.theme.NightIndigo
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightSurfaceDeep
import com.example.ui.theme.NitroRed
import com.example.ui.theme.NitroRedBright
import com.example.ui.theme.SpeedCyan
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SpeedLinesOverlay(
    intensity: Float,
    nitroActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeAlpha = if (nitroActive) maxOf(intensity, 0.72f) else intensity * 0.48f
    if (activeAlpha <= 0.05f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.44f
        val outerR = maxOf(size.width, size.height) * 0.76f
        val lineCount = 22
        val color = if (nitroActive) SpeedCyan else Color.White

        for (i in 0 until lineCount) {
            val angle = (i.toFloat() / lineCount) * (Math.PI * 2.0)
            val innerR = minOf(size.width, size.height) * (0.42f + ((i * 37) % 10) * 0.015f)
            val stroke = if (i % 3 == 0) 2.8f else 1.5f
            val alpha = activeAlpha * (0.24f + ((i * 19) % 10) * 0.035f)
            drawLine(
                color = color.copy(alpha = alpha.coerceIn(0f, 0.55f)),
                start = Offset(cx + (cos(angle) * innerR).toFloat(), cy + (sin(angle) * innerR).toFloat()),
                end = Offset(cx + (cos(angle) * outerR).toFloat(), cy + (sin(angle) * outerR).toFloat()),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun CrashFlashOverlay(alpha: Float, modifier: Modifier = Modifier) {
    if (alpha <= 0.01f) return
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CrashFlashCream.copy(alpha = alpha.coerceIn(0f, 0.9f))),
    )
}

@Composable
fun TopTelemetryHud(
    hud: HudSnapshot,
    onToggleMute: () -> Unit,
    onCycleSuspension: () -> Unit,
    onPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textShadow = remember { Shadow(color = Color.Black.copy(alpha = 0.85f), offset = Offset(0f, 3f), blurRadius = 6f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = stringResource(R.string.score_label),
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = HudTextSecondary,
                )
                Text(
                    text = hud.score.toString(),
                    style = MaterialTheme.typography.headlineMedium.copy(shadow = textShadow),
                    color = HudTextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallStatusPill(
                        label = when (hud.timeOfDay) {
                            TimeOfDay.DAY -> stringResource(R.string.day_label)
                            TimeOfDay.DUSK -> stringResource(R.string.dusk_label)
                            TimeOfDay.NIGHT -> stringResource(R.string.night_label)
                        },
                        icon = {
                            Icon(
                                imageVector = when (hud.timeOfDay) {
                                    TimeOfDay.DAY -> Icons.Rounded.WbSunny
                                    TimeOfDay.DUSK -> Icons.Rounded.WbTwilight
                                    TimeOfDay.NIGHT -> Icons.Rounded.NightsStay
                                },
                                contentDescription = null,
                                tint = GoldAccent,
                                modifier = Modifier.size(12.dp),
                            )
                        },
                    )
                    SmallStatusPill(
                        label = stringResource(R.string.fps_fmt, hud.fps),
                        accent = if (hud.fps >= 50) NearMissGreen else BrakeAmber,
                    )
                }
                if (hud.instanceCount > 0) {
                    Spacer(Modifier.height(3.dp))
                    SmallStatusPill(
                        label = stringResource(R.string.engine_stats_fmt, hud.instanceCount, hud.drawCalls),
                        accent = SpeedCyan,
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = hud.speedKmh.toString(),
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, shadow = textShadow),
                        color = when {
                            hud.nitroActive -> SpeedCyan
                            hud.braking -> BrakeAmber
                            else -> HudTextPrimary
                        },
                    )
                    Text(
                        text = stringResource(R.string.speed_unit),
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = HudTextSecondary,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
                val frac = (hud.speedKmh / 350f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .width(86.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(NightIndigo.copy(alpha = 0.6f))
                        .border(0.5.dp, NightBorder, RoundedCornerShape(4.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(frac)
                            .height(5.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = if (hud.nitroActive) listOf(SpeedCyan, NitroRedBright) else listOf(GoldAccent, NitroRed),
                                ),
                            ),
                    )
                }
                Spacer(Modifier.height(3.dp))
                SmallStatusPill(
                    label = "${hud.bodyKit.label} • ${hud.suspensionMode.label}",
                    accent = HudTextSecondary,
                )
                if (hud.phase == GamePhase.PLAYING) {
                    Spacer(Modifier.height(3.dp))
                    SuspensionRollBar(roll = hud.susRoll, heave = hud.susHeave)
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stringResource(R.string.best_label),
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = GoldAccent,
                )
                Text(
                    text = hud.bestScore.toString(),
                    style = MaterialTheme.typography.titleLarge.copy(shadow = textShadow),
                    color = HudTextPrimary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onCycleSuspension,
                        modifier = Modifier.testTag("toggle_suspension_button"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    when (hud.suspensionMode) {
                                        SuspensionMode.TRACK -> NitroRed.copy(alpha = 0.85f)
                                        SuspensionMode.SPORT -> GoldAccent.copy(alpha = 0.7f)
                                        SuspensionMode.COMFORT -> NightSurface
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = hud.suspensionMode.label,
                                tint = HudTextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleMute,
                        modifier = Modifier.testTag("toggle_mute_button"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(NightSurface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (hud.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (hud.muted) stringResource(R.string.sound_off_desc) else stringResource(R.string.sound_on_desc),
                                tint = HudTextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (hud.phase == GamePhase.PLAYING) {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier.testTag("pause_button"),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(NightSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = stringResource(R.string.pause_desc),
                                    tint = HudTextPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallStatusPill(
    label: String,
    accent: Color = HudTextPrimary,
    icon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NightSurface.copy(alpha = 0.72f))
            .border(0.75.dp, NightBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        icon?.invoke()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = accent,
        )
    }
}

@Composable
private fun SuspensionRollBar(roll: Float, heave: Float) {
    Canvas(
        modifier = Modifier
            .width(64.dp)
            .height(10.dp),
    ) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f + (heave * 24f).coerceIn(-2.5f, 2.5f)
        val tilt = (roll * 46f).coerceIn(-4f, 4f)
        drawLine(
            color = Color.White.copy(alpha = 0.25f),
            start = Offset(cx - 26f, size.height * 0.5f),
            end = Offset(cx + 26f, size.height * 0.5f),
            strokeWidth = 1.5f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = SpeedCyan.copy(alpha = 0.9f),
            start = Offset(cx - 20f, cy + tilt),
            end = Offset(cx + 20f, cy - tilt),
            strokeWidth = 3f,
            cap = StrokeCap.Round,
        )
        drawCircle(color = GoldAccent, radius = 2.6f, center = Offset(cx - 20f, cy + tilt))
        drawCircle(color = GoldAccent, radius = 2.6f, center = Offset(cx + 20f, cy - tilt))
    }
}

@Composable
fun NearMissBanner(
    nearMissId: Int,
    bonus: Int,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    var shownBonus by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(nearMissId) {
        if (nearMissId > 0) {
            shownBonus = bonus.toFloat()
            visible = true
            delay(850)
            visible = false
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.75f, animationSpec = spring()),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            color = NightSurfaceDeep,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.border(1.2.dp, NearMissGreen, RoundedCornerShape(14.dp)),
        ) {
            Text(
                text = stringResource(R.string.near_miss_bonus, shownBonus.toInt()),
                style = MaterialTheme.typography.labelLarge.copy(fontStyle = FontStyle.Italic),
                color = NearMissGreen,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun TouchControlPad(
    showSteerButtons: Boolean,
    onLeftChange: (Boolean) -> Unit,
    onRightChange: (Boolean) -> Unit,
    onBrakeChange: (Boolean) -> Unit,
    onNitroChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (showSteerButtons) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(NightIndigo.copy(alpha = 0.62f))
                    .border(1.dp, NightBorder, RoundedCornerShape(22.dp))
                    .padding(7.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HoldControlButton(
                    tag = "steer_left_button",
                    contentDescriptionText = stringResource(R.string.steer_left_desc),
                    widthDp = 70, heightDp = 62,
                    idleColor = GlassButtonIdle, pressedColor = GlassButtonPressed,
                    onHoldChange = onLeftChange,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = HudTextPrimary, modifier = Modifier.size(30.dp))
                }
                HoldControlButton(
                    tag = "steer_right_button",
                    contentDescriptionText = stringResource(R.string.steer_right_desc),
                    widthDp = 70, heightDp = 62,
                    idleColor = GlassButtonIdle, pressedColor = GlassButtonPressed,
                    onHoldChange = onRightChange,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = HudTextPrimary, modifier = Modifier.size(30.dp))
                }
            }
        } else {
            Spacer(Modifier.width(1.dp))
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(22.dp))
                .background(NightIndigo.copy(alpha = 0.62f))
                .border(1.dp, NightBorder, RoundedCornerShape(22.dp))
                .padding(7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HoldControlButton(
                tag = "brake_button",
                contentDescriptionText = stringResource(R.string.brake_label),
                widthDp = 72, heightDp = 62,
                idleColor = GlassButtonIdle, pressedColor = BrakeAmber.copy(alpha = 0.85f),
                onHoldChange = onBrakeChange,
            ) {
                Text(stringResource(R.string.brake_label), style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp), color = HudTextPrimary)
            }
            HoldControlButton(
                tag = "nitro_button",
                contentDescriptionText = stringResource(R.string.nitro_label),
                widthDp = 78, heightDp = 62,
                idleColor = NitroRed.copy(alpha = 0.90f), pressedColor = SpeedCyan.copy(alpha = 0.95f),
                onHoldChange = onNitroChange,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Bolt, null, tint = HudTextPrimary, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.nitro_label), style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp), color = HudTextPrimary)
                }
            }
        }
    }
}

@Composable
private fun HoldControlButton(
    tag: String,
    contentDescriptionText: String,
    widthDp: Int,
    heightDp: Int,
    idleColor: Color,
    pressedColor: Color,
    onHoldChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(stiffness = 700f, dampingRatio = 0.6f),
        label = "padScale",
    )

    Box(
        modifier = Modifier
            .testTag(tag)
            .semantics { contentDescription = contentDescriptionText }
            .scale(scale)
            .size(width = widthDp.dp, height = heightDp.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (pressed) pressedColor else idleColor)
            .border(1.dp, Color.White.copy(alpha = if (pressed) 0.7f else 0.28f), RoundedCornerShape(15.dp))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val anyDown = event.changes.any { it.pressed }
                        if (anyDown != pressed) {
                            pressed = anyDown
                            onHoldChange(anyDown)
                            if (anyDown) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        event.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
fun MenuOverlay(
    hud: HudSnapshot,
    onStart: () -> Unit,
    onOpenGarage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0x661A1238), Color(0x88160E30), Color(0xBA120A26)),
                ),
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (hud.bestScore > 0) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(NightSurface)
                        .border(1.dp, GoldAccent.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.EmojiEvents, null, tint = GoldAccent, modifier = Modifier.size(18.dp))
                    Text("${stringResource(R.string.best_label)} ${hud.bestScore}", style = MaterialTheme.typography.labelLarge, color = GoldAccent)
                }
            }

            Text(
                text = stringResource(R.string.game_title),
                style = MaterialTheme.typography.displayLarge.copy(
                    shadow = Shadow(color = NitroRed.copy(alpha = 0.7f), offset = Offset(0f, 6f), blurRadius = 20f),
                ),
                color = HudTextPrimary,
                textAlign = TextAlign.Center,
            )

            Text(
                text = stringResource(R.string.game_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = HudTextSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onOpenGarage,
                    colors = ButtonDefaults.buttonColors(containerColor = NightSurfaceDeep),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .testTag("open_garage_button")
                        .height(56.dp)
                        .border(1.dp, SpeedCyan.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                ) {
                    Icon(Icons.Rounded.Build, null, tint = SpeedCyan, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.garage_label), style = MaterialTheme.typography.labelLarge, color = SpeedCyan)
                }

                Button(
                    onClick = onStart,
                    colors = ButtonDefaults.buttonColors(containerColor = NitroRed),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .testTag("start_race_button")
                        .height(56.dp)
                        .widthIn(min = 180.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = HudTextPrimary, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.start_race), style = MaterialTheme.typography.titleLarge.copy(fontStyle = FontStyle.Italic), color = HudTextPrimary)
                }
            }

            Text(
                text = stringResource(R.string.controls_hint),
                style = MaterialTheme.typography.labelSmall,
                color = HudTextSecondary.copy(alpha = 0.80f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Interactive Custom Garage bottom drawer positioned below the live spinning rear-3/4 showcase car
 * so the player sees Body Kits, Blender GT3 Wing, PBR Clearcoat Paint, HDRI Reflections, Camber & Suspension LIVE!
 */
@Composable
fun GarageOverlay(
    hud: HudSnapshot,
    onSelectBodyKit: (BodyKitType) -> Unit,
    onSelectPaint: (CarPaint) -> Unit,
    onSelectSuspension: (SuspensionMode) -> Unit,
    onSelectControlMode: (ControlMode) -> Unit,
    onToggleMotionBlur: () -> Unit,
    onToggleShadows: () -> Unit,
    onToggleClouds: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(NightSurfaceDeep.copy(alpha = 0.90f))
                .border(1.dp, NightBorder, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.garage_title), style = MaterialTheme.typography.titleLarge.copy(fontStyle = FontStyle.Italic), color = HudTextPrimary)
                    if (hud.bodyKit == BodyKitType.GT3 || hud.bodyKit == BodyKitType.TRACK) {
                        SmallStatusPill(label = stringResource(R.string.blender_badge), accent = SpeedCyan)
                    }
                }
                Button(
                    onClick = onClose,
                    colors = ButtonDefaults.buttonColors(containerColor = NitroRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("garage_done_button").height(48.dp),
                ) {
                    Text(stringResource(R.string.done_label), style = MaterialTheme.typography.labelLarge, color = HudTextPrimary)
                }
            }

            // Custom Body Kits
            SectionHeader(stringResource(R.string.body_kit_label))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (kit in BodyKitType.entries) {
                    val selected = hud.bodyKit == kit
                    OptionChip(
                        label = kit.label,
                        selected = selected,
                        accent = SpeedCyan,
                        onClick = { onSelectBodyKit(kit) },
                        modifier = Modifier.weight(1f).testTag("body_kit_${kit.name.lowercase()}"),
                    )
                }
            }

            // PBR Clearcoat Paint Swatches
            SectionHeader(stringResource(R.string.paint_label))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (paint in CarPaint.entries) {
                    val selected = hud.carPaint == paint
                    Box(
                        modifier = Modifier
                            .testTag("paint_${paint.name.lowercase()}")
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onSelectPaint(paint) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (selected) 40.dp else 32.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF000000.toInt() or paint.hex))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color.White else NightBorder,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = paint.label,
                                    tint = if (paint == CarPaint.PEARL || paint == CarPaint.SUNBURST) Color.Black else Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Suspension & Stance
            SectionHeader(stringResource(R.string.suspension_label))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (mode in SuspensionMode.entries) {
                    val selected = hud.suspensionMode == mode
                    OptionChip(
                        label = mode.label,
                        selected = selected,
                        accent = GoldAccent,
                        onClick = { onSelectSuspension(mode) },
                        modifier = Modifier.weight(1f).testTag("suspension_${mode.name.lowercase()}"),
                    )
                }
            }

            // Steering Control Mode
            SectionHeader(stringResource(R.string.steer_mode_label))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (mode in ControlMode.entries) {
                    val selected = hud.controlMode == mode
                    OptionChip(
                        label = mode.label,
                        selected = selected,
                        accent = SpeedCyan,
                        onClick = { onSelectControlMode(mode) },
                        modifier = Modifier.weight(1f).testTag("control_${mode.name.lowercase()}"),
                    )
                }
            }

            // Render Engine Toggles (Motion Blur / Shadow Map / Volumetric Clouds)
            SectionHeader(stringResource(R.string.graphics_label))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OptionChip(
                    label = stringResource(R.string.motion_blur_label),
                    selected = hud.motionBlurEnabled,
                    accent = NearMissGreen,
                    onClick = onToggleMotionBlur,
                    icon = { Icon(Icons.Rounded.AutoAwesome, null, tint = if (hud.motionBlurEnabled) NearMissGreen else HudTextSecondary, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.weight(1f).testTag("toggle_blur_button"),
                )
                OptionChip(
                    label = stringResource(R.string.shadows_label),
                    selected = hud.shadowsEnabled,
                    accent = NearMissGreen,
                    onClick = onToggleShadows,
                    modifier = Modifier.weight(1f).testTag("toggle_shadows_button"),
                )
                OptionChip(
                    label = stringResource(R.string.clouds_label),
                    selected = hud.volumetricCloudsEnabled,
                    accent = NearMissGreen,
                    onClick = onToggleClouds,
                    icon = { Icon(Icons.Rounded.Cloud, null, tint = if (hud.volumetricCloudsEnabled) NearMissGreen else HudTextSecondary, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.weight(1f).testTag("toggle_clouds_button"),
                )
            }

            Text(
                text = stringResource(R.string.custom_models_hint),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = HudTextSecondary.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = HudTextSecondary,
    )
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        color = if (selected) accent.copy(alpha = 0.20f) else NightSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .height(48.dp)
            .border(1.2.dp, if (selected) accent else NightBorder, RoundedCornerShape(12.dp)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            icon?.let {
                it()
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.5.sp),
                color = if (selected) accent else HudTextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun GameOverOverlay(
    hud: HudSnapshot,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xB8160E2E))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(NightSurfaceDeep)
                .border(1.2.dp, NitroRed.copy(alpha = 0.65f), RoundedCornerShape(26.dp))
                .padding(horizontal = 28.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.crashed_title), style = MaterialTheme.typography.displayLarge.copy(fontSize = 36.sp), color = NitroRedBright)

            if (hud.isNewBest) {
                Surface(
                    color = GoldAccent.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.border(1.dp, GoldAccent, RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        stringResource(R.string.new_best_badge),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = GoldAccent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }

            Text(stringResource(R.string.your_score_fmt, hud.score), style = MaterialTheme.typography.headlineMedium, color = HudTextPrimary)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.EmojiEvents, null, tint = GoldAccent, modifier = Modifier.size(18.dp))
                Text("${stringResource(R.string.best_label)}: ${hud.bestScore}", style = MaterialTheme.typography.titleMedium, color = GoldAccent)
            }

            Spacer(Modifier.height(6.dp))

            Button(
                onClick = onRestart,
                colors = ButtonDefaults.buttonColors(containerColor = NitroRed),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("play_again_button").fillMaxWidth().height(54.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = HudTextPrimary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.play_again), style = MaterialTheme.typography.titleLarge.copy(fontStyle = FontStyle.Italic), color = HudTextPrimary)
            }
        }
    }
}

@Composable
fun PausedOverlay(
    onResume: () -> Unit,
    onOpenGarage: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xAA120C2A))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(NightSurfaceDeep)
                .border(1.dp, NightBorder, RoundedCornerShape(24.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.paused_title), style = MaterialTheme.typography.headlineMedium, color = HudTextPrimary)
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(containerColor = NitroRed),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("resume_button").fillMaxWidth().height(52.dp),
            ) {
                Text(stringResource(R.string.resume_label), style = MaterialTheme.typography.labelLarge, color = HudTextPrimary)
            }
            Button(
                onClick = onOpenGarage,
                colors = ButtonDefaults.buttonColors(containerColor = NightSurface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .testTag("pause_garage_button")
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, SpeedCyan.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
            ) {
                Icon(Icons.Rounded.Build, null, tint = SpeedCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.garage_label), style = MaterialTheme.typography.labelLarge, color = SpeedCyan)
            }
            Button(
                onClick = onRestart,
                colors = ButtonDefaults.buttonColors(containerColor = GlassButtonIdle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("restart_from_pause_button").fillMaxWidth().height(52.dp),
            ) {
                Text(stringResource(R.string.restart_label), style = MaterialTheme.typography.labelLarge, color = HudTextPrimary)
            }
        }
    }
}
