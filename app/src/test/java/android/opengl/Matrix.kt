package android.opengl

/**
 * 仅用于 JVM 单元测试的 Matrix 实现。
 * 正式代码跑在 Android 上用的是系统框架的同名类；单元测试里框架方法都是空桩，
 * 放一个同名类在测试源码里就能让模型构建代码在电脑上也算出真实坐标。
 * 列主序，语义与 android.opengl.Matrix 一致。
 */
object Matrix {
    @JvmStatic
    fun setIdentityM(m: FloatArray, offset: Int) {
        for (i in 0 until 16) m[offset + i] = 0f
        m[offset] = 1f
        m[offset + 5] = 1f
        m[offset + 10] = 1f
        m[offset + 15] = 1f
    }

    @JvmStatic
    fun multiplyMM(result: FloatArray, resultOffset: Int, lhs: FloatArray, lhsOffset: Int, rhs: FloatArray, rhsOffset: Int) {
        val t = FloatArray(16)
        for (i in 0 until 4) {
            for (j in 0 until 4) {
                var s = 0f
                for (k in 0 until 4) s += lhs[lhsOffset + k * 4 + j] * rhs[rhsOffset + i * 4 + k]
                t[i * 4 + j] = s
            }
        }
        System.arraycopy(t, 0, result, resultOffset, 16)
    }

    @JvmStatic
    fun multiplyMV(result: FloatArray, resultOffset: Int, matrix: FloatArray, matrixOffset: Int, vector: FloatArray, vecOffset: Int) {
        for (j in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += matrix[matrixOffset + k * 4 + j] * vector[vecOffset + k]
            result[resultOffset + j] = s
        }
    }

    @JvmStatic
    fun translateM(m: FloatArray, offset: Int, x: Float, y: Float, z: Float) {
        for (i in 0..3) m[offset + 12 + i] += m[offset + i] * x + m[offset + 4 + i] * y + m[offset + 8 + i] * z
    }

    @JvmStatic
    fun scaleM(m: FloatArray, offset: Int, x: Float, y: Float, z: Float) {
        for (i in 0..3) {
            m[offset + i] *= x
            m[offset + 4 + i] *= y
            m[offset + 8 + i] *= z
        }
    }

    @JvmStatic
    fun rotateM(m: FloatArray, offset: Int, a: Float, x: Float, y: Float, z: Float) {
        val r = FloatArray(16)
        setRotateM(r, 0, a, x, y, z)
        multiplyMM(m, offset, m, offset, r, 0)
    }

    @JvmStatic
    fun setRotateM(m: FloatArray, offset: Int, a: Float, x: Float, y: Float, z: Float) {
        m[offset + 3] = 0f
        m[offset + 7] = 0f
        m[offset + 11] = 0f
        m[offset + 12] = 0f
        m[offset + 13] = 0f
        m[offset + 14] = 0f
        m[offset + 15] = 1f
        var nx = x
        var ny = y
        var nz = z
        val len = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
        if (len > 1e-6f) {
            nx /= len
            ny /= len
            nz /= len
        } else {
            setIdentityM(m, offset)
            return
        }
        val s = Math.sin(Math.toRadians(a.toDouble())).toFloat()
        val c = Math.cos(Math.toRadians(a.toDouble())).toFloat()
        val t = 1f - c
        m[offset + 0] = nx * nx * t + c
        m[offset + 1] = nx * ny * t + nz * s
        m[offset + 2] = nx * nz * t - ny * s
        m[offset + 4] = ny * nx * t - nz * s
        m[offset + 5] = ny * ny * t + c
        m[offset + 6] = ny * nz * t + nx * s
        m[offset + 8] = nz * nx * t + ny * s
        m[offset + 9] = nz * ny * t - nx * s
        m[offset + 10] = nz * nz * t + c
    }

    @JvmStatic
    fun perspectiveM(m: FloatArray, offset: Int, fovy: Float, aspect: Float, zNear: Float, zFar: Float) {
        val f = (1.0 / Math.tan(Math.toRadians(fovy / 2.0))).toFloat()
        m[offset + 0] = f / aspect
        m[offset + 1] = 0f
        m[offset + 2] = 0f
        m[offset + 3] = 0f
        m[offset + 4] = 0f
        m[offset + 5] = f
        m[offset + 6] = 0f
        m[offset + 7] = 0f
        m[offset + 8] = 0f
        m[offset + 9] = 0f
        m[offset + 10] = (zFar + zNear) / (zNear - zFar)
        m[offset + 11] = -1f
        m[offset + 12] = 0f
        m[offset + 13] = 0f
        m[offset + 14] = 2f * zFar * zNear / (zNear - zFar)
        m[offset + 15] = 0f
    }

    @JvmStatic
    fun setLookAtM(
        m: FloatArray, offset: Int,
        eyeX: Float, eyeY: Float, eyeZ: Float,
        centerX: Float, centerY: Float, centerZ: Float,
        upX: Float, upY: Float, upZ: Float,
    ) {
        var fx = centerX - eyeX
        var fy = centerY - eyeY
        var fz = centerZ - eyeZ
        var l = Math.sqrt((fx * fx + fy * fy + fz * fz).toDouble()).toFloat()
        fx /= l
        fy /= l
        fz /= l
        var sx = fy * upZ - fz * upY
        var sy = fz * upX - fx * upZ
        var sz = fx * upY - fy * upX
        l = Math.sqrt((sx * sx + sy * sy + sz * sz).toDouble()).toFloat()
        sx /= l
        sy /= l
        sz /= l
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx
        m[offset + 0] = sx
        m[offset + 1] = ux
        m[offset + 2] = -fx
        m[offset + 3] = 0f
        m[offset + 4] = sy
        m[offset + 5] = uy
        m[offset + 6] = -fy
        m[offset + 7] = 0f
        m[offset + 8] = sz
        m[offset + 9] = uz
        m[offset + 10] = -fz
        m[offset + 11] = 0f
        m[offset + 12] = -(sx * eyeX + sy * eyeY + sz * eyeZ)
        m[offset + 13] = -(ux * eyeX + uy * eyeY + uz * eyeZ)
        m[offset + 14] = fx * eyeX + fy * eyeY + fz * eyeZ
        m[offset + 15] = 1f
    }
}
