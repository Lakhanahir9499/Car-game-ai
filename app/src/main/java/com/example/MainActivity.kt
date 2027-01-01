package com.example

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.game.engine.AudioEngine
import com.example.game.engine.GameWorld
import com.example.game.engine.HighwayRenderer
import com.example.game.model.ControlMode
import com.example.game.model.GamePhase
import com.example.game.model.GamePreferences
import com.example.game.ui.CrashFlashOverlay
import com.example.game.ui.GameOverOverlay
import com.example.game.ui.GarageOverlay
import com.example.game.ui.HighwayGlSurface
import com.example.game.ui.MenuOverlay
import com.example.game.ui.NearMissBanner
import com.example.game.ui.PausedOverlay
import com.example.game.ui.SpeedLinesOverlay
import com.example.game.ui.TopTelemetryHud
import com.example.game.ui.TouchControlPad
import com.example.game.ui.supportsOpenGlEs3
import com.example.ui.theme.HighwayRacerTheme
import com.example.ui.theme.NightIndigo

class MainActivity : ComponentActivity() {

    private lateinit var preferences: GamePreferences
    private lateinit var audioEngine: AudioEngine
    private lateinit var world: GameWorld
    private lateinit var renderer: HighwayRenderer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        window.decorView.post {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.navigationBars())
            }
        }

        preferences = GamePreferences(applicationContext)
        audioEngine = AudioEngine()
        world = GameWorld(
            initialBestScore = preferences.getBestScore(),
            initialSuspension = preferences.getSuspensionMode(),
            initialControlMode = preferences.getControlMode(),
            initialBodyKit = preferences.getBodyKit(),
            initialPaint = preferences.getCarPaint(),
            initialMuted = preferences.isMuted(),
            initialMotionBlur = preferences.isMotionBlurEnabled(),
            initialShadows = preferences.isShadowsEnabled(),
            initialClouds = preferences.isVolumetricCloudsEnabled(),
            audioEngine = audioEngine,
        ).apply {
            setOnBestScoreSaved { best -> preferences.saveBestScore(best) }
        }
        renderer = HighwayRenderer(applicationContext, world)

        val hasEs3 = supportsOpenGlEs3(this)

        setContent {
            HighwayRacerTheme {
                if (!hasEs3) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(NightIndigo)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.gles_error),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val hud by renderer.hudState.collectAsStateWithLifecycle()

                    BackHandler(enabled = hud.showGarage) {
                        world.showGarage = false
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        HighwayGlSurface(
                            renderer = renderer,
                            modifier = Modifier.fillMaxSize(),
                        )

                        if (hud.phase == GamePhase.PLAYING) {
                            SpeedLinesOverlay(
                                intensity = hud.speedIntensity,
                                nitroActive = hud.nitroActive,
                            )
                        }

                        // Silky-smooth direct thumb-drag steering layer (active in BOTH & DRAG modes)
                        if (hud.phase == GamePhase.PLAYING && hud.controlMode != ControlMode.BUTTONS && !hud.showGarage) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(hud.controlMode) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = { world.input.analogSteer = 0f },
                                            onDragCancel = { world.input.analogSteer = 0f },
                                            onHorizontalDrag = { change, dragAmount ->
                                                change.consume()
                                                val delta = dragAmount / (size.width * 0.14f)
                                                world.input.analogSteer = (world.input.analogSteer + delta).coerceIn(-1f, 1f)
                                            },
                                        )
                                    },
                            )
                        }

                        CrashFlashOverlay(alpha = hud.flashAlpha)

                        if (!hud.showGarage) {
                            TopTelemetryHud(
                                hud = hud,
                                onToggleMute = {
                                    val muted = world.toggleMute()
                                    preferences.setMuted(muted)
                                },
                                onCycleSuspension = {
                                    val mode = world.cycleSuspensionMode()
                                    preferences.setSuspensionMode(mode)
                                },
                                onPause = { world.pauseRace() },
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        }

                        NearMissBanner(
                            nearMissId = hud.nearMissId,
                            bonus = hud.nearMissBonus,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 128.dp),
                        )

                        AnimatedVisibility(
                            visible = hud.phase == GamePhase.PLAYING,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.align(Alignment.BottomCenter),
                        ) {
                            TouchControlPad(
                                showSteerButtons = hud.controlMode != ControlMode.DRAG,
                                onLeftChange = { world.input.left = it },
                                onRightChange = { world.input.right = it },
                                onBrakeChange = { world.input.brake = it },
                                onNitroChange = { world.input.nitro = it },
                            )
                        }

                        AnimatedVisibility(
                            visible = hud.phase == GamePhase.MENU && !hud.showGarage,
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            MenuOverlay(
                                hud = hud,
                                onStart = {
                                    audioEngine.start()
                                    world.startRace()
                                },
                                onOpenGarage = { world.showGarage = true },
                            )
                        }

                        AnimatedVisibility(
                            visible = hud.phase == GamePhase.PAUSED && !hud.showGarage,
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            PausedOverlay(
                                onResume = {
                                    audioEngine.start()
                                    world.resumeRace()
                                },
                                onOpenGarage = { world.showGarage = true },
                                onRestart = {
                                    audioEngine.start()
                                    world.startRace()
                                },
                            )
                        }

                        AnimatedVisibility(
                            visible = hud.showGarage,
                            enter = slideInVertically { it } + fadeIn(),
                            exit = slideOutVertically { it } + fadeOut(),
                        ) {
                            GarageOverlay(
                                hud = hud,
                                onSelectBodyKit = { kit ->
                                    world.bodyKit = kit
                                    preferences.setBodyKit(kit)
                                },
                                onSelectPaint = { paint ->
                                    world.applyPaint(paint)
                                    preferences.setCarPaint(paint)
                                },
                                onSelectSuspension = { mode ->
                                    world.suspensionMode = mode
                                    preferences.setSuspensionMode(mode)
                                },
                                onSelectControlMode = { mode ->
                                    world.controlMode = mode
                                    world.input.clear()
                                    preferences.setControlMode(mode)
                                },
                                onToggleMotionBlur = {
                                    world.motionBlurEnabled = !world.motionBlurEnabled
                                    preferences.setMotionBlurEnabled(world.motionBlurEnabled)
                                },
                                onToggleShadows = {
                                    world.shadowsEnabled = !world.shadowsEnabled
                                    preferences.setShadowsEnabled(world.shadowsEnabled)
                                },
                                onToggleClouds = {
                                    world.volumetricCloudsEnabled = !world.volumetricCloudsEnabled
                                    preferences.setVolumetricCloudsEnabled(world.volumetricCloudsEnabled)
                                },
                                onClose = { world.showGarage = false },
                            )
                        }

                        AnimatedVisibility(
                            visible = hud.phase == GamePhase.GAME_OVER,
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            GameOverOverlay(
                                hud = hud,
                                onRestart = {
                                    audioEngine.start()
                                    world.startRace()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (world.phase == GamePhase.PLAYING) {
            audioEngine.start()
            audioEngine.setPlaying(true)
        }
    }

    override fun onPause() {
        super.onPause()
        world.input.clear()
        if (world.phase == GamePhase.PLAYING) {
            world.pauseRace()
        }
        audioEngine.setPlaying(false)
        audioEngine.release()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (handleKey(keyCode, true)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (handleKey(keyCode, false)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun handleKey(keyCode: Int, down: Boolean): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> {
                world.input.left = down; true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> {
                world.input.right = down; true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> {
                world.input.brake = down; true
            }
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> {
                if (down && (world.phase == GamePhase.MENU || world.phase == GamePhase.GAME_OVER) && keyCode == KeyEvent.KEYCODE_SPACE && !world.showGarage) {
                    audioEngine.start()
                    world.startRace()
                } else {
                    world.input.nitro = down
                }
                true
            }
            else -> false
        }
    }
}
