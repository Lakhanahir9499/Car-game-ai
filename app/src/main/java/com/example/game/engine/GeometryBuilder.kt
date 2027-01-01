package com.example.game.engine

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class GpuMesh(
    val vao: Int,
    internal val vbo: Int,
    val vertexCount: Int,
) {
    fun draw() {
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
    }

    /**
     * Creates a dedicated GPU instanced VAO sharing this mesh's geometry VBO
     * plus a dynamic mat4 instance buffer bound to attribute locations 3..6.
     */
    fun createInstancedBatch(maxInstances: Int): InstancedBatch {
        val vaoIds = IntArray(1)
        val instVboIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        GLES30.glGenBuffers(1, instVboIds, 0)

        GLES30.glBindVertexArray(vaoIds[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        val stride = 8 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVboIds[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, maxInstances * 16 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val matStride = 16 * 4
        for (col in 0 until 4) {
            val loc = 3 + col
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, 4, GLES30.GL_FLOAT, false, matStride, col * 16)
            GLES30.glVertexAttribDivisor(loc, 1)
        }
        GLES30.glBindVertexArray(0)
        return InstancedBatch(vaoIds[0], instVboIds[0], vertexCount, maxInstances)
    }

    fun release() {
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
    }
}

class InstancedBatch(
    private val vao: Int,
    private val instVbo: Int,
    private val vertexCount: Int,
    private val maxInstances: Int,
) {
    val matrices = FloatArray(maxInstances * 16)
    private val byteBuf = java.nio.ByteBuffer.allocateDirect(maxInstances * 16 * 4)
        .order(java.nio.ByteOrder.nativeOrder())
    private val floatBuf = byteBuf.asFloatBuffer()
    private var count = 0

    fun begin() {
        count = 0
    }

    fun add(m: FloatArray) {
        if (count >= maxInstances) return
        System.arraycopy(m, 0, matrices, count * 16, 16)
        count++
    }

    fun upload(): Int {
        if (count == 0) return 0
        floatBuf.clear()
        floatBuf.put(matrices, 0, count * 16)
        floatBuf.flip()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * 16 * 4, floatBuf)
        return count
    }

    fun draw(): Int {
        if (count == 0) return 0
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, vertexCount, count)
        return count
    }
}

private class VertexWriter {
    private var data = FloatArray(1024)
    private var count = 0

    private fun ensure(extra: Int) {
        if (count + extra > data.size) {
            data = data.copyOf(maxOf(data.size * 2, count + extra))
        }
    }

    fun vertex(
        px: Float, py: Float, pz: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
    ) {
        ensure(8)
        data[count++] = px
        data[count++] = py
        data[count++] = pz
        data[count++] = nx
        data[count++] = ny
        data[count++] = nz
        data[count++] = u
        data[count++] = v
    }

    fun tri(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        nx: Float, ny: Float, nz: Float,
        ua: Float = 0f, va: Float = 0f,
        ub: Float = 1f, vb: Float = 0f,
        uc: Float = 0f, vc: Float = 1f,
    ) {
        vertex(ax, ay, az, nx, ny, nz, ua, va)
        vertex(bx, by, bz, nx, ny, nz, ub, vb)
        vertex(cx, cy, cz, nx, ny, nz, uc, vc)
    }

    fun triFlat(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
    ) {
        val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
        val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
        var nx = e1y * e2z - e1z * e2y
        var ny = e1z * e2x - e1x * e2z
        var nz = e1x * e2y - e1y * e2x
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        nx /= len; ny /= len; nz /= len
        vertex(ax, ay, az, nx, ny, nz, 0f, 0f)
        vertex(bx, by, bz, nx, ny, nz, 1f, 0f)
        vertex(cx, cy, cz, nx, ny, nz, 0f, 1f)
    }

