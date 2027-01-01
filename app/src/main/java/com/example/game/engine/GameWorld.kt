package com.example.game.engine

import com.example.game.model.BodyKitType
import com.example.game.model.CarPaint
import com.example.game.model.GamePhase
import com.example.game.model.HudSnapshot
import com.example.game.model.InputState
import com.example.game.model.SuspensionMode
import com.example.game.model.TimeOfDay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

class CarEntity(
    val colorLinear: Rgb,
    val isPlayer: Boolean = false,
) {
    val pos = Vec3()
    val rot = Vec3()
    var wheelSpin = 0f
    var frontWheelYaw = 0f
    var nearMissAwarded = false
}

class TreeEntity(var x: Float, var z: Float, var scale: Float)

class LampEntity(var side: Float, var z: Float)

class GuardrailPost(var side: Float, var z: Float)

class WreckBody(
    val isPlayer: Boolean,
    val trafficIndex: Int,
    val isWheel: Boolean,
    val wheelIndex: Int,
    val pos: Vec3 = Vec3(),
    val rot: Vec3 = Vec3(),
    var vx: Float = 0f,
    var vy: Float = 0f,
    var vz: Float = 0f,
    var rx: Float = 0f,
    var ry: Float = 0f,
    var rz: Float = 0f,
)

enum class ParticleType { DEBRIS_RED, DEBRIS_GLASS, SPARK, SMOKE }

class Particle(val type: ParticleType) {
    var active = false
    var life = 0f
    var maxLife = 1f
    val pos = Vec3()
    val rot = Vec3()
    var vx = 0f
    var vy = 0f
    var vz = 0f
    var scale = 1f
}

private class DayNightPreset(
    val skyTop: Rgb,
    val skyHorizon: Rgb,
    val fog: Rgb,
    val sunColor: Rgb,
    val envGround: Rgb,
    val sunIntensity: Float,
    val hemiIntensity: Float,
    val exposure: Float,
    val nightGlow: Float,
    val sunScreenX: Float,
    val sunScreenY: Float,
    val sunDirX: Float,
    val sunDirY: Float,
    val sunDirZ: Float,
    val timeOfDay: TimeOfDay,
)

