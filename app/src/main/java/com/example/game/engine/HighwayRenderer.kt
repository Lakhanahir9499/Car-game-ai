package com.example.game.engine

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.model.BodyKitType
import com.example.game.model.HudSnapshot
import com.example.game.model.TimeOfDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

class HighwayRenderer(
    private val context: Context,
    val world: GameWorld,
) : GLSurfaceView.Renderer {

    private val _hudState = MutableStateFlow(world.snapshot(60, 0, 0))
    val hudState: StateFlow<HudSnapshot> = _hudState.asStateFlow()

    // Shaders
    private lateinit var pbrSingle: PbrShader
    private lateinit var pbrInstanced: PbrShader
    private lateinit var shadowSingle: ShadowDepthShader
    private lateinit var shadowInstanced: ShadowDepthShader
    private lateinit var alphaShader: AlphaShader
    private lateinit var skyShader: SkyShader
    private lateinit var postShader: PostProcessShader

    // High-detail sculpted GPU meshes
    private lateinit var boxMesh: GpuMesh
    private lateinit var towerSetbackMesh: GpuMesh
    private lateinit var towerModernMesh: GpuMesh
    private lateinit var towerMidriseMesh: GpuMesh
    private lateinit var barrierMesh: GpuMesh
    private lateinit var roadPlaneMesh: GpuMesh
    private lateinit var grassPlaneMesh: GpuMesh
    private lateinit var shadowPlaneMesh: GpuMesh
    private lateinit var smokeQuadMesh: GpuMesh
    private lateinit var pineCanopyMesh: GpuMesh
    private lateinit var broadleafCanopyMesh: GpuMesh
    private lateinit var coupeBodyMesh: GpuMesh
    private lateinit var coupeCabinMesh: GpuMesh
    private lateinit var suvBodyMesh: GpuMesh
    private lateinit var suvCabinMesh: GpuMesh
    private lateinit var vanBodyMesh: GpuMesh
    private lateinit var tyreMesh: GpuMesh
    private lateinit var rimMesh: GpuMesh
    private lateinit var brakeDiscMesh: GpuMesh

    // Optional drop-in custom models (Blender / https://vinish.dev/free-3d-models/premium-modern-supercars)
    private var blenderWingMesh: GpuMesh? = null
    private var customSupercarAsset: GlbVehicleAsset? = null
    private var customPlayerCarMesh: GpuMesh? = null
    private var customTrafficSedanMesh: GpuMesh? = null
    private var customTrafficSuvMesh: GpuMesh? = null
    private var customTreeMesh: GpuMesh? = null
    private var customBuildingMesh: GpuMesh? = null
    private var skyDummyVao: Int = 0

    // GPU Instancing batches (zero draw-call bloat!)
    private lateinit var dashBatch: InstancedBatch
    private lateinit var trunkBatch: InstancedBatch
    private lateinit var pineTreeBatch: InstancedBatch
    private lateinit var broadleafTreeBatch: InstancedBatch
    private lateinit var lampPoleBatch: InstancedBatch
    private lateinit var lampBulbBatch: InstancedBatch
    private lateinit var reflectorBatch: InstancedBatch
    private lateinit var towerSetbackBatch: InstancedBatch
    private lateinit var towerModernBatch: InstancedBatch
    private lateinit var towerMidriseBatch: InstancedBatch
    private lateinit var beaconBatch: InstancedBatch

    // Procedural high-res textures & HDRIs
    private var roadNormalTex = 0
    private var terrainNormalTex = 0
    private var roadAlbedoTex = 0
    private var terrainAlbedoTex = 0
    private var skyscraperGlassTex = 0
    private var apartmentFacadeTex = 0
    private var highwaySignTex = 0
    private var hdriDayTex = 0
    private var hdriDuskTex = 0
    private var hdriNightTex = 0
    private var shadowBlobTex = 0
    private var smokeTex = 0
    private var glowTex = 0

    // Offscreen 1024x1024 Shadow Map FBO
    private val shadowSize = 1024
    private var shadowFbo = 0
    private var shadowDepthTex = 0
    private var shadowFboReady = false

    // Offscreen Post-Process Motion Blur FBO
    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRb = 0
    private var sceneFboReady = false
    private var fboWidth = 0
    private var fboHeight = 0

    // Pre-allocated scratch matrices (zero GC per frame)
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val lightProjMatrix = FloatArray(16)
    private val lightViewMatrix = FloatArray(16)
    private val lightVPMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val carBaseMatrix = FloatArray(16)
    private val carBodyMatrix = FloatArray(16)
    private val partMatrix = FloatArray(16)
    private val tempMatrix = FloatArray(16)
    private val normalMatrix = FloatArray(9)

    // Pre-allocated PBR palette
    private val terrainTint = Rgb.linearFromHex(0xFFFFFF)
    private val roadBaseColor = Rgb.linearFromHex(0x282A30)
    private val yellowStripeColor = Rgb.linearFromHex(0xDDA928)
    private val whiteDashColor = Rgb.linearFromHex(0xDCE0E6)
    private val concreteColor = Rgb.linearFromHex(0x706E6A)
    private val reflectorColor = Rgb.linearFromHex(0xF5B22A)
    private val trunkColor = Rgb.linearFromHex(0x473628)
    private val pineFoliageColor = Rgb.linearFromHex(0x263A29)
    private val broadleafFoliageColor = Rgb.linearFromHex(0x364A2D)
    private val steelColor = Rgb.linearFromHex(0x5E6470)
    private val lampBulbBase = Rgb.linearFromHex(0xFFE4B5)
    private val glassColor = Rgb.linearFromHex(0x0B1322)
    private val tyreColor = Rgb.linearFromHex(0x0E0F12)
    private val rimColor = Rgb.linearFromHex(0xCFD5DF)
    private val discColor = Rgb.linearFromHex(0x787E88)
    private val carbonColor = Rgb.linearFromHex(0x16181F)
    private val grilleColor = Rgb.linearFromHex(0x0A0B0E)
    private val plateColor = Rgb.linearFromHex(0xECEEF2)
    private val caliperRed = Rgb.linearFromHex(0xD21F26)
    private val caliperGold = Rgb.linearFromHex(0xE0A020)
    private val shockSpringRed = Rgb.linearFromHex(0xCC222B)
    private val tailBaseColor = Rgb.linearFromHex(0xFF2424)
    private val headBaseColor = Rgb.linearFromHex(0xFFF6DE)
    private val drlCyanColor = Rgb.linearFromHex(0xDCEFFF)
    private val exhaustColor = Rgb.linearFromHex(0xA8B2BF)
    private val underglowCyan = Rgb.linearFromHex(0x19D8FF)
    private val beaconRed = Rgb.linearFromHex(0xFF2222)
    private val debrisRedColor = Rgb.linearFromHex(0xA62028)
    private val debrisGlassColor = Rgb.linearFromHex(0x8FA4B8)
    private val sparkColor = Rgb.fromHex(0xFFC340)
    private val smokeColor = Rgb.fromHex(0x484A54)
    private val nitroCoreColor = Rgb.fromHex(0x7CEBFF)
    private val nitroOuterColor = Rgb.fromHex(0xFF7B2E)

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var aspect = 1f
    private var lastFrameNs = 0L
    private var lastHudPushNs = 0L
    private var frameCounter = 0
    private var fpsTimerNs = 0L
    private var currentFps = 60
    private var lastDrawCalls = 0
    private var lastInstanceCount = 0
    private var warmupStage = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        // Frame 0 clears & swaps instantly so SurfaceSyncGroup completes with zero timeout
        GLES30.glClearColor(0.14f, 0.14f, 0.24f, 1f)
        warmupStage = 0
        shadowFboReady = false
        sceneFboReady = false
        sceneFbo = 0
        shadowFbo = 0
        lastFrameNs = System.nanoTime()
        fpsTimerNs = lastFrameNs
        frameCounter = 0
    }

    private fun runWarmupStage() {
        when (warmupStage) {
            0 -> {
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 1
            }
            1 -> {
                skyShader = SkyShader()
                alphaShader = AlphaShader()
                postShader = PostProcessShader()
                val dummy = IntArray(1)
                GLES30.glGenVertexArrays(1, dummy, 0)
                skyDummyVao = dummy[0]
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 2
            }
            2 -> {
                boxMesh = GeometryBuilder.createUnitBox()
                towerSetbackMesh = GeometryBuilder.createSkyscraperSetbackMesh()
                towerModernMesh = GeometryBuilder.createSkyscraperModernMesh()
                towerMidriseMesh = GeometryBuilder.createSkyscraperMidriseMesh()
                barrierMesh = GeometryBuilder.createJerseyBarrier()
                roadPlaneMesh = GeometryBuilder.createPlaneXZ(12f, 400f)
                grassPlaneMesh = GeometryBuilder.createPlaneXZ(240f, 400f)
                shadowPlaneMesh = GeometryBuilder.createPlaneXZ(1f, 1f)
                smokeQuadMesh = GeometryBuilder.createQuadXY(1f)
                pineCanopyMesh = GeometryBuilder.createPineTreeCanopy()
                broadleafCanopyMesh = GeometryBuilder.createBroadleafTreeCanopy()
                coupeBodyMesh = GeometryBuilder.createCarBodyShell()
                coupeCabinMesh = GeometryBuilder.createCarCabinShell()
                suvBodyMesh = GeometryBuilder.createSuvBodyShell()
                suvCabinMesh = GeometryBuilder.createSuvCabinShell()
                vanBodyMesh = GeometryBuilder.createVanBodyShell()
                tyreMesh = GeometryBuilder.createWheelCylinder(0.39f, 0.36f, 24)
                rimMesh = GeometryBuilder.createRimWithSpokes(0.255f, 0.39f)
                brakeDiscMesh = GeometryBuilder.createBrakeDisc(0.195f, 0.34f)

                // Optional custom drop-in overrides (https://vinish.dev/free-3d-models/premium-modern-supercars)
                blenderWingMesh = ObjMeshLoader.loadFromAssets(context, "models/custom_wing_blender.obj")
                customSupercarAsset = GlbMeshLoader.loadVehicleFromAssets(context, "models/supercar.glb", targetLength = 4.25f)
                    ?: GlbMeshLoader.loadVehicleFromAssets(context, "models/player_car.glb", targetLength = 4.25f)
                customPlayerCarMesh = if (customSupercarAsset == null) {
                    ObjMeshLoader.loadFromAssets(context, "models/player_car.obj")
                } else null
                customTrafficSedanMesh = GlbMeshLoader.loadFromAssets(context, "models/traffic_sedan.glb", targetLength = 3.8f)
                customTrafficSuvMesh = GlbMeshLoader.loadFromAssets(context, "models/traffic_suv.glb", targetLength = 4.3f)
                customTreeMesh = GlbMeshLoader.loadFromAssets(context, "models/custom_tree.glb", targetLength = 6.2f)
                customBuildingMesh = GlbMeshLoader.loadFromAssets(context, "models/custom_building.glb", targetLength = 1f, groundAtYZero = true)

                val activePine = customTreeMesh ?: pineCanopyMesh
                val activeBroadleaf = customTreeMesh ?: broadleafCanopyMesh
                val activeTower0 = customBuildingMesh ?: towerSetbackMesh
                val activeTower1 = customBuildingMesh ?: towerModernMesh
                val activeTower2 = customBuildingMesh ?: towerMidriseMesh

                dashBatch = boxMesh.createInstancedBatch(64)
                trunkBatch = boxMesh.createInstancedBatch(40)
                pineTreeBatch = activePine.createInstancedBatch(24)
                broadleafTreeBatch = activeBroadleaf.createInstancedBatch(28)
                lampPoleBatch = boxMesh.createInstancedBatch(64)
                lampBulbBatch = boxMesh.createInstancedBatch(32)
                reflectorBatch = boxMesh.createInstancedBatch(64)
                towerSetbackBatch = activeTower0.createInstancedBatch(16)
                towerModernBatch = activeTower1.createInstancedBatch(16)
                towerMidriseBatch = activeTower2.createInstancedBatch(16)
                beaconBatch = boxMesh.createInstancedBatch(16)

                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 3
            }
            3 -> {
                pbrSingle = PbrShader(instanced = false)
                pbrInstanced = PbrShader(instanced = true)
                shadowSingle = ShadowDepthShader(instanced = false)
                shadowInstanced = ShadowDepthShader(instanced = true)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 4
            }
            4 -> {
                roadNormalTex = ProceduralTextures.createNormalMap(128, 3.0f, 17)
                terrainNormalTex = ProceduralTextures.createNormalMap(128, 3.2f, 42)
                roadAlbedoTex = ProceduralTextures.createAsphaltAlbedoTexture(256)
                terrainAlbedoTex = ProceduralTextures.createTerrainAlbedoTexture(128)
                skyscraperGlassTex = ProceduralTextures.createSkyscraperGlassFacadeTexture(256, 303)
                apartmentFacadeTex = ProceduralTextures.createApartmentFacadeTexture(256, 507)
                highwaySignTex = ProceduralTextures.createHighwaySignTexture()

                hdriDayTex = ProceduralTextures.createHdriEnvironmentMap(
                    topHex = 0x2B63A3, horizonHex = 0xBFD3E5, groundHex = 0x353732, sunHex = 0xFFF3DA,
                    sunDirX = -0.45f, sunDirY = 0.56f, sunDirZ = -0.69f, sunStrength = 4.6f, horizonGlow = 0.72f,
                )
                hdriDuskTex = ProceduralTextures.createHdriEnvironmentMap(
                    topHex = 0x1D284D, horizonHex = 0xDE8852, groundHex = 0x241F28, sunHex = 0xFFB068,
                    sunDirX = -0.42f, sunDirY = 0.22f, sunDirZ = -0.88f, sunStrength = 5.0f, horizonGlow = 1.35f,
                )
                hdriNightTex = ProceduralTextures.createHdriEnvironmentMap(
                    topHex = 0x040714, horizonHex = 0x1A2544, groundHex = 0x0D101A, sunHex = 0x90AEFA,
                    sunDirX = 0.36f, sunDirY = 0.38f, sunDirZ = -0.85f, sunStrength = 2.6f, horizonGlow = 0.55f,
                )

                shadowBlobTex = ProceduralTextures.createContactShadowTexture(64)
                smokeTex = ProceduralTextures.createSmokeTexture(64)
                glowTex = ProceduralTextures.createGlowTexture(32)
                initShadowFbo()
                ensureSceneFbo(surfaceWidth, surfaceHeight)
                lastFrameNs = System.nanoTime()
                fpsTimerNs = lastFrameNs
                frameCounter = 0
                warmupStage = 5
            }
        }
    }

    private fun initShadowFbo() {
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        shadowFbo = fbos[0]
        shadowDepthTex = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT16,
            shadowSize, shadowSize, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_SHORT, null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowDepthTex, 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        shadowFboReady = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun ensureSceneFbo(width: Int, height: Int) {
        if (sceneFbo != 0 && fboWidth == width && fboHeight == height) return
        if (sceneFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
            GLES30.glDeleteTextures(1, intArrayOf(sceneColorTex), 0)
            GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRb), 0)
        }
        fboWidth = width
        fboHeight = height

        val fbos = IntArray(1)
        val texs = IntArray(1)
        val rbs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbs, 0)
        sceneFbo = fbos[0]
        sceneColorTex = texs[0]
        sceneDepthRb = rbs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, sceneDepthRb)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, width, height)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, sceneDepthRb)
        sceneFboReady = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        if (warmupStage >= 5) ensureSceneFbo(surfaceWidth, surfaceHeight)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (warmupStage < 5) {
            runWarmupStage()
            return
        }

        val nowNs = System.nanoTime()
        val rawDt = if (lastFrameNs == 0L) 0.016f else (nowNs - lastFrameNs) / 1_000_000_000f
        lastFrameNs = nowNs

        frameCounter++
        if (nowNs - fpsTimerNs >= 500_000_000L) {
            currentFps = ((frameCounter * 1_000_000_000L) / (nowNs - fpsTimerNs).coerceAtLeast(1L))
                .toInt().coerceIn(1, 144)
            frameCounter = 0
            fpsTimerNs = nowNs
        }

        world.step(rawDt, aspect)
        val instCount = packInstanceBuffers()
        var drawCalls = 0

        if (world.shadowsEnabled && shadowFboReady) {
            updateLightMatrix()
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, shadowSize, shadowSize)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(1.8f, 2.5f)
            drawCalls += renderShadowPass()
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        }

        ensureSceneFbo(surfaceWidth, surfaceHeight)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (sceneFboReady) sceneFbo else 0)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val upX = sin(world.cameraRoll)
        val upY = cos(world.cameraRoll)
        Matrix.perspectiveM(projMatrix, 0, world.cameraFov, aspect, 0.8f, 225f)
        Matrix.setLookAtM(
            viewMatrix, 0,
            world.cameraPos.x, world.cameraPos.y, world.cameraPos.z,
            world.cameraTarget.x, world.cameraTarget.y, world.cameraTarget.z,
            upX, upY, 0f,
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        drawSky(upX, upY)
        drawCalls++

        val activeHdriTex = when (world.currentTimeOfDay) {
            TimeOfDay.DAY -> hdriDayTex
            TimeOfDay.DUSK -> hdriDuskTex
            TimeOfDay.NIGHT -> hdriNightTex
        }

        GLES30.glUseProgram(pbrSingle.program)
        bindSharedPbrUniforms(pbrSingle, activeHdriTex)
        drawCalls += drawEnvironmentBase(pbrSingle)
        drawCalls += drawOverheadGantries(pbrSingle)
        drawCalls += drawCar(pbrSingle, world.playerCar, isPlayer = true)
        for (t in world.trafficCars) {
            drawCalls += drawCar(pbrSingle, t, isPlayer = false)
        }
        drawCalls += drawDetachedWheels(pbrSingle)
        drawCalls += drawSolidParticles(pbrSingle)

        // GPU-instanced PBR pass: road dashes, dual-species trees, lamps, reflectors, 3-style city skyline & beacons
        GLES30.glUseProgram(pbrInstanced.program)
        bindSharedPbrUniforms(pbrInstanced, activeHdriTex)
        GLES30.glUniform1i(pbrInstanced.uUseNormalMap, 0)
        GLES30.glUniform1i(pbrInstanced.uUseAlbedoMap, 0)
        GLES30.glUniform2f(pbrInstanced.uUvScale, 1f, 1f)
        GLES30.glUniform2f(pbrInstanced.uUvOffset, 0f, 0f)

        setMaterial(pbrInstanced, whiteDashColor, roughness = 0.50f, metalness = 0f, emissiveR = 0.08f, emissiveG = 0.08f, emissiveB = 0.08f)
        dashBatch.draw(); drawCalls++

        if (customTreeMesh == null) {
            setMaterial(pbrInstanced, trunkColor, roughness = 0.94f, metalness = 0f)
            trunkBatch.draw(); drawCalls++
        }

        setMaterial(pbrInstanced, pineFoliageColor, roughness = 0.88f, metalness = 0f)
        pineTreeBatch.draw(); drawCalls++

        setMaterial(pbrInstanced, broadleafFoliageColor, roughness = 0.84f, metalness = 0f)
        broadleafTreeBatch.draw(); drawCalls++

        setMaterial(pbrInstanced, steelColor, roughness = 0.36f, metalness = 0.86f)
        lampPoleBatch.draw(); drawCalls++

        val g = 0.16f + world.nightGlow * 3.9f
        setMaterial(pbrInstanced, lampBulbBase, roughness = 0.2f, metalness = 0f, emissiveR = g, emissiveG = g * 0.82f, emissiveB = g * 0.45f)
        lampBulbBatch.draw(); drawCalls++

        val refGlow = 0.38f + world.nightGlow * 2.4f
        setMaterial(pbrInstanced, reflectorColor, roughness = 0.3f, metalness = 0.3f, emissiveR = refGlow, emissiveG = refGlow * 0.72f, emissiveB = 0.08f)
        reflectorBatch.draw(); drawCalls++

        // Glass curtain-wall skyscrapers (Style 0: setback spire towers, Style 1: modern twin-fin towers)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, skyscraperGlassTex)
        GLES30.glUniform1i(pbrInstanced.uUseAlbedoMap, 2)
        GLES30.glUniform1f(pbrInstanced.uEmissiveMapStrength, 0.22f + world.nightGlow * 2.8f)
        setMaterial(pbrInstanced, concreteColor, roughness = 0.22f, metalness = 0.78f)
        towerSetbackBatch.draw(); drawCalls++
        towerModernBatch.draw(); drawCalls++

        // Warm masonry & concrete urban mid-rise apartments (Style 2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, apartmentFacadeTex)
        GLES30.glUniform1f(pbrInstanced.uEmissiveMapStrength, 0.28f + world.nightGlow * 2.5f)
        setMaterial(pbrInstanced, concreteColor, roughness = 0.62f, metalness = 0.16f)
        towerMidriseBatch.draw(); drawCalls++
        GLES30.glUniform1i(pbrInstanced.uUseAlbedoMap, 0)

        // Pulsing red rooftop aviation beacons on tall skyscraper spires!
        val pulse = 0.45f + 0.55f * ((sin(world.worldTime * 3.4f) + 1f) * 0.5f)
        val bGlow = (0.8f + world.nightGlow * 4.5f) * pulse
        setMaterial(pbrInstanced, beaconRed, roughness = 0.2f, metalness = 0f, emissiveR = bGlow, emissiveG = bGlow * 0.06f, emissiveB = bGlow * 0.06f)
        beaconBatch.draw(); drawCalls++

        // Contact shadows, nitro flames, smoke clouds
        GLES30.glUseProgram(alphaShader.program)
        GLES30.glUniformMatrix4fv(alphaShader.uVP, 1, false, vpMatrix, 0)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        drawContactShadows()
        drawNitroFlames()
        drawSmokeParticles()

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        if (sceneFboReady) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glUseProgram(postShader.program)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glUniform1i(postShader.uSceneTex, 0)
            val blur = if (world.motionBlurEnabled && !world.showGarage) {
                ((world.speed - 28f) / 62f).coerceIn(0f, 1f) * 0.65f + world.nitroBlend * 0.45f
            } else 0f
            GLES30.glUniform1f(postShader.uBlurStrength, blur)
            GLES30.glUniform1f(postShader.uNitroBoost, if (world.motionBlurEnabled) world.nitroBlend else 0f)
            GLES30.glUniform1f(postShader.uVignette, if (world.showGarage) 0.14f else 0.24f)
            GLES30.glBindVertexArray(skyDummyVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            drawCalls++
        }

        lastDrawCalls = drawCalls
        lastInstanceCount = instCount

        if (nowNs - lastHudPushNs >= 33_000_000L || world.flashAlpha > 0.01f) {
            lastHudPushNs = nowNs
            _hudState.value = world.snapshot(currentFps, lastDrawCalls, lastInstanceCount)
        }
    }

    private fun packInstanceBuffers(): Int {
        var total = 0

        dashBatch.begin()
        for (z in world.dashZ) {
            for (lx in floatArrayOf(-2f, 2f)) {
                Math3D.setTransform(modelMatrix, lx, 0.035f, z, sx = 0.15f, sy = 0.02f, sz = 3.2f)
                dashBatch.add(modelMatrix)
            }
        }
        total += dashBatch.upload()

        trunkBatch.begin()
        pineTreeBatch.begin()
        broadleafTreeBatch.begin()
        for (t in world.trees) {
            if (customTreeMesh == null) {
                val h = if (t.species == 0) 1.5f * t.scale else 2.2f * t.scale
                Math3D.setTransform(modelMatrix, t.x, h * 0.5f - 0.12f, t.z, sx = 0.46f * t.scale, sy = h, sz = 0.46f * t.scale)
                trunkBatch.add(modelMatrix)
            }
            Math3D.setTransform(modelMatrix, t.x, -0.10f, t.z, ryRad = t.rotY, sx = t.scale, sy = t.scale, sz = t.scale)
            if (t.species == 0) pineTreeBatch.add(modelMatrix) else broadleafTreeBatch.add(modelMatrix)
        }
        total += trunkBatch.upload()
        total += pineTreeBatch.upload()
        total += broadleafTreeBatch.upload()

        lampPoleBatch.begin()
        lampBulbBatch.begin()
        for (l in world.lamps) {
            val px = l.side * 6.95f
            Math3D.setTransform(modelMatrix, px, 3.35f, l.z, sx = 0.18f, sy = 6.7f, sz = 0.18f)
            lampPoleBatch.add(modelMatrix)
            Math3D.setTransform(modelMatrix, px - l.side * 0.9f, 6.55f, l.z, sx = 1.9f, sy = 0.14f, sz = 0.18f)
            lampPoleBatch.add(modelMatrix)
            val bx = l.side * 5.35f
            Math3D.setTransform(modelMatrix, bx, 6.42f, l.z, sx = 0.58f, sy = 0.12f, sz = 0.24f)
            lampBulbBatch.add(modelMatrix)
        }
        total += lampPoleBatch.upload()
        total += lampBulbBatch.upload()

        reflectorBatch.begin()
        for (g in world.guardrailPosts) {
            Math3D.setTransform(modelMatrix, g.side * 6.10f, 0.90f, g.z, sx = 0.08f, sy = 0.16f, sz = 0.22f)
            reflectorBatch.add(modelMatrix)
        }
        total += reflectorBatch.upload()

        towerSetbackBatch.begin()
        towerModernBatch.begin()
        towerMidriseBatch.begin()
        beaconBatch.begin()
        for (b in world.buildings) {
            Math3D.setTransform(modelMatrix, b.x, -0.14f, b.z, sx = b.width, sy = b.height, sz = b.depth)
            when (b.style) {
                0 -> towerSetbackBatch.add(modelMatrix)
                1 -> towerModernBatch.add(modelMatrix)
                else -> towerMidriseBatch.add(modelMatrix)
            }
            if (b.hasBeacon) {
                Math3D.setTransform(modelMatrix, b.x, b.height * 1.075f - 0.14f, b.z, sx = 0.55f, sy = 0.55f, sz = 0.55f)
                beaconBatch.add(modelMatrix)
            }
        }
        total += towerSetbackBatch.upload()
        total += towerModernBatch.upload()
        total += towerMidriseBatch.upload()
        total += beaconBatch.upload()
        return total
    }

    private fun updateLightMatrix() {
        val focusZ = world.playerCar.pos.z - 14f
        val focusX = world.playerCar.pos.x * 0.5f
        val eyeX = focusX + world.sunDir.x * 54f
        val eyeY = world.sunDir.y * 54f
        val eyeZ = focusZ + world.sunDir.z * 54f
        Matrix.orthoM(lightProjMatrix, 0, -28f, 28f, -42f, 42f, 8f, 125f)
        Matrix.setLookAtM(lightViewMatrix, 0, eyeX, eyeY, eyeZ, focusX, 0f, focusZ, 0f, 1f, 0f)
        Matrix.multiplyMM(lightVPMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)
    }

    private fun renderShadowPass(): Int {
        var draws = 0
        GLES30.glUseProgram(shadowSingle.program)
        GLES30.glUniformMatrix4fv(shadowSingle.uLightVP, 1, false, lightVPMatrix, 0)

        Math3D.setTransformZYX(modelMatrix, world.playerCar.pos.x, world.playerCar.pos.y, world.playerCar.pos.z, world.playerCar.rot.x, world.playerCar.rot.y, world.playerCar.rot.z)
        GLES30.glUniformMatrix4fv(shadowSingle.uModel, 1, false, modelMatrix, 0)
        val scAsset = customSupercarAsset
        if (scAsset != null) {
            for (part in scAsset.bodyParts) {
                if (!part.isGlass) {
                    part.mesh.draw(); draws++
                }
            }
        } else {
            (customPlayerCarMesh ?: coupeBodyMesh).draw(); draws++
            if (customPlayerCarMesh == null) { coupeCabinMesh.draw(); draws++ }
        }

        for (t in world.trafficCars) {
            if (t.pos.z < -68f || t.pos.z > 12f) continue
            Math3D.setTransformZYX(modelMatrix, t.pos.x, t.pos.y, t.pos.z, t.rot.x, t.rot.y, t.rot.z)
            GLES30.glUniformMatrix4fv(shadowSingle.uModel, 1, false, modelMatrix, 0)
            when (t.type) {
                VehicleType.SUV -> (customTrafficSuvMesh ?: suvBodyMesh).draw()
                VehicleType.VAN -> vanBodyMesh.draw()
                else -> (customTrafficSedanMesh ?: coupeBodyMesh).draw()
            }
            draws++
        }

        GLES30.glUseProgram(shadowInstanced.program)
        GLES30.glUniformMatrix4fv(shadowInstanced.uLightVP, 1, false, lightVPMatrix, 0)
        pineTreeBatch.draw(); draws++
        broadleafTreeBatch.draw(); draws++
        if (customTreeMesh == null) { trunkBatch.draw(); draws++ }
        lampPoleBatch.draw(); draws++
        towerSetbackBatch.draw(); draws++
        towerModernBatch.draw(); draws++
        towerMidriseBatch.draw(); draws++
        return draws
    }

    /** Passes exact 3D orthonormal camera basis to SkyShader so horizon & perspective clouds never stretch! */
    private fun drawSky(rollUpX: Float, rollUpY: Float) {
        var fx = world.cameraTarget.x - world.cameraPos.x
        var fy = world.cameraTarget.y - world.cameraPos.y
        var fz = world.cameraTarget.z - world.cameraPos.z
        val fLen = hypot(fx, hypot(fy, fz)).coerceAtLeast(1e-5f)
        fx /= fLen; fy /= fLen; fz /= fLen

        // right = normalize(forward x rollUp)
        var rx = fy * 0f - fz * rollUpY
        var ry = fz * rollUpX - fx * 0f
        var rz = fx * rollUpY - fy * rollUpX
        val rLen = hypot(rx, hypot(ry, rz)).coerceAtLeast(1e-5f)
        rx /= rLen; ry /= rLen; rz /= rLen

        // true orthogonal up = right x forward
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx

        val tanHalfFov = tan(Math.toRadians(world.cameraFov * 0.5)).toFloat()

        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glUseProgram(skyShader.program)
        GLES30.glUniform3f(skyShader.uTopColor, world.skyTopColor.r, world.skyTopColor.g, world.skyTopColor.b)
        GLES30.glUniform3f(skyShader.uHorizonColor, world.skyHorizonColor.r, world.skyHorizonColor.g, world.skyHorizonColor.b)
        GLES30.glUniform3f(skyShader.uSunDir, world.sunDir.x, world.sunDir.y, world.sunDir.z)
        GLES30.glUniform3f(skyShader.uSunColor, world.sunColor.r, world.sunColor.g, world.sunColor.b)
        GLES30.glUniform1f(skyShader.uNightFactor, world.nightGlow)
        GLES30.glUniform1f(skyShader.uTime, world.worldTime)
        GLES30.glUniform1f(skyShader.uCloudDensity, if (world.volumetricCloudsEnabled) 0.96f else 0f)
        GLES30.glUniform3f(skyShader.uCamForward, fx, fy, fz)
        GLES30.glUniform3f(skyShader.uCamRight, rx, ry, rz)
        GLES30.glUniform3f(skyShader.uCamUp, ux, uy, uz)
        GLES30.glUniform1f(skyShader.uTanHalfFov, tanHalfFov)
        GLES30.glUniform1f(skyShader.uAspect, aspect)
        GLES30.glBindVertexArray(skyDummyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
    }

    private fun bindSharedPbrUniforms(sh: PbrShader, hdriTex: Int) {
        GLES30.glUniformMatrix4fv(sh.uVP, 1, false, vpMatrix, 0)
        GLES30.glUniformMatrix4fv(sh.uLightVP, 1, false, lightVPMatrix, 0)
        GLES30.glUniform3f(sh.uCameraPos, world.cameraPos.x, world.cameraPos.y, world.cameraPos.z)
        GLES30.glUniform3f(sh.uSunDir, world.sunDir.x, world.sunDir.y, world.sunDir.z)
        GLES30.glUniform3f(sh.uSunColor, world.sunColor.r, world.sunColor.g, world.sunColor.b)
        GLES30.glUniform1f(sh.uSunIntensity, world.sunIntensity)
        GLES30.glUniform1f(sh.uHemiIntensity, world.hemiIntensity)
        GLES30.glUniform3f(sh.uEnvSkyColor, world.skyHorizonColor.r, world.skyHorizonColor.g, world.skyHorizonColor.b)
        GLES30.glUniform3f(sh.uEnvGroundColor, world.envGroundColor.r, world.envGroundColor.g, world.envGroundColor.b)
        GLES30.glUniform1f(sh.uExposure, world.exposure)
        GLES30.glUniform3f(sh.uFogColor, world.fogColor.r, world.fogColor.g, world.fogColor.b)
        GLES30.glUniform1f(sh.uFogNear, 48f)
        GLES30.glUniform1f(sh.uFogFar, 190f)
        GLES30.glUniform1i(sh.uUseShadows, if (world.shadowsEnabled && shadowFboReady) 1 else 0)
        GLES30.glUniform1f(sh.uEmissiveMapStrength, 1f)

        GLES30.glUniform3f(sh.uHeadlightPos, world.playerCar.pos.x, world.playerCar.pos.y + 1.02f, world.playerCar.pos.z - 1.80f)
        GLES30.glUniform3f(sh.uHeadlightDir, -sin(world.playerCar.rot.y), -0.06f, -cos(world.playerCar.rot.y))
        GLES30.glUniform1f(sh.uHeadlightIntensity, world.nightGlow * 2.7f)

        GLES30.glUniform3f(sh.uFirePos, world.firePos.x, world.firePos.y, world.firePos.z)
        GLES30.glUniform1f(sh.uFireIntensity, world.fireIntensity)

        GLES30.glUniform1i(sh.uNormalMap, 0)
        GLES30.glUniform1i(sh.uAlbedoMap, 1)
        GLES30.glUniform1i(sh.uShadowMap, 2)
        GLES30.glUniform1i(sh.uHdriMap, 3)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdriTex)
    }

    private fun setMaterial(
        sh: PbrShader,
        color: Rgb,
        roughness: Float,
        metalness: Float,
        clearcoat: Float = 0f,
        clearcoatRoughness: Float = 0.06f,
        emissiveR: Float = 0f,
        emissiveG: Float = 0f,
        emissiveB: Float = 0f,
    ) {
        GLES30.glUniform3f(sh.uBaseColor, color.r, color.g, color.b)
        GLES30.glUniform3f(sh.uEmissive, emissiveR, emissiveG, emissiveB)
        GLES30.glUniform1f(sh.uRoughness, roughness)
        GLES30.glUniform1f(sh.uMetalness, metalness)
        GLES30.glUniform1f(sh.uClearcoat, clearcoat)
        GLES30.glUniform1f(sh.uClearcoatRoughness, clearcoatRoughness)
    }

    private fun uploadModelAndNormal(sh: PbrShader, m: FloatArray) {
        GLES30.glUniformMatrix4fv(sh.uModel, 1, false, m, 0)
        normalMatrix[0] = m[0]; normalMatrix[1] = m[1]; normalMatrix[2] = m[2]
        normalMatrix[3] = m[4]; normalMatrix[4] = m[5]; normalMatrix[5] = m[6]
        normalMatrix[6] = m[8]; normalMatrix[7] = m[9]; normalMatrix[8] = m[10]
        GLES30.glUniformMatrix3fv(sh.uNormalMat, 1, false, normalMatrix, 0)
    }

    private fun drawEnvironmentBase(sh: PbrShader): Int {
        var draws = 0
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainNormalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainAlbedoTex)
        GLES30.glUniform1i(sh.uUseNormalMap, 1)
        GLES30.glUniform1i(sh.uUseAlbedoMap, 1)
        GLES30.glUniform2f(sh.uUvScale, 42f, 80f)
        GLES30.glUniform2f(sh.uUvOffset, 0f, world.grassUvOffset)
        setMaterial(sh, terrainTint, roughness = 0.94f, metalness = 0f)
        Math3D.setTransform(modelMatrix, 0f, -0.14f, -150f)
        uploadModelAndNormal(sh, modelMatrix)
        grassPlaneMesh.draw(); draws++

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadNormalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadAlbedoTex)
        GLES30.glUniform2f(sh.uUvScale, 1f, 34f)
        GLES30.glUniform2f(sh.uUvOffset, 0f, world.roadUvOffset)
        setMaterial(sh, roadBaseColor, roughness = 0.52f, metalness = 0.08f)
        Math3D.setTransform(modelMatrix, 0f, -0.02f, -150f)
        uploadModelAndNormal(sh, modelMatrix)
        roadPlaneMesh.draw(); draws++

        GLES30.glUniform1i(sh.uUseNormalMap, 0)
        GLES30.glUniform1i(sh.uUseAlbedoMap, 0)
        GLES30.glUniform2f(sh.uUvScale, 1f, 1f)
        GLES30.glUniform2f(sh.uUvOffset, 0f, 0f)

        setMaterial(sh, yellowStripeColor, roughness = 0.60f, metalness = 0f, emissiveR = 0.10f, emissiveG = 0.07f)
        for (sx in floatArrayOf(-5.55f, 5.55f)) {
            Math3D.setTransform(modelMatrix, sx, 0.03f, -150f, sx = 0.20f, sy = 0.04f, sz = 400f)
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++
        }

        setMaterial(sh, concreteColor, roughness = 0.88f, metalness = 0.02f)
        for (sx in floatArrayOf(-6.35f, 6.35f)) {
            Math3D.setTransform(modelMatrix, sx, 0f, -150f)
            uploadModelAndNormal(sh, modelMatrix)
            barrierMesh.draw(); draws++
        }
        return draws
    }

    private fun drawOverheadGantries(sh: PbrShader): Int {
        var draws = 0
        for (gz in world.gantryZ) {
            setMaterial(sh, steelColor, roughness = 0.38f, metalness = 0.88f)
            for (sx in floatArrayOf(-6.85f, 6.85f)) {
                Math3D.setTransform(modelMatrix, sx, 3.7f, gz, sx = 0.38f, sy = 7.4f, sz = 0.38f)
                uploadModelAndNormal(sh, modelMatrix)
                boxMesh.draw(); draws++
            }
            Math3D.setTransform(modelMatrix, 0f, 7.15f, gz, sx = 14.3f, sy = 0.32f, sz = 0.44f)
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++
            Math3D.setTransform(modelMatrix, 0f, 6.40f, gz, sx = 14.3f, sy = 0.24f, sz = 0.34f)
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, highwaySignTex)
            GLES30.glUniform1i(sh.uUseAlbedoMap, 3)
            GLES30.glUniform1f(sh.uEmissiveMapStrength, 0.38f + world.nightGlow * 1.45f)
            setMaterial(sh, whiteDashColor, roughness = 0.32f, metalness = 0.2f)
            Math3D.setTransform(modelMatrix, 0f, 6.65f, gz + 0.28f, sx = 8.4f, sy = 2.6f, sz = 0.14f)
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++
            GLES30.glUniform1i(sh.uUseAlbedoMap, 0)
        }
        return draws
    }

    private fun drawCar(sh: PbrShader, car: CarEntity, isPlayer: Boolean): Int {
        var draws = 0
        if (isPlayer && world.wreckActive) {
            Math3D.setTransformZYX(carBaseMatrix, car.pos.x, car.pos.y, car.pos.z, car.rot.x, car.rot.y, car.rot.z)
            System.arraycopy(carBaseMatrix, 0, carBodyMatrix, 0, 16)
        } else {
            Math3D.setTransformZYX(carBaseMatrix, car.pos.x, car.pos.y, car.pos.z, car.rot.x, car.rot.y, car.rot.z)
            if (isPlayer) {
                Matrix.setIdentityM(tempMatrix, 0)
                Matrix.translateM(tempMatrix, 0, 0f, world.bodyHeave, 0f)
                Matrix.rotateM(tempMatrix, 0, world.bodyPitch * Math3D.RAD_TO_DEG, 1f, 0f, 0f)
                Matrix.rotateM(tempMatrix, 0, world.bodyRoll * Math3D.RAD_TO_DEG, 0f, 0f, 1f)
                Matrix.multiplyMM(carBodyMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)
            } else {
                System.arraycopy(carBaseMatrix, 0, carBodyMatrix, 0, 16)
            }
        }

        fun addBodyPart(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, rx: Float = 0f) {
            Math3D.setTransform(tempMatrix, x, y, z, rxRad = rx, sx = sx, sy = sy, sz = sz)
            Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)
            boxMesh.draw()
            draws++
        }

        // Full multi-material glTF 2.0 Premium Modern Supercar (vinish.dev) with animated wheels!
        val scAsset = if (isPlayer) customSupercarAsset else null
        if (scAsset != null) {
            return drawGlbVehicle(sh, scAsset, car)
        }
        if (isPlayer && customPlayerCarMesh != null) {
            setMaterial(sh, car.colorLinear, roughness = 0.20f, metalness = 0.68f, clearcoat = 1.0f, clearcoatRoughness = 0.04f)
            uploadModelAndNormal(sh, carBodyMatrix)
            customPlayerCarMesh!!.draw(); draws++
            return draws
        }
        if (!isPlayer && car.type == VehicleType.SUV && customTrafficSuvMesh != null) {
            setMaterial(sh, car.colorLinear, roughness = 0.24f, metalness = 0.64f, clearcoat = 0.95f, clearcoatRoughness = 0.05f)
            uploadModelAndNormal(sh, carBodyMatrix)
            customTrafficSuvMesh!!.draw(); draws++
            return draws
        }
        if (!isPlayer && (car.type == VehicleType.SEDAN || car.type == VehicleType.COUPE) && customTrafficSedanMesh != null) {
            setMaterial(sh, car.colorLinear, roughness = 0.22f, metalness = 0.64f, clearcoat = 1.0f, clearcoatRoughness = 0.05f)
            uploadModelAndNormal(sh, carBodyMatrix)
            customTrafficSedanMesh!!.draw(); draws++
            return draws
        }

        val isVan = car.type == VehicleType.VAN
        val isSuv = car.type == VehicleType.SUV
        setMaterial(
            sh, car.colorLinear,
            roughness = if (isVan) 0.38f else 0.19f,
            metalness = if (isVan) 0.36f else 0.72f,
            clearcoat = if (isVan) 0.50f else 1.0f,
            clearcoatRoughness = 0.04f,
        )
        uploadModelAndNormal(sh, carBodyMatrix)
        when (car.type) {
            VehicleType.SUV -> suvBodyMesh.draw()
            VehicleType.VAN -> vanBodyMesh.draw()
            else -> coupeBodyMesh.draw()
        }
        draws++

        if (!isVan) {
            // Sky-reflecting curved fastback / SUV greenhouse glass
            setMaterial(sh, glassColor, roughness = 0.03f, metalness = 0.96f, clearcoat = 1.0f, clearcoatRoughness = 0.02f)
            uploadModelAndNormal(sh, carBodyMatrix)
            if (isSuv) suvCabinMesh.draw() else coupeCabinMesh.draw()
            draws++

            // Painted body-color roof panel cap + SUV brushed aluminum roof rails
            setMaterial(sh, car.colorLinear, roughness = 0.19f, metalness = 0.70f, clearcoat = 1.0f)
            if (isSuv) {
                addBodyPart(0f, 1.87f, 0.50f, 1.38f, 0.06f, 1.88f)
                setMaterial(sh, exhaustColor, roughness = 0.22f, metalness = 0.94f)
                for (rx in floatArrayOf(-0.62f, 0.62f)) addBodyPart(rx, 1.94f, 0.50f, 0.07f, 0.07f, 1.78f)
            } else {
                addBodyPart(0f, 1.50f, 0.16f, 1.16f, 0.06f, 0.88f)
            }

            // Sculpted side mirrors
            setMaterial(sh, car.colorLinear, roughness = 0.20f, metalness = 0.70f, clearcoat = 1.0f)
            val mirX = if (isSuv) 1.00f else 0.92f
            val mirY = if (isSuv) 1.30f else 1.01f
            for (sx in floatArrayOf(-mirX, mirX)) addBodyPart(sx, mirY, -0.58f, 0.23f, 0.11f, 0.16f)
        } else {
            setMaterial(sh, glassColor, roughness = 0.04f, metalness = 0.94f, clearcoat = 1.0f)
            addBodyPart(0f, 1.72f, -1.94f, 1.84f, 0.72f, 0.12f, rx = -0.58f)
            setMaterial(sh, grilleColor, roughness = 0.68f, metalness = 0.22f)
            addBodyPart(0f, 1.48f, 2.35f, 0.05f, 1.92f, 0.04f)
            setMaterial(sh, tailBaseColor, roughness = 0.2f, metalness = 0f, emissiveR = 2.1f, emissiveG = 0.1f, emissiveB = 0.1f)
            for (mx in floatArrayOf(-0.88f, 0f, 0.88f)) addBodyPart(mx, 2.46f, 2.36f, 0.16f, 0.08f, 0.06f)
        }

        val rearZ = when (car.type) {
            VehicleType.VAN -> 2.36f
            VehicleType.SUV -> 2.14f
            else -> 1.89f
        }
        // Dark sculpted rear bumper valance / diffuser
        setMaterial(sh, grilleColor, roughness = 0.56f, metalness = 0.36f)
        addBodyPart(0f, 0.50f, rearZ, if (isVan) 1.90f else 1.62f, 0.22f, 0.09f)

        // Rear license plate
        setMaterial(sh, plateColor, roughness = 0.42f, metalness = 0.10f)
        addBodyPart(0f, if (isVan) 0.76f else 0.64f, rearZ + 0.04f, 0.48f, 0.14f, 0.04f)

        // Front aero intake grille
        val frontZ = when (car.type) {
            VehicleType.VAN -> -2.37f
            VehicleType.SUV -> -2.16f
            else -> -1.91f
        }
        setMaterial(sh, grilleColor, roughness = 0.52f, metalness = 0.44f)
        addBodyPart(0f, 0.56f, frontZ, 1.32f, 0.24f, 0.08f)

        // Player Mid-Engine Supercar Aero Trim + Custom Body Kit + Blender .OBJ Wing + Quad Exhausts
        if (isPlayer) {
            // Side carbon air-channel intake scoops (modern mid-engine supercar signature)
            setMaterial(sh, carbonColor, roughness = 0.26f, metalness = 0.56f, clearcoat = 0.85f)
            for (sx in floatArrayOf(-0.92f, 0.92f)) {
                addBodyPart(sx, 0.72f, 0.34f, 0.12f, 0.36f, 0.86f)
                addBodyPart(sx * 1.03f, 0.74f, 0.44f, 0.05f, 0.40f, 0.54f)
            }
            // Louvered dark glass mid-engine rear bay cover + center aero spine
            setMaterial(sh, glassColor, roughness = 0.05f, metalness = 0.92f, clearcoat = 1.0f)
            addBodyPart(0f, 1.15f, 1.12f, 0.82f, 0.06f, 0.72f, rx = 0.28f)
            setMaterial(sh, carbonColor, roughness = 0.24f, metalness = 0.62f, clearcoat = 0.9f)
            for (lv in floatArrayOf(0.88f, 1.08f, 1.28f)) {
                addBodyPart(0f, 1.24f - (lv - 0.88f) * 0.24f, lv, 0.86f, 0.04f, 0.10f)
            }
            draws += drawCustomBodyKit(sh, world.bodyKit)
            setMaterial(sh, exhaustColor, roughness = 0.12f, metalness = 0.98f)
            for (ex in floatArrayOf(-0.56f, -0.38f, 0.38f, 0.56f)) {
                addBodyPart(ex, 0.44f, 1.92f, 0.11f, 0.10f, 0.16f)
            }
        }

        // Sleek LED taillights (full-width modern signature lightbar on player coupe!)
        val brakeBoost = if (isPlayer) world.brakeBlend * 3.2f else 0f
        val tlEm = 2.3f + brakeBoost
        setMaterial(sh, tailBaseColor, roughness = 0.18f, metalness = 0f, emissiveR = tlEm, emissiveG = 0.08f, emissiveB = 0.08f)
        val tlY = when (car.type) {
            VehicleType.VAN -> 0.88f
            VehicleType.SUV -> 1.04f
            else -> 0.80f
        }
        for (lx in floatArrayOf(-0.62f, 0.62f)) addBodyPart(lx, tlY, rearZ + 0.04f, 0.46f, 0.11f, 0.06f)
        if (isPlayer) addBodyPart(0f, tlY, rearZ + 0.03f, 1.38f, 0.05f, 0.05f)

        // Headlights + crisp white LED DRL light-guides
        val hlEm = 0.50f + world.nightGlow * 3.2f
        setMaterial(sh, headBaseColor, roughness = 0.18f, metalness = 0f, emissiveR = hlEm, emissiveG = hlEm * 0.94f, emissiveB = hlEm * 0.72f)
        for (lx in floatArrayOf(-0.58f, 0.58f)) addBodyPart(lx, if (isSuv) 0.92f else 0.70f, frontZ - 0.02f, 0.38f, 0.11f, 0.07f)
        setMaterial(sh, drlCyanColor, roughness = 0.1f, metalness = 0f, emissiveR = 1.6f, emissiveG = 1.9f, emissiveB = 2.2f)
        for (lx in floatArrayOf(-0.58f, 0.58f)) addBodyPart(lx, if (isSuv) 0.84f else 0.62f, frontZ - 0.03f, 0.42f, 0.035f, 0.06f)

        // Planted 4-corner wheels with independent suspension travel, ventilated brake discs, forged twin-spoke rims & red coilovers!
        val camber = if (isPlayer) world.bodyKit.camberRad else 0f
        val widen = if (isPlayer && (world.bodyKit == BodyKitType.GT3 || world.bodyKit == BodyKitType.TRACK)) 0.09f else if (isVan) 0.14f else if (isSuv) 0.09f else 0.03f
        val zScale = if (isVan) 1.28f else if (isSuv) 1.12f else 1.0f
        val wheelScale = if (isSuv || isVan) 1.08f else 1.0f

        for (wi in 0 until 4) {
            if (isPlayer && world.wheelDetached[wi]) continue
            val side = if (wi % 2 == 0) -1f else 1f
            val wx = world.wheelOffsetsX[wi] + side * widen
            val wz = world.wheelOffsetsZ[wi] * zScale
            val wy = 0.39f * wheelScale + (if (isPlayer) world.wheelTravel[wi] else 0f)
            val steerYaw = if (wi < 2 && isPlayer) car.frontWheelYaw else 0f

            // Visible performance coilover spring strut linking planted wheel hub to rolling chassis (visible in Garage & low angle!)
            if (isPlayer) {
                val strutColor = when (world.bodyKit) {
                    BodyKitType.TRACK -> caliperGold
                    else -> shockSpringRed
                }
                setMaterial(sh, strutColor, roughness = 0.32f, metalness = 0.65f)
                Matrix.setIdentityM(tempMatrix, 0)
                Matrix.translateM(tempMatrix, 0, wx - side * 0.14f, wy + 0.18f, wz)
                Matrix.scaleM(tempMatrix, 0, 0.075f, 0.34f + world.bodyHeave * 0.6f, 0.075f)
                Matrix.multiplyMM(partMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)
                uploadModelAndNormal(sh, partMatrix)
                boxMesh.draw(); draws++
            }

            Matrix.setIdentityM(tempMatrix, 0)
            Matrix.translateM(tempMatrix, 0, wx, wy, wz)
            if (steerYaw != 0f) Matrix.rotateM(tempMatrix, 0, steerYaw * Math3D.RAD_TO_DEG, 0f, 1f, 0f)
            if (camber != 0f) Matrix.rotateM(tempMatrix, 0, side * camber * Math3D.RAD_TO_DEG, 0f, 0f, 1f)
            Matrix.rotateM(tempMatrix, 0, -car.wheelSpin * Math3D.RAD_TO_DEG, 1f, 0f, 0f)
            if (wheelScale != 1f) Matrix.scaleM(tempMatrix, 0, wheelScale, wheelScale, wheelScale)
            Matrix.multiplyMM(partMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)

            setMaterial(sh, tyreColor, roughness = 0.88f, metalness = 0f)
            uploadModelAndNormal(sh, partMatrix)
            tyreMesh.draw(); draws++

            // Brake rotor disc glows subtle orange-red when hot under hard braking!
            val heat = if (isPlayer) world.brakeHeat else 0f
            setMaterial(
                sh, discColor, roughness = 0.30f, metalness = 0.90f,
                emissiveR = heat * 2.8f, emissiveG = heat * 0.55f, emissiveB = heat * 0.05f,
            )
            uploadModelAndNormal(sh, partMatrix)
            brakeDiscMesh.draw(); draws++

            setMaterial(sh, rimColor, roughness = 0.16f, metalness = 0.98f)
            uploadModelAndNormal(sh, partMatrix)
            rimMesh.draw(); draws++

            if (isPlayer && world.bodyKit != BodyKitType.STOCK) {
                val calCol = if (world.bodyKit == BodyKitType.TRACK) caliperGold else caliperRed
                setMaterial(sh, calCol, roughness = 0.30f, metalness = 0.50f)
                Matrix.setIdentityM(tempMatrix, 0)
                Matrix.translateM(tempMatrix, 0, wx - side * 0.03f, wy + 0.05f, wz + 0.12f)
                Matrix.multiplyMM(partMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)
                Math3D.setTransform(tempMatrix, 0f, 0f, 0f, sx = 0.13f, sy = 0.21f, sz = 0.15f)
                Matrix.multiplyMM(modelMatrix, 0, partMatrix, 0, tempMatrix, 0)
                uploadModelAndNormal(sh, modelMatrix)
                boxMesh.draw(); draws++
            }
        }
        return draws
    }

    private fun drawGlbVehicle(sh: PbrShader, asset: GlbVehicleAsset, car: CarEntity): Int {
        var draws = 0
        uploadModelAndNormal(sh, carBodyMatrix)
        for (part in asset.bodyParts) {
            val base = if (part.isPaintable) car.colorLinear else part.baseColor
            val emR: Float
            val emG: Float
            val emB: Float
            when {
                part.isTaillight -> {
                    val boost = 1.6f + world.brakeBlend * 3.2f
                    emR = part.emissive.r + boost
                    emG = part.emissive.g + 0.08f
                    emB = part.emissive.b + 0.08f
                }
                part.isHeadlight -> {
                    val boost = 0.45f + world.nightGlow * 2.8f
                    emR = part.emissive.r + boost
                    emG = part.emissive.g + boost * 0.94f
                    emB = part.emissive.b + boost * 0.72f
                }
                else -> {
                    emR = part.emissive.r
                    emG = part.emissive.g
                    emB = part.emissive.b
                }
            }
            setMaterial(
                sh,
                base,
                roughness = if (part.isPaintable) 0.19f else part.roughness,
                metalness = if (part.isPaintable) 0.72f else part.metalness,
                clearcoat = if (part.isPaintable) 1.0f else part.clearcoat,
                clearcoatRoughness = if (part.isGlass) 0.02f else 0.04f,
                emissiveR = emR,
                emissiveG = emG,
                emissiveB = emB,
            )
            part.mesh.draw()
            draws++
        }

        val camber = world.bodyKit.camberRad
        for (wheel in asset.wheels) {
            val wi = (if (wheel.isFront) 0 else 2) + (if (wheel.side >= 0f) 1 else 0)
            if (world.wheelDetached[wi]) continue

            val steerYaw = if (wheel.isFront) car.frontWheelYaw else 0f
            Matrix.setIdentityM(tempMatrix, 0)
            Matrix.translateM(tempMatrix, 0, wheel.pivotX, wheel.pivotY + world.wheelTravel[wi], wheel.pivotZ)
            if (steerYaw != 0f) Matrix.rotateM(tempMatrix, 0, steerYaw * Math3D.RAD_TO_DEG, 0f, 1f, 0f)
            if (camber != 0f) Matrix.rotateM(tempMatrix, 0, wheel.side * camber * Math3D.RAD_TO_DEG, 0f, 0f, 1f)
            Matrix.rotateM(tempMatrix, 0, -car.wheelSpin * Math3D.RAD_TO_DEG, 1f, 0f, 0f)
            Matrix.multiplyMM(partMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)

            for (wp in wheel.parts) {
                setMaterial(
                    sh,
                    wp.baseColor,
                    roughness = wp.roughness,
                    metalness = wp.metalness,
                    clearcoat = wp.clearcoat,
                    clearcoatRoughness = 0.04f,
                    emissiveR = wp.emissive.r,
                    emissiveG = wp.emissive.g,
                    emissiveB = wp.emissive.b,
                )
                wp.mesh.draw()
                draws++
            }
        }
        return draws
    }

    private fun drawCustomBodyKit(sh: PbrShader, kit: BodyKitType): Int {
        if (kit == BodyKitType.STOCK) return 0
        var draws = 0

        fun addKitBox(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, rx: Float = 0f) {
            Math3D.setTransform(tempMatrix, x, y, z, rxRad = rx, sx = sx, sy = sy, sz = sz)
            Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)
            boxMesh.draw(); draws++
        }

        setMaterial(sh, carbonColor, roughness = 0.24f, metalness = 0.60f, clearcoat = 0.95f, clearcoatRoughness = 0.06f)
        addKitBox(0f, 0.36f, -1.96f, 1.88f, 0.06f, 0.38f)
        for (sx in floatArrayOf(-0.92f, 0.92f)) addKitBox(sx, 0.37f, 0f, 0.14f, 0.06f, 2.82f)
        addKitBox(0f, 0.40f, 1.90f, 1.66f, 0.11f, 0.26f)

        if (kit == BodyKitType.STREET) {
            setMaterial(sh, world.playerCar.colorLinear, roughness = 0.20f, metalness = 0.68f, clearcoat = 1f)
            addKitBox(0f, 1.08f, 1.78f, 1.54f, 0.11f, 0.24f, rx = 0.32f)
            return draws
        }

        for (fx in floatArrayOf(-0.52f, -0.18f, 0.18f, 0.52f)) addKitBox(fx, 0.40f, 1.96f, 0.05f, 0.16f, 0.22f)
        for (sx in floatArrayOf(-0.94f, 0.94f)) addKitBox(sx, 0.56f, -1.80f, 0.18f, 0.04f, 0.30f, rx = -0.22f)

        val wingY = if (kit == BodyKitType.TRACK) 1.48f else 1.34f
        for (sx in floatArrayOf(-0.56f, 0.56f)) addKitBox(sx, wingY - 0.16f, 1.66f, 0.07f, 0.44f, 0.18f)

        val objWing = blenderWingMesh
        if (objWing != null) {
            Math3D.setTransform(tempMatrix, 0f, wingY, 1.70f, sx = 1.04f, sy = 1.0f, sz = 1.0f)
            Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)
            objWing.draw(); draws++
        } else {
            addKitBox(0f, wingY, 1.70f, 1.90f, 0.07f, 0.34f)
        }

        if (kit == BodyKitType.TRACK) {
            addKitBox(0f, 1.62f, 0.16f, 0.32f, 0.15f, 0.56f)
            addKitBox(0f, wingY + 0.18f, 1.80f, 1.92f, 0.05f, 0.16f, rx = -0.28f)
            setMaterial(sh, underglowCyan, roughness = 0.2f, metalness = 0f, emissiveR = 0.25f, emissiveG = 2.6f, emissiveB = 3.2f)
            for (sx in floatArrayOf(-0.84f, 0.84f)) addKitBox(sx, 0.32f, 0f, 0.07f, 0.03f, 2.55f)
        }
        return draws
    }

    private fun drawDetachedWheels(sh: PbrShader): Int {
        if (!world.wreckActive) return 0
        var draws = 0
        for (wi in 0 until 4) {
            if (!world.wheelDetached[wi]) continue
            val p = world.detachedWheelPos[wi]
            val r = world.detachedWheelRot[wi]
            Math3D.setTransformZYX(partMatrix, p.x, p.y, p.z, r.x, r.y, r.z)
            setMaterial(sh, tyreColor, roughness = 0.9f, metalness = 0f)
            uploadModelAndNormal(sh, partMatrix)
            tyreMesh.draw(); draws++
            setMaterial(sh, rimColor, roughness = 0.20f, metalness = 0.96f)
            uploadModelAndNormal(sh, partMatrix)
            rimMesh.draw(); draws++
        }
        return draws
    }

    private fun drawSolidParticles(sh: PbrShader): Int {
        var draws = 0
        for (p in world.particles) {
            if (!p.active || p.type == ParticleType.SMOKE) continue
            when (p.type) {
                ParticleType.DEBRIS_RED -> {
                    setMaterial(sh, debrisRedColor, roughness = 0.36f, metalness = 0.58f)
                    Math3D.setTransform(modelMatrix, p.pos.x, p.pos.y, p.pos.z, p.rot.x, p.rot.y, p.rot.z, 0.28f, 0.08f, 0.20f)
                }
                ParticleType.DEBRIS_GLASS -> {
                    setMaterial(sh, debrisGlassColor, roughness = 0.1f, metalness = 0.9f)
                    Math3D.setTransform(modelMatrix, p.pos.x, p.pos.y, p.pos.z, p.rot.x, p.rot.y, p.rot.z, 0.15f, 0.15f, 0.15f)
                }
                ParticleType.SPARK -> {
                    setMaterial(sh, sparkColor, roughness = 0.3f, metalness = 0f, emissiveR = 3.8f, emissiveG = 2.4f, emissiveB = 0.45f)
                    Math3D.setTransform(modelMatrix, p.pos.x, p.pos.y, p.pos.z, p.rot.x, p.rot.y, p.rot.z, 0.07f, 0.07f, 0.36f)
                }
                ParticleType.SMOKE -> continue
            }
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++
        }
        return draws
    }

    private fun drawContactShadows() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowBlobTex)
        GLES30.glUniform1i(alphaShader.uTex, 0)
        GLES30.glUniform1i(alphaShader.uUseTex, 1)
        GLES30.glUniform3f(alphaShader.uColor, 0f, 0f, 0f)
        GLES30.glUniform1f(alphaShader.uAlpha, 0.96f)

        Math3D.setTransform(modelMatrix, world.playerCar.pos.x, 0.015f, world.playerCar.pos.z, ryRad = world.playerCar.rot.y, sx = 3.20f, sy = 1f, sz = 5.10f)
        GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
        shadowPlaneMesh.draw()

        for (t in world.trafficCars) {
            val sx = if (t.type == VehicleType.VAN) 3.45f else 3.20f
            val sz = if (t.type == VehicleType.VAN) 5.85f else if (t.type == VehicleType.SUV) 5.35f else 5.05f
            Math3D.setTransform(modelMatrix, t.pos.x, 0.015f, t.pos.z, ryRad = t.rot.y, sx = sx, sy = 1f, sz = sz)
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            shadowPlaneMesh.draw()
        }

        GLES30.glUniform1f(alphaShader.uAlpha, 0.65f)
        for (tr in world.trees) {
            Math3D.setTransform(modelMatrix, tr.x, -0.11f, tr.z, sx = 3.5f * tr.scale, sy = 1f, sz = 3.5f * tr.scale)
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            shadowPlaneMesh.draw()
        }
    }

    private fun drawNitroFlames() {
        val nb = world.nitroBlend
        if (nb < 0.05f || world.wreckActive) return
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glowTex)
        GLES30.glUniform1i(alphaShader.uUseTex, 1)

        val flicker = 0.78f + 0.35f * sin(world.worldTime * 68f)
        for (ex in floatArrayOf(-0.47f, 0.47f)) {
            GLES30.glUniform3f(alphaShader.uColor, nitroOuterColor.r, nitroOuterColor.g, nitroOuterColor.b)
            GLES30.glUniform1f(alphaShader.uAlpha, 0.88f * nb)
            Math3D.setTransform(
                modelMatrix,
                world.playerCar.pos.x + ex,
                world.playerCar.pos.y + 0.44f + world.bodyHeave,
                world.playerCar.pos.z + 2.08f + 0.32f * nb * flicker,
                sx = 0.52f * flicker, sy = 0.44f * flicker, sz = 1f,
            )
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            smokeQuadMesh.draw()

            GLES30.glUniform3f(alphaShader.uColor, nitroCoreColor.r, nitroCoreColor.g, nitroCoreColor.b)
            GLES30.glUniform1f(alphaShader.uAlpha, 0.96f * nb)
            Math3D.setTransform(
                modelMatrix,
                world.playerCar.pos.x + ex,
                world.playerCar.pos.y + 0.44f + world.bodyHeave,
                world.playerCar.pos.z + 2.00f,
                sx = 0.30f * flicker, sy = 0.26f * flicker, sz = 1f,
            )
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            smokeQuadMesh.draw()
        }
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun drawSmokeParticles() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, smokeTex)
        GLES30.glUniform1i(alphaShader.uUseTex, 1)
        GLES30.glUniform3f(alphaShader.uColor, smokeColor.r, smokeColor.g, smokeColor.b)

        for (p in world.particles) {
            if (!p.active || p.type != ParticleType.SMOKE) continue
            val alpha = 0.62f * (p.life / p.maxLife).coerceIn(0f, 1f)
            GLES30.glUniform1f(alphaShader.uAlpha, alpha)
            Math3D.setTransform(modelMatrix, p.pos.x, p.pos.y, p.pos.z, sx = p.scale, sy = p.scale, sz = 1f)
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            smokeQuadMesh.draw()
        }
    }
}
