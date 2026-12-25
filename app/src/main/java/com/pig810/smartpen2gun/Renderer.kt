package com.pig810.smartpen2gun

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import android.opengl.Matrix
import com.pig810.smartpen2gun.gl.C
import com.pig810.smartpen2gun.gl.Mat
import com.pig810.smartpen2gun.gl.Mesh
import com.pig810.smartpen2gun.gl.PartBuilder
import com.pig810.smartpen2gun.gl.Program
import com.pig810.smartpen2gun.gl.Shaders
import com.pig810.smartpen2gun.gl.Textures
import com.pig810.smartpen2gun.sim.GunSim
import com.pig810.smartpen2gun.sim.Input
import com.pig810.smartpen2gun.sim.SimHost
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 场景渲染 + 动画 + 粒子，全部跑在 GL 线程。
 *
 * 世界坐标：X 向右，Y 向上，Z 朝向摄像机。枪的包围盒中心在原点，
 * 绕穿过原点的竖直 Y 轴旋转就是 yaw（枪口方向），由手指横向拖动控制。
 */
class SceneRenderer(private val host: SimHost) : GLSurfaceView.Renderer {

    val input = Input()
    val sim = GunSim(input, host)

    private class Puff(
        var x: Float, var y: Float, var z: Float,
        var vx: Float, var vy: Float, var vz: Float,
        val size: Float, val grow: Float, val life: Float, val alpha: Float,
    ) {
        var t = 0f
        var key = 0f
    }

    private class Shell(
        x: Float, y: Float, z: Float,
        vx: Float, vy: Float, vz: Float,
        rx: Float, ry: Float, rz: Float,
        wx: Float, wy: Float, wz: Float,
        val hull: Boolean,
    ) {
        var x = x
        var y = y
        var z = z
        var vx = vx
        var vy = vy
        var vz = vz
        var rx = rx
        var ry = ry
        var rz = rz
        var wx = wx
        var wy = wy
        var wz = wz
        var age = 0f
        var rest = false
        var bounced = false
    }

    // ---------- GL 资源 ----------
    private lateinit var meshProg: Program
    private lateinit var spriteProg: Program
    private lateinit var bgProg: Program
    private lateinit var groundProg: Program
    private var flashTex = 0
    private var glowTex = 0
    private var quadVbo = 0
    private var groundVbo = 0
    private val brassShell: Mesh
    private val hullShell: Mesh