class GameWorld(
    initialBestScore: Int,
    initialSuspension: SuspensionMode,
    initialBodyKit: BodyKitType,
    initialPaint: CarPaint,
    initialMuted: Boolean,
    initialMotionBlur: Boolean,
    initialShadows: Boolean,
    initialClouds: Boolean,
    private val audioEngine: AudioEngine,
) {
    private val rng = Random(System.nanoTime())

    val input = InputState()

    var phase: GamePhase = GamePhase.MENU
        private set
    var bestScore: Int = initialBestScore
        private set
    var suspensionMode: SuspensionMode = initialSuspension
    var bodyKit: BodyKitType = initialBodyKit
    var carPaint: CarPaint = initialPaint
    var muted: Boolean = initialMuted
    var motionBlurEnabled: Boolean = initialMotionBlur
    var shadowsEnabled: Boolean = initialShadows
    var volumetricCloudsEnabled: Boolean = initialClouds
    var showGarage: Boolean = false

    var score = 0f
        private set
    var speed = 0f
        private set
    var isNewBest = false
        private set
    var nearMissBonus = 0
        private set
    var nearMissId = 0
        private set

    var roadUvOffset = 0f
        private set
    var grassUvOffset = 0f
        private set

    val cameraPos = Vec3(0f, 5f, 9f)
    val cameraTarget = Vec3(0f, 1f, -8f)
    var cameraFov = 68f
        private set
    var cameraRoll = 0f
        private set

    private var dayClock = 1.0f // lush sunset dusk
    val skyTopColor = Rgb()
    val skyHorizonColor = Rgb()
    val fogColor = Rgb()
    val sunColor = Rgb()
    val envGroundColor = Rgb()
    val sunDir = Vec3(-0.55f, 0.72f, -0.38f)
    var sunIntensity = 1.85f
        private set
    var hemiIntensity = 0.56f
        private set
    var exposure = 1.18f
        private set
    var nightGlow = 0.35f
        private set
    var sunScreenX = 0.32f
        private set
    var sunScreenY = 0.56f
        private set
    var worldTime = 0f
        private set
    var currentTimeOfDay: TimeOfDay = TimeOfDay.DUSK
        private set

    val lanes = floatArrayOf(-4f, 0f, 4f)
    val playerCar = CarEntity(Rgb.linearFromHex(initialPaint.hex), isPlayer = true)
    val trafficCars = arrayOf(
        CarEntity(Rgb.linearFromHex(0x2F7DE1)),
        CarEntity(Rgb.linearFromHex(0xF2B134)),
        CarEntity(Rgb.linearFromHex(0x3FBF7F)),
        CarEntity(Rgb.linearFromHex(0x9B5DE5)),
        CarEntity(Rgb.linearFromHex(0xEEEEEE)),
        CarEntity(Rgb.linearFromHex(0xFF7A30)),
    )

    private val springRoll = SpringState()
    private val springPitch = SpringState()
    private val springHeave = SpringState()
    val bodyRoll get() = springRoll.value
    val bodyPitch get() = springPitch.value
    val bodyHeave get() = springHeave.value

    var steerVisual = 0f
        private set
    var nitroBlend = 0f
        private set
    var brakeBlend = 0f
        private set

    // Instanced highway props
    val dashZ = FloatArray(30) { -it * 7f }
    val trees = Array(40) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        TreeEntity(
            x = side * (8.6f + rng.nextFloat() * 6.5f),
            z = -row * 10f,
            scale = 0.85f + rng.nextFloat() * 0.42f,
        )
    }
    val lamps = Array(28) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        LampEntity(side = side, z = -row * 15f)
    }
    val guardrailPosts = Array(80) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        GuardrailPost(side = side, z = -row * 5f)
    }

    var wreckActive = false
        private set
    var wreckTime = 0f
        private set
    private var wreckSmokeTimer = 0f
    private var wreckHitTrafficIdx = -1
    val wheelDetached = BooleanArray(4)
    val detachedWheelPos = Array(4) { Vec3() }
    val detachedWheelRot = Array(4) { Vec3() }
    private val wreckBodies = ArrayList<WreckBody>(4)

    val firePos = Vec3()
    var fireIntensity = 0f
        private set
    var flashAlpha = 0f
        private set

    val particles = Array(130) { idx ->
        when {
            idx < 36 -> Particle(ParticleType.DEBRIS_RED)
            idx < 56 -> Particle(ParticleType.DEBRIS_GLASS)
            idx < 106 -> Particle(ParticleType.SPARK)
            else -> Particle(ParticleType.SMOKE)
        }
    }

    val wheelOffsetsX = floatArrayOf(-0.92f, 0.92f, -0.92f, 0.92f)
    val wheelOffsetsZ = floatArrayOf(-1.15f, -1.15f, 1.15f, 1.15f)

    private val dayPreset = DayNightPreset(
        skyTop = Rgb.fromHex(0x4D9DE0),
        skyHorizon = Rgb.fromHex(0xA4DAFA),
        fog = Rgb.fromHex(0x94CEF6),
        sunColor = Rgb.fromHex(0xFFF4E0),
        envGround = Rgb.fromHex(0x4A5B4B),
        sunIntensity = 2.6f,
        hemiIntensity = 0.85f,
        exposure = 1.05f,
        nightGlow = 0f,
        sunScreenX = 0.25f,
        sunScreenY = 0.80f,
        sunDirX = -0.45f, sunDirY = 0.84f, sunDirZ = -0.28f,
        timeOfDay = TimeOfDay.DAY,
    )
    private val duskPreset = DayNightPreset(
        skyTop = Rgb.fromHex(0x42306E),
        skyHorizon = Rgb.fromHex(0xF08A6C),
        fog = Rgb.fromHex(0xE88268),
        sunColor = Rgb.fromHex(0xFFB070),
        envGround = Rgb.fromHex(0x3D2D48),
        sunIntensity = 2.15f,
        hemiIntensity = 0.62f,
        exposure = 1.15f,
        nightGlow = 0.35f,
        sunScreenX = 0.32f,
        sunScreenY = 0.56f,
        sunDirX = -0.62f, sunDirY = 0.54f, sunDirZ = -0.56f,
        timeOfDay = TimeOfDay.DUSK,
    )
    private val nightPreset = DayNightPreset(
        skyTop = Rgb.fromHex(0x05081A),
        skyHorizon = Rgb.fromHex(0x131B45),
        fog = Rgb.fromHex(0x0B1030),
        sunColor = Rgb.fromHex(0x8FA8FF),
        envGround = Rgb.fromHex(0x141A2E),
        sunIntensity = 0.72f,
        hemiIntensity = 0.38f,
        exposure = 1.25f,
        nightGlow = 1.0f,
        sunScreenX = 0.72f,
        sunScreenY = 0.78f,
        sunDirX = 0.45f, sunDirY = 0.78f, sunDirZ = -0.42f,
        timeOfDay = TimeOfDay.NIGHT,
    )
    private val cycle = arrayOf(dayPreset, duskPreset, nightPreset, duskPreset)

    private var bestScoreSavedCallback: ((Int) -> Unit)? = null

    fun setOnBestScoreSaved(cb: (Int) -> Unit) {
        bestScoreSavedCallback = cb
    }

    init {
        resetPositionsForMenu()
        updateDayNight(0f)
    }

    fun applyPaint(paint: CarPaint) {
        carPaint = paint
        playerCar.colorLinear.setLinearFromHex(paint.hex)
    }

    fun cycleSuspensionMode(): SuspensionMode {
        val entries = SuspensionMode.entries
        suspensionMode = entries[(suspensionMode.ordinal + 1) % entries.size]
        return suspensionMode
    }

    private fun resetPositionsForMenu() {
        wreckActive = false
        wreckTime = 0f
        wreckBodies.clear()
        fireIntensity = 0f
        flashAlpha = 0f
        for (i in wheelDetached.indices) wheelDetached[i] = false
        for (p in particles) p.active = false

        playerCar.pos.set(0f, 0f, 0f)
        playerCar.rot.set(0f, 0f, 0f)
        playerCar.wheelSpin = 0f
        playerCar.frontWheelYaw = 0f

        springRoll.reset()
        springPitch.reset()
        springHeave.reset()
        steerVisual = 0f
        nitroBlend = 0f
        brakeBlend = 0f

        for (i in trafficCars.indices) {
            val t = trafficCars[i]
            t.rot.set(0f, 0f, 0f)
            t.pos.set(lanes[i % 3], 0f, -40f - i * 26f)
            t.nearMissAwarded = false
        }
        speed = 24f
        score = 0f
        isNewBest = false
    }

    fun startRace() {
        showGarage = false
        resetPositionsForMenu()
        var lastLane = -1
        for (i in trafficCars.indices) {
            var laneIdx = rng.nextInt(3)
            if (laneIdx == lastLane) laneIdx = (laneIdx + 1 + rng.nextInt(2)) % 3
            lastLane = laneIdx
            trafficCars[i].pos.set(lanes[laneIdx], 0f, -42f - i * 27f)
            trafficCars[i].nearMissAwarded = false
        }
        speed = 26f
        input.clear()
        phase = GamePhase.PLAYING
        audioEngine.setMuted(muted)
        audioEngine.setPlaying(true)
    }

    fun pauseRace() {
        if (phase == GamePhase.PLAYING) {
            phase = GamePhase.PAUSED
            input.clear()
            audioEngine.setPlaying(false)
        }
    }

    fun resumeRace() {
        if (phase == GamePhase.PAUSED) {
            showGarage = false
            phase = GamePhase.PLAYING
            audioEngine.setPlaying(true)
        }
    }

    fun toggleMute(): Boolean {
        muted = !muted
        audioEngine.setMuted(muted)
        return muted
    }

    private fun rndCentered(span: Float): Float = (rng.nextFloat() - 0.5f) * span

    private fun placeTrafficAhead(car: CarEntity) {
        var farthestZ = 0f
        var farthestLane = -1
        for (o in trafficCars) {
            if (o !== car && o.pos.z < farthestZ) {
                farthestZ = o.pos.z
                farthestLane = laneIndexOf(o.pos.x)
            }
        }
        val spawnZ = min(farthestZ, -60f) - (25f + rng.nextFloat() * 7f)
        var laneIdx = rng.nextInt(3)
        if (laneIdx == farthestLane && rng.nextFloat() < 0.72f) {
            laneIdx = (laneIdx + 1 + rng.nextInt(2)) % 3
        }
        car.pos.set(lanes[laneIdx], 0f, spawnZ)
        car.rot.set(0f, 0f, 0f)
        car.nearMissAwarded = false
    }

    private fun laneIndexOf(x: Float): Int = when {
        x < -2f -> 0
        x > 2f -> 2
        else -> 1
    }

    private fun emitParticles(type: ParticleType, x: Float, y: Float, z: Float, count: Int) {
        var left = count
        for (p in particles) {
            if (left <= 0) break
            if (p.type != type || p.active) continue
            left--
            p.active = true
            p.pos.set(x + rndCentered(1.0f), y + rndCentered(0.4f), z + rndCentered(1.0f))
            p.rot.set(rng.nextFloat() * 6f, rng.nextFloat() * 6f, rng.nextFloat() * 6f)
            p.scale = 1f
            when (type) {
                ParticleType.SMOKE -> {
                    p.maxLife = 1.2f + rng.nextFloat()
                    p.life = p.maxLife
                    p.vx = rndCentered(1.2f)
                    p.vy = 1.1f + rng.nextFloat() * 1.1f
                    p.vz = rndCentered(1.2f)
                }
                ParticleType.SPARK -> {
                    p.maxLife = 0.3f + rng.nextFloat() * 0.55f
                    p.life = p.maxLife
                    p.vx = rndCentered(13f)
                    p.vy = 2.5f + rng.nextFloat() * 6.5f
                    p.vz = rndCentered(10f) - 4f
                }
                ParticleType.DEBRIS_RED, ParticleType.DEBRIS_GLASS -> {
                    p.maxLife = 2.5f
                    p.life = p.maxLife
                    p.vx = rndCentered(12f)
                    p.vy = 2.2f + rng.nextFloat() * 6.5f
                    p.vz = rndCentered(10f) - 4f
                }
            }
        }
    }

    private fun updateParticles(dt: Float) {
        for (p in particles) {
            if (!p.active) continue
            p.life -= dt
            if (p.life <= 0f) {
                p.active = false
                continue
            }
            p.pos.x += p.vx * dt
            p.pos.y += p.vy * dt
            p.pos.z += (p.vz + speed * 0.3f) * dt
            if (p.type == ParticleType.SMOKE) {
                p.scale = 1f + (p.maxLife - p.life) * 1.65f
            } else {
                p.vy -= 16f * dt
                if (p.pos.y < 0.06f) {
                    p.pos.y = 0.06f
                    p.vy *= -0.4f
                    p.vx *= 0.7f
                    p.vz *= 0.7f
                }
                p.rot.x += p.vy * dt * 3f
                p.rot.y += p.vx * dt * 3f
            }
        }
    }

    private fun scrollWorld(dt: Float) {
        roadUvOffset = (roadUvOffset + speed * dt * (34f / 400f)) % 1f
        grassUvOffset = (grassUvOffset + speed * dt * (100f / 400f)) % 1f
        for (i in dashZ.indices) {
            dashZ[i] += speed * dt
            if (dashZ[i] > 12f) dashZ[i] -= 210f
        }
        for (t in trees) {
            t.z += speed * dt
            if (t.z > 14f) {
                t.z -= 200f
                val side = sign(t.x)
                t.x = side * (8.6f + rng.nextFloat() * 6.5f)
            }
        }
        for (l in lamps) {
            l.z += speed * dt
            if (l.z > 14f) l.z -= 210f
        }
        for (g in guardrailPosts) {
            g.z += speed * dt
            if (g.z > 14f) g.z -= 200f
        }
    }

    private fun triggerCrash(hitIdx: Int) {
        val other = trafficCars[hitIdx]
        phase = GamePhase.CRASHING
        wreckActive = true
        wreckTime = 0f
        wreckSmokeTimer = 0f
        wreckHitTrafficIdx = hitIdx
        input.clear()
        audioEngine.triggerCrash()

        val side = sign(playerCar.pos.x - other.pos.x).let { if (it == 0f) (if (rng.nextBoolean()) 1f else -1f) else it }
        val power = min(speed / 60f, 1.45f)

        wreckBodies.clear()
        wreckBodies.add(
            WreckBody(
                isPlayer = true, trafficIndex = -1, isWheel = false, wheelIndex = -1,
                pos = Vec3(playerCar.pos.x, playerCar.pos.y, playerCar.pos.z),
                rot = Vec3(0f, playerCar.rot.y, 0f),
                vx = side * (3f + 4f * power), vy = 4.2f + 4.2f * power, vz = 2f,
                rx = rndCentered(3f), ry = side * (3f + 3f * power), rz = -side * (4f + 4f * power),
            )
        )
        wreckBodies.add(
            WreckBody(
                isPlayer = false, trafficIndex = hitIdx, isWheel = false, wheelIndex = -1,
                pos = Vec3(other.pos.x, other.pos.y, other.pos.z),
                rot = Vec3(0f, 0f, 0f),
                vx = -side * (2f + 3f * power), vy = 2.2f + 3f * power, vz = -8f * power,
                rx = rndCentered(2f), ry = -side * (2f + 2f * power), rz = side * (1f + 3f * power),
            )
        )

        val detachIndices = intArrayOf(0, 2)
        for (wi in detachIndices) {
            wheelDetached[wi] = true
            val wx = playerCar.pos.x + wheelOffsetsX[wi]
            val wz = playerCar.pos.z + wheelOffsetsZ[wi]
            detachedWheelPos[wi].set(wx, 0.39f, wz)
            detachedWheelRot[wi].set(playerCar.wheelSpin, 0f, 0f)
            wreckBodies.add(
                WreckBody(
                    isPlayer = false, trafficIndex = -1, isWheel = true, wheelIndex = wi,
                    pos = Vec3(wx, 0.39f, wz), rot = Vec3(playerCar.wheelSpin, 0f, 0f),
                    vx = rndCentered(9.5f), vy = 4f + rng.nextFloat() * 4.5f, vz = -3f - rng.nextFloat() * 6f,
                    rx = rndCentered(14f), ry = rndCentered(8f), rz = rndCentered(8f),
                )
            )
        }

        val cx = (playerCar.pos.x + other.pos.x) * 0.5f
        val cz = (playerCar.pos.z + other.pos.z) * 0.5f
        emitParticles(ParticleType.DEBRIS_RED, cx, 0.9f, cz, 36)
        emitParticles(ParticleType.DEBRIS_GLASS, cx, 0.9f, cz, 20)
        emitParticles(ParticleType.SPARK, cx, 0.85f, cz, 50)
        firePos.set(cx, 1.5f, cz)

        val finalScore = score.toInt()
        if (finalScore > bestScore) {
            bestScore = finalScore
            isNewBest = true
            bestScoreSavedCallback?.invoke(bestScore)
        } else {
            isNewBest = false
        }
    }

    private fun updateCrash(realDt: Float) {
        wreckTime += realDt
        val dt = realDt * if (wreckTime < 0.7f) 0.35f else 1f
        speed *= kotlin.math.exp(-2.2f * dt)

        for (b in wreckBodies) {
            b.vy -= 18f * dt
            b.pos.x += b.vx * dt
            b.pos.y += b.vy * dt
            b.pos.z += (b.vz + if (b.isWheel) speed * 0.3f else 0f) * dt
            b.rot.x += b.rx * dt
            b.rot.y += b.ry * dt
            b.rot.z += b.rz * dt

            val floor = if (b.isWheel) 0.39f else abs(sin(b.rot.z)) + max(0f, -cos(b.rot.z)) * 1.55f
            if (b.pos.y <= floor) {
                b.pos.y = floor
                if (b.vy < -3f && !b.isWheel) {
                    emitParticles(ParticleType.SPARK, b.pos.x, 0.2f, b.pos.z, 8)
                    emitParticles(ParticleType.DEBRIS_RED, b.pos.x, 0.4f, b.pos.z, 3)
                }
                b.vy = if (b.vy < -2f) -b.vy * 0.35f else 0f
                val grip = kotlin.math.exp(-3f * dt)
                b.vx *= grip; b.vz *= grip
                b.rx *= grip; b.ry *= grip; b.rz *= grip
                if (!b.isWheel) {
                    val ease = min(1f, 6f * dt)
                    val flat = Math.round(b.rot.z / (PI * 0.5)) * (PI * 0.5).toFloat()
                    b.rot.z += (flat - b.rot.z) * ease
                    b.rot.x -= b.rot.x * ease
                }
            }
            if (abs(b.pos.x) > 7f) {
                b.pos.x = sign(b.pos.x) * 7f
                b.vx *= -0.4f
            }

            when {
                b.isPlayer -> {
                    playerCar.pos.set(b.pos.x, b.pos.y, b.pos.z)
                    playerCar.rot.set(b.rot.x, b.rot.y, b.rot.z)
                }
                b.isWheel -> {
                    detachedWheelPos[b.wheelIndex].set(b.pos.x, b.pos.y, b.pos.z)
                    detachedWheelRot[b.wheelIndex].set(b.rot.x, b.rot.y, b.rot.z)
                }
                b.trafficIndex >= 0 -> {
                    val tc = trafficCars[b.trafficIndex]
                    tc.pos.set(b.pos.x, b.pos.y, b.pos.z)
                    tc.rot.set(b.rot.x, b.rot.y, b.rot.z)
                }
            }
        }

        for (i in trafficCars.indices) {
            if (i != wreckHitTrafficIdx) {
                val tc = trafficCars[i]
                tc.pos.z -= 12f * dt
                tc.wheelSpin += (12f / 0.39f) * dt
            }
        }

        scrollWorld(dt)
        wreckSmokeTimer -= dt
        if (wreckSmokeTimer <= 0f) {
            wreckSmokeTimer = 0.11f
            emitParticles(ParticleType.SMOKE, playerCar.pos.x, playerCar.pos.y + 0.85f, playerCar.pos.z, 1)
        }
        fireIntensity = max(0f, 5.2f - wreckTime * 1.9f)
        flashAlpha = max(0f, 0.82f - wreckTime * 3.0f)
        updateParticles(dt)

        if (wreckTime > 2.4f && phase == GamePhase.CRASHING) {
            phase = GamePhase.GAME_OVER
        }
    }

    private fun updateDayNight(dt: Float) {
        dayClock = (dayClock + dt / 24f) % 4f
        val i = dayClock.toInt()
        val a = cycle[i]
        val b = cycle[(i + 1) % 4]
        val f = Math3D.smoothstep(dayClock - i, 0.4f, 1.0f)

        skyTopColor.lerpFrom(a.skyTop, b.skyTop, f)
        skyHorizonColor.lerpFrom(a.skyHorizon, b.skyHorizon, f)
        fogColor.lerpFrom(a.fog, b.fog, f)
        sunColor.lerpFrom(a.sunColor, b.sunColor, f)
        envGroundColor.lerpFrom(a.envGround, b.envGround, f)

        sunDir.set(
            Math3D.lerp(a.sunDirX, b.sunDirX, f),
            Math3D.lerp(a.sunDirY, b.sunDirY, f),
            Math3D.lerp(a.sunDirZ, b.sunDirZ, f),
        )
        sunIntensity = Math3D.lerp(a.sunIntensity, b.sunIntensity, f)
        hemiIntensity = Math3D.lerp(a.hemiIntensity, b.hemiIntensity, f)
        exposure = Math3D.lerp(a.exposure, b.exposure, f)
        nightGlow = Math3D.lerp(a.nightGlow, b.nightGlow, f)
        sunScreenX = Math3D.lerp(a.sunScreenX, b.sunScreenX, f)
        sunScreenY = Math3D.lerp(a.sunScreenY, b.sunScreenY, f)

        currentTimeOfDay = when {
            nightGlow > 0.65f -> TimeOfDay.NIGHT
            nightGlow > 0.15f -> TimeOfDay.DUSK
            else -> TimeOfDay.DAY
        }
    }

    fun step(rawDt: Float, aspect: Float) {
        val dt = Math3D.clamp(rawDt, 0.001f, 0.05f)
        if (phase != GamePhase.PAUSED) {
            worldTime += dt
            updateDayNight(dt)
        }

        val targetDrop = suspensionMode.drop + bodyKit.rideDrop

        when (phase) {
            GamePhase.MENU -> {
                speed = if (showGarage) 14f else 24f
                scrollWorld(dt)
                playerCar.pos.x = if (showGarage) 0f else sin(worldTime * 0.45f) * 2.2f
                steerVisual = if (showGarage) 0f else cos(worldTime * 0.45f) * 0.25f
                playerCar.rot.y = if (showGarage) sin(worldTime * 0.35f) * 0.38f else -steerVisual * 0.12f
                springRoll.stepCustom(steerVisual * 0.05f, dt, suspensionMode.stiffness, suspensionMode.damping)
                springHeave.stepCustom(targetDrop + sin(worldTime * 3.1f) * 0.015f, dt, suspensionMode.stiffness, suspensionMode.damping)
                playerCar.wheelSpin += (speed / 0.39f) * dt
                for (t in trafficCars) {
                    t.pos.z += (speed - 12f) * dt
                    t.wheelSpin += (12f / 0.39f) * dt
                    if (t.pos.z > 14f) placeTrafficAhead(t)
                }
            }
            GamePhase.PLAYING -> {
                val nitro = input.nitro
                val brake = input.brake
                var target = min(30f + score / 60f, 62f)
                if (nitro) target += 26f
                if (brake) target = 15f
                speed += (target - speed) * dt * 2.0f

                nitroBlend = Math3D.lerp(nitroBlend, if (nitro) 1f else 0f, min(1f, dt * 10f))
                brakeBlend = Math3D.lerp(brakeBlend, if (brake) 1f else 0f, min(1f, dt * 10f))

                val dir = (if (input.right) 1f else 0f) - (if (input.left) 1f else 0f)
                steerVisual = Math3D.lerp(steerVisual, dir, min(1f, dt * 14f))

                playerCar.pos.x = Math3D.clamp(playerCar.pos.x + dir * 11.4f * dt, -4.8f, 4.8f)
                playerCar.rot.y = -steerVisual * 0.12f
                playerCar.frontWheelYaw = -steerVisual * 0.22f
                playerCar.wheelSpin += (speed / 0.39f) * dt

                if (rng.nextFloat() < dt * 5f) {
                    springHeave.velocity += (rng.nextFloat() - 0.5f) * speed * (if (suspensionMode == SuspensionMode.COMFORT) 0.032f else 0.018f)
                }
                springRoll.stepCustom(steerVisual * suspensionMode.rollScale, dt, suspensionMode.stiffness, suspensionMode.damping)
                springPitch.stepCustom(Math3D.clamp((target - speed) * 0.0032f, -0.07f, 0.06f), dt, suspensionMode.stiffness, suspensionMode.damping)
                springHeave.stepCustom(targetDrop, dt, suspensionMode.stiffness, suspensionMode.damping)

                score += speed * dt * 0.5f
                audioEngine.updateTelemetry(speed, nitro, brake)
                scrollWorld(dt)

                for (i in trafficCars.indices) {
                    val t = trafficCars[i]
                    t.pos.z += (speed - 12f) * dt
                    t.wheelSpin += (12f / 0.39f) * dt

                    if (t.pos.z > 14f) {
                        placeTrafficAhead(t)
                        continue
                    }

                    val dz = abs(t.pos.z - playerCar.pos.z)
                    val dx = abs(t.pos.x - playerCar.pos.x)
                    if (dz < 3.4f && dx < 2.12f) {
                        triggerCrash(i)
                        break
                    }
                    if (!t.nearMissAwarded && t.pos.z > playerCar.pos.z + 1.8f && dx < 3.25f && speed > 22f) {
                        t.nearMissAwarded = true
                        val bonus = if (nitro) 100 else 50
                        score += bonus
                        nearMissBonus = bonus
                        nearMissId++
                        audioEngine.triggerNearMiss()
                    }
                }
            }
            GamePhase.PAUSED -> Unit
            GamePhase.CRASHING, GamePhase.GAME_OVER -> updateCrash(dt)
        }

        // Hero close-up rear-3/4 showcase angle while customizing in Garage!
        if (showGarage) {
            val targetCamX = sin(worldTime * 0.3f) * 3.1f
            cameraPos.set(targetCamX, 2.35f, 5.4f)
            cameraTarget.set(0f, 0.85f, 0f)
            cameraFov = if (aspect < 1f) 56f else 48f
            cameraRoll = 0f
        } else {
            val shake = if (wreckActive) max(0f, 1f - wreckTime) * 0.52f else if (nitroBlend > 0.2f) 0.045f * nitroBlend else 0f
            val camX = playerCar.pos.x * 0.62f + rndCentered(shake)
            val camY = 5.05f + rndCentered(shake) - nitroBlend * 0.35f
            val camZ = 9.05f - nitroBlend * 0.65f
            cameraPos.set(camX, camY, camZ)
            cameraTarget.set(playerCar.pos.x * 0.62f, 1.0f, -8.5f)
            val baseFov = if (aspect < 1f) 78f else 63f
            cameraFov = baseFov + nitroBlend * 11f + Math3D.clamp((speed - 28f) * 0.1f, 0f, 5f)
            cameraRoll = Math3D.lerp(cameraRoll, -steerVisual * 0.03f, min(1f, dt * 8f))
        }
    }

    fun snapshot(fps: Int, drawCalls: Int, instanceCount: Int): HudSnapshot {
        val speedIntensity = Math3D.clamp((speed - 32f) / 48f, 0f, 1f)
        return HudSnapshot(
            phase = phase,
            score = score.toInt(),
            bestScore = bestScore,
            speedKmh = (speed * 4f).toInt().coerceAtLeast(0),
            nitroActive = input.nitro && phase == GamePhase.PLAYING,
            braking = input.brake && phase == GamePhase.PLAYING,
            isNewBest = isNewBest,
            fps = fps,
            timeOfDay = currentTimeOfDay,
            nearMissBonus = nearMissBonus,
            nearMissId = nearMissId,
            flashAlpha = flashAlpha,
            speedIntensity = speedIntensity,
            suspensionMode = suspensionMode,
            bodyKit = bodyKit,
            carPaint = carPaint,
            motionBlurEnabled = motionBlurEnabled,
            shadowsEnabled = shadowsEnabled,
            volumetricCloudsEnabled = volumetricCloudsEnabled,
            muted = muted,
            steerDir = steerVisual,
            susHeave = bodyHeave,
            susRoll = bodyRoll,
            drawCalls = drawCalls,
            instanceCount = instanceCount,
            showGarage = showGarage,
        )
    }
}