    fun quadOriented(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        wantNx: Float, wantNy: Float, wantNz: Float,
        ua: Float = 0f, va: Float = 0f,
        ub: Float = 1f, vb: Float = 0f,
        uc: Float = 1f, vc: Float = 1f,
        ud: Float = 0f, vd: Float = 1f,
    ) {
        val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
        val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
        var nx = e1y * e2z - e1z * e2y
        var ny = e1z * e2x - e1x * e2z
        var nz = e1x * e2y - e1y * e2x
        val dot = nx * wantNx + ny * wantNy + nz * wantNz
        val wLen = sqrt(wantNx * wantNx + wantNy * wantNy + wantNz * wantNz).coerceAtLeast(1e-6f)
        val onx = wantNx / wLen
        val ony = wantNy / wLen
        val onz = wantNz / wLen
        if (dot >= 0f) {
            tri(ax, ay, az, bx, by, bz, cx, cy, cz, onx, ony, onz, ua, va, ub, vb, uc, vc)
            tri(ax, ay, az, cx, cy, cz, dx, dy, dz, onx, ony, onz, ua, va, uc, vc, ud, vd)
        } else {
            tri(ax, ay, az, cx, cy, cz, bx, by, bz, onx, ony, onz, ua, va, uc, vc, ub, vb)
            tri(ax, ay, az, dx, dy, dz, cx, cy, cz, onx, ony, onz, ua, va, ud, vd, uc, vc)
        }
    }

    fun upload(): GpuMesh {
        val vCount = count / 8
        val vaoIds = IntArray(1)
        val vboIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        GLES30.glGenBuffers(1, vboIds, 0)

        val buf = ByteBuffer.allocateDirect(count * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(data, 0, count).position(0)

        GLES30.glBindVertexArray(vaoIds[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboIds[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, count * 4, buf, GLES30.GL_STATIC_DRAW)

        val stride = 8 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)

        GLES30.glBindVertexArray(0)
        return GpuMesh(vaoIds[0], vboIds[0], vCount)
    }
}

object GeometryBuilder {

    fun createUnitBox(): GpuMesh {
        val w = VertexWriter()
        val h = 0.5f
        // +Z (rear)
        w.quadOriented(-h, -h, h, h, -h, h, h, h, h, -h, h, h, 0f, 0f, 1f)
        // -Z (front)
        w.quadOriented(h, -h, -h, -h, -h, -h, -h, h, -h, h, h, -h, 0f, 0f, -1f)
        // +X (right)
        w.quadOriented(h, -h, h, h, -h, -h, h, h, -h, h, h, h, 1f, 0f, 0f)
        // -X (left)
        w.quadOriented(-h, -h, -h, -h, -h, h, -h, h, h, -h, h, -h, -1f, 0f, 0f)
        // +Y (top)
        w.quadOriented(-h, h, h, h, h, h, h, h, -h, -h, h, -h, 0f, 1f, 0f)
        // -Y (bottom)
        w.quadOriented(-h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h, 0f, -1f, 0f)
        return w.upload()
    }

    /** Flat XZ plane facing +Y, width along X, length along Z. */
    fun createPlaneXZ(width: Float, length: Float): GpuMesh {
        val w = VertexWriter()
        val hw = width * 0.5f
        val hl = length * 0.5f
        w.quadOriented(
            -hw, 0f, hl,
            hw, 0f, hl,
            hw, 0f, -hl,
            -hw, 0f, -hl,
            0f, 1f, 0f,
            0f, 0f,
            1f, 0f,
            1f, 1f,
            0f, 1f,
        )
        return w.upload()
    }

    /** Billboard quad in XY plane facing +Z (for smoke puffs & flares). */
    fun createQuadXY(size: Float = 1f): GpuMesh {
        val w = VertexWriter()
        val h = size * 0.5f
        w.quadOriented(
            -h, -h, 0f,
            h, -h, 0f,
            h, h, 0f,
            -h, h, 0f,
            0f, 0f, 1f,
            0f, 0f,
            1f, 0f,
            1f, 1f,
            0f, 1f,
        )
        return w.upload()
    }

    /** Low-poly pine cone canopy centered at Y=0 extending [-height/2, +height/2]. */
    fun createCone(radius: Float, height: Float, segments: Int = 7): GpuMesh {
        val w = VertexWriter()
        val topY = height * 0.5f
        val botY = -height * 0.5f
        val step = (2.0 * PI / segments)
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val x0 = (cos(a0) * radius).toFloat()
            val z0 = (sin(a0) * radius).toFloat()
            val x1 = (cos(a1) * radius).toFloat()
            val z1 = (sin(a1) * radius).toFloat()
            w.triFlat(0f, topY, 0f, x1, botY, z1, x0, botY, z0)
            w.tri(0f, botY, 0f, x0, botY, z0, x1, botY, z1, 0f, -1f, 0f)
        }
        return w.upload()
    }

    /**
     * Cylinder aligned along the X axis (matches wheels rotating around X as the car drives down -Z).
     */
    fun createWheelCylinder(radius: Float, width: Float, segments: Int = 20): GpuMesh {
        val w = VertexWriter()
        val hw = width * 0.5f
        val step = (2.0 * PI / segments)
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val y0 = (cos(a0) * radius).toFloat()
            val z0 = (sin(a0) * radius).toFloat()
            val y1 = (cos(a1) * radius).toFloat()
            val z1 = (sin(a1) * radius).toFloat()

            val my = (y0 + y1) * 0.5f
            val mz = (z0 + z1) * 0.5f
            val mLen = hypot(my, mz).coerceAtLeast(1e-5f)
            // Outer tread quad
            w.quadOriented(
                -hw, y0, z0,
                hw, y0, z0,
                hw, y1, z1,
                -hw, y1, z1,
                0f, my / mLen, mz / mLen,
            )
            // +X cap
            w.tri(hw, 0f, 0f, hw, y1, z1, hw, y0, z0, 1f, 0f, 0f)
            // -X cap
            w.tri(-hw, 0f, 0f, -hw, y0, z0, -hw, y1, z1, -1f, 0f, 0f)
        }
        return w.upload()
    }

