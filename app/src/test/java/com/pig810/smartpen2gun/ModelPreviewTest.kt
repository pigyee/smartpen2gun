package com.pig810.smartpen2gun

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 不开模拟器时检查枪模的手段：用纯 Kotlin 的软件光栅，把 Models.kt 真实生成的网格按 App 里的
 * 相机和取景画成 PNG。每把枪一张 2×3 的拼图，yaw 依次是 32° / 0° / 90° / 150° / 200° / 300°，
 * 输出到 app/build/reports/models/。
 */
class ModelPreviewTest {

    private class View(val w: Int, val h: Int) {
        val rgb = IntArray(w * h)
        val z = FloatArray(w * h) { Float.POSITIVE_INFINITY }
        val vp = FloatArray(16)

        init {
            val view = FloatArray(16)
            val proj = FloatArray(16)
            android.opengl.Matrix.setLookAtM(view, 0, 0f, 2.4f, 8.4f, 0f, 0.3f, 0f, 0f, 1f, 0f)
            android.opengl.Matrix.perspectiveM(proj, 0, 32f, w.toFloat() / h, 0.1f, 80f)
            android.opengl.Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
            // 背景渐变
            for (y in 0 until h) {
                val t = y.toFloat() / h
                val r = ((0.032f + (0.105f - 0.032f) * (1 - t)) * 255).toInt()
                val g = ((0.040f + (0.135f - 0.040f) * (1 - t)) * 255).toInt()
                val b = ((0.064f + (0.195f - 0.064f) * (1 - t)) * 255).toInt()
                val c = (r shl 16) or (g shl 8) or b
                for (x in 0 until w) rgb[y * w + x] = c
            }
        }

        fun tri(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, color: Int) {
            val x0 = max(0, floor(min(min(ax, bx), cx)).toInt())
            val x1 = min(w - 1, ceil(max(max(ax, bx), cx)).toInt())
            val y0 = max(0, floor(min(min(ay, by), cy)).toInt())
            val y1 = min(h - 1, ceil(max(max(ay, by), cy)).toInt())
            if (x0 > x1 || y0 > y1) return
            val area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
            if (abs(area) < 1e-6f) return
            for (y in y0..y1) {
                val py = y + 0.5f
                val row = y * w
                for (x in x0..x1) {
                    val px = x + 0.5f
                    val w0 = ((bx - px) * (cy - py) - (by - py) * (cx - px)) / area
                    val w1 = ((cx - px) * (ay - py) - (cy - py) * (ax - px)) / area
                    val w2 = 1f - w0 - w1
                    if (w0 < 0f || w1 < 0f || w2 < 0f) continue
                    val depth = w0 * az + w1 * bz + w2 * cz
                    val i = row + x
                    if (depth < z[i]) {
                        z[i] = depth
                        rgb[i] = color
                    }
                }
            }
        }
    }

    private fun norm(v: FloatArray) {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        v[0] /= l
        v[1] /= l
        v[2] /= l
    }

    private fun drawGun(view: View, weapon: Weapon, yawDeg: Float) {
        val m = weapon.model
        val len = m.maxX - m.minX
        val scale = min(6.2f / len, 2.6f / (m.maxY - m.minY))
        val pivotX = (m.minX + m.maxX) / 2
        val pivotY = (m.minY + m.maxY) / 2
        val model = FloatArray(16)
        android.opengl.Matrix.setIdentityM(model, 0)
        android.opengl.Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
        android.opengl.Matrix.scaleM(model, 0, scale, scale, scale)
        android.opengl.Matrix.translateM(model, 0, -pivotX, -pivotY, 0f)
        val mvp = FloatArray(16)
        android.opengl.Matrix.multiplyMM(mvp, 0, view.vp, 0, model, 0)

        val light = floatArrayOf(0.42f, 0.78f, 0.46f)
        norm(light)
        val p = FloatArray(9)
        val c = FloatArray(12)
        for ((name, mesh) in m.parts) {
            if (name == "shell") continue            // 装填时才出现的霰弹，平时不画
            val d = mesh.data
            var i = 0
            while (i < d.size) {
                val base = i
                for (k in 0 until 3) {
                    val o = base + k * 10
                    // 世界坐标（用来算法线和着色）
                    p[k * 3] = model[0] * d[o] + model[4] * d[o + 1] + model[8] * d[o + 2] + model[12]
                    p[k * 3 + 1] = model[1] * d[o] + model[5] * d[o + 1] + model[9] * d[o + 2] + model[13]
                    p[k * 3 + 2] = model[2] * d[o] + model[6] * d[o + 1] + model[10] * d[o + 2] + model[14]
                    // 裁剪坐标
                    for (j in 0 until 4) c[k * 4 + j] = mvp[j] * d[o] + mvp[4 + j] * d[o + 1] + mvp[8 + j] * d[o + 2] + mvp[12 + j]
                }
                i += 30
                if (c[3] <= 0.01f || c[7] <= 0.01f || c[11] <= 0.01f) continue

                // 法线 = 两条边的叉积（世界空间）
                val ux = p[3] - p[0]
                val uy = p[4] - p[1]
                val uz = p[5] - p[2]
                val vx = p[6] - p[0]
                val vy = p[7] - p[1]
                val vz = p[8] - p[2]
                val n = floatArrayOf(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx)
                norm(n)
                val diff = max(0f, n[0] * light[0] + n[1] * light[1] + n[2] * light[2])
                val fill = max(0f, n[0] * -0.5f + n[1] * -0.2f + n[2] * -0.8f) * 0.29f
                val toCam = floatArrayOf(0f - p[0], 2.4f - p[1], 8.4f - p[2]); norm(toCam)
                val rim = (1f - max(0f, n[0] * toCam[0] + n[1] * toCam[1] + n[2] * toCam[2])).let { it * it * it } * 0.30f
                val k = 0.22f + diff * 0.95f + fill
                val r = min(1f, d[base + 6] * k + 0.30f * rim)
                val g = min(1f, d[base + 7] * k + 0.42f * rim)
                val b = min(1f, d[base + 8] * k + 0.65f * rim)
                val color = ((r * 255).toInt() shl 16) or ((g * 255).toInt() shl 8) or (b * 255).toInt()

                val w = view.w
                val h = view.h
                view.tri(
                    (c[0] / c[3] + 1f) * 0.5f * w, (1f - (c[1] / c[3] + 1f) * 0.5f) * h, c[3],
                    (c[4] / c[7] + 1f) * 0.5f * w, (1f - (c[5] / c[7] + 1f) * 0.5f) * h, c[7],
                    (c[8] / c[11] + 1f) * 0.5f * w, (1f - (c[9] / c[11] + 1f) * 0.5f) * h, c[11],
                    color,
                )
            }
        }
    }

