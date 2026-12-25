package com.pig810.smartpen2gun.gl

import android.opengl.Matrix

/**
 * 4x4 列主序矩阵的轻量封装。
 * 所有变换都是右乘（post-multiply），也就是作用在"当前坐标系"里。
 */
class Mat {
    val a = FloatArray(16)
    private val tmp = FloatArray(4)
    private val tmpOut = FloatArray(4)

    init {
        identity()
    }

    fun identity(): Mat {
        Matrix.setIdentityM(a, 0)
        return this
    }

    fun set(o: Mat): Mat {
        System.arraycopy(o.a, 0, a, 0, 16)
        return this
    }

    fun translate(x: Float, y: Float, z: Float): Mat {
        Matrix.translateM(a, 0, x, y, z)
        return this
    }

    fun rotateX(deg: Float): Mat {
        Matrix.rotateM(a, 0, deg, 1f, 0f, 0f)
        return this
    }

    fun rotateY(deg: Float): Mat {
        Matrix.rotateM(a, 0, deg, 0f, 1f, 0f)
        return this
    }

    fun rotateZ(deg: Float): Mat {
        Matrix.rotateM(a, 0, deg, 0f, 0f, 1f)
        return this
    }

    fun scale(s: Float): Mat {
        Matrix.scaleM(a, 0, s, s, s)
        return this
    }

    fun scale(x: Float, y: Float, z: Float): Mat {
        Matrix.scaleM(a, 0, x, y, z)
        return this
    }

    /** this = l · r（允许 this 就是 l 或 r） */
    fun mul(l: Mat, r: Mat): Mat {
        if (this === l || this === r) {
            val out = FloatArray(16)
            Matrix.multiplyMM(out, 0, l.a, 0, r.a, 0)
            System.arraycopy(out, 0, a, 0, 16)
        } else {
            Matrix.multiplyMM(a, 0, l.a, 0, r.a, 0)
        }
        return this
    }

    /** 变换一个点（含平移）。注意 Matrix.multiplyMV 固定写 4 个分量，所以先写到 4 长的临时数组再拷出去 */
    fun point(x: Float, y: Float, z: Float, out: FloatArray): FloatArray {
        tmp[0] = x
        tmp[1] = y
        tmp[2] = z
        tmp[3] = 1f
        Matrix.multiplyMV(tmpOut, 0, a, 0, tmp, 0)
        out[0] = tmpOut[0]
        out[1] = tmpOut[1]
        out[2] = tmpOut[2]
        return out
    }

    /** 只用旋转/缩放部分变换一个方向向量 */
    fun dir(x: Float, y: Float, z: Float, out: FloatArray): FloatArray {
        out[0] = a[0] * x + a[4] * y + a[8] * z
        out[1] = a[1] * x + a[5] * y + a[9] * z
        out[2] = a[2] * x + a[6] * y + a[10] * z
        return out
    }
}
