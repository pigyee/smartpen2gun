package com.pig810.smartpen2gun.gl

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.PI

/** 一个已链接的 GLSL 程序，uniform / attribute 位置带缓存 */
class Program private constructor(val id: Int) {
    private val loc = HashMap<String, Int>()

    fun u(name: String): Int = loc.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }
    fun a(name: String): Int = loc.getOrPut(name) { GLES20.glGetAttribLocation(id, name) }

    fun use() {
        GLES20.glUseProgram(id)
    }

    fun setMat4(name: String, m: FloatArray) = GLES20.glUniformMatrix4fv(u(name), 1, false, m, 0)
    fun set1f(name: String, v: Float) = GLES20.glUniform1f(u(name), v)
    fun set1i(name: String, v: Int) = GLES20.glUniform1i(u(name), v)
    fun set3f(name: String, x: Float, y: Float, z: Float) = GLES20.glUniform3f(u(name), x, y, z)
    fun set4f(name: String, x: Float, y: Float, z: Float, w: Float) = GLES20.glUniform4f(u(name), x, y, z, w)

    companion object {
        fun compile(name: String, vs: String, fs: String): Program {
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, shader("$name.vs", GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(p, shader("$name.fs", GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(p)
            val st = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, st, 0)
            if (st[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(p)
                GLES20.glDeleteProgram(p)
                throw RuntimeException("shader link failed: $name\n$log")
            }
            return Program(p)
        }

        private fun shader(name: String, type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val st = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, st, 0)
            if (st[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(s)
                GLES20.glDeleteShader(s)
                throw RuntimeException("shader compile failed: $name\n$log")
            }
            return s
        }
    }
}

object Shaders {
    // ---------- 不透明/自发光网格：枪、弹壳、曳光 ----------
    val MESH_VS = """
        uniform mat4 uVP;
        uniform mat4 uModel;
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec4 aColor;
        varying vec3 vNormal;
        varying vec3 vColor;
        varying vec3 vWorld;
        varying float vSpec;
        void main() {
            vec4 w = uModel * vec4(aPos, 1.0);
            vWorld = w.xyz;
            mat3 r = mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz);
            vNormal = r * aNormal;
            vColor = aColor.rgb;
            vSpec = aColor.a;
            gl_Position = uVP * w;
        }
    """.trimIndent()

    val MESH_FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform vec3 uLightDir;
        uniform vec3 uCamPos;
        uniform vec3 uPointPos;
        uniform vec3 uPointColor;
        uniform vec3 uTint;
        uniform float uAlpha;
        uniform float uEmissive;
        varying vec3 vNormal;
        varying vec3 vColor;
        varying vec3 vWorld;
        varying float vSpec;
        void main() {
            vec3 n = normalize(vNormal);
            float diff = max(dot(n, uLightDir), 0.0);
            float fill = max(dot(n, normalize(vec3(-0.5, -0.2, -0.8))), 0.0) * 0.28;
            vec3 base = vColor * uTint;
            vec3 col = base * (0.22 + diff * 0.95 + fill);
            vec3 v = normalize(uCamPos - vWorld);
            vec3 h = normalize(uLightDir + v);
            col += pow(max(dot(n, h), 0.0), 42.0) * vSpec;
            // 轮廓光：让黑色的枪在深色背景上也有层次
            float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.30;
            col += vec3(0.30, 0.42, 0.65) * rim;
            vec3 lp = uPointPos - vWorld;
            float d = length(lp);
            float pd = max(dot(n, lp / max(d, 0.001)), 0.0);
            col += base * uPointColor * pd / (1.0 + 1.3 * d * d);
            col += vColor * uEmissive;
            gl_FragColor = vec4(col, uAlpha);
        }
    """.trimIndent()

    // ---------- 贴图小方块：枪口焰、烟、影子、曳光 ----------
    val SPRITE_VS = """
        uniform mat4 uVP;
        uniform vec3 uOrigin;
        uniform vec3 uAxisX;
        uniform vec3 uAxisY;
        attribute vec2 aPos;
        varying vec2 vUV;
        void main() {
            vUV = aPos;
            gl_Position = uVP * vec4(uOrigin + uAxisX * aPos.x + uAxisY * aPos.y, 1.0);
        }
    """.trimIndent()

    val SPRITE_FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform sampler2D uTex;
        uniform vec4 uColor;
        varying vec2 vUV;
        void main() {
            vec4 t = texture2D(uTex, vUV * 0.5 + 0.5);
            gl_FragColor = vec4(t.rgb * uColor.rgb, t.a * uColor.a);
        }
    """.trimIndent()

    // ---------- 背景：竖直渐变 + 暗角 + 全屏闪光 ----------
    val BG_VS = """
        attribute vec2 aPos;
        varying vec2 vUV;
        void main() {
            vUV = aPos;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """.trimIndent()

    val BG_FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform vec3 uTop;
        uniform vec3 uBottom;
        uniform float uAspect;
        uniform vec3 uFlash;
        varying vec2 vUV;
        void main() {
            vec3 col = mix(uBottom, uTop, smoothstep(-1.0, 1.0, vUV.y));
            vec2 q = vUV * vec2(uAspect, 1.0);
            col *= 1.0 - 0.30 * dot(q, q);
            col += vec3(0.045, 0.060, 0.095) * exp(-dot(q, q) * 1.3);   // 枪身后方一点微光
            col += uFlash;
            gl_FragColor = vec4(col, 1.0);
        }
    """.trimIndent()

    // ---------- 地面：程序化网格 + 远处雾化到背景色 ----------
    val GROUND_VS = """
        uniform mat4 uVP;
        attribute vec3 aPos;
        varying vec3 vWorld;
        void main() {
            vWorld = aPos;
            gl_Position = uVP * vec4(aPos, 1.0);
        }
    """.trimIndent()

    val GROUND_FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform vec3 uCamPos;
        uniform vec3 uHorizon;
        uniform vec3 uFloor;
        uniform vec3 uGrid;
        uniform vec3 uPointPos;
        uniform vec3 uPointColor;
        varying vec3 vWorld;
        void main() {
            vec2 p = vWorld.xz;
            float dist = length(uCamPos - vWorld);
            // 小格 1 单位、大格 5 单位；线宽随距离加粗，减轻远处闪烁
            float w1 = 0.012 + dist * 0.0035;
            vec2 g1 = 0.5 - abs(fract(p) - 0.5);
            float l1 = 1.0 - smoothstep(w1 * 0.5, w1, max(g1.x, g1.y));
            float w2 = 0.010 + dist * 0.0035;
            vec2 g2 = 0.5 - abs(fract(p / 5.0) - 0.5);
            float l2 = 1.0 - smoothstep(w2 * 0.5, w2, max(g2.x, g2.y));
            float pool = 1.0 / (1.0 + 0.10 * dot(p, p));
            vec3 col = uFloor * (0.35 + 0.65 * pool) + uGrid * (l1 * 0.10 + l2 * 0.30) * (0.25 + 0.75 * pool);
            vec3 lp = uPointPos - vWorld;
            col += uPointColor * 0.5 / (1.0 + dot(lp, lp));
            float fog = 1.0 - exp(-dist * dist * 0.0022);
            col = mix(col, uHorizon, clamp(fog, 0.0, 1.0));
            gl_FragColor = vec4(col, 1.0);
        }
    """.trimIndent()
}

/** 程序化生成的贴图（不需要任何图片资源） */
object Textures {
    /** 星形枪口焰：中心白热 + 随机长度的放射状火舌 + 橙色光晕 */
    fun flashBitmap(size: Int = 256): Bitmap {
        val px = IntArray(size * size)
        val rnd = java.util.Random(7)
        val n = 7
        val angles = FloatArray(n) { (it * 2.0 * PI / n + rnd.nextDouble() * 0.4).toFloat() }
        val lens = FloatArray(n) { 0.55f + rnd.nextFloat() * 0.4f }
        val widths = FloatArray(n) { 0.045f + rnd.nextFloat() * 0.05f }
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = (x + 0.5f) / size * 2f - 1f
                val v = (y + 0.5f) / size * 2f - 1f
                val r = hypot(u, v)
                val a = atan2(v, u)
                var core = exp(-(r / 0.13f) * (r / 0.13f))
                var spike = 0f
                for (k in 0 until n) {
                    var d = a - angles[k]
                    while (d > PI.toFloat()) d -= (2 * PI).toFloat()
                    while (d < -PI.toFloat()) d += (2 * PI).toFloat()
                    val f = 1f - r / lens[k]
                    if (f > 0f) spike += exp(-abs(d) / widths[k]) * f * f
                }
                val glow = 0.5f * exp(-r / 0.30f)
                var i = min(1f, core + spike + glow)
                if (r > 0.95f) i *= maxOf(0f, (1f - r) / 0.05f)
                val heat = min(1f, core * 1.5f + spike * 0.5f)
                val g = (255 * (0.45f + 0.5f * heat)).toInt()
                val b = (255 * (0.08f + 0.75f * heat)).toInt()
                px[y * size + x] = (255 * i).toInt() shl 24 or (255 shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    /** 柔和的圆形光斑：烟、影子、光晕都用它 */
    fun glowBitmap(size: Int = 64): Bitmap {
        val px = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = (x + 0.5f) / size * 2f - 1f
                val v = (y + 0.5f) / size * 2f - 1f
                val r = hypot(u, v) / 0.42f
                val a = (255 * exp(-r * r)).toInt()
                px[y * size + x] = a shl 24 or (255 shl 16) or (255 shl 8) or 255
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    fun load(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        bitmap.recycle()
        return ids[0]
    }
}
