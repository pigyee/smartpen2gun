package com.pig810.smartpen2gun.gl

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** 颜色：RGB(0..255) + 高光强度(0..1)。顶点里以 rgba 存储。 */
class Col private constructor(val r: Float, val g: Float, val b: Float, val spec: Float) {
    companion object {
        operator fun invoke(r: Int, g: Int, b: Int, spec: Float = 0.25f) =
            Col(r / 255f, g / 255f, b / 255f, spec)
    }
}

/** 常用材质色 */
object C {
    val STEEL = Col(62, 65, 72, 0.7f)            // 烤蓝钢
    val STEEL_BLACK = Col(46, 48, 54, 0.65f)     // 发蓝处理
    val STEEL_BRIGHT = Col(158, 163, 170, 0.95f) // 不锈钢
    val STEEL_MAG = Col(78, 62, 50, 0.5f)        // 弹匣钢（偏褐）
    val POLYMER = Col(60, 61, 66, 0.15f)         // 黑色工程塑料
    val RUBBER = Col(38, 38, 40, 0.05f)          // 橡胶
    val WOOD = Col(128, 76, 38, 0.3f)            // 胡桃木
    val WOOD_DARK = Col(84, 48, 24, 0.25f)
    val WOOD_RED = Col(146, 66, 30, 0.3f)        // AK 的红棕色木头
    val OLIVE = Col(78, 86, 58, 0.2f)            // AWM 的橄榄绿枪托
    val BRASS = Col(205, 165, 75, 0.85f)         // 黄铜弹壳
    val HULL_RED = Col(172, 32, 30, 0.35f)       // 红色霰弹壳
    val DARK = Col(8, 8, 9, 0f)                  // 孔洞/膛口
    val LENS = Col(30, 64, 120, 1f)              // 镜片
}

/** 三角形网格。顶点布局：pos(3) normal(3) color(4)，坐标单位是模型里的厘米。 */
class Mesh internal constructor(val data: FloatArray) {
    val count = data.size / FLOATS_PER_VERTEX
    private var vbo = 0

    /** 把数据传到 GPU（已有缓冲会被覆盖） */
    fun upload() {
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data)
        buf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    /** EGL 上下文丢失后调用：旧的 VBO 名字已经失效 */
    fun forgetGpu() {
        vbo = 0
    }

    /** 绑定缓冲并设置好顶点属性（需要 mesh 程序已 in use） */
    fun bind(prog: Program) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        val stride = FLOATS_PER_VERTEX * 4
        val p = prog.a("aPos")
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glVertexAttribPointer(p, 3, GLES20.GL_FLOAT, false, stride, 0)
        val n = prog.a("aNormal")
        GLES20.glEnableVertexAttribArray(n)
        GLES20.glVertexAttribPointer(n, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)
        val c = prog.a("aColor")
        GLES20.glEnableVertexAttribArray(c)
        GLES20.glVertexAttribPointer(c, 4, GLES20.GL_FLOAT, false, stride, 6 * 4)
    }

    fun draw() {
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
    }

    companion object {
        const val FLOATS_PER_VERTEX = 10
    }
}

/**
 * 往一个部件里追加几何体。坐标是模型坐标（厘米）：
 * +X 朝枪口，+Y 朝上，+Z 是枪的右侧（也是默认朝向摄像机的那一侧）。
 * push/pop 配合 translate/rotate 可以在局部坐标系里摆放零件。
 */
class PartBuilder {
    private var v = FloatArray(4096)
    private var n = 0
    private val m = Mat()
    private val stack = ArrayList<Mat>()
    private val pa = FloatArray(3)
    private val pb = FloatArray(3)
    private val pc = FloatArray(3)
    private val pd = FloatArray(3)
    private val pn = FloatArray(3)

    var minX = Float.MAX_VALUE
        private set
    var maxX = -Float.MAX_VALUE
        private set
    var minY = Float.MAX_VALUE
        private set
    var maxY = -Float.MAX_VALUE
        private set
    var minZ = Float.MAX_VALUE
        private set
    var maxZ = -Float.MAX_VALUE
        private set

    fun push() {
        stack.add(Mat().set(m))
    }

    fun pop() {
        m.set(stack.removeAt(stack.size - 1))
    }

    fun translate(x: Float, y: Float, z: Float) = m.translate(x, y, z)

