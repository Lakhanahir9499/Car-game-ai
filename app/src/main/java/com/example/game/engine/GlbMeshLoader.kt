package com.example.game.engine

import android.content.Context
import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Material-bearing submesh extracted from a glTF 2.0 (.GLB) model.
 */
class GlbSubMesh(
    val mesh: GpuMesh,
    val baseColor: Rgb,
    val roughness: Float,
    val metalness: Float,
    val clearcoat: Float,
    val emissive: Rgb,
    val isPaintable: Boolean,
    val isGlass: Boolean,
    val isTaillight: Boolean,
    val isHeadlight: Boolean,
)

/**
 * Articulated wheel group extracted from node names (Wheel_FL, Wheel_FR, Wheel_RL, Wheel_RR).
 * Vertices are stored relative to pivot so wheels spin, steer, camber, and travel cleanly!
 */
class GlbWheelGroup(
    val parts: List<GlbSubMesh>,
    val pivotX: Float,
    val pivotY: Float,
    val pivotZ: Float,
    val isFront: Boolean,
    val side: Float, // -1 left, +1 right
)

/**
 * Full multi-material glTF 2.0 vehicle asset compatible with
 * https://vinish.dev/free-3d-models/premium-modern-supercars (CC BY 4.0).
 */
class GlbVehicleAsset(
    val bodyParts: List<GlbSubMesh>,
    val wheels: List<GlbWheelGroup>,
    val length: Float,
)

private class RawTriBucket(
    val baseColor: Rgb,
    val roughness: Float,
    val metalness: Float,
    val clearcoat: Float,
    val emissive: Rgb,
    val isPaintable: Boolean,
    val isGlass: Boolean,
    val isTaillight: Boolean,
    val isHeadlight: Boolean,
    val verts: ArrayList<Float> = ArrayList(),
)

/**
 * Native glTF 2.0 Binary (.GLB) loader for OpenGL ES 3.0 supporting:
 * - Full recursive scene node transforms (matrix or TRS quaternion)
 * - Automatic LOD0 filtering (skips LOD1/LOD2/LOD3/Collision/Collider/Shadow helper nodes)
 * - Per-primitive PBR material extraction (metallic, roughness, emissive, glass, paintable body)
 * - Separated wheel nodes (Wheel_FL, Wheel_FR, Wheel_RL, Wheel_RR) for live spinning/steering
 * - Auto scale normalization & bottom-center grounding
 */
object GlbMeshLoader {

