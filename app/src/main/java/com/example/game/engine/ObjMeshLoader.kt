package com.example.game.engine

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Real Wavefront .OBJ loader for importing Blender-exported 3D models directly from app assets!
 * Supports positions (v), normals (vn), texture coords (vt), triangulated or quad faces (f),
 * and negative relative indices. If normals are omitted, flat face normals are computed automatically.
 */
object ObjMeshLoader {

    fun loadFromAssets(context: Context, assetPath: String): GpuMesh? {
        return try {
            context.assets.open(assetPath).use { stream ->
                BufferedReader(InputStreamReader(stream)).use { reader ->
                    parseObj(reader.lineSequence())
                }
            }
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (e: Exception) {
            Log.e("ObjMeshLoader", "Failed to load Blender OBJ asset '$assetPath': ${e.message}")
            null
        }
    }

    private fun parseObj(lines: Sequence<String>): GpuMesh? {
        val positions = ArrayList<FloatArray>()
        val normals = ArrayList<FloatArray>()
        val uvs = ArrayList<FloatArray>()
        val interleaved = ArrayList<Float>()

        fun emitVertex(pi: Int, ti: Int, ni: Int, fallbackNx: Float, fallbackNy: Float, fallbackNz: Float) {
            val p = positions.getOrNull(pi) ?: return
            val uv = if (ti >= 0) uvs.getOrNull(ti) else null
            val n = if (ni >= 0) normals.getOrNull(ni) else null
            interleaved.add(p[0]); interleaved.add(p[1]); interleaved.add(p[2])
            if (n != null) {
                interleaved.add(n[0]); interleaved.add(n[1]); interleaved.add(n[2])
            } else {
                interleaved.add(fallbackNx); interleaved.add(fallbackNy); interleaved.add(fallbackNz)
            }
            interleaved.add(uv?.get(0) ?: 0f)
            interleaved.add(uv?.get(1) ?: 0f)
        }

        fun resolveIndex(token: String, size: Int): Int {
            if (token.isEmpty()) return -1
            val raw = token.toIntOrNull() ?: return -1
            return if (raw > 0) raw - 1 else size + raw
        }

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "v" -> if (parts.size >= 4) {
                    positions.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                }
                "vn" -> if (parts.size >= 4) {
                    normals.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                }
                "vt" -> if (parts.size >= 3) {
                    uvs.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat()))
                }
                "f" -> if (parts.size >= 4) {
                    val faceVerts = ArrayList<IntArray>(parts.size - 1)
                    for (i in 1 until parts.size) {
                        val seg = parts[i].split("/")
                        val pi = resolveIndex(seg[0], positions.size)
                        val ti = if (seg.size > 1) resolveIndex(seg[1], uvs.size) else -1
                        val ni = if (seg.size > 2) resolveIndex(seg[2], normals.size) else -1
                        faceVerts.add(intArrayOf(pi, ti, ni))
                    }
                    // Fan triangulate n-gons (handles Blender tris & quads cleanly)
                    for (i in 1 until faceVerts.size - 1) {
                        val a = faceVerts[0]
                        val b = faceVerts[i]
                        val c = faceVerts[i + 1]
                        val pa = positions.getOrNull(a[0]) ?: continue
                        val pb = positions.getOrNull(b[0]) ?: continue
                        val pc = positions.getOrNull(c[0]) ?: continue
                        val e1x = pb[0] - pa[0]; val e1y = pb[1] - pa[1]; val e1z = pb[2] - pa[2]
                        val e2x = pc[0] - pa[0]; val e2y = pc[1] - pa[1]; val e2z = pc[2] - pa[2]
                        var nx = e1y * e2z - e1z * e2y
                        var ny = e1z * e2x - e1x * e2z
                        var nz = e1x * e2y - e1y * e2x
                        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                        nx /= len; ny /= len; nz /= len
                        emitVertex(a[0], a[1], a[2], nx, ny, nz)
                        emitVertex(b[0], b[1], b[2], nx, ny, nz)
                        emitVertex(c[0], c[1], c[2], nx, ny, nz)
                    }
                }
            }
        }

        if (interleaved.isEmpty()) return null
        val data = interleaved.toFloatArray()
        val vCount = data.size / 8
        val vaoIds = IntArray(1)
        val vboIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        GLES30.glGenBuffers(1, vboIds, 0)

        val buf = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(data).position(0)

        GLES30.glBindVertexArray(vaoIds[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboIds[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)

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