    fun rotateX(deg: Float) = m.rotateX(deg)
    fun rotateY(deg: Float) = m.rotateY(deg)
    fun rotateZ(deg: Float) = m.rotateZ(deg)

    /** 轴对齐长方体（min / max 坐标） */
    fun box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, c: Col) =
        prismX(x0, x1, y0, y1, z0, z1, y0, y1, z0, z1, c)

    /**
     * 沿 X 的棱柱：x0 端截面是 y0a..y1a × 半宽 za（左右对称），x1 端截面是 y0b..y1b × 半宽 zb。
     * 两端一样时就是长方体；两端不同时可以得到斜枪托、锥形护木之类。
     */
    fun beamX(
        x0: Float, x1: Float,
        y0a: Float, y1a: Float, za: Float,
        y0b: Float, y1b: Float, zb: Float,
        c: Col,
    ) = prismX(x0, x1, y0a, y1a, -za, za, y0b, y1b, -zb, zb, c)

    /** 两端截面各不相同的六面体（枪身零件的基本形状） */
    private fun prismX(
        x0: Float, x1: Float,
        y0a: Float, y1a: Float, z0a: Float, z1a: Float,
        y0b: Float, y1b: Float, z0b: Float, z1b: Float,
        c: Col,
    ) {
        // 每个面从外面看都是逆时针，法线由顶点算出
        quad(x1, y0b, z0b, x1, y1b, z0b, x1, y1b, z1b, x1, y0b, z1b, c)          // +X
        quad(x0, y0a, z0a, x0, y0a, z1a, x0, y1a, z1a, x0, y1a, z0a, c)          // -X
        quad(x0, y1a, z0a, x0, y1a, z1a, x1, y1b, z1b, x1, y1b, z0b, c)          // +Y
        quad(x0, y0a, z0a, x1, y0b, z0b, x1, y0b, z1b, x0, y0a, z1a, c)          // -Y
        quad(x0, y0a, z1a, x1, y0b, z1b, x1, y1b, z1b, x0, y1a, z1a, c)          // +Z
        quad(x0, y0a, z0a, x0, y1a, z0a, x1, y1b, z0b, x1, y0b, z0b, c)          // -Z
    }

    /** 沿 X 轴的正 n 边柱体（侧面 + 两端盖） */
    fun cylX(x0: Float, x1: Float, cy: Float, cz: Float, r: Float, sides: Int, c: Col) {
        ring(sides, cy, cz, r)
        for (i in 0 until sides) {
            val y0 = ry[i]
            val z0 = rz[i]
            val y1 = ry[i + 1]
            val z1 = rz[i + 1]
            quad(x0, y0, z0, x0, y1, z1, x1, y1, z1, x1, y0, z0, c)
        }
        for (i in 0 until sides) {
            tri(x1, cy, cz, x1, ry[i], rz[i], x1, ry[i + 1], rz[i + 1], c)       // +X 盖
            tri(x0, cy, cz, x0, ry[i + 1], rz[i + 1], x0, ry[i], rz[i], c)       // -X 盖
        }
    }

    /** 沿 X 轴的圆管（外侧面 + 内侧面 + 两端环面） */
    fun tubeX(x0: Float, x1: Float, cy: Float, cz: Float, rOut: Float, rIn: Float, sides: Int, c: Col) {
        ring(sides, cy, cz, rOut)
        val yo = ry.copyOf()
        val zo = rz.copyOf()
        ring(sides, cy, cz, rIn)
        for (i in 0 until sides) {
            val j = i + 1
            quad(x0, yo[i], zo[i], x0, yo[j], zo[j], x1, yo[j], zo[j], x1, yo[i], zo[i], c)      // 外侧
            quad(x0, ry[j], rz[j], x0, ry[i], rz[i], x1, ry[i], rz[i], x1, ry[j], rz[j], c)      // 内侧
            quad(x1, yo[i], zo[i], x1, yo[j], zo[j], x1, ry[j], rz[j], x1, ry[i], rz[i], c)      // +X 环
            quad(x0, yo[i], zo[i], x0, ry[i], rz[i], x0, ry[j], rz[j], x0, yo[j], zo[j], c)      // -X 环
        }
    }

    private val ry = FloatArray(40)
    private val rz = FloatArray(40)

    private fun ring(sides: Int, cy: Float, cz: Float, r: Float) {
        for (i in 0..sides) {
            val a = 2.0 * Math.PI * i / sides
            ry[i] = cy + (r * Math.cos(a)).toFloat()
            rz[i] = cz + (r * Math.sin(a)).toFloat()
        }
    }

    private fun quad(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        dx: Float, dy: Float, dz: Float,
        c: Col,
    ) {
        m.point(ax, ay, az, pa)
        m.point(bx, by, bz, pb)
        m.point(cx, cy, cz, pc)
        m.point(dx, dy, dz, pd)
        // 法线在局部坐标里用叉积算，再只用矩阵的旋转部分变换
        val ux = bx - ax
        val uy = by - ay
        val uz = bz - az
        val vx = cx - ax
        val vy = cy - ay
        val vz = cz - az
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 0f) {
            nx /= len
            ny /= len
            nz /= len
        }
        m.dir(nx, ny, nz, pn)
        tri(pa, pb, pc, c)
        tri(pa, pc, pd, c)
    }

    /** 三角形：法线同样由叉积算出（柱体端盖用） */
    private fun tri(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        c: Col,
    ) {
        quad(ax, ay, az, bx, by, bz, cx, cy, cz, ax, ay, az, c)
    }

    private fun tri(p0: FloatArray, p1: FloatArray, p2: FloatArray, c: Col) {
        ensure(n + 30)
        vertex(p0, c)
        vertex(p1, c)
        vertex(p2, c)
    }

    private fun vertex(p: FloatArray, c: Col) {
        if (p[0] < minX) minX = p[0]
        if (p[0] > maxX) maxX = p[0]
        if (p[1] < minY) minY = p[1]
        if (p[1] > maxY) maxY = p[1]
        if (p[2] < minZ) minZ = p[2]
        if (p[2] > maxZ) maxZ = p[2]
        v[n++] = p[0]
        v[n++] = p[1]
        v[n++] = p[2]
        v[n++] = pn[0]
        v[n++] = pn[1]
        v[n++] = pn[2]
        v[n++] = c.r
        v[n++] = c.g
        v[n++] = c.b
        v[n++] = c.spec
    }

    private fun ensure(need: Int) {
        if (need > v.size) {
            var size = v.size
            while (size < need) size *= 2
            v = v.copyOf(size)
        }
    }

    fun toMesh(): Mesh {
        ensure(n)
        return Mesh(v.copyOf(n))
    }
}

