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
import kotlin.math.sin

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

    // GPU Meshes
    private lateinit var boxMesh: GpuMesh
    private lateinit var roadPlaneMesh: GpuMesh
    private lateinit var grassPlaneMesh: GpuMesh
    private lateinit var shadowPlaneMesh: GpuMesh
    private lateinit var smokeQuadMesh: GpuMesh
    private lateinit var pineConeMesh: GpuMesh
    private lateinit var carBodyMesh: GpuMesh
    private lateinit var carCabinMesh: GpuMesh
    private lateinit var tyreMesh: GpuMesh
    private lateinit var rimMesh: GpuMesh
    private var blenderWingMesh: GpuMesh? = null
    private var skyDummyVao: Int = 0

    // GPU Instancing batches (glDrawArraysInstanced!)
    private lateinit var dashBatch: InstancedBatch
    private lateinit var trunkBatch: InstancedBatch
    private lateinit var pineBatch: InstancedBatch
    private lateinit var lampPoleBatch: InstancedBatch
    private lateinit var lampBulbBatch: InstancedBatch
    private lateinit var guardrailBatch: InstancedBatch

    // Procedural Textures & HDRIs
    private var roadNormalTex = 0
    private var grassNormalTex = 0
    private var roadAlbedoTex = 0
    private var hdriDayTex = 0
    private var hdriDuskTex = 0
    private var hdriNightTex = 0
    private var shadowBlobTex = 0
    private var smokeTex = 0
    private var glowTex = 0

    // Offscreen Shadow Map FBO (1024x1024)
    private val shadowSize = 1024
    private var shadowFbo = 0
    private var shadowDepthTex = 0

    // Offscreen Scene FBO for Motion Blur & ACES Post-Process
    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRb = 0
    private var fboWidth = 0
    private var fboHeight = 0

    // Pre-allocated scratch matrices (ZERO GC inside onDrawFrame!)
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

    // Pre-allocated linear PBR palette colors
    private val grassColor = Rgb.linearFromHex(0x3F7A52)
    private val roadBaseColor = Rgb.linearFromHex(0x34343E)
    private val yellowStripeColor = Rgb.linearFromHex(0xFFD23F)
    private val whiteDashColor = Rgb.linearFromHex(0xFFFFFF)
    private val trunkColor = Rgb.linearFromHex(0x6B4226)
    private val pineColor = Rgb.linearFromHex(0x1F5C43)
    private val lampPoleColor = Rgb.linearFromHex(0x454A5C)
    private val lampBulbBase = Rgb.linearFromHex(0xFFE7B3)
    private val guardrailColor = Rgb.linearFromHex(0xB8C0CC)
    private val glassColor = Rgb.linearFromHex(0x0F192C)
    private val tyreColor = Rgb.linearFromHex(0x0D0D10)
    private val rimColor = Rgb.linearFromHex(0xCFD5DE)
    private val carbonColor = Rgb.linearFromHex(0x191B22)
    private val caliperRed = Rgb.linearFromHex(0xE8242C)
    private val caliperGold = Rgb.linearFromHex(0xF5B22A)
    private val tailBaseColor = Rgb.linearFromHex(0xFF2B2B)
    private val headBaseColor = Rgb.linearFromHex(0xFFF6D5)
    private val exhaustColor = Rgb.linearFromHex(0x9BA6B6)
    private val underglowCyan = Rgb.linearFromHex(0x19E6FF)
    private val debrisRedColor = Rgb.linearFromHex(0xC9242E)
    private val debrisGlassColor = Rgb.linearFromHex(0x9FB4C8)
    private val sparkColor = Rgb.fromHex(0xFFC340)
    private val smokeColor = Rgb.fromHex(0x4E505C)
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
    private var shadowFboReady = false
    private var sceneFboReady = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        // Lush dusk gradient fallback so Frame 0 swaps in <2ms and clears SurfaceSyncGroup instantly!
        GLES30.glClearColor(0.24f, 0.17f, 0.38f, 1f)
        warmupStage = 0
        shadowFboReady = false
        sceneFboReady = false
        sceneFbo = 0
        shadowFbo = 0
        lastFrameNs = System.nanoTime()
        fpsTimerNs = lastFrameNs
        frameCounter = 0
    }

    private fun runWarmupStage(): Boolean {
        when (warmupStage) {
            0 -> {
                // Frame 0: swap clean dusk frame immediately so SurfaceSyncGroup never times out
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 1
                return false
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
                return false
            }
            2 -> {
                boxMesh = GeometryBuilder.createUnitBox()
                roadPlaneMesh = GeometryBuilder.createPlaneXZ(12f, 400f)
                grassPlaneMesh = GeometryBuilder.createPlaneXZ(220f, 400f)
                shadowPlaneMesh = GeometryBuilder.createPlaneXZ(1f, 1f)
                smokeQuadMesh = GeometryBuilder.createQuadXY(1f)
                pineConeMesh = GeometryBuilder.createCone(1.32f, 3.05f, 7)
                carBodyMesh = GeometryBuilder.createCarBodyShell()
                carCabinMesh = GeometryBuilder.createCarCabinShell()
                tyreMesh = GeometryBuilder.createWheelCylinder(0.39f, 0.36f, 20)
                rimMesh = GeometryBuilder.createRimWithSpokes(0.23f, 0.38f, 10)
                blenderWingMesh = ObjMeshLoader.loadFromAssets(context, "models/custom_wing_blender.obj")

                dashBatch = boxMesh.createInstancedBatch(64)
                trunkBatch = boxMesh.createInstancedBatch(48)
                pineBatch = pineConeMesh.createInstancedBatch(48)
                lampPoleBatch = boxMesh.createInstancedBatch(64)
                lampBulbBatch = boxMesh.createInstancedBatch(32)
                guardrailBatch = boxMesh.createInstancedBatch(88)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 3
                return false
            }
            3 -> {
                pbrSingle = PbrShader(instanced = false)
                pbrInstanced = PbrShader(instanced = true)
                shadowSingle = ShadowDepthShader(instanced = false)
                shadowInstanced = ShadowDepthShader(instanced = true)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                warmupStage = 4
                return false
            }
            4 -> {
                roadNormalTex = ProceduralTextures.createNormalMap(64, 2.5f, 17)
                grassNormalTex = ProceduralTextures.createNormalMap(64, 3.0f, 42)
                roadAlbedoTex = ProceduralTextures.createAsphaltAlbedoTexture(128)
                hdriDayTex = ProceduralTextures.createHdriEnvironmentMap(
                    topHex = 0x4D9DE0, horizonHex = 0xA4DAFA, groundHex = 0x3D5242, sunHex = 0xFFF4E0,
                    sunDirX = -0.45f, sunDirY = 0.84f, sunDirZ = -0.28f, sunStrength = 4.2f, horizonGlow = 0.65f,
                )
                hdriDuskTex = ProceduralTextures.createHdriEnvironmentMap(
                    topHex = 0x3D2A66, horizonHex = 0xF08A6C, groundHex = 0x2C1F38, sunHex = 0xFFB070,
                    sunDirX = -0.62f, sunDirY = 0.54f, sunDirZ = -0.56f, sunStrength = 4.8f, horizonGlow = 1.25f,
                )
                hdriNightTex = ProceduralTextures.createHdriEnvironmentMap(
                    topHex = 0x05081A, horizonHex = 0x162252, groundHex = 0x0C0F1E, sunHex = 0x8FA8FF,
                    sunDirX = 0.45f, sunDirY = 0.78f, sunDirZ = -0.42f, sunStrength = 2.6f, horizonGlow = 0.45f,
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
                return true
            }
            else -> return true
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
            shadowSize, shadowSize, 0,
            GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_SHORT, null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D, shadowDepthTex, 0,
        )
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
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
            width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
        )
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
        if (warmupStage >= 5) {
            ensureSceneFbo(surfaceWidth, surfaceHeight)
        }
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

        // 1. Step game physics & day/night HDRI cycle
        world.step(rawDt, aspect)

        // 2. Pack dynamic GPU instance buffers ONCE per frame (shared by Shadow Pass & Main Pass!)
        val instCount = packInstanceBuffers()
        var drawCalls = 0

        // 3. Pass 1: 1024x1024 Directional Sun Shadow Depth Map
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

        // 4. Pass 2: Main Volumetric Sky + PBR/HDRI/PCF Shadow Scene into Post-Process FBO
        ensureSceneFbo(surfaceWidth, surfaceHeight)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (sceneFboReady) sceneFbo else 0)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.perspectiveM(projMatrix, 0, world.cameraFov, aspect, 0.8f, 190f)
        Matrix.setLookAtM(
            viewMatrix, 0,
            world.cameraPos.x, world.cameraPos.y, world.cameraPos.z,
            world.cameraTarget.x, world.cameraTarget.y, world.cameraTarget.z,
            sin(world.cameraRoll), cos(world.cameraRoll), 0f,
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        drawSky()
        drawCalls++

        val activeHdriTex = when (world.currentTimeOfDay) {
            TimeOfDay.DAY -> hdriDayTex
            TimeOfDay.DUSK -> hdriDuskTex
            TimeOfDay.NIGHT -> hdriNightTex
        }

        // Opaque single-draw PBR pass (ground, road, yellow stripes, cars, custom body kit, Blender wing, debris)
        GLES30.glUseProgram(pbrSingle.program)
        bindSharedPbrUniforms(pbrSingle, activeHdriTex)
        drawCalls += drawEnvironmentBase(pbrSingle)
        drawCalls += drawCar(pbrSingle, world.playerCar, isPlayer = true)
        for (t in world.trafficCars) {
            drawCalls += drawCar(pbrSingle, t, isPlayer = false)
        }
        drawCalls += drawDetachedWheels(pbrSingle)
        drawCalls += drawSolidParticles(pbrSingle)

        // Opaque GPU-INSTANCED PBR pass (1 draw call per category!)
        GLES30.glUseProgram(pbrInstanced.program)
        bindSharedPbrUniforms(pbrInstanced, activeHdriTex)
        GLES30.glUniform1i(pbrInstanced.uUseNormalMap, 0)
        GLES30.glUniform1i(pbrInstanced.uUseAlbedoMap, 0)
        GLES30.glUniform2f(pbrInstanced.uUvScale, 1f, 1f)
        GLES30.glUniform2f(pbrInstanced.uUvOffset, 0f, 0f)

        setMaterial(pbrInstanced, whiteDashColor, roughness = 0.5f, metalness = 0f, emissiveR = 0.1f, emissiveG = 0.1f, emissiveB = 0.1f)
        dashBatch.draw(); drawCalls++

        setMaterial(pbrInstanced, trunkColor, roughness = 0.9f, metalness = 0f)
        trunkBatch.draw(); drawCalls++

        setMaterial(pbrInstanced, pineColor, roughness = 0.85f, metalness = 0f)
        pineBatch.draw(); drawCalls++

        setMaterial(pbrInstanced, lampPoleColor, roughness = 0.42f, metalness = 0.78f)
        lampPoleBatch.draw(); drawCalls++

        val g = 0.16f + world.nightGlow * 3.8f
        setMaterial(pbrInstanced, lampBulbBase, roughness = 0.2f, metalness = 0f, emissiveR = g, emissiveG = g * 0.82f, emissiveB = g * 0.45f)
        lampBulbBatch.draw(); drawCalls++

        setMaterial(pbrInstanced, guardrailColor, roughness = 0.45f, metalness = 0.65f)
        guardrailBatch.draw(); drawCalls++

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

        // 5. Pass 3: Full-screen Post-Process (Radial Motion Blur + Chromatic Nitro + Bloom + ACES Tone Map)
        if (sceneFboReady) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glUseProgram(postShader.program)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glUniform1i(postShader.uSceneTex, 0)
            val blur = if (world.motionBlurEnabled && !world.showGarage) {
                ((world.speed - 28f) / 62f).coerceIn(0f, 1f) * 0.72f + world.nitroBlend * 0.48f
            } else {
                0f
            }
            GLES30.glUniform1f(postShader.uBlurStrength, blur)
            GLES30.glUniform1f(postShader.uNitroBoost, if (world.motionBlurEnabled) world.nitroBlend else 0f)
            GLES30.glUniform1f(postShader.uVignette, if (world.showGarage) 0.16f else 0.28f)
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
                Math3D.setTransform(modelMatrix, lx, 0.035f, z, sx = 0.16f, sy = 0.02f, sz = 3.1f)
                dashBatch.add(modelMatrix)
            }
        }
        total += dashBatch.upload()

        trunkBatch.begin()
        pineBatch.begin()
        for (t in world.trees) {
            val h = 1.45f * t.scale
            Math3D.setTransform(modelMatrix, t.x, h * 0.5f - 0.12f, t.z, sx = 0.42f * t.scale, sy = h, sz = 0.42f * t.scale)
            trunkBatch.add(modelMatrix)
            Math3D.setTransform(modelMatrix, t.x, 2.75f * t.scale - 0.12f, t.z, sx = t.scale, sy = t.scale, sz = t.scale)
            pineBatch.add(modelMatrix)
        }
        total += trunkBatch.upload()
        total += pineBatch.upload()

        lampPoleBatch.begin()
        lampBulbBatch.begin()
        for (l in world.lamps) {
            val px = l.side * 6.85f
            Math3D.setTransform(modelMatrix, px, 2.9f, l.z, sx = 0.18f, sy = 5.8f, sz = 0.18f)
            lampPoleBatch.add(modelMatrix)
            Math3D.setTransform(modelMatrix, px - l.side * 0.8f, 5.7f, l.z, sx = 1.7f, sy = 0.14f, sz = 0.18f)
            lampPoleBatch.add(modelMatrix)
            val bx = l.side * 5.4f
            Math3D.setTransform(modelMatrix, bx, 5.58f, l.z, sx = 0.52f, sy = 0.12f, sz = 0.24f)
            lampBulbBatch.add(modelMatrix)
        }
        total += lampPoleBatch.upload()
        total += lampBulbBatch.upload()

        guardrailBatch.begin()
        for (g in world.guardrailPosts) {
            Math3D.setTransform(modelMatrix, g.side * 6.35f, 0.35f, g.z, sx = 0.14f, sy = 0.8f, sz = 0.14f)
            guardrailBatch.add(modelMatrix)
        }
        total += guardrailBatch.upload()
        return total
    }

    private fun updateLightMatrix() {
        val focusZ = world.playerCar.pos.z - 12f
        val focusX = world.playerCar.pos.x * 0.5f
        val eyeX = focusX + world.sunDir.x * 46f
        val eyeY = world.sunDir.y * 46f
        val eyeZ = focusZ + world.sunDir.z * 46f
        Matrix.orthoM(lightProjMatrix, 0, -24f, 24f, -38f, 38f, 8f, 110f)
        Matrix.setLookAtM(lightViewMatrix, 0, eyeX, eyeY, eyeZ, focusX, 0f, focusZ, 0f, 1f, 0f)
        Matrix.multiplyMM(lightVPMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)
    }

    private fun renderShadowPass(): Int {
        var draws = 0
        GLES30.glUseProgram(shadowSingle.program)
        GLES30.glUniformMatrix4fv(shadowSingle.uLightVP, 1, false, lightVPMatrix, 0)

        // Player car body & wheels
        Math3D.setTransformZYX(modelMatrix, world.playerCar.pos.x, world.playerCar.pos.y, world.playerCar.pos.z, world.playerCar.rot.x, world.playerCar.rot.y, world.playerCar.rot.z)
        GLES30.glUniformMatrix4fv(shadowSingle.uModel, 1, false, modelMatrix, 0)
        carBodyMesh.draw(); draws++
        carCabinMesh.draw(); draws++

        // Traffic cars
        for (t in world.trafficCars) {
            if (t.pos.z < -65f || t.pos.z > 12f) continue
            Math3D.setTransformZYX(modelMatrix, t.pos.x, t.pos.y, t.pos.z, t.rot.x, t.rot.y, t.rot.z)
            GLES30.glUniformMatrix4fv(shadowSingle.uModel, 1, false, modelMatrix, 0)
            carBodyMesh.draw(); draws++
        }

        // Instanced trees, lamp poles, and guardrail posts cast shadows in 3 draw calls!
        GLES30.glUseProgram(shadowInstanced.program)
        GLES30.glUniformMatrix4fv(shadowInstanced.uLightVP, 1, false, lightVPMatrix, 0)
        pineBatch.draw(); draws++
        trunkBatch.draw(); draws++
        lampPoleBatch.draw(); draws++
        guardrailBatch.draw(); draws++
        return draws
    }

    private fun drawSky() {
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glUseProgram(skyShader.program)
        GLES30.glUniform3f(skyShader.uTopColor, world.skyTopColor.r, world.skyTopColor.g, world.skyTopColor.b)
        GLES30.glUniform3f(skyShader.uHorizonColor, world.skyHorizonColor.r, world.skyHorizonColor.g, world.skyHorizonColor.b)
        GLES30.glUniform2f(skyShader.uSunDirScreen, world.sunScreenX, world.sunScreenY)
        GLES30.glUniform3f(skyShader.uSunColor, world.sunColor.r, world.sunColor.g, world.sunColor.b)
        GLES30.glUniform1f(skyShader.uNightFactor, world.nightGlow)
        GLES30.glUniform1f(skyShader.uTime, world.worldTime)
        GLES30.glUniform1f(skyShader.uCloudDensity, if (world.volumetricCloudsEnabled) 0.92f else 0f)
        GLES30.glUniform1f(skyShader.uCamPanX, world.cameraPos.x)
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
        GLES30.glUniform1f(sh.uFogNear, 42f)
        GLES30.glUniform1f(sh.uFogFar, 152f)
        GLES30.glUniform1i(sh.uUseShadows, if (world.shadowsEnabled && shadowFboReady) 1 else 0)

        GLES30.glUniform3f(sh.uHeadlightPos, world.playerCar.pos.x, world.playerCar.pos.y + 1.05f, world.playerCar.pos.z - 1.75f)
        GLES30.glUniform3f(sh.uHeadlightDir, -sin(world.playerCar.rot.y), -0.06f, -cos(world.playerCar.rot.y))
        GLES30.glUniform1f(sh.uHeadlightIntensity, world.nightGlow * 2.2f)

        GLES30.glUniform3f(sh.uFirePos, world.firePos.x, world.firePos.y, world.firePos.z)
        GLES30.glUniform1f(sh.uFireIntensity, world.fireIntensity)

        // Bind texture units: 0 = normal, 1 = albedo/roughness, 2 = shadow depth, 3 = HDRI environment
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
        clearcoatRoughness: Float = 0.08f,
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
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, grassNormalTex)
        GLES30.glUniform1i(sh.uUseNormalMap, 1)
        GLES30.glUniform1i(sh.uUseAlbedoMap, 0)
        GLES30.glUniform2f(sh.uUvScale, 55f, 100f)
        GLES30.glUniform2f(sh.uUvOffset, 0f, world.grassUvOffset)
        setMaterial(sh, grassColor, roughness = 0.92f, metalness = 0f)
        Math3D.setTransform(modelMatrix, 0f, -0.14f, -150f)
        uploadModelAndNormal(sh, modelMatrix)
        grassPlaneMesh.draw(); draws++

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadNormalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roadAlbedoTex)
        GLES30.glUniform1i(sh.uUseNormalMap, 1)
        GLES30.glUniform1i(sh.uUseAlbedoMap, 1)
        GLES30.glUniform2f(sh.uUvScale, 1f, 34f)
        GLES30.glUniform2f(sh.uUvOffset, 0f, world.roadUvOffset)
        setMaterial(sh, roadBaseColor, roughness = 0.65f, metalness = 0.08f)
        Math3D.setTransform(modelMatrix, 0f, -0.02f, -150f)
        uploadModelAndNormal(sh, modelMatrix)
        roadPlaneMesh.draw(); draws++

        GLES30.glUniform1i(sh.uUseNormalMap, 0)
        GLES30.glUniform1i(sh.uUseAlbedoMap, 0)
        GLES30.glUniform2f(sh.uUvScale, 1f, 1f)
        GLES30.glUniform2f(sh.uUvOffset, 0f, 0f)

        // Yellow shoulder stripes & continuous steel guardrail rails
        setMaterial(sh, yellowStripeColor, roughness = 0.55f, metalness = 0f, emissiveR = 0.14f, emissiveG = 0.11f)
        for (sx in floatArrayOf(-5.65f, 5.65f)) {
            Math3D.setTransform(modelMatrix, sx, 0.03f, -150f, sx = 0.22f, sy = 0.04f, sz = 400f)
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++
        }
        setMaterial(sh, guardrailColor, roughness = 0.35f, metalness = 0.85f)
        for (sx in floatArrayOf(-6.22f, 6.22f)) {
            Math3D.setTransform(modelMatrix, sx, 0.62f, -150f, sx = 0.12f, sy = 0.22f, sz = 400f)
            uploadModelAndNormal(sh, modelMatrix)
            boxMesh.draw(); draws++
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

        // Main glossy clearcoat lacquer shell
        setMaterial(sh, car.colorLinear, roughness = 0.24f, metalness = 0.62f, clearcoat = 1.0f, clearcoatRoughness = 0.06f)
        uploadModelAndNormal(sh, carBodyMatrix)
        carBodyMesh.draw(); draws++

        // Dark reflective HDRI glass greenhouse
        setMaterial(sh, glassColor, roughness = 0.05f, metalness = 0.92f, clearcoat = 1.0f, clearcoatRoughness = 0.04f)
        uploadModelAndNormal(sh, carBodyMatrix)
        carCabinMesh.draw(); draws++

        // Painted roof cap
        setMaterial(sh, car.colorLinear, roughness = 0.22f, metalness = 0.58f, clearcoat = 1.0f, clearcoatRoughness = 0.06f)
        Math3D.setTransform(tempMatrix, 0f, 1.56f, 0.28f, sx = 1.32f, sy = 0.07f, sz = 0.65f)
        Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
        uploadModelAndNormal(sh, partMatrix)
        boxMesh.draw(); draws++

        // Player Custom Body Kit + Blender .OBJ GT3 Swan-Neck Wing!
        if (isPlayer) {
            draws += drawCustomBodyKit(sh, world.bodyKit)
            setMaterial(sh, exhaustColor, roughness = 0.16f, metalness = 0.96f)
            for (ex in floatArrayOf(-0.44f, 0.44f)) {
                Math3D.setTransform(tempMatrix, ex, 0.47f, 1.82f, sx = 0.18f, sy = 0.14f, sz = 0.18f)
                Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
                uploadModelAndNormal(sh, partMatrix)
                boxMesh.draw(); draws++
            }
        }

        // Glowing taillights
        val brakeBoost = if (isPlayer) world.brakeBlend * 2.8f else 0f
        val tlEm = 2.1f + brakeBoost
        setMaterial(sh, tailBaseColor, roughness = 0.2f, metalness = 0f, emissiveR = tlEm, emissiveG = 0.08f, emissiveB = 0.08f)
        for (lx in floatArrayOf(-0.62f, 0.62f)) {
            Math3D.setTransform(tempMatrix, lx, 0.78f, 1.84f, sx = 0.42f, sy = 0.17f, sz = 0.07f)
            Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)
            boxMesh.draw(); draws++
        }

        // Headlights glow
        val hlEm = 0.35f + world.nightGlow * 2.8f
        setMaterial(sh, headBaseColor, roughness = 0.2f, metalness = 0f, emissiveR = hlEm, emissiveG = hlEm * 0.92f, emissiveB = hlEm * 0.68f)
        for (lx in floatArrayOf(-0.56f, 0.56f)) {
            Math3D.setTransform(tempMatrix, lx, 0.70f, -1.86f, sx = 0.40f, sy = 0.14f, sz = 0.08f)
            Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)
            boxMesh.draw(); draws++
        }

        // Wheels, spoked rims, negative suspension camber & colored brake calipers!
        val camber = if (isPlayer) world.bodyKit.camberRad else 0f
        val widen = if (isPlayer && (world.bodyKit == BodyKitType.GT3 || world.bodyKit == BodyKitType.TRACK)) 0.09f else 0f
        for (wi in 0 until 4) {
            if (isPlayer && world.wheelDetached[wi]) continue
            val side = if (wi % 2 == 0) -1f else 1f
            val wx = world.wheelOffsetsX[wi] + side * widen
            val wz = world.wheelOffsetsZ[wi]
            val steerYaw = if (wi < 2 && isPlayer) car.frontWheelYaw else 0f

            Matrix.setIdentityM(tempMatrix, 0)
            Matrix.translateM(tempMatrix, 0, wx, 0.39f, wz)
            if (steerYaw != 0f) Matrix.rotateM(tempMatrix, 0, steerYaw * Math3D.RAD_TO_DEG, 0f, 1f, 0f)
            // Aggressive negative camber tilts top of wheel inward
            if (camber != 0f) Matrix.rotateM(tempMatrix, 0, side * camber * Math3D.RAD_TO_DEG, 0f, 0f, 1f)
            Matrix.rotateM(tempMatrix, 0, -car.wheelSpin * Math3D.RAD_TO_DEG, 1f, 0f, 0f)
            Matrix.multiplyMM(partMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)

            setMaterial(sh, tyreColor, roughness = 0.88f, metalness = 0f)
            uploadModelAndNormal(sh, partMatrix)
            tyreMesh.draw(); draws++

            setMaterial(sh, rimColor, roughness = 0.18f, metalness = 0.96f)
            uploadModelAndNormal(sh, partMatrix)
            rimMesh.draw(); draws++

            // Painted performance brake caliper visible inside the spoked wheel on player car
            if (isPlayer && world.bodyKit != BodyKitType.STOCK) {
                val calCol = if (world.bodyKit == BodyKitType.TRACK) caliperGold else caliperRed
                setMaterial(sh, calCol, roughness = 0.32f, metalness = 0.45f)
                Matrix.setIdentityM(tempMatrix, 0)
                Matrix.translateM(tempMatrix, 0, wx - side * 0.05f, 0.44f, wz + 0.12f)
                Matrix.multiplyMM(partMatrix, 0, carBaseMatrix, 0, tempMatrix, 0)
                Math3D.setTransform(tempMatrix, 0f, 0f, 0f, sx = 0.14f, sy = 0.22f, sz = 0.16f)
                Matrix.multiplyMM(modelMatrix, 0, partMatrix, 0, tempMatrix, 0)
                uploadModelAndNormal(sh, modelMatrix)
                boxMesh.draw(); draws++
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
            boxMesh.draw()
            draws++
        }

        // Carbon aero parts material
        setMaterial(sh, carbonColor, roughness = 0.28f, metalness = 0.55f, clearcoat = 0.9f, clearcoatRoughness = 0.08f)

        // Front carbon splitter + side skirts + rear diffuser (STREET, GT3, TRACK)
        addKitBox(0f, 0.40f, -1.94f, 1.88f, 0.06f, 0.36f)
        for (sx in floatArrayOf(-0.92f, 0.92f)) {
            addKitBox(sx, 0.41f, 0f, 0.14f, 0.07f, 2.75f)
        }
        addKitBox(0f, 0.44f, 1.84f, 1.66f, 0.12f, 0.24f)

        if (kit == BodyKitType.STREET) {
            // Subtle body-colored ducktail spoiler
            setMaterial(sh, world.playerCar.colorLinear, roughness = 0.22f, metalness = 0.6f, clearcoat = 1f)
            addKitBox(0f, 1.12f, 1.68f, 1.54f, 0.12f, 0.26f, rx = 0.35f)
            return draws
        }

        // GT3 & TRACK widebody fender flares (body-colored!)
        setMaterial(sh, world.playerCar.colorLinear, roughness = 0.24f, metalness = 0.62f, clearcoat = 1.0f)
        for (sx in floatArrayOf(-0.94f, 0.94f)) {
            addKitBox(sx, 0.66f, -1.15f, 0.22f, 0.34f, 0.98f)
            addKitBox(sx, 0.68f, 1.15f, 0.24f, 0.36f, 1.02f)
        }

        // Carbon aero details: hood scoop, diffuser fins, front canards, wing pylons
        setMaterial(sh, carbonColor, roughness = 0.26f, metalness = 0.58f, clearcoat = 0.9f)
        addKitBox(0f, 1.02f, -1.02f, 0.64f, 0.11f, 0.58f, rx = 0.12f)
        for (fx in floatArrayOf(-0.52f, -0.18f, 0.18f, 0.52f)) {
            addKitBox(fx, 0.43f, 1.90f, 0.05f, 0.16f, 0.22f)
        }
        for (sx in floatArrayOf(-0.94f, 0.94f)) {
            addKitBox(sx, 0.58f, -1.78f, 0.18f, 0.04f, 0.30f, rx = -0.22f)
        }
        val wingY = if (kit == BodyKitType.TRACK) 1.50f else 1.36f
        for (sx in floatArrayOf(-0.56f, 0.56f)) {
            addKitBox(sx, wingY - 0.16f, 1.58f, 0.07f, 0.44f, 0.18f)
        }

        // Render REAL Blender-exported .OBJ GT3 Swan-Neck Wing!
        val objWing = blenderWingMesh
        if (objWing != null) {
            Math3D.setTransform(tempMatrix, 0f, wingY, 1.62f, sx = 1.02f, sy = 1.0f, sz = 1.0f)
            Matrix.multiplyMM(partMatrix, 0, carBodyMatrix, 0, tempMatrix, 0)
            uploadModelAndNormal(sh, partMatrix)
            objWing.draw()
            draws++
        } else {
            addKitBox(0f, wingY, 1.62f, 1.88f, 0.07f, 0.34f)
        }

        // TRACK-exclusive roof intake scoop, dual upper wing flap, and neon cyan underglow!
        if (kit == BodyKitType.TRACK) {
            addKitBox(0f, 1.66f, 0.22f, 0.34f, 0.16f, 0.58f)
            addKitBox(0f, wingY + 0.18f, 1.72f, 1.92f, 0.05f, 0.16f, rx = -0.28f)
            setMaterial(sh, underglowCyan, roughness = 0.2f, metalness = 0f, emissiveR = 0.25f, emissiveG = 2.6f, emissiveB = 3.2f)
            for (sx in floatArrayOf(-0.84f, 0.84f)) {
                addKitBox(sx, 0.35f, 0f, 0.07f, 0.03f, 2.5f)
            }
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
            setMaterial(sh, rimColor, roughness = 0.22f, metalness = 0.95f)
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
                    setMaterial(sh, sparkColor, roughness = 0.3f, metalness = 0f, emissiveR = 3.6f, emissiveG = 2.2f, emissiveB = 0.45f)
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
        GLES30.glUniform1f(alphaShader.uAlpha, 0.92f)

        Math3D.setTransform(modelMatrix, world.playerCar.pos.x, 0.015f, world.playerCar.pos.z, ryRad = world.playerCar.rot.y, sx = 3.15f, sy = 1f, sz = 4.95f)
        GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
        shadowPlaneMesh.draw()

        for (t in world.trafficCars) {
            Math3D.setTransform(modelMatrix, t.pos.x, 0.015f, t.pos.z, ryRad = t.rot.y, sx = 3.15f, sy = 1f, sz = 4.95f)
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            shadowPlaneMesh.draw()
        }

        GLES30.glUniform1f(alphaShader.uAlpha, 0.65f)
        for (tr in world.trees) {
            Math3D.setTransform(modelMatrix, tr.x, -0.11f, tr.z, sx = 2.6f * tr.scale, sy = 1f, sz = 2.6f * tr.scale)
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
        for (ex in floatArrayOf(-0.44f, 0.44f)) {
            GLES30.glUniform3f(alphaShader.uColor, nitroOuterColor.r, nitroOuterColor.g, nitroOuterColor.b)
            GLES30.glUniform1f(alphaShader.uAlpha, 0.85f * nb)
            Math3D.setTransform(
                modelMatrix,
                world.playerCar.pos.x + ex,
                world.playerCar.pos.y + 0.47f + world.bodyHeave,
                world.playerCar.pos.z + 2.02f + 0.3f * nb * flicker,
                sx = 0.48f * flicker, sy = 0.44f * flicker, sz = 1f,
            )
            GLES30.glUniformMatrix4fv(alphaShader.uModel, 1, false, modelMatrix, 0)
            smokeQuadMesh.draw()

            GLES30.glUniform3f(alphaShader.uColor, nitroCoreColor.r, nitroCoreColor.g, nitroCoreColor.b)
            GLES30.glUniform1f(alphaShader.uAlpha, 0.95f * nb)
            Math3D.setTransform(
                modelMatrix,
                world.playerCar.pos.x + ex,
                world.playerCar.pos.y + 0.47f + world.bodyHeave,
                world.playerCar.pos.z + 1.94f,
                sx = 0.28f * flicker, sy = 0.26f * flicker, sz = 1f,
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
