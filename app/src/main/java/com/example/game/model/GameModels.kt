package com.example.game.model

import android.content.Context
import android.content.SharedPreferences

enum class GamePhase {
    MENU,
    PLAYING,
    PAUSED,
    CRASHING,
    GAME_OVER,
}

enum class TimeOfDay {
    DAY,
    DUSK,
    NIGHT,
}

enum class ControlMode(val label: String) {
    BOTH("BOTH"),
    BUTTONS("BUTTONS"),
    DRAG("DRAG"),
}

enum class BodyKitType(val label: String, val rideDrop: Float, val camberRad: Float) {
    STOCK("STOCK", 0f, 0f),
    STREET("STREET", -0.04f, -0.03f),
    GT3("GT3", -0.07f, -0.07f),
    TRACK("TRACK", -0.10f, -0.11f),
}

enum class SuspensionMode(val label: String, val stiffness: Float, val damping: Float, val rollScale: Float, val drop: Float) {
    COMFORT("COMFORT", 78f, 9.5f, 0.088f, 0f),
    SPORT("SPORT", 175f, 20f, 0.042f, -0.055f),
    TRACK("TRACK", 280f, 29f, 0.022f, -0.095f),
}

enum class CarPaint(val label: String, val hex: Int) {
    CRIMSON("Rosso", 0x9E1B24),
    COBALT("Navy", 0x1D3B6E),
    SUNBURST("Bronze", 0x9E6F3A),
    EMERALD("BRG", 0x1D4A38),
    PEARL("Quartz", 0xDFE3E8),
    STEALTH("Graphite", 0x282C34),
}

data class HudSnapshot(
    val phase: GamePhase = GamePhase.MENU,
    val score: Int = 0,
    val bestScore: Int = 0,
    val speedKmh: Int = 0,
    val nitroActive: Boolean = false,
    val braking: Boolean = false,
    val isNewBest: Boolean = false,
    val fps: Int = 60,
    val timeOfDay: TimeOfDay = TimeOfDay.DUSK,
    val nearMissBonus: Int = 0,
    val nearMissId: Int = 0,
    val flashAlpha: Float = 0f,
    val speedIntensity: Float = 0f,
    val suspensionMode: SuspensionMode = SuspensionMode.SPORT,
    val controlMode: ControlMode = ControlMode.BOTH,
    val bodyKit: BodyKitType = BodyKitType.GT3,
    val carPaint: CarPaint = CarPaint.CRIMSON,
    val motionBlurEnabled: Boolean = true,
    val shadowsEnabled: Boolean = true,
    val volumetricCloudsEnabled: Boolean = true,
    val muted: Boolean = false,
    val steerDir: Float = 0f,
    val susHeave: Float = 0f,
    val susRoll: Float = 0f,
    val drawCalls: Int = 0,
    val instanceCount: Int = 0,
    val showGarage: Boolean = false,
)

class InputState {
    @Volatile var left: Boolean = false
    @Volatile var right: Boolean = false
    @Volatile var brake: Boolean = false
    @Volatile var nitro: Boolean = false
    @Volatile var analogSteer: Float = 0f

    fun clear() {
        left = false
        right = false
        brake = false
        nitro = false
        analogSteer = 0f
    }
}

class GamePreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getBestScore(): Int = prefs.getInt(KEY_BEST_SCORE, 0)
    fun saveBestScore(score: Int) = prefs.edit().putInt(KEY_BEST_SCORE, score).apply()

    fun isMuted(): Boolean = prefs.getBoolean(KEY_MUTED, false)
    fun setMuted(muted: Boolean) = prefs.edit().putBoolean(KEY_MUTED, muted).apply()

    fun getSuspensionMode(): SuspensionMode {
        val raw = prefs.getString(KEY_SUSPENSION, SuspensionMode.SPORT.name)
        return SuspensionMode.entries.firstOrNull { it.name == raw } ?: SuspensionMode.SPORT
    }
    fun setSuspensionMode(mode: SuspensionMode) = prefs.edit().putString(KEY_SUSPENSION, mode.name).apply()

    fun getControlMode(): ControlMode {
        val raw = prefs.getString(KEY_CONTROL_MODE, ControlMode.BOTH.name)
        return ControlMode.entries.firstOrNull { it.name == raw } ?: ControlMode.BOTH
    }
    fun setControlMode(mode: ControlMode) = prefs.edit().putString(KEY_CONTROL_MODE, mode.name).apply()

    fun getBodyKit(): BodyKitType {
        val raw = prefs.getString(KEY_BODY_KIT, BodyKitType.GT3.name)
        return BodyKitType.entries.firstOrNull { it.name == raw } ?: BodyKitType.GT3
    }
    fun setBodyKit(kit: BodyKitType) = prefs.edit().putString(KEY_BODY_KIT, kit.name).apply()

    fun getCarPaint(): CarPaint {
        val raw = prefs.getString(KEY_CAR_PAINT, CarPaint.CRIMSON.name)
        return CarPaint.entries.firstOrNull { it.name == raw } ?: CarPaint.CRIMSON
    }
    fun setCarPaint(paint: CarPaint) = prefs.edit().putString(KEY_CAR_PAINT, paint.name).apply()

    fun isMotionBlurEnabled(): Boolean = prefs.getBoolean(KEY_MOTION_BLUR, true)
    fun setMotionBlurEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_MOTION_BLUR, enabled).apply()

    fun isShadowsEnabled(): Boolean = prefs.getBoolean(KEY_SHADOWS, true)
    fun setShadowsEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_SHADOWS, enabled).apply()

    fun isVolumetricCloudsEnabled(): Boolean = prefs.getBoolean(KEY_CLOUDS, true)
    fun setVolumetricCloudsEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_CLOUDS, enabled).apply()

    companion object {
        private const val PREFS_NAME = "highway_racer_3d_prefs"
        private const val KEY_BEST_SCORE = "best_score"
        private const val KEY_MUTED = "muted"
        private const val KEY_SUSPENSION = "suspension_mode"
        private const val KEY_CONTROL_MODE = "control_mode"
        private const val KEY_BODY_KIT = "body_kit"
        private const val KEY_CAR_PAINT = "car_paint"
        private const val KEY_MOTION_BLUR = "motion_blur"
        private const val KEY_SHADOWS = "shadows"
        private const val KEY_CLOUDS = "volumetric_clouds"
    }
}
