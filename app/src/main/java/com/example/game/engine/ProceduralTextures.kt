package com.example.game.engine

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

object ProceduralTextures {

    fun createNormalMap(size: Int = 64, strength: Float = 2.6f, seed: Int = 42): Int {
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
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true)
    }

    /**
     * Asphalt albedo texture with worn tire-track roughness packed into the alpha channel
     * (lower alpha = smoother tire-polished asphalt that catches sharper HDRI sky reflections).
     */
    fun createAsphaltAlbedoTexture(size: Int = 128): Int {
        val rng = Random(101)
        val pixels = ByteArray(size * size * 4)
        val laneCenters = floatArrayOf(0.17f, 0.50f, 0.83f)
        val laneWearRow = FloatArray(size) { x ->
            val u = x.toFloat() / size
            var w = 0f
            for (c in laneCenters) {
                val d = (u - c) / 0.09f
                val k = 1f - d * d
                if (k > 0f) w += k * k * 0.16f
            }
            w
        }
        var idx = 0
        for (y in 0 until size) {
            for (x in 0 until size) {
                val speckle = (rng.nextFloat() - 0.5f) * 0.09f
                val wear = laneWearRow[x]
                val shade = (1f - wear + speckle).coerceIn(0.68f, 1.16f)
                val r = (0x35 * shade).toInt().coerceIn(0, 255)
                val g = (0x35 * shade).toInt().coerceIn(0, 255)
                val b = (0x40 * shade).toInt().coerceIn(0, 255)
                // Pack roughness factor into alpha (worn tire tracks are shinier)
                val rough = (0.95f - wear * 1.9f + speckle * 0.5f).coerceIn(0.35f, 1f)
                pixels[idx++] = r.toByte()
                pixels[idx++] = g.toByte()
                pixels[idx++] = b.toByte()
                pixels[idx++] = (rough * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = true, mipmap = true)
    }

    /**
     * Generates a genuine equirectangular procedural HDRI environment map (128x64)
     * featuring zenith sky, glowing horizon bounce panel, dark ground, and intense HDR sun/moon disc.
     * Radiance is nonlinearly compressed via pow(1/2.2) so bright lobes survive RGB8 sampling.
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
        val w = 64
        val h = 32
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
            val lat = (v - 0.5f) * PI.toFloat() // -PI/2 (bottom) .. +PI/2 (top)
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
                    val t = dy.coerceIn(0f, 1f).pow(0.65f)
                    r = Math3D.lerp(hor.r, top.r, t)
                    g = Math3D.lerp(hor.g, top.g, t)
                    b = Math3D.lerp(hor.b, top.b, t)
                } else {
                    val t = (-dy).coerceIn(0f, 1f).pow(0.55f)
                    r = Math3D.lerp(hor.r * 0.72f, gnd.r, t)
                    g = Math3D.lerp(hor.g * 0.72f, gnd.g, t)
                    b = Math3D.lerp(hor.b * 0.72f, gnd.b, t)
                }

                // Bright soft horizon light strip (studio-like automotive reflection sweep!)
                val band = max(0f, 1f - kotlin.math.abs(dy - 0.09f) * 6.0f)
                val bandPow = band * band
                r += sun.r * bandPow * horizonGlow
                g += sun.g * bandPow * horizonGlow
                b += sun.b * bandPow * horizonGlow

                // Secondary overhead skybox softbox panel for crisp car clearcoat ribbons
                val strip = max(0f, 1f - kotlin.math.abs(dy - 0.62f) * 5.0f) * (0.4f + 0.6f * kotlin.math.abs(dz))
                r += strip * 0.35f
                g += strip * 0.38f
                b += strip * 0.44f

                // HDR sun / moon disc
                val dot = (dx * sx + dy * sy + dz * sz).coerceIn(-1f, 1f)
                val ang = acos(dot)
                val sunDisc = max(0f, 1f - ang / 0.24f)
                val sunCore = sunDisc * sunDisc * sunStrength
                r += sun.r * sunCore
                g += sun.g * sunCore
                b += sun.b * sunCore

                // Encode compressed radiance into sRGB texture byte range
                val er = (r / 2.8f).coerceIn(0f, 1f).pow(1f / 2.2f)
                val eg = (g / 2.8f).coerceIn(0f, 1f).pow(1f / 2.2f)
                val eb = (b / 2.8f).coerceIn(0f, 1f).pow(1f / 2.2f)
                pixels[idx++] = (er * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = (eg * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = (eb * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = 255.toByte()
            }
        }
        return uploadRgbaTexture(w, h, pixels, repeat = true, mipmap = false)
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
                    dist <= 0.25f -> 0.90f
                    dist <= 0.65f -> Math3D.lerp(0.90f, 0.50f, (dist - 0.25f) / 0.40f)
                    dist <= 1.0f -> Math3D.lerp(0.50f, 0.0f, (dist - 0.65f) / 0.35f)
                    else -> 0f
                }
                pixels[idx++] = 0
                pixels[idx++] = 0
                pixels[idx++] = 0
                pixels[idx++] = (alpha * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = false, mipmap = false)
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
                val shade = (0.28f + 0.14f * (1f - dy * 0.5f)).coerceIn(0.2f, 0.55f)
                val c = (shade * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = c
                pixels[idx++] = c
                pixels[idx++] = (shade * 1.08f * 255f).toInt().coerceIn(0, 255).toByte()
                pixels[idx++] = (alpha * alpha * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return uploadRgbaTexture(size, size, pixels, repeat = false, mipmap = false)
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
        return uploadRgbaTexture(size, size, pixels, repeat = false, mipmap = false)
    }

    private fun uploadRgbaTexture(
        width: Int,
        height: Int,
        pixels: ByteArray,
        repeat: Boolean,
        mipmap: Boolean,
    ): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)

        val buf = ByteBuffer.allocateDirect(pixels.size).order(ByteOrder.nativeOrder())
        buf.put(pixels).position(0)

        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA,
            width,
            height,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf,
        )

        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        if (mipmap) {
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_MIN_FILTER,
                GLES30.GL_LINEAR_MIPMAP_LINEAR,
            )
        } else {
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        return id
    }
}