/** 一把枪 = 若干可独立运动的部件（枪身、套筒、弹匣……） */
class GunModel(
    val parts: List<Pair<String, Mesh>>,
    val minX: Float, val maxX: Float, val minY: Float, val maxY: Float, val minZ: Float, val maxZ: Float,
    /** 枪口位置（模型坐标，厘米） */
    val muzzle: FloatArray,
    /** 抛壳口位置 */
    val eject: FloatArray,
    /** 各运动部件的旋转/移动基准点 */
    val pivots: Map<String, FloatArray>,
)

class ModelBuilder {
    private val parts = LinkedHashMap<String, PartBuilder>()
    private var muzzle = FloatArray(3)
    private var eject = FloatArray(3)
    private val pivots = HashMap<String, FloatArray>()

    fun part(name: String, block: PartBuilder.() -> Unit) {
        val b = PartBuilder()
        b.block()
        parts[name] = b
    }

    fun muzzle(x: Float, y: Float, z: Float) {
        muzzle = floatArrayOf(x, y, z)
    }

    fun eject(x: Float, y: Float, z: Float) {
        eject = floatArrayOf(x, y, z)
    }

    fun pivot(name: String, x: Float, y: Float, z: Float) {
        pivots[name] = floatArrayOf(x, y, z)
    }

    fun build(): GunModel {
        val list = ArrayList<Pair<String, Mesh>>(parts.size)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        for ((name, b) in parts) {
            list.add(name to b.toMesh())
            minX = minOf(minX, b.minX)
            maxX = maxOf(maxX, b.maxX)
            minY = minOf(minY, b.minY)
            maxY = maxOf(maxY, b.maxY)
            minZ = minOf(minZ, b.minZ)
            maxZ = maxOf(maxZ, b.maxZ)
        }
        return GunModel(list, minX, maxX, minY, maxY, minZ, maxZ, muzzle, eject, pivots)
    }
}
