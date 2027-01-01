package com.example.game.engine

import android.opengl.Matrix
import kotlin.math.max
import kotlin.math.min

class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun set(nx: Float, ny: Float, nz: Float) {
        x = nx
        y = ny
        z = nz
    }
}

class Rgb(var r: Float = 1f, var g: Float = 1f, var b: Float = 1f) {
    fun setHex(hex: Int) {
        r = ((hex shr 16) and 0xFF) / 255f
        g = ((hex shr 8) and 0xFF) / 255f
        b = (hex and 0xFF) / 255f
    }

    fun setLinearFromHex(hex: Int) {
        val sr = ((hex shr 16) and 0xFF) / 255f
        val sg = ((hex shr 8) and 0xFF) / 255f
        val sb = (hex and 0xFF) / 255f
        r = srgbToLinear(sr)
        g = srgbToLinear(sg)
        b = srgbToLinear(sb)
    }

    fun lerpFrom(a: Rgb, b: Rgb, t: Float) {
        r = a.r + (b.r - a.r) * t
        g = a.g + (b.g - a.g) * t
        this.b = a.b + (b.b - a.b) * t
    }

    companion object {
        fun fromHex(hex: Int): Rgb = Rgb().apply { setHex(hex) }
        fun linearFromHex(hex: Int): Rgb = Rgb().apply { setLinearFromHex(hex) }

        fun srgbToLinear(c: Float): Float {
            return if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
    }
}

class SpringState(var value: Float = 0f, var velocity: Float = 0f) {
    fun reset() {
        value = 0f
        velocity = 0f
    }

    fun step(target: Float, dt: Float, sport: Boolean): Float {
        val k = if (sport) 180f else 60f
        val c = if (sport) 18f else 6f
        return stepCustom(target, dt, k, c)
    }

    fun stepCustom(target: Float, dt: Float, stiffness: Float, damping: Float): Float {
        velocity += ((target - value) * stiffness - velocity * damping) * dt
        value += velocity * dt
        return value
    }
}

object Math3D {
    const val RAD_TO_DEG = 57.29578f

    fun clamp(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp((x - edge0) / (edge1 - edge0), 0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    fun setTransform(
        out: FloatArray,
        px: Float,
        py: Float,
        pz: Float,
        rxRad: Float = 0f,
        ryRad: Float = 0f,
        rzRad: Float = 0f,
        sx: Float = 1f,
        sy: Float = 1f,
        sz: Float = 1f,
    ) {
        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, px, py, pz)
        if (ryRad != 0f) Matrix.rotateM(out, 0, ryRad * RAD_TO_DEG, 0f, 1f, 0f)
        if (rxRad != 0f) Matrix.rotateM(out, 0, rxRad * RAD_TO_DEG, 1f, 0f, 0f)
        if (rzRad != 0f) Matrix.rotateM(out, 0, rzRad * RAD_TO_DEG, 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(out, 0, sx, sy, sz)
    }

    fun setTransformZYX(
        out: FloatArray,
        px: Float,
        py: Float,
        pz: Float,
        rxRad: Float,
        ryRad: Float,
        rzRad: Float,
    ) {
        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, px, py, pz)
        if (rxRad != 0f) Matrix.rotateM(out, 0, rxRad * RAD_TO_DEG, 1f, 0f, 0f)
        if (ryRad != 0f) Matrix.rotateM(out, 0, ryRad * RAD_TO_DEG, 0f, 1f, 0f)
        if (rzRad != 0f) Matrix.rotateM(out, 0, rzRad * RAD_TO_DEG, 0f, 0f, 1f)
    }
}
