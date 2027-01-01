package com.example.game.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

object ProceduralTextures {
    private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
    private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF
    private var maxAnisotropy: Float = -1f

    private fun queryMaxAnisotropy(): Float {
        if (maxAnisotropy >= 0f) return maxAnisotropy
        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        maxAnisotropy = if (exts.contains("EXT_texture_filter_anisotropic")) {
            val buf = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, buf, 0)
            buf[0].coerceIn(1f, 8f)
        } else {
            1f
        }
        return maxAnisotropy
    }

    fun createNormalMap(size: Int = 128, strength: Float = 3.0f, seed: Int = 42): Int {
        val rng = Random(seed)
        val heights = FloatArray(size * size) { rng.nextFloat() }

        fun soft(x: Int, y: Int): Float {
            val x0 = (x + size) % size
            val x1 = (x + 1 + size) % size
            val y0 = (y + size) % size
            val y1 = (y + 1 + size) % size
            return (heights[y0 * size + x0] +
                heights[y0 * size + x1] +
                heights[y1 * size + x0] +
                heights[y1 * size + x1]) * 0.25f
        }

        val pixels = ByteArray(size * size * 4)
        var idx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (soft(x - 1, y) - soft(x + 1, y)) * strength
                val dy = (soft(x, y + 1) - soft(x, y - 1)) * strength
                val invLen = 1f / hypot(dx, hypot(dy, 1f))
                val nx = ((dx * invLen + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val ny = ((dy * invLen + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val nz = ((1f * invLen + 1f) * 127.5f).toInt().coerceIn(0, 255)
                pixels[idx++] = nx.toByte()
                pixels[idx++] = ny.toByte()
                pixels[idx++] = nz.toByte()
                pixels[idx++] = 255.toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true, useAniso = true)
    }

    /**
     * Crisp 256x256 weathered expressway asphalt with twin rubber tire tracks,
     * expansion joint seams, tar crack lines, dusty concrete shoulders, and packed roughness map.
     */
    fun createAsphaltAlbedoTexture(size: Int = 256): Int {
        val rng = Random(101)
        val pixels = ByteArray(size * size * 4)
        val laneCenters = floatArrayOf(0.17f, 0.50f, 0.83f)
        val laneWearRow = FloatArray(size) { x ->
            val u = x.toFloat() / size
            var w = 0f
            for (c in laneCenters) {
                for (tOff in floatArrayOf(-0.056f, 0.056f)) {
                    val d = (u - (c + tOff)) / 0.044f
                    val k = 1f - d * d
                    if (k > 0f) w += k * k * 0.27f
                }
            }
            w.coerceIn(0f, 0.36f)
        }
        var idx = 0
        for (y in 0 until size) {
            val streak = sin(y * 0.14f) * 0.014f + cos(y * 0.05f) * 0.010f
            // Subtle concrete highway expansion joint every half tile
            val jointDist = min(y % (size / 2), (size / 2) - (y % (size / 2)))
            val joint = if (jointDist <= 1) 0.78f else 1f
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val gravel = (rng.nextFloat() - 0.5f) * 0.15f
                val speckle = if (rng.nextFloat() < 0.03f) 0.18f else 0f
                val wear = laneWearRow[x]
                val shoulder = max(0f, (abs(u - 0.5f) - 0.435f) / 0.065f).coerceIn(0f, 1f)
                val baseR = Math3D.lerp(36f, 84f, shoulder)
                val baseG = Math3D.lerp(38f, 80f, shoulder)
                val baseB = Math3D.lerp(44f, 74f, shoulder)

                val tar = if (abs(u - 0.333f) < 0.006f || abs(u - 0.666f) < 0.006f) 0.68f else 1f
                val shade = ((1f - wear + gravel + speckle + streak) * tar * joint).coerceIn(0.46f, 1.24f)

                val r = (baseR * shade).toInt().coerceIn(0, 255)
                val g = (baseG * shade).toInt().coerceIn(0, 255)
                val b = (baseB * shade).toInt().coerceIn(0, 255)
                // Alpha = roughness (worn tire tracks slightly glossier to reflect sky & taillights)
                val rough = (0.94f - wear * 1.55f + shoulder * 0.12f + gravel * 0.25f).coerceIn(0.24f, 1f)
                pixels[idx++] = r.toByte()
                pixels[idx++] = g.toByte()
                pixels[idx++] = b.toByte()
                pixels[idx++] = (rough * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true, useAniso = true)
    }

    /**
     * Natural desaturated roadside terrain with dry olive grass, dirt ruts, and subtle mottling.
     */
    fun createTerrainAlbedoTexture(size: Int = 128): Int {
        val rng = Random(205)
        val pixels = ByteArray(size * size * 4)
        var idx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p1 = (sin(x * 0.14f) * cos(y * 0.12f) + 1f) * 0.5f
                val p2 = (sin((x + y) * 0.08f) + 1f) * 0.5f
                val patch = p1 * 0.65f + p2 * 0.35f
                val grain = (rng.nextFloat() - 0.5f) * 0.18f
                val r = (Math3D.lerp(46f, 70f, patch) * (1f + grain)).toInt().coerceIn(0, 255)
                val g = (Math3D.lerp(56f, 66f, patch) * (1f + grain)).toInt().coerceIn(0, 255)
                val b = (Math3D.lerp(36f, 44f, patch) * (1f + grain)).toInt().coerceIn(0, 255)
                pixels[idx++] = r.toByte()
                pixels[idx++] = g.toByte()
                pixels[idx++] = b.toByte()
                pixels[idx++] = 242.toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true, useAniso = true)
    }

    /**
     * High-detail modern glass curtain-wall skyscraper facade (256x256).
     * Features reflective blue-tinted panels, double-height mechanical louver bands,
     * floor spandrels, and varied corporate warm/cool interior lighting in alpha channel.
     */
    fun createSkyscraperGlassFacadeTexture(size: Int = 256, seed: Int = 303): Int {
        val rng = Random(seed)
        val pixels = ByteArray(size * size * 4)
        val cols = 12
        val rows = 24
        val cellW = size / cols
        val cellH = size / rows

        // Lit office strips feel far more realistic than random single noisy dots
        val floorLitProb = FloatArray(rows) { r ->
            if (r == 7 || r == 16) 0f // dark mechanical louver floors
            else if (rng.nextFloat() < 0.55f) (0.35f + rng.nextFloat() * 0.45f) else 0.08f
        }
        val litGrid = FloatArray(cols * rows) { idx ->
            val r = idx / cols
            if (rng.nextFloat() < floorLitProb[r]) (0.50f + rng.nextFloat() * 0.50f) else 0f
        }
        val warmGrid = BooleanArray(cols * rows) { rng.nextFloat() < 0.42f }

        var idx = 0
        for (y in 0 until size) {
            val ry = (y / cellH).coerceAtMost(rows - 1)
            val fy = y % cellH
            val isMechFloor = ry == 7 || ry == 16
            val isSpandrel = fy <= 1 || fy >= cellH - 1
            for (x in 0 until size) {
                val cx = (x / cellW).coerceAtMost(cols - 1)
                val fx = x % cellW
                val isMullion = fx == 0

                if (isMechFloor) {
                    val louver = if (fy % 2 == 0) 26 else 40
                    pixels[idx++] = louver.toByte()
                    pixels[idx++] = (louver + 3).toByte()
                    pixels[idx++] = (louver + 8).toByte()
                    pixels[idx++] = 0
                } else if (isSpandrel || isMullion) {
                    val shade = 38 + (cx % 3) * 4
                    pixels[idx++] = shade.toByte()
                    pixels[idx++] = (shade + 5).toByte()
                    pixels[idx++] = (shade + 12).toByte()
                    pixels[idx++] = 0
                } else {
                    val cell = ry * cols + cx
                    val lit = litGrid[cell]
                    if (lit > 0f) {
                        val warm = warmGrid[cell]
                        // Subtle gradient inside window from bright ceiling tube to dim floor
                        val vGrad = 1.0f - (fy.toFloat() / cellH) * 0.35f
                        val l = (lit * vGrad).coerceIn(0f, 1f)
                        val r = ((if (warm) 255 else 188) * l).toInt().coerceIn(0, 255)
                        val g = ((if (warm) 208 else 224) * l).toInt().coerceIn(0, 255)
                        val b = ((if (warm) 142 else 255) * l).toInt().coerceIn(0, 255)
                        pixels[idx++] = r.toByte()
                        pixels[idx++] = g.toByte()
                        pixels[idx++] = b.toByte()
                        pixels[idx++] = (l * 255f).toInt().coerceIn(0, 255).toByte()
                    } else {
                        // Deep sky-reflecting tinted curtain-wall glass
                        val refl = (1f - fy.toFloat() / cellH) * 28f
                        pixels[idx++] = (18 + refl * 0.55f).toInt().coerceIn(0, 255).toByte()
                        pixels[idx++] = (28 + refl * 0.85f).toInt().coerceIn(0, 255).toByte()
                        pixels[idx++] = (48 + refl * 1.25f).toInt().coerceIn(0, 255).toByte()
                        pixels[idx++] = 0
                    }
                }
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true, useAniso = true)
    }

    /**
     * Warm concrete & masonry residential apartment / commercial midrise facade (256x256).
     * Creates architectural variety alongside the cool corporate glass skyscrapers!
     */
    fun createApartmentFacadeTexture(size: Int = 256, seed: Int = 507): Int {
        val rng = Random(seed)
        val pixels = ByteArray(size * size * 4)
        val cols = 8
        val rows = 16
        val cellW = size / cols
        val cellH = size / rows

        val litGrid = FloatArray(cols * rows) { if (rng.nextFloat() < 0.30f) (0.55f + rng.nextFloat() * 0.45f) else 0f }
        val warmGrid = BooleanArray(cols * rows) { rng.nextFloat() < 0.86f }

        var idx = 0
        for (y in 0 until size) {
            val ry = (y / cellH).coerceAtMost(rows - 1)
            val fy = y % cellH
            for (x in 0 until size) {
                val cx = (x / cellW).coerceAtMost(cols - 1)
                val fx = x % cellW
                val inWindow = fx in 5..(cellW - 6) && fy in 3..(cellH - 5)
                val isBalconyRail = fx in 3..(cellW - 4) && fy >= cellH - 4

                if (!inWindow) {
                    val concrete = 84 + (rng.nextInt(14) - 7) + if (isBalconyRail) -22 else 0
                    val band = if (fy <= 1) -12 else 0
                    val c = (concrete + band).coerceIn(32, 130)
                    pixels[idx++] = (c + 2).toByte()
                    pixels[idx++] = c.toByte()
                    pixels[idx++] = (c - 4).toByte()
                    pixels[idx++] = 0
                } else {
                    val cell = ry * cols + cx
                    val lit = litGrid[cell]
                    if (lit > 0f) {
                        val warm = warmGrid[cell]
                        val r = ((if (warm) 255 else 210) * lit).toInt().coerceIn(0, 255)
                        val g = ((if (warm) 196 else 224) * lit).toInt().coerceIn(0, 255)
                        val b = ((if (warm) 128 else 245) * lit).toInt().coerceIn(0, 255)
                        pixels[idx++] = r.toByte()
                        pixels[idx++] = g.toByte()
                        pixels[idx++] = b.toByte()
                        pixels[idx++] = (lit * 240f).toInt().coerceIn(0, 255).toByte()
                    } else {
                        pixels[idx++] = 18
                        pixels[idx++] = 24
                        pixels[idx++] = 34
                        pixels[idx++] = 0
                    }
                }
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true, useAniso = true)
    }

    /**
     * Razor-sharp 512x192 retroreflective green overhead highway gantry signboard.
     */
    fun createHighwaySignTexture(): Int {
        val w = 512
        val h = 192
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(16, 84, 54))
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 9f
        }
        c.drawRoundRect(RectF(12f, 12f, w - 12f, h - 12f), 14f, 14f, border)

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 46f
        }
        c.drawText("EXIT 14  •  DOWNTOWN", w * 0.5f, 76f, text)
        text.textSize = 34f
        c.drawText("CITY EXPRESSWAY    2 KM", w * 0.5f, 126f, text)

        val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 224, 90)
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
        }
        for (ax in floatArrayOf(116f, 256f, 396f)) {
            c.drawLine(ax, 142f, ax, 166f, arrow)
            c.drawLine(ax - 12f, 155f, ax, 168f, arrow)
            c.drawLine(ax + 12f, 155f, ax, 168f, arrow)
        }

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        val aniso = queryMaxAnisotropy()
        if (aniso > 1f) GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, aniso)
        bmp.recycle()
        return ids[0]
    }

    /**
     * Smooth 128x64 procedural equirectangular HDRI environment map for crisp automotive paint reflections.
     */
    fun createHdriEnvironmentMap(
        topHex: Int,
        horizonHex: Int,
        groundHex: Int,
        sunHex: Int,
        sunDirX: Float,
        sunDirY: Float,
        sunDirZ: Float,
        sunStrength: Float,
        horizonGlow: Float,
    ): Int {
        val w = 128
        val h = 64
        val top = Rgb.fromHex(topHex)
        val hor = Rgb.fromHex(horizonHex)
        val gnd = Rgb.fromHex(groundHex)
        val sun = Rgb.fromHex(sunHex)
        val sl = hypot(sunDirX, hypot(sunDirY, sunDirZ)).coerceAtLeast(1e-5f)
        val sx = sunDirX / sl; val sy = sunDirY / sl; val sz = sunDirZ / sl

        val pixels = ByteArray(w * h * 4)
        var idx = 0
        for (py in 0 until h) {
            val v = (py + 0.5f) / h
            val lat = (v - 0.5f) * PI.toFloat()
            val cosLat = cos(lat)
            val dy = sin(lat)
            for (px in 0 until w) {
                val u = (px + 0.5f) / w
                val lon = (u - 0.5f) * 2f * PI.toFloat()
                val dx = cosLat * cos(lon)
                val dz = cosLat * sin(lon)

                var r: Float
                var g: Float
                var b: Float
                if (dy >= 0f) {
                    val t = dy.coerceIn(0f, 1f).pow(0.62f)
                    r = Math3D.lerp(hor.r, top.r, t)
                    g = Math3D.lerp(hor.g, top.g, t)
                    b = Math3D.lerp(hor.b, top.b, t)
                } else {
                    val t = (-dy).coerceIn(0f, 1f).pow(0.55f)
                    r = Math3D.lerp(hor.r * 0.68f, gnd.r, t)
                    g = Math3D.lerp(hor.g * 0.68f, gnd.g, t)
                    b = Math3D.lerp(hor.b * 0.68f, gnd.b, t)
                }

                // Horizon atmospheric scattering ribbon
                val band = max(0f, 1f - abs(dy - 0.06f) * 6.0f)
                val bandPow = band * band
                r += sun.r * bandPow * horizonGlow
                g += sun.g * bandPow * horizonGlow
                b += sun.b * bandPow * horizonGlow

                // Crisp overhead highway sky softbox strips for realistic car roof & hood sheen
                val strip = max(0f, 1f - abs(dy - 0.52f) * 7.5f) * (0.4f + 0.6f * abs(dx))
                r += strip * 0.42f
                g += strip * 0.44f
                b += strip * 0.48f

                // Horizon bright reflection streak for unmistakable automotive curve highlights
                val sideStrip = max(0f, 1f - abs(dy - 0.16f) * 14f) * (0.5f + 0.5f * abs(sin(lon * 2f)))
                r += sideStrip * 0.34f
                g += sideStrip * 0.36f
                b += sideStrip * 0.40f

                val dot = (dx * sx + dy * sy + dz * sz).coerceIn(-1f, 1f)
                val ang = acos(dot)
                val sunDisc = max(0f, 1f - ang / 0.20f)
                val sunCore = sunDisc * sunDisc * sunStrength
                r += sun.r * sunCore
                g += sun.g * sunCore
                b += sun.b * sunCore

                val er = (r / 2.8f).coerceIn(0f, 1f).pow(1f / 2.2f)
                val eg = (g / 2.8f).coerceIn(0f, 1f).pow(1f / 2.2f)
                val eb = (b / 2.8f).coerceIn(0f, 1f).pow(1f / 2.2f)
                pixels[idx++] = (er * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = (eg * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = (eb * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = 255.toByte()
            }
        }
        return uploadRgbaTexture(w, h, pixels, repeat = true, mipmap = false, useAniso = false)
    }

    fun createContactShadowTexture(size: Int = 64): Int {
        val pixels = ByteArray(size * size * 4)
        val half = size * 0.5f
        var idx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x + 0.5f - half) / half
                val dy = (y + 0.5f - half) / half
                val dist = hypot(dx, dy)
                val alpha = when {
                    dist <= 0.32f -> 0.94f
                    dist <= 0.72f -> Math3D.lerp(0.94f, 0.50f, (dist - 0.32f) / 0.40f)
                    dist <= 1.0f -> Math3D.lerp(0.50f, 0.0f, (dist - 0.72f) / 0.28f)
                    else -> 0f
                }
                pixels[idx++] = 0
                pixels[idx++] = 0
                pixels[idx++] = 0
                pixels[idx++] = (alpha * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = false, mipmap = false, useAniso = false)
    }

    fun createSmokeTexture(size: Int = 64): Int {
        val pixels = ByteArray(size * size * 4)
        val half = size * 0.5f
        var idx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x + 0.5f - half) / half
                val dy = (y + 0.5f - half) / half
                val dist = min(1f, hypot(dx, dy))
                val alpha = max(0f, (1f - dist * dist))
                val shade = (0.30f + 0.14f * (1f - dy * 0.5f)).coerceIn(0.2f, 0.58f)
                val c = (shade * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = c
                pixels[idx++] = c
                pixels[idx++] = (shade * 1.08f * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = (alpha * alpha * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = false, mipmap = false, useAniso = false)
    }

    fun createGlowTexture(size: Int = 32): Int {
        val pixels = ByteArray(size * size * 4)
        val half = size * 0.5f
        var idx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x + 0.5f - half) / half
                val dy = (y + 0.5f - half) / half
                val dist = min(1f, hypot(dx, dy))
                val falloff = (1f - dist) * (1f - dist)
                pixels[idx++] = 255.toByte()
                pixels[idx++] = 255.toByte()
                pixels[idx++] = 255.toByte()
                pixels[idx++] = (falloff * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = false, mipmap = false, useAniso = false)
    }

    private fun uploadRgbaTexture(
        width: Int,
        height: Int,
        pixels: ByteArray,
        repeat: Boolean,
        mipmap: Boolean,
        useAniso: Boolean,
    ): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)

        val buf = ByteBuffer.allocateDirect(pixels.size).order(ByteOrder.nativeOrder())
        buf.put(pixels).position(0)

        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
            width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf,
        )

        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        if (mipmap) {
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            if (useAniso) {
                val aniso = queryMaxAnisotropy()
                if (aniso > 1f) GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, aniso)
            }
        } else {
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        return id
    }
}
