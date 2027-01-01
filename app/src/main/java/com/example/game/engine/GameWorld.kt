package com.example.game.engine

import com.example.game.model.BodyKitType
import com.example.game.model.CarPaint
import com.example.game.model.ControlMode
import com.example.game.model.GamePhase
import com.example.game.model.HudSnapshot
import com.example.game.model.InputState
import com.example.game.model.SuspensionMode
import com.example.game.model.TimeOfDay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

enum class VehicleType {
    COUPE,
    SEDAN,
    SUV,
    VAN,
}

class CarEntity(
    val colorLinear: Rgb,
    val type: VehicleType,
    val isPlayer: Boolean = false,
) {
    val pos = Vec3()
    val rot = Vec3()
    var wheelSpin = 0f
    var frontWheelYaw = 0f
    var nearMissAwarded = false
}

class TreeEntity(
    var x: Float,
    var z: Float,
    var scale: Float,
    var rotY: Float,
    val species: Int, // 0 = pine, 1 = broadleaf deciduous
)

class LampEntity(var side: Float, var z: Float)

class GuardrailPost(var side: Float, var z: Float)

class BuildingEntity(
    var x: Float,
    var z: Float,
    var width: Float,
    var depth: Float,
    var height: Float,
    val style: Int, // 0 = setback spire tower, 1 = modern twin-fin glass, 2 = urban midrise
    val hasBeacon: Boolean,
)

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
    val sunDirX: Float,
    val sunDirY: Float,
    val sunDirZ: Float,
    val timeOfDay: TimeOfDay,
)