    fun loadFromAssets(
        context: Context,
        assetPath: String,
        targetLength: Float = 0f,
        groundAtYZero: Boolean = true,
    ): GpuMesh? {
        return try {
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            val parsed = parseGlbScene(bytes, splitWheels = false) ?: return null
            val merged = ArrayList<Float>()
            for (b in parsed.bodyBuckets) merged.addAll(b.verts)
            for (wb in parsed.wheelBuckets.values) for (b in wb) merged.addAll(b.verts)
            if (merged.isEmpty()) return null
            val data = merged.toFloatArray()
            normalizeFlatData(data, targetLength, groundAtYZero)
            uploadInterleaved(data)
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (e: Exception) {
            Log.e("GlbMeshLoader", "Failed to load GLB '$assetPath': ${e.message}")
            null
        }
    }

    fun loadVehicleFromAssets(
        context: Context,
        assetPath: String,
        targetLength: Float = 4.25f,
    ): GlbVehicleAsset? {
        return try {
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            val parsed = parseGlbScene(bytes, splitWheels = true) ?: return null
            if (parsed.bodyBuckets.isEmpty()) return null

            // Compute unified bounding box across chassis + wheels
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            fun scan(list: ArrayList<Float>) {
                var k = 0
                while (k < list.size) {
                    val x = list[k]; val y = list[k + 1]; val z = list[k + 2]
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                    if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
                    k += 8
                }
            }
            for (b in parsed.bodyBuckets) scan(b.verts)
            for (wb in parsed.wheelBuckets.values) for (b in wb) scan(b.verts)

            val cx = (minX + maxX) * 0.5f
            val cz = (minZ + maxZ) * 0.5f
            val rawSpan = max(abs(maxZ - minZ), abs(maxX - minX)).coerceAtLeast(1e-5f)
            val s = if (targetLength > 0f) targetLength / rawSpan else 1f

            // If model was exported wider along X than Z, rotate 90°? Usually glTF cars align along Z.
            val bodyParts = ArrayList<GlbSubMesh>()
            for (b in parsed.bodyBuckets) {
                if (b.verts.isEmpty()) continue
                val arr = b.verts.toFloatArray()
                var k = 0
                while (k < arr.size) {
                    arr[k] = (arr[k] - cx) * s
                    arr[k + 1] = (arr[k + 1] - minY) * s
                    arr[k + 2] = (arr[k + 2] - cz) * s
                    k += 8
                }
                bodyParts.add(
                    GlbSubMesh(
                        mesh = uploadInterleaved(arr),
                        baseColor = b.baseColor,
                        roughness = b.roughness,
                        metalness = b.metalness,
                        clearcoat = b.clearcoat,
                        emissive = b.emissive,
                        isPaintable = b.isPaintable,
                        isGlass = b.isGlass,
                        isTaillight = b.isTaillight,
                        isHeadlight = b.isHeadlight,
                    )
                )
            }

            val wheels = ArrayList<GlbWheelGroup>()
            for ((slot, buckets) in parsed.wheelBuckets) {
                if (buckets.isEmpty()) continue
                var wMinX = Float.MAX_VALUE; var wMaxX = -Float.MAX_VALUE
                var wMinY = Float.MAX_VALUE; var wMaxY = -Float.MAX_VALUE
                var wMinZ = Float.MAX_VALUE; var wMaxZ = -Float.MAX_VALUE
                for (b in buckets) {
                    var k = 0
                    while (k < b.verts.size) {
                        val x = (b.verts[k] - cx) * s
                        val y = (b.verts[k + 1] - minY) * s
                        val z = (b.verts[k + 2] - cz) * s
                        if (x < wMinX) wMinX = x; if (x > wMaxX) wMaxX = x
                        if (y < wMinY) wMinY = y; if (y > wMaxY) wMaxY = y
                        if (z < wMinZ) wMinZ = z; if (z > wMaxZ) wMaxZ = z
                        k += 8
                    }
                }
                val px = (wMinX + wMaxX) * 0.5f
                val py = (wMinY + wMaxY) * 0.5f
                val pz = (wMinZ + wMaxZ) * 0.5f

                val wheelParts = ArrayList<GlbSubMesh>()
                for (b in buckets) {
                    if (b.verts.isEmpty()) continue
                    val arr = b.verts.toFloatArray()
                    var k = 0
                    while (k < arr.size) {
                        arr[k] = (arr[k] - cx) * s - px
                        arr[k + 1] = (arr[k + 1] - minY) * s - py
                        arr[k + 2] = (arr[k + 2] - cz) * s - pz
                        k += 8
                    }
                    wheelParts.add(
                        GlbSubMesh(
                            mesh = uploadInterleaved(arr),
                            baseColor = b.baseColor,
                            roughness = b.roughness,
                            metalness = b.metalness,
                            clearcoat = b.clearcoat,
                            emissive = b.emissive,
                            isPaintable = false,
                            isGlass = false,
                            isTaillight = false,
                            isHeadlight = false,
                        )
                    )
                }
                wheels.add(
                    GlbWheelGroup(
                        parts = wheelParts,
                        pivotX = px,
                        pivotY = py,
                        pivotZ = pz,
                        isFront = slot.contains("f"),
                        side = if (slot.endsWith("l")) -1f else 1f,
                    )
                )
            }

            Log.i("GlbMeshLoader", "Loaded GLB vehicle '$assetPath': ${bodyParts.size} body materials, ${wheels.size} wheels")
            GlbVehicleAsset(bodyParts, wheels, (maxZ - minZ) * s)
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (e: Exception) {
            Log.e("GlbMeshLoader", "Failed to load GLB vehicle '$assetPath': ${e.message}")
            null
        }
    }

    private class ParsedGlb(
        val bodyBuckets: ArrayList<RawTriBucket>,
        val wheelBuckets: HashMap<String, ArrayList<RawTriBucket>>,
    )

    private fun shouldSkipNode(name: String): Boolean {
        val low = name.lowercase()
        return low.contains("collision") ||
            low.contains("collider") ||
            low.contains("lod1") ||
            low.contains("lod2") ||
            low.contains("lod3") ||
            low.contains("shadow_proxy") ||
            low.contains("bounds")
    }

    private fun wheelSlotOf(nodeName: String): String? {
        val low = nodeName.lowercase().replace("-", "_").replace(" ", "_")
        return when {
            low.contains("wheel_fl") || low.contains("front_left_wheel") -> "fl"
            low.contains("wheel_fr") || low.contains("front_right_wheel") -> "fr"
            low.contains("wheel_rl") || low.contains("rear_left_wheel") -> "rl"
            low.contains("wheel_rr") || low.contains("rear_right_wheel") -> "rr"
            else -> null
        }
    }

    private fun parseGlbScene(bytes: ByteArray, splitWheels: Boolean): ParsedGlb? {
        if (bytes.size < 20) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.int != 0x46546C67) return null // "glTF"
        if (buf.int != 2) return null
        buf.int

        var jsonStr: String? = null
        var binStart = 0
        var binLength = 0
        while (buf.remaining() >= 8) {
            val chunkLen = buf.int
            val chunkType = buf.int
            val pos = buf.position()
            if (pos + chunkLen > bytes.size) break
            when (chunkType) {
                0x4E4F534A -> jsonStr = String(bytes, pos, chunkLen, Charsets.UTF_8)
                0x004E4942 -> {
                    binStart = pos
                    binLength = chunkLen
                }
            }
            buf.position(pos + chunkLen)
        }
        val json = jsonStr ?: return null
        if (binLength <= 0) return null

        val root = JSONObject(json)
        val accessors = root.optJSONArray("accessors") ?: return null
        val bufferViews = root.optJSONArray("bufferViews") ?: return null
        val meshes = root.optJSONArray("meshes") ?: return null
        val materials = root.optJSONArray("materials")
        val nodes = root.optJSONArray("nodes")
        val scenes = root.optJSONArray("scenes")

        fun readFloats(accIdx: Int, components: Int): FloatArray? {
            if (accIdx < 0 || accIdx >= accessors.length()) return null
            val acc = accessors.getJSONObject(accIdx)
            val bvIdx = acc.optInt("bufferView", -1)
            if (bvIdx < 0 || bvIdx >= bufferViews.length()) return null
            val bv = bufferViews.getJSONObject(bvIdx)
            val count = acc.getInt("count")
            val stride = bv.optInt("byteStride", 0).let { if (it > 0) it else components * 4 }
            val baseOff = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val out = FloatArray(count * components)
            for (i in 0 until count) {
                val off = baseOff + i * stride
                if (off + components * 4 > bytes.size) return null
                for (c in 0 until components) out[i * components + c] = buf.getFloat(off + c * 4)
            }
            return out
        }

        fun readIndices(accIdx: Int, vertexCount: Int): IntArray {
            if (accIdx < 0 || accIdx >= accessors.length()) return IntArray(vertexCount) { it }
            val acc = accessors.getJSONObject(accIdx)
            val bvIdx = acc.optInt("bufferView", -1)
            if (bvIdx < 0 || bvIdx >= bufferViews.length()) return IntArray(vertexCount) { it }
            val bv = bufferViews.getJSONObject(bvIdx)
            val count = acc.getInt("count")
            val compType = acc.getInt("componentType")
            val baseOff = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val out = IntArray(count)
            for (i in 0 until count) {
                out[i] = when (compType) {
                    5121 -> bytes[baseOff + i].toInt() and 0xFF
                    5123 -> buf.getShort(baseOff + i * 2).toInt() and 0xFFFF
                    5125 -> buf.getInt(baseOff + i * 4)
                    else -> i
                }
            }
            return out
        }

        fun makeBucket(matIdx: Int): RawTriBucket {
            if (materials == null || matIdx < 0 || matIdx >= materials.length()) {
                return RawTriBucket(
                    baseColor = Rgb.linearFromHex(0x9E1B24),
                    roughness = 0.22f,
                    metalness = 0.65f,
                    clearcoat = 1.0f,
                    emissive = Rgb(0f, 0f, 0f),
                    isPaintable = true,
                    isGlass = false,
                    isTaillight = false,
                    isHeadlight = false,
                )
            }
            val mat = materials.getJSONObject(matIdx)
            val mName = mat.optString("name", "").lowercase()
            val pbr = mat.optJSONObject("pbrMetallicRoughness")
            val bcArr = pbr?.optJSONArray("baseColorFactor")
            val baseColor = if (bcArr != null && bcArr.length() >= 3) {
                Rgb(bcArr.getDouble(0).toFloat(), bcArr.getDouble(1).toFloat(), bcArr.getDouble(2).toFloat())
            } else {
                Rgb(0.75f, 0.75f, 0.78f)
            }
            val metal = pbr?.optDouble("metallicFactor", 0.45)?.toFloat()?.coerceIn(0f, 1f) ?: 0.45f
            val rough = pbr?.optDouble("roughnessFactor", 0.42)?.toFloat()?.coerceIn(0.04f, 1f) ?: 0.42f
            val emArr = mat.optJSONArray("emissiveFactor")
            val em = if (emArr != null && emArr.length() >= 3) {
                Rgb(emArr.getDouble(0).toFloat(), emArr.getDouble(1).toFloat(), emArr.getDouble(2).toFloat())
            } else {
                Rgb(0f, 0f, 0f)
            }
            val isGlass = mName.contains("glass") || mName.contains("window") || mName.contains("windshield") || mat.optString("alphaMode") == "BLEND"
            val isTail = mName.contains("tail") || mName.contains("brake_light") || (em.r > 0.35f && em.r > em.b * 2f)
            val isHead = mName.contains("headlight") || mName.contains("drl") || (em.r > 0.4f && em.g > 0.4f && em.b > 0.3f)
            val isPaint = mName.contains("paint") || mName.contains("body") || mName.contains("carpaint") || mName.contains("exterior")
            val cc = if (isPaint || isGlass) 1.0f else if (metal > 0.5f && rough < 0.35f) 0.5f else 0f
            return RawTriBucket(
                baseColor = if (isGlass) Rgb.linearFromHex(0x0B1322) else baseColor,
                roughness = if (isGlass) 0.04f else rough,
                metalness = if (isGlass) 0.94f else metal,
                clearcoat = cc,
                emissive = em,
                isPaintable = isPaint && !isGlass && !isTail && !isHead,
                isGlass = isGlass,
                isTaillight = isTail,
                isHeadlight = isHead,
            )
        }

        val bodyBuckets = ArrayList<RawTriBucket>()
        val wheelBuckets = HashMap<String, ArrayList<RawTriBucket>>()

        fun emitMesh(meshIdx: Int, worldMat: FloatArray, wheelSlot: String?) {
            if (meshIdx < 0 || meshIdx >= meshes.length()) return
            val targetList = if (wheelSlot != null) {
                wheelBuckets.getOrPut(wheelSlot) { ArrayList() }
            } else {
                bodyBuckets
            }
            val nm = FloatArray(9)
            nm[0] = worldMat[0]; nm[1] = worldMat[1]; nm[2] = worldMat[2]
            nm[3] = worldMat[4]; nm[4] = worldMat[5]; nm[5] = worldMat[6]
            nm[6] = worldMat[8]; nm[7] = worldMat[9]; nm[8] = worldMat[10]

            val prims = meshes.getJSONObject(meshIdx).optJSONArray("primitives") ?: return
            for (pi in 0 until prims.length()) {
                val prim = prims.getJSONObject(pi)
                val attrs = prim.optJSONObject("attributes") ?: continue
                val posAcc = attrs.optInt("POSITION", -1)
                if (posAcc < 0) continue
                val posData = readFloats(posAcc, 3) ?: continue
                val vCount = posData.size / 3
                val normData = if (attrs.has("NORMAL")) readFloats(attrs.getInt("NORMAL"), 3) else null
                val uvData = if (attrs.has("TEXCOORD_0")) readFloats(attrs.getInt("TEXCOORD_0"), 2) else null
                val indices = readIndices(prim.optInt("indices", -1), vCount)

                val bucket = makeBucket(prim.optInt("material", -1))
                targetList.add(bucket)

                val p = FloatArray(4)
                val tp = FloatArray(4)
                var i = 0
                while (i + 2 < indices.size) {
                    val ia = indices[i]; val ib = indices[i + 1]; val ic = indices[i + 2]
                    i += 3
                    if (ia >= vCount || ib >= vCount || ic >= vCount) continue

                    val ax = posData[ia * 3]; val ay = posData[ia * 3 + 1]; val az = posData[ia * 3 + 2]
                    val bx = posData[ib * 3]; val by = posData[ib * 3 + 1]; val bz = posData[ib * 3 + 2]
                    val cx = posData[ic * 3]; val cy = posData[ic * 3 + 1]; val cz = posData[ic * 3 + 2]
                    val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
                    val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
                    var fnx = e1y * e2z - e1z * e2y
                    var fny = e1z * e2x - e1x * e2z
                    var fnz = e1x * e2y - e1y * e2x
                    val fl = sqrt(fnx * fnx + fny * fny + fnz * fnz).coerceAtLeast(1e-6f)
                    fnx /= fl; fny /= fl; fnz /= fl

                    for (idx in intArrayOf(ia, ib, ic)) {
                        p[0] = posData[idx * 3]; p[1] = posData[idx * 3 + 1]; p[2] = posData[idx * 3 + 2]; p[3] = 1f
                        Matrix.multiplyMV(tp, 0, worldMat, 0, p, 0)
                        bucket.verts.add(tp[0]); bucket.verts.add(tp[1]); bucket.verts.add(tp[2])

                        val nx = if (normData != null && idx * 3 + 2 < normData.size) normData[idx * 3] else fnx
                        val ny = if (normData != null && idx * 3 + 2 < normData.size) normData[idx * 3 + 1] else fny
                        val nz = if (normData != null && idx * 3 + 2 < normData.size) normData[idx * 3 + 2] else fnz
                        var tnx = nm[0] * nx + nm[3] * ny + nm[6] * nz
                        var tny = nm[1] * nx + nm[4] * ny + nm[7] * nz
                        var tnz = nm[2] * nx + nm[5] * ny + nm[8] * nz
                        val nl = sqrt(tnx * tnx + tny * tny + tnz * tnz).coerceAtLeast(1e-6f)
                        tnx /= nl; tny /= nl; tnz /= nl
                        bucket.verts.add(tnx); bucket.verts.add(tny); bucket.verts.add(tnz)

                        if (uvData != null && idx * 2 + 1 < uvData.size) {
                            bucket.verts.add(uvData[idx * 2]); bucket.verts.add(uvData[idx * 2 + 1])
                        } else {
                            bucket.verts.add(0f); bucket.verts.add(0f)
                        }
                    }
                }
            }
        }

        fun nodeLocalMatrix(node: JSONObject): FloatArray {
            val m = FloatArray(16)
            if (node.has("matrix")) {
                val arr = node.getJSONArray("matrix")
                for (k in 0 until 16) m[k] = arr.getDouble(k).toFloat()
                return m
            }
            Matrix.setIdentityM(m, 0)
            node.optJSONArray("translation")?.let { t ->
                Matrix.translateM(m, 0, t.getDouble(0).toFloat(), t.getDouble(1).toFloat(), t.getDouble(2).toFloat())
            }
            node.optJSONArray("rotation")?.let { q ->
                val rm = quatToMatrix(
                    q.getDouble(0).toFloat(),
                    q.getDouble(1).toFloat(),
                    q.getDouble(2).toFloat(),
                    q.getDouble(3).toFloat(),
                )
                val out = FloatArray(16)
                Matrix.multiplyMM(out, 0, m, 0, rm, 0)
                System.arraycopy(out, 0, m, 0, 16)
            }
            node.optJSONArray("scale")?.let { sc ->
                Matrix.scaleM(m, 0, sc.getDouble(0).toFloat(), sc.getDouble(1).toFloat(), sc.getDouble(2).toFloat())
            }
            return m
        }

        fun visitNode(nodeIdx: Int, parentMat: FloatArray, activeWheelSlot: String?) {
            if (nodes == null || nodeIdx < 0 || nodeIdx >= nodes.length()) return
            val node = nodes.getJSONObject(nodeIdx)
            val name = node.optString("name", "")
            if (shouldSkipNode(name)) return

            val local = nodeLocalMatrix(node)
            val world = FloatArray(16)
            Matrix.multiplyMM(world, 0, parentMat, 0, local, 0)

            val slot = activeWheelSlot ?: if (splitWheels) wheelSlotOf(name) else null
            if (node.has("mesh")) {
                emitMesh(node.getInt("mesh"), world, slot)
            }
            node.optJSONArray("children")?.let { ch ->
                for (i in 0 until ch.length()) visitNode(ch.getInt(i), world, slot)
            }
        }

        val identity = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
        if (nodes != null && scenes != null && scenes.length() > 0) {
            val sceneIdx = root.optInt("scene", 0).coerceIn(0, scenes.length() - 1)
            val rootNodes: JSONArray? = scenes.getJSONObject(sceneIdx).optJSONArray("nodes")
            if (rootNodes != null) {
                for (i in 0 until rootNodes.length()) visitNode(rootNodes.getInt(i), identity, null)
            }
        } else {
            for (mi in 0 until meshes.length()) emitMesh(mi, identity, null)
        }

        return ParsedGlb(bodyBuckets, wheelBuckets)
    }

    private fun quatToMatrix(x: Float, y: Float, z: Float, w: Float): FloatArray {
        val m = FloatArray(16)
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        m[0] = 1f - 2f * (yy + zz); m[4] = 2f * (xy - wz); m[8] = 2f * (xz + wy); m[12] = 0f
        m[1] = 2f * (xy + wz); m[5] = 1f - 2f * (xx + zz); m[9] = 2f * (yz - wx); m[13] = 0f
        m[2] = 2f * (xz - wy); m[6] = 2f * (yz + wx); m[10] = 1f - 2f * (xx + yy); m[14] = 0f
        m[3] = 0f; m[7] = 0f; m[11] = 0f; m[15] = 1f
        return m
    }

    private fun normalizeFlatData(data: FloatArray, targetLength: Float, groundAtYZero: Boolean) {
        if (targetLength <= 0f && !groundAtYZero) return
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var k = 0
        while (k < data.size) {
            val x = data[k]; val y = data[k + 1]; val z = data[k + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            k += 8
        }
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val span = max(abs(maxX - minX), max(abs(maxY - minY), abs(maxZ - minZ))).coerceAtLeast(1e-5f)
        val s = if (targetLength > 0f) targetLength / span else 1f
        k = 0
        while (k < data.size) {
            data[k] = (data[k] - cx) * s
            data[k + 1] = (if (groundAtYZero) data[k + 1] - minY else data[k + 1]) * s
            data[k + 2] = (data[k + 2] - cz) * s
            k += 8
        }
    }

    private fun uploadInterleaved(data: FloatArray): GpuMesh {
        val vCount = data.size / 8
        val vaoIds = IntArray(1)
        val vboIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        GLES30.glGenBuffers(1, vboIds, 0)
        val fbuf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fbuf.put(data).position(0)
        GLES30.glBindVertexArray(vaoIds[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboIds[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fbuf, GLES30.GL_STATIC_DRAW)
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