    private val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, 1f)

    // ---------- 相机 ----------
    private val eye = floatArrayOf(0f, 2.4f, 8.4f)
    private val target = floatArrayOf(0f, 0.3f, 0f)
    private val proj = Mat()
    private val view = Mat()
    private val vp = Mat()
    private var width = 1
    private var height = 1
    private var aspect = 1.778f

    // ---------- 枪 ----------
    private var yaw = DEFAULT_YAW
    private var kick = 0f
    private var pitch = 0f
    private var shakeAmp = 0f
    private var switchT = 0f            // 换枪滑入动画 1 → 0
    private var switchDir = 1
    private var lastIndex = -1
    private var scale = 1f
    private var pivotX = 0f
    private var pivotY = 0f
    private var halfLen = 1f
    private var halfWid = 1f
    private var lastYawShown = 9999f
    private val gun = Mat()             // 枪模型坐标(厘米) → 世界
    private val model = Mat()
    private val local = Mat()

    // ---------- 特效状态 ----------
    private val muzzlePos = FloatArray(3)
    private val muzzleDir = FloatArray(3)
    private val flashPos = FloatArray(3)
    private val flashDir = FloatArray(3)
    private var flashT = 9f
    private var flashLife = 0.075f
    private var flashSize = 1f
    private var flashLen = 1f
    private var flashWidth = 0.3f
    private var flashRoll = 0f
    private var tracerT = 9f
    private var tracerLife = 0.14f
    private var screenFlash = 0f
    private var lastDt = 0f
    private var lastDropSound = 0.0
    private val shells = ArrayList<Shell>()
    private val puffs = ArrayList<Puff>()
    private val pendingShells = ArrayList<Double>()
    private val rnd = Random()
    private var lastT = 0.0

    // 临时向量
    private val v1 = FloatArray(3)
    private val v2 = FloatArray(3)
    private val v3 = FloatArray(3)
    private val v4 = FloatArray(3)

    init {
        brassShell = PartBuilder().apply { cylX(-0.11f, 0.11f, 0f, 0f, 0.045f, 8, C.BRASS) }.toMesh()
        hullShell = PartBuilder().apply {
            cylX(-0.15f, 0.15f, 0f, 0f, 0.062f, 10, C.HULL_RED)
            cylX(-0.16f, -0.15f, 0f, 0f, 0.064f, 10, C.BRASS)
        }.toMesh()
        sim.onEjectAll = { spawnShells(6) }
    }

    // ================================================================ GL 生命周期

    /** 出过错之后置位：不再继续画，等界面层决定重试还是退出 */
    var failed = false
        private set

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            createSurface()
        } catch (e: Throwable) {
            failed = true
            Log.e(TAG, "onSurfaceCreated failed", e)
            host.onRenderError(e)
        }
    }

    private fun createSurface() {
        GLES20.glClearColor(BG_BOTTOM[0], BG_BOTTOM[1], BG_BOTTOM[2], 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        meshProg = Program.compile("mesh", Shaders.MESH_VS, Shaders.MESH_FS)
        spriteProg = Program.compile("sprite", Shaders.SPRITE_VS, Shaders.SPRITE_FS)
        bgProg = Program.compile("bg", Shaders.BG_VS, Shaders.BG_FS)
        groundProg = Program.compile("ground", Shaders.GROUND_VS, Shaders.GROUND_FS)
        flashTex = Textures.load(Textures.flashBitmap())
        glowTex = Textures.load(Textures.glowBitmap())
        quadVbo = uploadStatic(quad)
        val f = FLOOR
        groundVbo = uploadStatic(
            floatArrayOf(-40f, f, -40f, 40f, f, -40f, -40f, f, 12f, -40f, f, 12f, 40f, f, -40f, 40f, f, 12f)
        )
        // EGL 上下文可能是新建的：所有网格重新上传
        for (w in sim.weapons) for ((_, m) in w.model.parts) {
            m.forgetGpu()
            m.upload()
        }
        brassShell.forgetGpu()
        hullShell.forgetGpu()
        brassShell.upload()
        hullShell.upload()
        lastIndex = -1      // 重新算一遍缩放，顺便把残留的特效清掉
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width
        this.height = height
        aspect = width.toFloat() / height
        GLES20.glViewport(0, 0, width, height)
        Matrix.perspectiveM(proj.a, 0, FOV_Y, aspect, 0.1f, 80f)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (failed) return
        try {
            frame()
        } catch (e: Throwable) {
            failed = true
            Log.e(TAG, "frame failed", e)
            host.onRenderError(e)
        }
    }

    private fun frame() {
        val now = System.nanoTime() / 1e9
        var dt = (now - lastT).toFloat()
        lastT = now
        if (dt < 0f) dt = 0f
        if (dt > 0.05f) dt = 0.05f
        lastDt = dt

        // 手指横向拖动 → 绕 Y 轴旋转枪口方向
        val px = input.consumeYawPx()
        if (px != 0 && width > 0) yaw = wrap(yaw - px * DRAG_DEG_PER_WIDTH / width)

        val fired = sim.update(now, dt)
        updateWeapon()                        // 换枪后的同一帧就换好缩放/朝向
        if (fired) onShot(now)
        updateEffects(dt, now)
        draw()

        if (abs(yaw - lastYawShown) >= 0.5f) {
            lastYawShown = yaw
            host.onYaw(yaw)
        }
    }

    // ================================================================ 每帧更新

    private fun onShot(now: Double) {
        val w = sim.weapon
        kick += w.kick
        pitch += w.pitch
        shakeAmp = max(shakeAmp, w.shake)
        val m = w.model
        gun.point(m.muzzle[0], m.muzzle[1], m.muzzle[2], muzzlePos)
        gun.dir(1f, 0f, 0f, muzzleDir)
        norm(muzzleDir)

        // 枪口焰
        flashPos[0] = muzzlePos[0] + muzzleDir[0] * 0.10f
        flashPos[1] = muzzlePos[1] + muzzleDir[1] * 0.10f
        flashPos[2] = muzzlePos[2] + muzzleDir[2] * 0.10f
        flashDir[0] = muzzleDir[0]
        flashDir[1] = muzzleDir[1]
        flashDir[2] = muzzleDir[2]
        flashT = 0f
        flashSize = (1.0f + rnd.nextFloat() * 0.5f) * w.flash
        flashLen = (1.3f + rnd.nextFloat() * 0.9f) * w.flash
        flashWidth = (0.30f + rnd.nextFloat() * 0.15f) * w.flash
        flashRoll = rnd.nextFloat() * 360f
        screenFlash = 0.09f * w.flash
        tracerT = 0f

        // 抛壳：等套筒/枪机后坐到位再抛（左轮是换弹时整把倒出来）
        val delay = when (w.kind) {
            Kind.SHOTGUN -> 0.30f
            Kind.SNIPER -> 0.36f
            Kind.REVOLVER -> -1f
            else -> 0.035f
        }
        if (delay >= 0f) pendingShells.add(now + delay)

        // 硝烟：枪口一团 + 抛壳口一缕
        for (i in 0 until 4) puffs.add(newPuff(flashPos, muzzleDir, 0.9f * w.flash))
        gun.point(m.eject[0], m.eject[1], m.eject[2], v1)
        localDir(0.2f, 0.9f, 0.5f, v2)
        puffs.add(newPuff(v1, v2, 0.45f))
    }

    private fun newPuff(origin: FloatArray, dir: FloatArray, amount: Float): Puff {
        val speed = 1.2f + rnd.nextFloat() * 1.8f
        return Puff(
            origin[0], origin[1], origin[2],
            dir[0] * speed + (rnd.nextFloat() - 0.5f) * 0.6f,
            dir[1] * speed + 0.25f + rnd.nextFloat() * 0.5f,
            dir[2] * speed + (rnd.nextFloat() - 0.5f) * 0.6f,
            size = 0.10f * amount,
            grow = (0.35f + rnd.nextFloat() * 0.30f) * amount,
            life = 0.6f + rnd.nextFloat() * 0.5f,
            alpha = 0.22f + rnd.nextFloat() * 0.10f,
        )
    }

    private fun updateWeapon() {
        if (sim.index == lastIndex) return
        val n = sim.weapons.size
        switchDir = if (lastIndex >= 0 && (sim.index - lastIndex + n) % n == 1) 1 else -1
        lastIndex = sim.index
        val m = sim.weapon.model
        val len = m.maxX - m.minX
        val h = m.maxY - m.minY
        // 长枪放大到约 6.2 个单位；屏幕越窄（平板 4:3）就少放一点，免得顶到两边的按钮
        val fitLen = min(6.2f, aspect * 4.0f)
        scale = min(fitLen / len, FIT_HEIGHT / h)
        pivotX = (m.minX + m.maxX) / 2
        pivotY = (m.minY + m.maxY) / 2
        halfLen = len / 2 * scale
        halfWid = (m.maxZ - m.minZ) / 2 * scale
        yaw = DEFAULT_YAW
        switchT = 1f
        kick = 0f
        pitch = 0f
        shells.clear()
        puffs.clear()
        pendingShells.clear()
        flashT = flashLife + 1f
        tracerT = tracerLife + 1f
    }

    private fun updateEffects(dt: Float, now: Double) {
        kick *= expDecay(dt, 13f)
        pitch *= expDecay(dt, 13f)
        shakeAmp *= expDecay(dt, 16f)
        screenFlash *= expDecay(dt, 30f)
        switchT = max(0f, switchT - dt * 3.5f)
        flashT += dt
        tracerT += dt

        while (pendingShells.isNotEmpty() && now >= pendingShells[0]) {
            pendingShells.removeAt(0)
            spawnShells(1)
        }

        // 烟
        val pi = puffs.iterator()
        while (pi.hasNext()) {
            val p = pi.next()
            p.t += dt
            if (p.t >= p.life) {
                pi.remove()
                continue
            }
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt
            p.vx *= expDecay(dt, 2.5f)
            p.vy *= expDecay(dt, 2.5f)
            p.vz *= expDecay(dt, 2.5f)
        }

        // 弹壳
        val si = shells.iterator()
        while (si.hasNext()) {
            val s = si.next()
            s.age += dt
            if (s.age > SHELL_LIFE) {
                si.remove()
                continue
            }
            if (s.rest) continue
            s.vy -= GRAVITY * dt
            s.x += s.vx * dt
            s.y += s.vy * dt
            s.z += s.vz * dt
            s.rx += s.wx * dt
            s.ry += s.wy * dt
            s.rz += s.wz * dt
            val r = if (s.hull) 0.064f else 0.045f
            if (s.y < FLOOR + r) {
                s.y = FLOOR + r
                if (!s.bounced) {
                    s.bounced = true
                    if (now - lastDropSound > 0.12) {
                        lastDropSound = now
                        host.playSound(R.raw.shell_drop, 0.22f, 0.9f + rnd.nextFloat() * 0.25f)
                    }
                }
                s.vy = -s.vy * 0.32f
                s.vx *= 0.55f
                s.vz *= 0.55f
                s.wx *= 0.5f
                s.wy *= 0.5f
                s.wz *= 0.5f
                if (abs(s.vy) < 0.9f) {
                    // 落地躺平：弹壳轴本来就是沿 X 的，只要绕 Y 随便转个角度
                    s.rest = true
                    s.vx = 0f
                    s.vy = 0f
                    s.vz = 0f
                    s.rx = 0f
                    s.rz = 0f
                }
            }
        }
        while (shells.size > MAX_SHELLS) shells.removeAt(0)
    }

    private fun spawnShells(count: Int) {
        val m = sim.weapon.model
        gun.point(m.eject[0], m.eject[1], m.eject[2], v1)
        val hull = sim.weapon.kind == Kind.SHOTGUN
        for (i in 0 until count) {
            // 速度在枪自己的坐标系里给出：向后一点、向上、向枪的右侧
            localDir(-(0.6f + rnd.nextFloat() * 1.4f), 3.2f + rnd.nextFloat() * 2.4f, 3.0f + rnd.nextFloat() * 2.6f, v2)
            shells.add(
                Shell(
                    v1[0] + (rnd.nextFloat() - 0.5f) * 0.06f,
                    v1[1] + (rnd.nextFloat() - 0.5f) * 0.06f,
                    v1[2] + (rnd.nextFloat() - 0.5f) * 0.06f,
                    v2[0], v2[1], v2[2],
                    rnd.nextFloat() * 360f, rnd.nextFloat() * 360f, rnd.nextFloat() * 360f,
                    (rnd.nextFloat() - 0.5f) * 1440f, (rnd.nextFloat() - 0.5f) * 1440f, (rnd.nextFloat() - 0.5f) * 1440f,
                    hull,
                )
            )
        }
    }

    // ================================================================ 绘制

    private fun draw() {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // 相机（带后坐抖动）
        Matrix.setLookAtM(view.a, 0, eye[0], eye[1], eye[2], target[0], target[1], target[2], 0f, 1f, 0f)
        if (shakeAmp > 0.0005f) {
            view.translate((rnd.nextFloat() - 0.5f) * 2f * shakeAmp, (rnd.nextFloat() - 0.5f) * 2f * shakeAmp, 0f)
            view.rotateZ((rnd.nextFloat() - 0.5f) * shakeAmp * 50f)
        }
        vp.mul(proj, view)

        // ---- 背景 ----
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        bgProg.use()
        bindAttrib(quadVbo, bgProg.a("aPos"), 2)
        bgProg.set3f("uTop", BG_TOP[0], BG_TOP[1], BG_TOP[2])
        bgProg.set3f("uBottom", BG_BOTTOM[0], BG_BOTTOM[1], BG_BOTTOM[2])
        bgProg.set1f("uAspect", aspect)
        bgProg.set3f("uFlash", screenFlash * 1.0f, screenFlash * 0.80f, screenFlash * 0.55f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(bgProg.a("aPos"))
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(true)

        // ---- 枪口焰当点光源：强度随时间衰减 ----
        val lightK = if (flashT < 0.10f) (1f - flashT / 0.10f).let { it * it } else 0f

        // ---- 地面 ----
        groundProg.use()
        groundProg.setMat4("uVP", vp.a)
        groundProg.set3f("uCamPos", eye[0], eye[1], eye[2])
        groundProg.set3f("uHorizon", BG_BOTTOM[0], BG_BOTTOM[1], BG_BOTTOM[2])
        groundProg.set3f("uFloor", FLOOR_COL[0], FLOOR_COL[1], FLOOR_COL[2])
        groundProg.set3f("uGrid", GRID_COL[0], GRID_COL[1], GRID_COL[2])
        groundProg.set3f("uPointPos", flashPos[0], flashPos[1], flashPos[2])
        groundProg.set3f("uPointColor", 2.4f * lightK, 1.7f * lightK, 0.85f * lightK)
        bindAttrib(groundVbo, groundProg.a("aPos"), 3)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(groundProg.a("aPos"))

        // ---- 枪 ----
        val time = (System.nanoTime() / 1e9).toFloat()
        val swayYaw = 0.35f * sin(time * 0.8f)          // 呼吸带来的轻微晃动
        val swayY = 0.012f * sin(time * 1.3f)
        gun.identity()
        gun.translate(switchDir * 2.4f * switchT * switchT, swayY, 0f)
        gun.rotateY(yaw + swayYaw)
        gun.rotateZ(pitch)
        gun.translate(-kick, 0f, 0f)                    // 沿枪管方向往后坐
        gun.scale(scale)
        gun.translate(-pivotX, -pivotY, 0f)

        val weapon = sim.weapon
        meshProg.use()
        meshProg.setMat4("uVP", vp.a)
        meshProg.set3f("uLightDir", LIGHT_DIR[0], LIGHT_DIR[1], LIGHT_DIR[2])
        meshProg.set3f("uCamPos", eye[0], eye[1], eye[2])
        meshProg.set3f("uPointPos", flashPos[0], flashPos[1], flashPos[2])
        meshProg.set3f("uPointColor", 2.4f * lightK, 1.7f * lightK, 0.85f * lightK)
        meshProg.set3f("uTint", 1f, 1f, 1f)
        meshProg.set1f("uAlpha", 1f)
        meshProg.set1f("uEmissive", 0f)
        for ((name, mesh) in weapon.model.parts) {
            if (!localFor(name)) continue
            model.mul(gun, local)
            meshProg.setMat4("uModel", model.a)
            mesh.bind(meshProg)
            mesh.draw()
        }
        for (s in shells) {
            model.identity().translate(s.x, s.y, s.z).rotateY(s.ry).rotateX(s.rx).rotateZ(s.rz)
            if (s.age > SHELL_LIFE - 0.3f) model.scale(max(0.05f, (SHELL_LIFE - s.age) / 0.3f))
            meshProg.setMat4("uModel", model.a)
            val mesh = if (s.hull) hullShell else brassShell
            mesh.bind(meshProg)
            mesh.draw()
        }
        disableMeshAttribs()

        // ---- 贴图小方块：影子 / 枪口焰 / 曳光 / 烟 ----
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glDepthMask(false)
        spriteProg.use()
        spriteProg.setMat4("uVP", vp.a)
        bindAttrib(quadVbo, spriteProg.a("aPos"), 2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        spriteProg.set1i("uTex", 0)

        // 枪在地面上的椭圆影子，跟着 yaw 一起转
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val yawRad = Math.toRadians(yaw.toDouble())
        val fx = cos(yawRad).toFloat()
        val fz = -sin(yawRad).toFloat()
        val rx = sin(yawRad).toFloat()
        val rz = cos(yawRad).toFloat()
        sprite(
            glowTex,
            0f, FLOOR + 0.01f, 0f,
            fx * halfLen * 0.95f, 0f, fz * halfLen * 0.95f,
            rx * (halfWid + 0.18f), 0f, rz * (halfWid + 0.18f),
            0f, 0f, 0f, 0.5f * (1f - 0.6f * switchT),
        )

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        if (flashT < flashLife) drawFlash()
        if (tracerT < tracerLife) drawTracer()

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        if (puffs.isNotEmpty()) {
            // 半透明的烟按从远到近排
            for (p in puffs) p.key = (p.x - eye[0]) * (p.x - eye[0]) + (p.y - eye[1]) * (p.y - eye[1]) + (p.z - eye[2]) * (p.z - eye[2])
            puffs.sortByDescending { it.key }
            for (p in puffs) {
                val k = p.t / p.life
                val size = p.size + p.grow * k
                billboard(p.x, p.y, p.z, v1, v2)
                sprite(
                    glowTex,
                    p.x, p.y, p.z,
                    v1[0] * size, v1[1] * size, v1[2] * size,
                    v2[0] * size, v2[1] * size, v2[2] * size,
                    0.78f, 0.76f, 0.72f, p.alpha * (1f - k),
                )
            }
        }
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDepthMask(true)
        GLES20.glDisableVertexAttribArray(spriteProg.a("aPos"))
    }

    private fun drawFlash() {
        val k = 1f - flashT / flashLife
        billboard(flashPos[0], flashPos[1], flashPos[2], v1, v2)
        // 每发随机转个角度，看起来不重样
        val roll = Math.toRadians(flashRoll.toDouble())
        val c = cos(roll).toFloat()
        val s = sin(roll).toFloat()
        for (i in 0..2) {
            v3[i] = v1[i] * c + v2[i] * s
            v4[i] = v2[i] * c - v1[i] * s
        }
        val size = flashSize * (0.65f + 0.35f * k)
        sprite(
            flashTex,
            flashPos[0], flashPos[1], flashPos[2],
            v3[0] * size, v3[1] * size, v3[2] * size,
            v4[0] * size, v4[1] * size, v4[2] * size,
            1f, 1f, 1f, min(1f, k * 1.6f),
        )
        // 沿枪管方向喷出的火舌
        toCamera(flashPos, v1)
        val d = dot(flashDir, v1)
        v3[0] = flashDir[0] - v1[0] * d
        v3[1] = flashDir[1] - v1[1] * d
        v3[2] = flashDir[2] - v1[2] * d
        if (norm(v3) > 0.12f) {
            cross(v3, v1, v4)
            norm(v4)
            sprite(
                glowTex,
                flashPos[0] + v3[0] * flashLen * 0.55f, flashPos[1] + v3[1] * flashLen * 0.55f, flashPos[2] + v3[2] * flashLen * 0.55f,
                v3[0] * flashLen * 0.55f, v3[1] * flashLen * 0.55f, v3[2] * flashLen * 0.55f,
                v4[0] * flashWidth * 0.5f, v4[1] * flashWidth * 0.5f, v4[2] * flashWidth * 0.5f,
                1f, 0.72f, 0.32f, 0.9f * k,
            )
        }
    }

    private fun drawTracer() {
        val k = 1f - tracerT / tracerLife
        val travel = 0.25f + tracerT * TRACER_SPEED
        val px = flashPos[0] + flashDir[0] * travel
        val py = flashPos[1] + flashDir[1] * travel
        val pz = flashPos[2] + flashDir[2] * travel
        v4[0] = px
        v4[1] = py
        v4[2] = pz
        toCamera(v4, v1)
        cross(flashDir, v1, v2)
        if (norm(v2) < 0.05f) return          // 几乎正对/背对摄像机时不画
        val len = 0.25f + 0.9f * k
        sprite(
            glowTex,
            px + flashDir[0] * len * 0.5f, py + flashDir[1] * len * 0.5f, pz + flashDir[2] * len * 0.5f,
            flashDir[0] * len * 0.5f, flashDir[1] * len * 0.5f, flashDir[2] * len * 0.5f,
            v2[0] * 0.03f, v2[1] * 0.03f, v2[2] * 0.03f,
            1f, 0.85f, 0.5f, 0.9f * k,
        )
    }

    // ================================================================ 部件动画

    /**
     * 算出某个部件此刻相对于枪身的变换，写进 [local]。
     * 返回 false 表示这个部件现在不该画（比如手里没弹匣）。
     */
    private fun localFor(name: String): Boolean {
        local.identity()
        val w = sim.weapon
        val t = sim.cycleT
        val p = if (sim.reloading) (sim.reloadT / sim.reloadDur).coerceIn(0f, 1f) else -1f
        when (w.kind) {
            Kind.PISTOL -> when (name) {
                "slide" -> {
                    var x = 0f
                    when {
                        p >= RACK -> x = -0.85f * (1f - ease01((p - RACK) / 0.14f))          // 换弹最后放下列筒
                        sim.slideLocked -> x = -0.85f
                        t < 0.03f -> x = -1.1f * (t / 0.03f)
                        t < 0.095f -> x = -1.1f * (1f - (t - 0.03f) / 0.065f)
                    }
                    local.translate(x, 0f, 0f)
                }
                "mag" -> {
                    val d = magDrop(p, 9f) ?: return false
                    if (d != 0f) dropAlong(pivot("mag"), -18f, d)
                }
                "hammer" -> pivotRotateZ(pivot("hammer"), if (t < 0.1f) 0f else 30f * ease01((t - 0.1f) / 0.06f))
                "trigger" -> triggerPull(t, 0.07f)
            }
            Kind.SMG, Kind.RIFLE -> when (name) {
                "bolt" -> {
                    var back = 0f
                    when {
                        p >= RACK -> back = 7f * sin(PI.toFloat() * (p - RACK).coerceIn(0f, 1f) / 0.16f)   // 拉枪机
                        sim.slideLocked -> back = 6.5f
                        t < 0.025f -> back = 6f * (t / 0.025f)
                        t < 0.065f -> back = 6f * (1f - (t - 0.025f) / 0.04f)
                    }
                    local.translate(-back, 0f, 0f)
                }
                "mag" -> {
                    val d = magDrop(p, 13f) ?: return false
                    if (d != 0f) dropAlong(pivot("mag"), if (w.kind == Kind.SMG) 14f else 12f, d)
                }
                "trigger" -> triggerPull(t, 0.07f)
            }
            Kind.SHOTGUN -> when (name) {
                "pump" -> {
                    var back = 0f
                    if (sim.reloading) {
                        // 装完弹后拉一次前托
                        val u = (sim.reloadT - sim.reloadRounds * w.reloadTime - 0.15f) / 0.6f
                        if (u > 0f && u < 1f) back = 9f * sin(PI.toFloat() * u)
                    } else if (t in 0.15f..0.8f) {
                        back = 9f * sin(PI.toFloat() * (t - 0.15f) / 0.65f)
                    }
                    local.translate(-back, 0f, 0f)
                }
                "shell" -> {
                    if (!sim.reloading) return false
                    val per = w.reloadTime
                    val a = sim.reloadT / per
                    if (a >= sim.reloadRounds || a - a.toInt() > 0.8f) return false     // 推进机匣里之后看不见
                    val u = a - a.toInt()
                    var y = -11f
                    var x = 0f
                    if (u > 0.08f) y += 9f * easeOut((u - 0.08f) / 0.47f)                 // 从枪托下方顶到机匣底
                    if (u > 0.55f) x += 8f * easeIn(((u - 0.55f) / 0.2f).coerceIn(0f, 1f))   // 再推向前方的弹仓
                    local.translate(38.5f + x, y, 0f)
                }
                "trigger" -> triggerPull(t, 0.1f)
            }
            Kind.SNIPER -> when (name) {
                "bolt" -> {
                    var lift = 0f
                    var back = 0f
                    if (sim.reloading) {
                        when {
                            p < 0.10f -> lift = 90f * easeOut(p / 0.10f)
                            p < 0.22f -> { lift = 90f; back = 9f * easeOut((p - 0.10f) / 0.12f) }
                            p < 0.84f -> { lift = 90f; back = 9f }
                            p < 0.94f -> { lift = 90f; back = 9f * (1f - easeIn((p - 0.84f) / 0.10f)) }
                            else -> lift = 90f * (1f - easeIn((p - 0.94f) / 0.06f))
                        }
                    } else {
                        when {
                            t < 0.18f -> lift = 90f * easeOut(t / 0.18f)
                            t < 0.40f -> { lift = 90f; back = 9f * easeOut((t - 0.18f) / 0.22f) }
                            t < 0.55f -> { lift = 90f; back = 9f }
                            t < 0.80f -> { lift = 90f; back = 9f * (1f - easeIn((t - 0.55f) / 0.25f)) }
                            t < 1.0f -> lift = 90f * (1f - easeIn((t - 0.80f) / 0.20f))
                        }
                    }
                    // 抬起拉机柄（绕枪管轴转）→ 向后拉 → 推回 → 放下
                    val pv = pivot("bolt")
                    local.translate(pv[0], pv[1], pv[2]).rotateX(-lift).translate(-back, 0f, 0f).translate(-pv[0], -pv[1], -pv[2])
                }
                "mag" -> {
                    val d = magDrop(p, 7f) ?: return false
                    if (d != 0f) dropAlong(pivot("mag"), 0f, d)
                }
                "trigger" -> triggerPull(t, 0.1f)
            }
            Kind.REVOLVER -> when (name) {
                "cyl" -> {
                    var swing = 0f
                    if (p >= 0f) {
                        swing = when {
                            p < 0.20f -> 100f * easeOut(p / 0.20f)                         // 甩出弹巢（向枪的左侧）
                            p < 0.75f -> 100f
                            else -> 100f * (1f - easeIn((p - 0.75f) / 0.25f))
                        }
                    }
                    // 每击发一次弹巢转 60°
                    val indexAngle = sim.shots * 60f - 60f * (1f - easeOut((t / 0.10f).coerceIn(0f, 1f)))
                    val pv = pivot("cyl")
                    local.translate(pv[0], pv[1], pv[2]).rotateY(swing).rotateX(indexAngle).translate(-pv[0], -pv[1], -pv[2])
                }
                "hammer" -> pivotRotateZ(pivot("hammer"), if (t < 0.12f) 0f else 35f * ease01((t - 0.12f) / 0.06f))
                "trigger" -> triggerPull(t, 0.1f)
            }
        }
        return true
    }

    /** 换弹进度 p 对应的弹匣下移量（厘米）；null = 手里没弹匣 */
    private fun magDrop(p: Float, max: Float): Float? {
        if (p < 0f) return 0f
        return when {
            p < 0.16f -> max * easeIn(p / 0.16f)
            p < 0.50f -> null
            p < 0.74f -> max * (1f - easeOut((p - 0.50f) / 0.24f))
            else -> 0f
        }
    }

    private fun triggerPull(t: Float, hold: Float) = pivotRotateZ(pivot("trigger"), if (t < hold) -8f else 0f)

    private fun pivot(name: String): FloatArray = sim.weapon.model.pivots[name] ?: ZERO3

    /** 绕 pivot 竖直转 deg 度（Z 轴） */
    private fun pivotRotateZ(pv: FloatArray, deg: Float) {
        local.translate(pv[0], pv[1], pv[2]).rotateZ(deg).translate(-pv[0], -pv[1], -pv[2])
    }

    /** 让部件沿"自己倾斜后的下方"移动 d 厘米（弹匣顺着握把方向掉出来） */
    private fun dropAlong(pv: FloatArray, rake: Float, d: Float) {
        local.translate(pv[0], pv[1], pv[2]).rotateZ(rake).translate(0f, -d, 0f).rotateZ(-rake).translate(-pv[0], -pv[1], -pv[2])
    }

    // ================================================================ 小工具

    private fun uploadStatic(data: FloatArray): Int {
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data)
        buf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return ids[0]
    }

    private fun bindAttrib(vbo: Int, loc: Int, size: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(loc)
        GLES20.glVertexAttribPointer(loc, size, GLES20.GL_FLOAT, false, size * 4, 0)
    }

    private fun sprite(
        tex: Int,
        ox: Float, oy: Float, oz: Float,
        xx: Float, xy: Float, xz: Float,
        yx: Float, yy: Float, yz: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        spriteProg.set3f("uOrigin", ox, oy, oz)
        spriteProg.set3f("uAxisX", xx, xy, xz)
        spriteProg.set3f("uAxisY", yx, yy, yz)
        spriteProg.set4f("uColor", r, g, b, a)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
    }

    private fun disableMeshAttribs() {
        GLES20.glDisableVertexAttribArray(meshProg.a("aPos"))
        GLES20.glDisableVertexAttribArray(meshProg.a("aNormal"))
        GLES20.glDisableVertexAttribArray(meshProg.a("aColor"))
    }

    /** 枪局部方向（模型坐标）→ 世界单位方向 */
    private fun localDir(x: Float, y: Float, z: Float, out: FloatArray) {
        gun.dir(x, y, z, out)
        norm(out)          // gun 里带等比缩放，归一化之后就没了
    }

    /** 从世界某点指向摄像机的单位向量 */
    private fun toCamera(p: FloatArray, out: FloatArray) {
        out[0] = eye[0] - p[0]
        out[1] = eye[1] - p[1]
        out[2] = eye[2] - p[2]
        norm(out)
    }

    /** 面向摄像机的右 / 上单位向量 */
    private fun billboard(x: Float, y: Float, z: Float, right: FloatArray, up: FloatArray) {
        v3[0] = eye[0] - x
        v3[1] = eye[1] - y
        v3[2] = eye[2] - z
        if (norm(v3) < 0.0001f) {
            v3[0] = 0f
            v3[1] = 0f
            v3[2] = 1f
        }
        cross(UP, v3, right)
        norm(right)
        cross(v3, right, up)
    }

    private fun norm(v: FloatArray): Float {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        if (l > 1e-6f) {
            v[0] /= l
            v[1] /= l
            v[2] /= l
        }
        return l
    }

    private fun cross(a: FloatArray, b: FloatArray, out: FloatArray) {
        val x = a[1] * b[2] - a[2] * b[1]
        val y = a[2] * b[0] - a[0] * b[2]
        val z = a[0] * b[1] - a[1] * b[0]
        out[0] = x
        out[1] = y
        out[2] = z
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private fun wrap(deg: Float): Float {
        var d = deg % 360f
        if (d < 0f) d += 360f
        return d
    }

    private fun expDecay(dt: Float, rate: Float) = Math.exp((-rate * dt).toDouble()).toFloat()

    private fun easeIn(t: Float) = t * t
    private fun easeOut(t: Float): Float {
        val c = 1f - t.coerceIn(0f, 1f)
        return 1f - c * c
    }

    private fun ease01(t: Float) = easeOut(t)

    companion object {
        private const val TAG = "smartpen2gun-renderer"
        const val FOV_Y = 32f
        const val FLOOR = -1.55f
        const val DEFAULT_YAW = 32f          // 枪口朝右前方（偏向画面里）
        const val DRAG_DEG_PER_WIDTH = 270f  // 横向拖满一屏 = 转 270°
        const val FIT_HEIGHT = 2.6f
        const val RACK = 0.80f               // 换弹进度到这儿开始上膛
        const val GRAVITY = 32f
        const val SHELL_LIFE = 7f
        const val MAX_SHELLS = 16
        const val TRACER_SPEED = 28f

        val BG_TOP = floatArrayOf(0.105f, 0.135f, 0.195f)
        val BG_BOTTOM = floatArrayOf(0.032f, 0.040f, 0.064f)
        val FLOOR_COL = floatArrayOf(0.075f, 0.090f, 0.130f)
        val GRID_COL = floatArrayOf(0.35f, 0.55f, 0.85f)
        val LIGHT_DIR = floatArrayOf(0.42f, 0.78f, 0.46f).also { normalizeIt(it) }
        val UP = floatArrayOf(0f, 1f, 0f)
        val ZERO3 = floatArrayOf(0f, 0f, 0f)

        private fun normalizeIt(v: FloatArray) {
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            v[0] /= l
            v[1] /= l
            v[2] /= l
        }
    }
}