    /**
     * Stylized alloy rim with subtle 5-spoke thickness relief so wheel rotation is unmistakably visible!
     */
    fun createRimWithSpokes(radius: Float = 0.23f, width: Float = 0.39f, segments: Int = 10): GpuMesh {
        val w = VertexWriter()
        val hw = width * 0.5f
        val step = (2.0 * PI / segments)
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val y0 = (cos(a0) * radius).toFloat()
            val z0 = (sin(a0) * radius).toFloat()
            val y1 = (cos(a1) * radius).toFloat()
            val z1 = (sin(a1) * radius).toFloat()
            // Alternating hub radius makes rotation pop even at 60fps
            val spokeBump = if (i % 2 == 0) 0.012f else 0f
            val innerR = 0.07f
            val yi0 = (cos(a0) * innerR).toFloat()
            val zi0 = (sin(a0) * innerR).toFloat()
            val yi1 = (cos(a1) * innerR).toFloat()
            val zi1 = (sin(a1) * innerR).toFloat()

            // Outer ring cap (+X)
            val rx = hw + spokeBump
            w.tri(rx, yi0, zi0, rx, y1, z1, rx, y0, z0, 1f, 0f, 0f)
            w.tri(rx, yi0, zi0, rx, yi1, zi1, rx, y1, z1, 1f, 0f, 0f)
            // Outer ring cap (-X)
            val lx = -hw - spokeBump
            w.tri(lx, yi0, zi0, lx, y0, z0, lx, y1, z1, -1f, 0f, 0f)
            w.tri(lx, yi0, zi0, lx, y1, z1, lx, yi1, zi1, -1f, 0f, 0f)
        }
        return w.upload()
    }

    /**
     * Sleek extruded sports car lower chassis shell matching the Three.js quadratic-bezier profile:
     * Front (-Z) slopes low and aerodynamic; rear (+Z) rises into a sculpted tail deck.
     * Beveled side shoulders give realistic specular highlights across the bodywork!
     */
    fun createCarBodyShell(): GpuMesh {
        val pts = ArrayList<Pair<Float, Float>>()
        fun addQuadCurve(z0: Float, y0: Float, cz: Float, cy: Float, z1: Float, y1: Float, steps: Int = 6) {
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val mt = 1f - t
                val z = mt * mt * z0 + 2f * mt * t * cz + t * t * z1
                val y = mt * mt * y0 + 2f * mt * t * cy + t * t * y1
                pts.add(z to y)
            }
        }
        // Closed profile in (z, y) where -z is front
        pts.add(-1.78f to 0.43f)
        pts.add(-1.82f to 0.62f)
        addQuadCurve(-1.82f, 0.62f, -1.75f, 0.82f, -1.22f, 0.90f, 6)
        addQuadCurve(-1.22f, 0.90f, -0.32f, 1.04f, 0.62f, 1.00f, 6)
        pts.add(1.48f to 1.06f)
        addQuadCurve(1.48f, 1.06f, 1.78f, 1.03f, 1.78f, 0.84f, 5)
        pts.add(1.78f to 0.43f)
        return extrudeBeveledProfile(pts, halfWidth = 0.86f, bevel = 0.09f)
    }

    /**
     * Sleek curved dark-tinted glass greenhouse / cabin shell.
     */
    fun createCarCabinShell(): GpuMesh {
        val pts = ArrayList<Pair<Float, Float>>()
        fun addQuadCurve(z0: Float, y0: Float, cz: Float, cy: Float, z1: Float, y1: Float, steps: Int = 7) {
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                val mt = 1f - t
                val z = mt * mt * z0 + 2f * mt * t * cz + t * t * z1
                val y = mt * mt * y0 + 2f * mt * t * cy + t * t * y1
                pts.add(z to y)
            }
        }
        pts.add(-0.80f to 0.94f)
        addQuadCurve(-0.80f, 0.94f, -0.22f, 1.54f, 0.28f, 1.54f, 8)
        addQuadCurve(0.28f, 1.54f, 0.92f, 1.52f, 1.46f, 0.98f, 8)
        return extrudeBeveledProfile(pts, halfWidth = 0.70f, bevel = 0.06f)
    }

    /**
     * Extrudes a closed 2D profile in (z, y) along X with angled chamfered bevels so car edges
     * catch shimmering clearcoat highlights just like Three.js ExtrudeGeometry with bevels!
     */
    private fun extrudeBeveledProfile(
        profile: List<Pair<Float, Float>>,
        halfWidth: Float,
        bevel: Float,
    ): GpuMesh {
        val w = VertexWriter()
        val n = profile.size
        // Compute profile centroid for reliable outward winding orientation
        var cz = 0f
        var cy = 0f
        for (p in profile) {
            cz += p.first
            cy += p.second
        }
        cz /= n
        cy /= n

        val innerW = (halfWidth - bevel).coerceAtLeast(0.1f)
        val bevelScale = 0.93f

        fun ringPoint(p: Pair<Float, Float>, scale: Float): Pair<Float, Float> {
            return (cz + (p.first - cz) * scale) to (cy + (p.second - cy) * scale)
        }

        // Right & Left side caps (slightly inset) with smooth outward normals
        for (i in 1 until n - 1) {
            val a = ringPoint(profile[0], bevelScale)
            val b = ringPoint(profile[i], bevelScale)
            val c = ringPoint(profile[i + 1], bevelScale)

            val abZ = b.first - a.first; val abY = b.second - a.second
            val acZ = c.first - a.first; val acY = c.second - a.second
            val crossX = abY * acZ - abZ * acY

            if (crossX >= 0f) {
                w.tri(halfWidth, a.second, a.first, halfWidth, b.second, b.first, halfWidth, c.second, c.first, 1f, 0f, 0f)
                w.tri(-halfWidth, a.second, a.first, -halfWidth, c.second, c.first, -halfWidth, b.second, b.first, -1f, 0f, 0f)
            } else {
                w.tri(halfWidth, a.second, a.first, halfWidth, c.second, c.first, halfWidth, b.second, b.first, 1f, 0f, 0f)
                w.tri(-halfWidth, a.second, a.first, -halfWidth, b.second, b.first, -halfWidth, c.second, c.first, -1f, 0f, 0f)
            }
        }

        // Outer band + bevel chamfers around the full loop
        for (i in 0 until n) {
            val p0 = profile[i]
            val p1 = profile[(i + 1) % n]
            val s0 = ringPoint(p0, bevelScale)
            val s1 = ringPoint(p1, bevelScale)

            val mz = (p0.first + p1.first) * 0.5f - cz
            val my = (p0.second + p1.second) * 0.5f - cy
            val outLen = hypot(mz, my).coerceAtLeast(1e-5f)
            val onz = mz / outLen
            val ony = my / outLen

            // Center flat extrusion strip
            w.quadOriented(
                -innerW, p0.second, p0.first,
                innerW, p0.second, p0.first,
                innerW, p1.second, p1.first,
                -innerW, p1.second, p1.first,
                0f, ony, onz,
            )
            // +X bevel strip
            w.quadOriented(
                innerW, p0.second, p0.first,
                halfWidth, s0.second, s0.first,
                halfWidth, s1.second, s1.first,
                innerW, p1.second, p1.first,
                0.65f, ony * 0.76f, onz * 0.76f,
            )
            // -X bevel strip
            w.quadOriented(
                -halfWidth, s0.second, s0.first,
                -innerW, p0.second, p0.first,
                -innerW, p1.second, p1.first,
                -halfWidth, s1.second, s1.first,
                -0.65f, ony * 0.76f, onz * 0.76f,
            )
        }
        return w.upload()
    }
}