    @Test
    fun modelsAreSaneAndRenderToPng() {
        val outDir = File("build/reports/models").apply { mkdirs() }
        val yaws = floatArrayOf(32f, 0f, 90f, 150f, 200f, 300f)
        val tw = 480
        val th = 270
        val sw = tw * 3
        for ((index, weapon) in Weapons.ALL.withIndex()) {
            val m = weapon.model
            // ---- 几何合理性 ----
            val len = m.maxX - m.minX
            val height = m.maxY - m.minY
            assertTrue("${weapon.id} 长度不合理: $len", len > 18f && len < 130f)
            assertTrue("${weapon.id} 高度不合理: $height", height > 8f && height < 32f)
            assertTrue("${weapon.id} 厚度不合理: ${m.maxZ - m.minZ}", m.maxZ - m.minZ > 1.5f && m.maxZ - m.minZ < 8f)
            assertTrue("${weapon.id} 枪口不在前端", m.muzzle[0] > m.maxX - 1.5f)
            assertTrue("${weapon.id} 没有部件", m.parts.isNotEmpty())
            var triangles = 0
            for ((_, mesh) in m.parts) {
                assertTrue(mesh.count >= 24)
                triangles += mesh.count / 3
                for (v in mesh.data) assertFalse("${weapon.id} 顶点里有 NaN/Inf", v.isNaN() || v.isInfinite())
            }
            println("${weapon.id}: parts=${m.parts.size} triangles=$triangles len=${"%.1f".format(len)}cm height=${"%.1f".format(height)}cm")

            // ---- 拼图 ----
            val sheet = IntArray(sw * th * 2)
            for ((k, yaw) in yaws.withIndex()) {
                val v = View(tw, th)
                drawGun(v, weapon, yaw)
                val ox = (k % 3) * tw
                val oy = (k / 3) * th
                for (y in 0 until th) System.arraycopy(v.rgb, y * tw, sheet, (oy + y) * sw + ox, tw)
            }
            val file = File(outDir, "${index}_${weapon.kind.name.lowercase()}.png")
            writePng(file, sw, th * 2, sheet)
            println("wrote ${file.absolutePath}")
        }
    }

    /** 最小 PNG 编码器：8 位 RGB，无过滤行，zlib 压缩 */
    private fun writePng(file: File, w: Int, h: Int, rgb: IntArray) {
        val raw = ByteArray((w * 3 + 1) * h)
        var p = 0
        for (y in 0 until h) {
            raw[p++] = 0                                   // filter: none
            for (x in 0 until w) {
                val c = rgb[y * w + x]
                raw[p++] = (c shr 16).toByte()
                raw[p++] = (c shr 8).toByte()
                raw[p++] = c.toByte()
            }
        }
        val deflater = Deflater(9)
        deflater.setInput(raw)
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            compressed.write(buf, 0, n)
        }
        deflater.end()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.toByte(), 'N'.toByte(), 'G'.toByte(), 13, 10, 26, 10))
        val ihdr = ByteArray(13)
        putInt(ihdr, 0, w)
        putInt(ihdr, 4, h)
        ihdr[8] = 8                                       // bit depth
        ihdr[9] = 2                                       // color type: truecolor
        chunk(out, "IHDR", ihdr)
        chunk(out, "IDAT", compressed.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        file.writeBytes(out.toByteArray())
    }

    private fun putInt(a: ByteArray, o: Int, v: Int) {
        a[o] = (v ushr 24).toByte()
        a[o + 1] = (v ushr 16).toByte()
        a[o + 2] = (v ushr 8).toByte()
        a[o + 3] = v.toByte()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val len = ByteArray(4)
        putInt(len, 0, data.size)
        val tb = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(tb)
        crc.update(data)
        val cb = ByteArray(4)
        putInt(cb, 0, crc.value.toInt())
        out.write(len)
        out.write(tb)
        out.write(data)
        out.write(cb)
    }
}