class GameWorld(
    initialBestScore: Int,
    initialSuspension: SuspensionMode,
    initialControlMode: ControlMode,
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
    var controlMode: ControlMode = initialControlMode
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
    var roadDistance = 0f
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

    val cameraPos = Vec3(0f, 2.95f, 7.15f)
    val cameraTarget = Vec3(0f, 1.30f, -26f)
    var cameraFov = 62f
        private set
    var cameraRoll = 0f
        private set
    private var smoothCamX = 0f
    private var smoothCamY = 2.95f

    private var dayClock = 1.0f // Starts in cinematic golden-hour dusk
    val skyTopColor = Rgb()
    val skyHorizonColor = Rgb()
    val fogColor = Rgb()
    val sunColor = Rgb()
    val envGroundColor = Rgb()
    val sunDir = Vec3(-0.55f, 0.34f, -0.76f)
    var sunIntensity = 2.3f
        private set
    var hemiIntensity = 0.58f
        private set
    var exposure = 1.16f
        private set
    var nightGlow = 0.38f
        private set
    var worldTime = 0f
        private set
    var currentTimeOfDay: TimeOfDay = TimeOfDay.DUSK
        private set

    val lanes = floatArrayOf(-4f, 0f, 4f)
    val playerCar = CarEntity(Rgb.linearFromHex(initialPaint.hex), VehicleType.COUPE, isPlayer = true)

    val trafficCars = arrayOf(
        CarEntity(Rgb.linearFromHex(0xB4BBC4), VehicleType.SEDAN),
        CarEntity(Rgb.linearFromHex(0x1E334D), VehicleType.SUV),
        CarEntity(Rgb.linearFromHex(0xD8DCE0), VehicleType.VAN),
        CarEntity(Rgb.linearFromHex(0x282C34), VehicleType.SEDAN),
        CarEntity(Rgb.linearFromHex(0x755E4B), VehicleType.SUV),
        CarEntity(Rgb.linearFromHex(0x223E30), VehicleType.SEDAN),
    )

    // True deterministic 4-corner spring-damper suspension (FL, FR, RL, RR)
    private val cornerSprings = Array(4) { SpringState() }
    val wheelTravel = FloatArray(4) // vertical wheel displacement in meters (tires stay planted!)
    private val springRoll = SpringState()
    private val springPitch = SpringState()
    private val springHeave = SpringState()
    val bodyRoll get() = Math3D.clamp(springRoll.value, -0.14f, 0.14f)
    val bodyPitch get() = Math3D.clamp(springPitch.value, -0.09f, 0.08f)
    val bodyHeave get() = Math3D.clamp(springHeave.value, -0.16f, 0.08f)

    // Smooth responsive steering velocity & visual angle
    private var steerVel = 0f
    var steerVisual = 0f
        private set
    var nitroBlend = 0f
        private set
    var brakeBlend = 0f
        private set
    var brakeHeat = 0f
        private set

    // Instanced highway props
    val dashZ = FloatArray(30) { -it * 7f }
    val trees = Array(34) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        TreeEntity(
            x = side * (9.4f + rng.nextFloat() * 5.2f),
            z = -row * 12f,
            scale = 0.85f + rng.nextFloat() * 0.48f,
            rotY = rng.nextFloat() * 6.28f,
            species = if ((idx + row) % 3 == 0) 0 else 1, // mix of lush broadleaf & evergreen pine
        )
    }
    val lamps = Array(28) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        LampEntity(side = side, z = -row * 15f)
    }
    val guardrailPosts = Array(56) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        GuardrailPost(side = side, z = -row * 7.2f)
    }

    // Rich skyline with 3 architectural styles & rooftop aviation beacons on tall spires!
    val buildings = Array(30) { idx ->
        val row = idx / 2
        val side = if (idx % 2 == 0) -1f else 1f
        val style = idx % 3
        val h = when (style) {
            0 -> 34f + rng.nextFloat() * 34f // tall setback spire tower
            1 -> 26f + rng.nextFloat() * 28f // modern glass twin-fin
            else -> 14f + rng.nextFloat() * 18f // urban mid-rise apartment
        }
        BuildingEntity(
            x = side * (22f + rng.nextFloat() * 20f),
            z = -row * 15f,
            width = if (style == 2) 11f + rng.nextFloat() * 6f else 8.5f + rng.nextFloat() * 5.5f,
            depth = 9.5f + rng.nextFloat() * 7.5f,
            height = h,
            style = style,
            hasBeacon = style == 0 && h > 42f,
        )
    }
    val gantryZ = FloatArray(3) { -38f - it * 72f }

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
    val wheelOffsetsZ = floatArrayOf(-1.18f, -1.18f, 1.24f, 1.24f)

    // Cinematic atmospheric lighting presets aligned with true 3D sky dome rays
    private val dayPreset = DayNightPreset(
        skyTop = Rgb.fromHex(0x2B63A3),
        skyHorizon = Rgb.fromHex(0xBFD3E5),
        fog = Rgb.fromHex(0xB4C7D8),
        sunColor = Rgb.fromHex(0xFFF3DA),
        envGround = Rgb.fromHex(0x383A35),
        sunIntensity = 2.8f,
        hemiIntensity = 0.78f,
        exposure = 1.08f,
        nightGlow = 0f,
        sunDirX = -0.45f, sunDirY = 0.56f, sunDirZ = -0.69f,
        timeOfDay = TimeOfDay.DAY,
    )
    private val duskPreset = DayNightPreset(
        skyTop = Rgb.fromHex(0x1D284D),
        skyHorizon = Rgb.fromHex(0xDE8852),
        fog = Rgb.fromHex(0x9A6958),
        sunColor = Rgb.fromHex(0xFFB068),
        envGround = Rgb.fromHex(0x262229),
        sunIntensity = 2.45f,
        hemiIntensity = 0.62f,
        exposure = 1.18f,
        nightGlow = 0.44f,
        sunDirX = -0.42f, sunDirY = 0.22f, sunDirZ = -0.88f,
        timeOfDay = TimeOfDay.DUSK,
    )
    private val nightPreset = DayNightPreset(
        skyTop = Rgb.fromHex(0x040714),
        skyHorizon = Rgb.fromHex(0x1A2544),
        fog = Rgb.fromHex(0x131B32),
        sunColor = Rgb.fromHex(0x90AEFA),
        envGround = Rgb.fromHex(0x121622),
        sunIntensity = 0.75f,
        hemiIntensity = 0.36f,
        exposure = 1.32f,
        nightGlow = 1.0f,
        sunDirX = 0.36f, sunDirY = 0.38f, sunDirZ = -0.85f,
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

        for (cs in cornerSprings) cs.reset()
        for (i in wheelTravel.indices) wheelTravel[i] = 0f
        springRoll.reset()
        springPitch.reset()
        springHeave.reset()
        steerVel = 0f
        steerVisual = 0f
        nitroBlend = 0f
        brakeBlend = 0f
        brakeHeat = 0f
        smoothCamX = 0f
        smoothCamY = 2.95f

        for (i in trafficCars.indices) {
            val t = trafficCars[i]
            t.rot.set(0f, 0f, 0f)
            t.pos.set(lanes[i % 3], 0f, -42f - i * 28f)
            t.nearMissAwarded = false
        }
        speed = 26f
        score = 0f
        roadDistance = 0f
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
            trafficCars[i].pos.set(lanes[laneIdx], 0f, -44f - i * 28f)
            trafficCars[i].nearMissAwarded = false
        }
        speed = 28f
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
        val spawnZ = min(farthestZ, -66f) - (26f + rng.nextFloat() * 9f)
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
        val dz = speed * dt
        roadDistance += dz
        roadUvOffset = (roadUvOffset + dz * (34f / 400f)) % 1f
        grassUvOffset = (grassUvOffset + dz * (80f / 400f)) % 1f
        for (i in dashZ.indices) {
            dashZ[i] += dz
            if (dashZ[i] > 12f) dashZ[i] -= 210f
        }
        for (t in trees) {
            t.z += dz
            if (t.z > 14f) {
                t.z -= 204f
                val side = sign(t.x)
                t.x = side * (9.4f + rng.nextFloat() * 5.2f)
            }
        }
        for (l in lamps) {
            l.z += dz
            if (l.z > 14f) l.z -= 210f
        }
        for (g in guardrailPosts) {
            g.z += dz
            if (g.z > 14f) g.z -= 200f
        }
        for (b in buildings) {
            b.z += dz
            if (b.z > 28f) {
                b.z -= 225f
                val side = sign(b.x)
                b.x = side * (22f + rng.nextFloat() * 20f)
                b.height = when (b.style) {
                    0 -> 34f + rng.nextFloat() * 34f
                    1 -> 26f + rng.nextFloat() * 28f
                    else -> 14f + rng.nextFloat() * 18f
                }
            }
        }
        for (i in gantryZ.indices) {
            gantryZ[i] += dz
            if (gantryZ[i] > 16f) gantryZ[i] -= 216f
        }
    }

    /** Deterministic road expansion-joint + asphalt undulation height under a wheel at world (x, z). */
    private fun sampleRoadSurface(x: Float, distZ: Float): Float {
        // Highway concrete joints every 18m create rhythmic realistic suspension thumps
        val jointPhase = (distZ % 18f) / 18f
        val jointBump = if (jointPhase < 0.08f) sin(jointPhase / 0.08f * PI.toFloat()) * 0.024f else 0f
        // Long gentle asphalt crown undulation slightly offset left/right
        val crown = sin(distZ * 0.16f + x * 0.45f) * 0.011f
        return jointBump + crown
    }

    private fun updateFourCornerSuspension(
        dt: Float,
        targetDrop: Float,
        lateralLoad: Float,
        longitudinalLoad: Float,
        roadScale: Float,
    ) {
        val k = suspensionMode.stiffness
        val c = suspensionMode.damping
        val wheelBase = 2.42f

        val frontRoadL = sampleRoadSurface(playerCar.pos.x - 0.9f, roadDistance + wheelBase) * roadScale
        val frontRoadR = sampleRoadSurface(playerCar.pos.x + 0.9f, roadDistance + wheelBase) * roadScale
        val rearRoadL = sampleRoadSurface(playerCar.pos.x - 0.9f, roadDistance) * roadScale
        val rearRoadR = sampleRoadSurface(playerCar.pos.x + 0.9f, roadDistance) * roadScale

        val targets = floatArrayOf(
            frontRoadL - lateralLoad + longitudinalLoad,
            frontRoadR + lateralLoad + longitudinalLoad,
            rearRoadL - lateralLoad - longitudinalLoad,
            rearRoadR + lateralLoad - longitudinalLoad,
        )

        // Sub-stepped integration keeps stiff TRACK springs silky stable on every frame rate
        val subDt = dt * 0.5f
        for (i in 0 until 4) {
            cornerSprings[i].stepCustom(targets[i], subDt, k, c)
            cornerSprings[i].stepCustom(targets[i], subDt, k, c)
            wheelTravel[i] = Math3D.clamp(
                (when (i) { 0 -> frontRoadL; 1 -> frontRoadR; 2 -> rearRoadL; else -> rearRoadR }),
                -0.03f, 0.045f,
            )
        }

        val heaveFromCorners = (cornerSprings[0].value + cornerSprings[1].value + cornerSprings[2].value + cornerSprings[3].value) * 0.25f
        val rollTarget = lateralLoad * 1.45f + ((cornerSprings[1].value + cornerSprings[3].value) - (cornerSprings[0].value + cornerSprings[2].value)) * 0.14f
        val pitchTarget = Math3D.clamp(longitudinalLoad * 1.65f + ((cornerSprings[0].value + cornerSprings[1].value) - (cornerSprings[2].value + cornerSprings[3].value)) * 0.12f, -0.075f, 0.065f)

        springHeave.stepCustom(targetDrop + heaveFromCorners * 0.85f, dt, k, c)
        springRoll.stepCustom(rollTarget, dt, k * 1.05f, c * 1.05f)
        springPitch.stepCustom(pitchTarget, dt, k * 1.05f, c * 1.05f)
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

        for (wi in intArrayOf(0, 2)) {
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
        speed *= exp(-2.2f * dt)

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
                val grip = exp(-3f * dt)
                b.vx *= grip; b.vz *= grip
                b.rx *= grip; b.ry *= grip; b.rz *= grip
                if (!b.isWheel) {
                    val ease = min(1f, 6f * dt)
                    val flat = Math.round(b.rot.z / (PI * 0.5)) * (PI * 0.5).toFloat()
                    b.rot.z += (flat - b.rot.z) * ease
                    b.rot.x -= b.rot.x * ease
                }
            }
            if (abs(b.pos.x) > 5.4f) {
                b.pos.x = sign(b.pos.x) * 5.4f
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
        dayClock = (dayClock + dt / 28f) % 4f
        val i = dayClock.toInt()
        val a = cycle[i]
        val b = cycle[(i + 1) % 4]
        val f = Math3D.smoothstep(dayClock - i, 0.38f, 1.0f)

        skyTopColor.lerpFrom(a.skyTop, b.skyTop, f)
        skyHorizonColor.lerpFrom(a.skyHorizon, b.skyHorizon, f)
        fogColor.lerpFrom(a.fog, b.fog, f)
        sunColor.lerpFrom(a.sunColor, b.sunColor, f)
        envGroundColor.lerpFrom(a.envGround, b.envGround, f)

        val sdx = Math3D.lerp(a.sunDirX, b.sunDirX, f)
        val sdy = Math3D.lerp(a.sunDirY, b.sunDirY, f)
        val sdz = Math3D.lerp(a.sunDirZ, b.sunDirZ, f)
        val sLen = hypot(sdx, hypot(sdy, sdz)).coerceAtLeast(1e-5f)
        sunDir.set(sdx / sLen, sdy / sLen, sdz / sLen)

        sunIntensity = Math3D.lerp(a.sunIntensity, b.sunIntensity, f)
        hemiIntensity = Math3D.lerp(a.hemiIntensity, b.hemiIntensity, f)
        exposure = Math3D.lerp(a.exposure, b.exposure, f)
        nightGlow = Math3D.lerp(a.nightGlow, b.nightGlow, f)

        currentTimeOfDay = when {
            nightGlow > 0.65f -> TimeOfDay.NIGHT
            nightGlow > 0.15f -> TimeOfDay.DUSK
            else -> TimeOfDay.DAY
        }
    }

    fun step(rawDt: Float, aspect: Float) {
        val dt = Math3D.clamp(rawDt, 0.001f, 0.04f)
        if (phase != GamePhase.PAUSED) {
            worldTime += dt
            updateDayNight(dt)
        }

        val targetDrop = suspensionMode.drop + bodyKit.rideDrop

        when (phase) {
            GamePhase.MENU -> {
                speed = if (showGarage) 10f else 26f
                scrollWorld(dt)
                playerCar.pos.x = if (showGarage) 0f else sin(worldTime * 0.42f) * 1.9f
                steerVisual = if (showGarage) 0f else cos(worldTime * 0.42f) * 0.28f
                playerCar.rot.y = if (showGarage) sin(worldTime * 0.34f) * 0.46f else -steerVisual * 0.10f
                playerCar.frontWheelYaw = -steerVisual * 0.18f
                updateFourCornerSuspension(
                    dt = dt,
                    targetDrop = targetDrop,
                    lateralLoad = if (showGarage) 0f else steerVisual * suspensionMode.rollScale * 0.6f,
                    longitudinalLoad = if (showGarage) sin(worldTime * 1.8f) * 0.006f else 0f,
                    roadScale = if (showGarage) 0.25f else 0.7f,
                )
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
                var target = min(32f + score / 58f, 66f)
                if (nitro) target += 28f
                if (brake) target = 16f
                val accelRate = if (nitro) 3.4f else if (brake) 4.8f else 2.2f
                speed += (target - speed) * (1f - exp(-accelRate * dt))

                val smoothFast = 1f - exp(-12f * dt)
                nitroBlend = Math3D.lerp(nitroBlend, if (nitro) 1f else 0f, smoothFast)
                brakeBlend = Math3D.lerp(brakeBlend, if (brake) 1f else 0f, smoothFast)
                brakeHeat = Math3D.clamp(brakeHeat + (if (brake) 1.6f else -0.45f) * dt, 0f, 1f)

                // Combined crisp steering from digital buttons + optional smooth direct drag steering
                val btnDir = if (controlMode != ControlMode.DRAG) {
                    (if (input.right) 1f else 0f) - (if (input.left) 1f else 0f)
                } else 0f
                val dragDir = if (controlMode != ControlMode.BUTTONS) input.analogSteer else 0f
                val rawDir = Math3D.clamp(btnDir + dragDir, -1f, 1f)

                // Velocity-smoothed steering with crisp counter-steer boost (snappy & never floaty!)
                val reversing = rawDir != 0f && steerVel != 0f && sign(rawDir) != sign(steerVel)
                val maxLatSpeed = 12.6f * (1f - Math3D.clamp((speed - 36f) / 140f, 0f, 0.22f))
                val targetVel = rawDir * maxLatSpeed
                val steerResponse = when {
                    rawDir == 0f -> 18f // ultra-crisp centering
                    reversing -> 26f    // instant snap on counter-steer!
                    else -> 14f         // smooth progressive turn-in
                }
                steerVel += (targetVel - steerVel) * (1f - exp(-steerResponse * dt))
                val nextX = playerCar.pos.x + steerVel * dt
                playerCar.pos.x = Math3D.clamp(nextX, -4.65f, 4.65f)
                if (abs(playerCar.pos.x) >= 4.64f && sign(steerVel) == sign(playerCar.pos.x)) {
                    steerVel *= 0.25f
                }

                steerVisual = Math3D.clamp(steerVel / maxLatSpeed, -1f, 1f)
                playerCar.rot.y = -steerVisual * 0.13f
                playerCar.frontWheelYaw = -steerVisual * 0.24f
                playerCar.wheelSpin += (speed / 0.39f) * dt

                val longLoad = Math3D.clamp((target - speed) * 0.0024f, -0.055f, 0.055f)
                updateFourCornerSuspension(
                    dt = dt,
                    targetDrop = targetDrop,
                    lateralLoad = steerVisual * suspensionMode.rollScale,
                    longitudinalLoad = -longLoad, // brake dives nose (-pitch), nitro squats rear (+pitch)
                    roadScale = Math3D.clamp(speed / 30f, 0.5f, 1.35f),
                )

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

                    val dzHit = if (t.type == VehicleType.VAN) 3.95f else 3.45f
                    val dxHit = if (t.type == VehicleType.VAN) 2.18f else 2.08f
                    val dz = abs(t.pos.z - playerCar.pos.z)
                    val dx = abs(t.pos.x - playerCar.pos.x)
                    if (dz < dzHit && dx < dxHit) {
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

        // Critically-damped cinematic chase camera with subtle lateral drift lag!
        if (showGarage) {
            val targetCamX = sin(worldTime * 0.28f) * 3.15f
            cameraPos.set(targetCamX, 1.88f, 5.1f)
            cameraTarget.set(0f, 0.85f, 0f)
            cameraFov = if (aspect < 1f) 52f else 44f
            cameraRoll = 0f
        } else {
            val shake = if (wreckActive) max(0f, 1f - wreckTime) * 0.50f else if (nitroBlend > 0.2f) 0.032f * nitroBlend else 0f
            val targetCamX = playerCar.pos.x * 0.70f - steerVisual * 0.35f
            val targetCamY = (if (wreckActive) 4.3f else 2.95f) - nitroBlend * 0.28f + brakeBlend * 0.14f
            val camEase = 1f - exp(-9.5f * dt)
            smoothCamX = Math3D.lerp(smoothCamX, targetCamX, camEase)
            smoothCamY = Math3D.lerp(smoothCamY, targetCamY, camEase)

            val camZ = (if (wreckActive) 8.4f else 7.15f) - nitroBlend * 0.58f + brakeBlend * 0.22f
            cameraPos.set(smoothCamX + rndCentered(shake), smoothCamY + rndCentered(shake), camZ)
            cameraTarget.set(playerCar.pos.x * 0.68f, 1.30f, -26f)
            val baseFov = if (aspect < 1f) 70f else 58f
            cameraFov = baseFov + nitroBlend * 11f + Math3D.clamp((speed - 28f) * 0.13f, 0f, 5.5f)
            cameraRoll = Math3D.lerp(cameraRoll, -steerVisual * 0.036f, 1f - exp(-9f * dt))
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
            controlMode = controlMode,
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
