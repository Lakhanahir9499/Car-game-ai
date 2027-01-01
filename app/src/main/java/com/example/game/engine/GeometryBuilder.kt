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
    private val byteBuf = ByteBuffer.allocateDirect(maxInstances * 16 * 4).order(ByteOrder.nativeOrder())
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
    private var data = FloatArray(2048)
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

    fun triSmooth(
        ax: Float, ay: Float, az: Float, anx: Float, any: Float, anz: Float,
        bx: Float, by: Float, bz: Float, bnx: Float, bny: Float, bnz: Float,
        cx: Float, cy: Float, cz: Float, cnx: Float, cny: Float, cnz: Float,
    ) {
        vertex(ax, ay, az, anx, any, anz, 0f, 0f)
        vertex(bx, by, bz, bnx, bny, bnz, 1f, 0f)
        vertex(cx, cy, cz, cnx, cny, cnz, 0f, 1f)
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
        val nx = e1y * e2z - e1z * e2y
        val ny = e1z * e2x - e1x * e2z
        val nz = e1x * e2y - e1y * e2x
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

    /** Appends a building box subsection scaled & centered at (cx, baseY..baseY+h, cz) with crisp UVs. */
    fun addBuildingBox(
        cx: Float, baseY: Float, cz: Float,
        w: Float, h: Float, d: Float,
        uScale: Float = 1f, vScale: Float = 1f,
        roofOnly: Boolean = false,
    ) {
        val hx = w * 0.5f
        val hz = d * 0.5f
        val y0 = baseY
        val y1 = baseY + h
        val x0 = cx - hx; val x1 = cx + hx
        val z0 = cz - hz; val z1 = cz + hz

        val wu0 = if (roofOnly) 0f else 0f
        val wu1 = if (roofOnly) 0.01f else uScale
        val wv0 = if (roofOnly) 0f else 0f
        val wv1 = if (roofOnly) 0.01f else vScale

        quadOriented(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, wu0, wv1, wu1, wv1, wu1, wv0, wu0, wv0)
        quadOriented(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, wu0, wv1, wu1, wv1, wu1, wv0, wu0, wv0)
        quadOriented(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, wu0, wv1, wu1, wv1, wu1, wv0, wu0, wv0)
        quadOriented(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, wu0, wv1, wu1, wv1, wu1, wv0, wu0, wv0)
        // Non-emissive dark concrete roof & floor slabs
        quadOriented(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, 0f, 0f, 0.01f, 0f, 0.01f, 0.01f, 0f, 0.01f)
        quadOriented(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, 0f, 0f, 0.01f, 0f, 0.01f, 0.01f, 0f, 0.01f)
    }

    /** Appends an ellipsoid-like organic foliage cluster with outward-smoothed normals for rich daylight shading. */
    fun addFoliageCluster(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, rings: Int = 5, segs: Int = 9) {
        for (ri in 0 until rings) {
            val phi0 = -PI * 0.42 + (PI * 0.90) * (ri.toDouble() / rings)
            val phi1 = -PI * 0.42 + (PI * 0.90) * ((ri + 1).toDouble() / rings)
            val c0 = cos(phi0).toFloat(); val s0 = sin(phi0).toFloat()
            val c1 = cos(phi1).toFloat(); val s1 = sin(phi1).toFloat()
            for (si in 0 until segs) {
                val th0 = (2.0 * PI) * (si.toDouble() / segs)
                val th1 = (2.0 * PI) * ((si + 1).toDouble() / segs)
                val w0 = 0.90f + 0.18f * (((ri * 13 + si * 29) % 7) / 6f)
                val w1 = 0.90f + 0.18f * (((ri * 13 + (si + 1) * 29) % 7) / 6f)

                val nax = c0 * cos(th0).toFloat(); val nay = s0; val naz = c0 * sin(th0).toFloat()
                val nbx = c0 * cos(th1).toFloat(); val nby = s0; val nbz = c0 * sin(th1).toFloat()
                val ncx = c1 * cos(th1).toFloat(); val ncy = s1; val ncz = c1 * sin(th1).toFloat()
                val ndx = c1 * cos(th0).toFloat(); val ndy = s1; val ndz = c1 * sin(th0).toFloat()

                val ax = cx + nax * rx * w0; val ay = cy + nay * ry; val az = cz + naz * rz * w0
                val bx = cx + nbx * rx * w1; val by = cy + nby * ry; val bz = cz + nbz * rz * w1
                val cxp = cx + ncx * rx * w1; val cyp = cy + ncy * ry; val czp = cz + ncz * rz * w1
                val dx = cx + ndx * rx * w0; val dy = cy + ndy * ry; val dz = cz + ndz * rz * w0

                triSmooth(ax, ay, az, nax, nay, naz, bx, by, bz, nbx, nby, nbz, cxp, cyp, czp, ncx, ncy, ncz)
                triSmooth(ax, ay, az, nax, nay, naz, cxp, cyp, czp, ncx, ncy, ncz, dx, dy, dz, ndx, ndy, ndz)
            }
        }
    }

    fun upload(): GpuMesh {
        val vCount = count / 8
        val vaoIds = IntArray(1)
        val vboIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        GLES30.glGenBuffers(1, vboIds, 0)

        val buf = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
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

private class CarStation(
    val z: Float,
    val yBot: Float,
    val yMid: Float,
    val yTop: Float,
    val wBot: Float,
    val wMid: Float,
    val wTop: Float,
)

object GeometryBuilder {

    fun createUnitBox(): GpuMesh {
        val w = VertexWriter()
        val h = 0.5f
        w.quadOriented(-h, -h, h, h, -h, h, h, h, h, -h, h, h, 0f, 0f, 1f)
        w.quadOriented(h, -h, -h, -h, -h, -h, -h, h, -h, h, h, -h, 0f, 0f, -1f)
        w.quadOriented(h, -h, h, h, -h, -h, h, h, -h, h, h, h, 1f, 0f, 0f)
        w.quadOriented(-h, -h, -h, -h, -h, h, -h, h, h, -h, h, -h, -1f, 0f, 0f)
        w.quadOriented(-h, h, h, h, h, h, h, h, -h, -h, h, -h, 0f, 1f, 0f)
        w.quadOriented(-h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h, 0f, -1f, 0f)
        return w.upload()
    }

    fun createPlaneXZ(width: Float, length: Float): GpuMesh {
        val w = VertexWriter()
        val hw = width * 0.5f
        val hl = length * 0.5f
        w.quadOriented(
            -hw, 0f, hl, hw, 0f, hl, hw, 0f, -hl, -hw, 0f, -hl,
            0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f,
        )
        return w.upload()
    }

    fun createQuadXY(size: Float = 1f): GpuMesh {
        val w = VertexWriter()
        val h = size * 0.5f
        w.quadOriented(
            -h, -h, 0f, h, -h, 0f, h, h, 0f, -h, h, 0f,
            0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f,
        )
        return w.upload()
    }

    fun createWheelCylinder(radius: Float, width: Float, segments: Int = 24): GpuMesh {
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
            // Outer tread quad with subtle sidewall bevel feel
            w.quadOriented(-hw, y0, z0, hw, y0, z0, hw, y1, z1, -hw, y1, z1, 0f, my / mLen, mz / mLen)
            w.tri(hw, 0f, 0f, hw, y1, z1, hw, y0, z0, 1f, 0f, 0f)
            w.tri(-hw, 0f, 0f, -hw, y0, z0, -hw, y1, z1, -1f, 0f, 0f)
        }
        return w.upload()
    }

    /** Multi-spoke recessed forged alloy wheel rim (deep-dish lip + 5 crisp twin-spokes + center cap). */
    fun createRimWithSpokes(radius: Float = 0.255f, width: Float = 0.39f): GpuMesh {
        val w = VertexWriter()
        val hw = width * 0.5f
        val spokes = 5
        val outerRingSegs = 20
        val ringIn = radius - 0.032f

        for (side in floatArrayOf(-1f, 1f)) {
            val xOuter = side * (hw + 0.012f)
            val xHub = side * (hw - 0.008f)
            // Deep-dish outer alloy barrel lip
            for (i in 0 until outerRingSegs) {
                val a0 = (2.0 * PI) * (i.toDouble() / outerRingSegs)
                val a1 = (2.0 * PI) * ((i + 1).toDouble() / outerRingSegs)
                val y0o = (cos(a0) * radius).toFloat(); val z0o = (sin(a0) * radius).toFloat()
                val y1o = (cos(a1) * radius).toFloat(); val z1o = (sin(a1) * radius).toFloat()
                val y0i = (cos(a0) * ringIn).toFloat(); val z0i = (sin(a0) * ringIn).toFloat()
                val y1i = (cos(a1) * ringIn).toFloat(); val z1i = (sin(a1) * ringIn).toFloat()
                w.quadOriented(
                    xOuter, y0i, z0i, xOuter, y0o, z0o, xOuter, y1o, z1o, xOuter, y1i, z1i,
                    side, 0f, 0f,
                )
            }
            // Center lug hub ring
            val hubR = 0.072f
            for (i in 0 until 10) {
                val a0 = (2.0 * PI) * (i.toDouble() / 10)
                val a1 = (2.0 * PI) * ((i + 1).toDouble() / 10)
                val y0 = (cos(a0) * hubR).toFloat(); val z0 = (sin(a0) * hubR).toFloat()
                val y1 = (cos(a1) * hubR).toFloat(); val z1 = (sin(a1) * hubR).toFloat()
                if (side > 0f) w.tri(xHub + 0.01f, 0f, 0f, xHub, y1, z1, xHub, y0, z0, side, 0f, 0f)
                else w.tri(xHub - 0.01f, 0f, 0f, xHub, y0, z0, xHub, y1, z1, side, 0f, 0f)
            }
            // 5 twin-spokes radiating cleanly from recessed hub to outer barrel lip
            for (si in 0 until spokes) {
                val baseA = (2.0 * PI) * (si.toDouble() / spokes)
                for (sub in floatArrayOf(-0.13f, 0.13f)) {
                    val a = baseA + sub
                    val da = 0.055
                    val yi0 = (cos(a - da) * hubR).toFloat(); val zi0 = (sin(a - da) * hubR).toFloat()
                    val yi1 = (cos(a + da) * hubR).toFloat(); val zi1 = (sin(a + da) * hubR).toFloat()
                    val yo0 = (cos(a - da * 0.72) * ringIn).toFloat(); val zo0 = (sin(a - da * 0.72) * ringIn).toFloat()
                    val yo1 = (cos(a + da * 0.72) * ringIn).toFloat(); val zo1 = (sin(a + da * 0.72) * ringIn).toFloat()
                    w.quadOriented(
                        xHub, yi0, zi0, xOuter, yo0, zo0, xOuter, yo1, zo1, xHub, yi1, zi1,
                        side, 0f, 0f,
                    )
                }
            }
        }
        return w.upload()
    }

    /** Ventilated disc brake rotor visible behind the forged twin-spoke alloy rims! */
    fun createBrakeDisc(radius: Float = 0.195f, width: Float = 0.34f, segments: Int = 18): GpuMesh {
        val w = VertexWriter()
        val inner = 0.085f
        for (side in floatArrayOf(-1f, 1f)) {
            val x = side * (width * 0.5f)
            for (i in 0 until segments) {
                val a0 = (2.0 * PI) * (i.toDouble() / segments)
                val a1 = (2.0 * PI) * ((i + 1).toDouble() / segments)
                val y0o = (cos(a0) * radius).toFloat(); val z0o = (sin(a0) * radius).toFloat()
                val y1o = (cos(a1) * radius).toFloat(); val z1o = (sin(a1) * radius).toFloat()
                val y0i = (cos(a0) * inner).toFloat(); val z0i = (sin(a0) * inner).toFloat()
                val y1i = (cos(a1) * inner).toFloat(); val z1i = (sin(a1) * inner).toFloat()
                w.quadOriented(x, y0i, z0i, x, y0o, z0o, x, y1o, z1o, x, y1i, z1i, side, 0f, 0f)
            }
        }
        return w.upload()
    }

    /**
     * Sculpted multi-station lofted sports coupe chassis (tapered aero nose, muscular fender flares,
     * pinched waist, ducktail rear deck, real sloped body shoulders catching clearcoat HDRI reflections!).
     */
    fun createCarBodyShell(): GpuMesh {
        val stations = listOf(
            // z,    yBot,  yMid,  yTop,  wBot,  wMid,  wTop
            CarStation(-1.90f, 0.36f, 0.56f, 0.68f, 0.72f, 0.79f, 0.70f), // low aero nose tip
            CarStation(-1.62f, 0.35f, 0.66f, 0.80f, 0.85f, 0.92f, 0.82f), // front bumper cheeks
            CarStation(-1.18f, 0.44f, 0.76f, 0.91f, 0.88f, 0.97f, 0.85f), // muscular front wheel arch flare
            CarStation(-0.62f, 0.34f, 0.70f, 0.95f, 0.86f, 0.91f, 0.84f), // A-pillar pinched waist
            CarStation( 0.08f, 0.34f, 0.68f, 0.97f, 0.86f, 0.90f, 0.84f), // sleek door scallop
            CarStation( 0.78f, 0.36f, 0.74f, 1.02f, 0.89f, 0.96f, 0.88f), // haunch swelling
            CarStation( 1.24f, 0.44f, 0.80f, 1.06f, 0.90f, 1.00f, 0.89f), // wide rear fender flare
            CarStation( 1.66f, 0.38f, 0.76f, 1.04f, 0.87f, 0.94f, 0.84f), // sculpted tail deck
            CarStation( 1.88f, 0.40f, 0.68f, 0.98f, 0.80f, 0.86f, 0.76f), // ducktail rear fascia
        )
        return loftSymmetricBody(stations)
    }

    /** Tapered fastback glass greenhouse with real automotive tumblehome (roof narrower than doors!). */
    fun createCarCabinShell(): GpuMesh {
        val stations = listOf(
            CarStation(-0.84f, 0.92f, 0.96f, 0.98f, 0.78f, 0.74f, 0.66f), // front windshield base
            CarStation(-0.34f, 0.94f, 1.26f, 1.44f, 0.80f, 0.70f, 0.59f), // steep raked windshield
            CarStation( 0.24f, 0.97f, 1.28f, 1.48f, 0.80f, 0.69f, 0.58f), // peak coupe roofline
            CarStation( 0.88f, 1.01f, 1.26f, 1.40f, 0.79f, 0.70f, 0.60f), // fastback slope
            CarStation( 1.48f, 1.04f, 1.06f, 1.08f, 0.74f, 0.71f, 0.64f), // rear deck blend
        )
        return loftSymmetricBody(stations)
    }

    /** Muscular sculpted executive SUV chassis with fender flares. */
    fun createSuvBodyShell(): GpuMesh {
        val stations = listOf(
            CarStation(-2.14f, 0.44f, 0.78f, 1.00f, 0.84f, 0.90f, 0.80f),
            CarStation(-1.76f, 0.42f, 0.86f, 1.12f, 0.94f, 1.00f, 0.90f),
            CarStation(-1.26f, 0.48f, 0.94f, 1.20f, 0.96f, 1.04f, 0.93f),
            CarStation( 0.00f, 0.42f, 0.92f, 1.24f, 0.95f, 1.00f, 0.94f),
            CarStation( 1.32f, 0.48f, 0.96f, 1.25f, 0.97f, 1.04f, 0.94f),
            CarStation( 1.96f, 0.44f, 0.92f, 1.22f, 0.94f, 0.99f, 0.89f),
            CarStation( 2.12f, 0.48f, 0.86f, 1.14f, 0.88f, 0.92f, 0.82f),
        )
        return loftSymmetricBody(stations)
    }

    /** Tapered SUV glass cabin shell with clean tumblehome. */
    fun createSuvCabinShell(): GpuMesh {
        val stations = listOf(
            CarStation(-1.02f, 1.16f, 1.20f, 1.22f, 0.88f, 0.84f, 0.76f),
            CarStation(-0.48f, 1.20f, 1.56f, 1.84f, 0.89f, 0.80f, 0.70f),
            CarStation( 1.48f, 1.21f, 1.58f, 1.85f, 0.90f, 0.80f, 0.70f),
            CarStation( 1.92f, 1.18f, 1.46f, 1.72f, 0.86f, 0.78f, 0.68f),
        )
        return loftSymmetricBody(stations)
    }

    /** Contoured modern aerodynamic delivery van body shell. */
    fun createVanBodyShell(): GpuMesh {
        val stations = listOf(
            CarStation(-2.36f, 0.44f, 0.84f, 1.16f, 0.92f, 0.98f, 0.88f),
            CarStation(-1.92f, 0.42f, 1.10f, 1.66f, 0.98f, 1.04f, 0.96f),
            CarStation(-1.26f, 0.44f, 1.46f, 2.46f, 1.02f, 1.06f, 0.98f),
            CarStation( 1.24f, 0.44f, 1.48f, 2.52f, 1.02f, 1.06f, 0.99f),
            CarStation( 2.34f, 0.46f, 1.44f, 2.48f, 1.00f, 1.04f, 0.97f),
        )
        return loftSymmetricBody(stations)
    }

    /** Lofts a symmetric closed 8-vertex cross-section loop along Z for realistic curved vehicles. */
    private fun loftSymmetricBody(st: List<CarStation>): GpuMesh {
        val w = VertexWriter()
        fun ring(s: CarStation): Array<FloatArray> = arrayOf(
            floatArrayOf(0f, s.yBot, s.z),
            floatArrayOf(s.wBot, s.yBot + 0.03f, s.z),
            floatArrayOf(s.wMid, s.yMid, s.z),
            floatArrayOf(s.wTop, s.yTop, s.z),
            floatArrayOf(0f, s.yTop + 0.04f, s.z),
            floatArrayOf(-s.wTop, s.yTop, s.z),
            floatArrayOf(-s.wMid, s.yMid, s.z),
            floatArrayOf(-s.wBot, s.yBot + 0.03f, s.z),
        )

        val rings = st.map { ring(it) }
        val m = 8
        for (i in 0 until rings.size - 1) {
            val r0 = rings[i]
            val r1 = rings[i + 1]
            for (j in 0 until m) {
                val jn = (j + 1) % m
                val a = r0[j]; val b = r0[jn]; val c = r1[jn]; val d = r1[j]
                val mx = (a[0] + b[0] + c[0] + d[0]) * 0.25f
                val my = (a[1] + b[1] + c[1] + d[1]) * 0.25f - 0.78f
                val mz = (r1[j][2] - r0[j][2]) * -0.14f
                w.quadOriented(
                    a[0], a[1], a[2],
                    b[0], b[1], b[2],
                    c[0], c[1], c[2],
                    d[0], d[1], d[2],
                    mx, my, mz,
                )
            }
        }
        // Close front (-Z) and rear (+Z) caps
        val front = rings.first()
        val fcy = (st.first().yBot + st.first().yTop) * 0.5f
        val fz = st.first().z
        for (j in 0 until m) {
            val a = front[j]; val b = front[(j + 1) % m]
            w.tri(0f, fcy, fz, b[0], b[1], b[2], a[0], a[1], a[2], 0f, 0f, -1f)
        }
        val rear = rings.last()
        val rcy = (st.last().yBot + st.last().yTop) * 0.5f
        val rz = st.last().z
        for (j in 0 until m) {
            val a = rear[j]; val b = rear[(j + 1) % m]
            w.tri(0f, rcy, rz, a[0], a[1], a[2], b[0], b[1], b[2], 0f, 0f, 1f)
        }
        return w.upload()
    }

    /** Multi-tier asymmetric evergreen pine canopy (5 irregular sagging crowns). */
    fun createPineTreeCanopy(): GpuMesh {
        val w = VertexWriter()
        data class Tier(val y: Float, val r: Float, val h: Float, val ox: Float, val oz: Float, val segs: Int)
        val tiers = listOf(
            Tier(1.7f, 1.95f, 1.65f, 0.00f, 0.00f, 10),
            Tier(2.55f, 1.68f, 1.60f, 0.12f, -0.07f, 9),
            Tier(3.40f, 1.38f, 1.55f, -0.09f, 0.10f, 9),
            Tier(4.20f, 1.02f, 1.45f, 0.07f, -0.06f, 8),
            Tier(4.95f, 0.64f, 1.25f, -0.03f, 0.03f, 7),
        )
        for (tier in tiers) {
            val topY = tier.y + tier.h * 0.58f
            val botY = tier.y - tier.h * 0.42f
            val step = (2.0 * PI / tier.segs)
            for (i in 0 until tier.segs) {
                val a0 = i * step
                val a1 = (i + 1) * step
                val wobble0 = 0.84f + 0.28f * (((i * 37) % 11) / 10f)
                val wobble1 = 0.84f + 0.28f * ((((i + 1) * 37) % 11) / 10f)
                val x0 = tier.ox + (cos(a0) * tier.r * wobble0).toFloat()
                val z0 = tier.oz + (sin(a0) * tier.r * wobble0).toFloat()
                val x1 = tier.ox + (cos(a1) * tier.r * wobble1).toFloat()
                val z1 = tier.oz + (sin(a1) * tier.r * wobble1).toFloat()
                val sag0 = botY - (if (i % 2 == 0) 0.18f else 0.02f)
                val sag1 = botY - (if ((i + 1) % 2 == 0) 0.18f else 0.02f)
                w.triFlat(tier.ox, topY, tier.oz, x1, sag1, z1, x0, sag0, z0)
                w.tri(tier.ox, botY + 0.08f, tier.oz, x0, sag0, z0, x1, sag1, z1, 0f, -1f, 0f)
            }
        }
        return w.upload()
    }

    /** Lush multi-lobe organic deciduous highway tree canopy (smooth rounded foliage clusters!). */
    fun createBroadleafTreeCanopy(): GpuMesh {
        val w = VertexWriter()
        w.addFoliageCluster( 0.00f, 3.65f,  0.00f, 1.55f, 1.35f, 1.48f, rings = 5, segs = 10)
        w.addFoliageCluster(-0.95f, 3.05f,  0.42f, 1.15f, 0.98f, 1.05f, rings = 4, segs = 8)
        w.addFoliageCluster( 0.92f, 3.10f, -0.38f, 1.18f, 1.02f, 1.08f, rings = 4, segs = 8)
        w.addFoliageCluster( 0.18f, 4.48f,  0.22f, 1.02f, 0.86f, 0.98f, rings = 4, segs = 8)
        w.addFoliageCluster(-0.22f, 2.75f, -0.85f, 0.95f, 0.82f, 0.90f, rings = 4, segs = 7)
        return w.upload()
    }

    /**
     * Architectural Style 0: Iconic stepped setback skyscraper (podium + glass shaft + setback crown + penthouse + spire!).
     * Normalized height = 1.0 (base at Y=0, crown tip at Y=1.0).
     */
    fun createSkyscraperSetbackMesh(): GpuMesh {
        val w = VertexWriter()
        w.addBuildingBox(0f, 0.00f, 0f, 1.00f, 0.16f, 1.00f, uScale = 1.2f, vScale = 0.25f)
        w.addBuildingBox(0f, 0.16f, 0f, 0.86f, 0.44f, 0.86f, uScale = 1.0f, vScale = 0.85f)
        w.addBuildingBox(0f, 0.60f, 0f, 0.66f, 0.23f, 0.66f, uScale = 0.78f, vScale = 0.48f)
        w.addBuildingBox(0f, 0.83f, 0f, 0.42f, 0.07f, 0.42f, roofOnly = true)
        // Architectural steel spire needle
        w.addBuildingBox(0f, 0.90f, 0f, 0.055f, 0.18f, 0.055f, roofOnly = true)
        return w.upload()
    }

    /**
     * Architectural Style 1: Modern corporate twin-fin glass tower with vertical mullions & rooftop HVAC.
     */
    fun createSkyscraperModernMesh(): GpuMesh {
        val w = VertexWriter()
        w.addBuildingBox(0f, 0.00f, 0f, 0.94f, 0.86f, 0.88f, uScale = 1.0f, vScale = 1.35f)
        // Two structural vertical framing wings
        w.addBuildingBox(-0.49f, 0.00f, 0f, 0.08f, 0.90f, 0.46f, roofOnly = true)
        w.addBuildingBox( 0.49f, 0.00f, 0f, 0.08f, 0.90f, 0.46f, roofOnly = true)
        // Stepped mechanical crown
        w.addBuildingBox(0f, 0.86f, 0f, 0.72f, 0.08f, 0.62f, roofOnly = true)
        w.addBuildingBox(0.16f, 0.94f, -0.10f, 0.22f, 0.05f, 0.20f, roofOnly = true)
        return w.upload()
    }

    /**
     * Architectural Style 2: Urban residential / commercial mid-rise block with cornice ledges & rooftop penthouse.
     */
    fun createSkyscraperMidriseMesh(): GpuMesh {
        val w = VertexWriter()
        w.addBuildingBox(0f, 0.00f, 0f, 1.00f, 0.92f, 0.96f, uScale = 1.1f, vScale = 0.95f)
        // Architectural cornice parapet rim
        w.addBuildingBox(0f, 0.90f, 0f, 1.06f, 0.045f, 1.02f, roofOnly = true)
        w.addBuildingBox(-0.18f, 0.945f, 0.12f, 0.36f, 0.06f, 0.32f, roofOnly = true)
        w.addBuildingBox( 0.22f, 0.945f, -0.18f, 0.24f, 0.05f, 0.24f, roofOnly = true)
        return w.upload()
    }

    /** Authentic flared concrete highway Jersey barrier (400m seamless run). */
    fun createJerseyBarrier(): GpuMesh {
        val w = VertexWriter()
        val z0 = -200f
        val z1 = 200f
        val prof = listOf(
            -0.38f to -0.12f,
             0.38f to -0.12f,
             0.38f to  0.16f,
             0.17f to  0.44f,
             0.13f to  1.04f,
            -0.13f to  1.04f,
            -0.17f to  0.44f,
            -0.38f to  0.16f,
        )
        for (i in prof.indices) {
            val a = prof[i]
            val b = prof[(i + 1) % prof.size]
            val mx = (a.first + b.first) * 0.5f
            val my = (a.second + b.second) * 0.5f - 0.36f
            val len = hypot(mx, my).coerceAtLeast(1e-5f)
            w.quadOriented(
                a.first, a.second, z0,
                b.first, b.second, z0,
                b.first, b.second, z1,
                a.first, a.second, z1,
                mx / len, my / len, 0f,
            )
        }
        return w.upload()
    }
}
