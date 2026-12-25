package com.pig810.smartpen2gun

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Vibrator
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.pig810.smartpen2gun.sim.Flashlight
import com.pig810.smartpen2gun.sim.ShakeDetector
import com.pig810.smartpen2gun.sim.SimHost
import com.pig810.smartpen2gun.sim.SoundBank

/**
 * 横屏主界面：上面一层是 HUD（弹药、按钮），下面是 [GameView]。
 * 模拟逻辑跑在 GL 线程（见 [SceneRenderer]），这里通过 [SimHost] 接收声音/振动/闪光灯/HUD 请求。
 */
class MainActivity : Activity(), SimHost {

    private lateinit var glView: GameView
    private lateinit var renderer: SceneRenderer
    private lateinit var sound: SoundBank
    private lateinit var flashlight: Flashlight
    private var vibrator: Vibrator? = null
    private lateinit var prefs: SharedPreferences
    private var shakeDetector: ShakeDetector? = null
    private var resumed = false

    private lateinit var ammoBig: TextView
    private lateinit var ammoCap: TextView
    private lateinit var statusText: TextView
    private lateinit var weaponName: TextView
    private lateinit var weaponDots: TextView
    private lateinit var yawText: TextView
    private lateinit var hint: TextView
    private lateinit var torchChip: TextView
    private lateinit var shakeChip: TextView
    private lateinit var reloadButton: TextView

    // 合并同一帧内的多次刷新请求
    @Volatile
    private var hudPending = false
    @Volatile
    private var yawPending = false

    private val torchPref get() = prefs.getBoolean(KEY_TORCH, true)
    private val shakePref get() = prefs.getBoolean(KEY_SHAKE, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        ammoBig = findViewById(R.id.ammo_big)
        ammoCap = findViewById(R.id.ammo_cap)
        statusText = findViewById(R.id.status_text)
        weaponName = findViewById(R.id.weapon_name)
        weaponDots = findViewById(R.id.weapon_dots)
        yawText = findViewById(R.id.yaw_text)
        hint = findViewById(R.id.hint)
        torchChip = findViewById(R.id.torch_chip)
        shakeChip = findViewById(R.id.shake_chip)
        reloadButton = findViewById(R.id.reload_button)
        glView = findViewById(R.id.gl_view)

        sound = SoundBank(this)
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        flashlight = Flashlight(this)
        // available 是在 torch 线程上异步判定的，这里只看用户的开关和权限；设备真没有闪光灯时点开关会提示
        flashlight.enabled = torchPref && Flashlight.hasPermission(this)
        flashlight.onFailure = { msg ->
            runOnUiThread {
                if (!isDestroyed) Toast.makeText(this, getString(R.string.torch_failed, msg), Toast.LENGTH_LONG).show()
            }
        }

        renderer = SceneRenderer(this)
        glView.input = renderer.input
        glView.onFirstTouch = { runOnUiThread { hideHint() } }
        glView.setRenderer(renderer)
        // 调试用：直接进入某把武器
        //   adb shell am start -n com.pig810.smartpen2gun/.MainActivity --ei weapon 3
        val startWeapon = intent?.getIntExtra("weapon", -1) ?: -1
        if (startWeapon in Weapons.ALL.indices) renderer.input.selectWeapon(startWeapon)

        setupButtons()
        setChip(torchChip, R.string.torch, flashlight.enabled)
        applyShakeSetting()
        refreshHud()
        hint.postDelayed({ hideHint() }, 5000)

        // 闪光灯需要相机权限：第一次启动说明一下用途再申请
        if (flashlight.available && torchPref && !Flashlight.hasPermission(this)) {
            Toast.makeText(this, R.string.torch_rationale, Toast.LENGTH_LONG).show()
            requestCameraPermission()
        }
    }

    // ================================================================ 按钮

    private fun setupButtons() {
        val fire = findViewById<TextView>(R.id.fire_button)
        fire.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    hideHint()
                    renderer.input.triggerHeld.set(true)
                    v.isPressed = true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    renderer.input.triggerHeld.set(false)
                    v.isPressed = false
                }
            }
            true
        }
        reloadButton.setOnClickListener { renderer.input.reload() }
        findViewById<View>(R.id.prev_button).setOnClickListener { renderer.input.switchWeapon(-1) }
        findViewById<View>(R.id.next_button).setOnClickListener { renderer.input.switchWeapon(1) }
        torchChip.setOnClickListener { toggleTorch() }
        shakeChip.setOnClickListener { toggleShake() }
    }

    private fun hideHint() {
        if (hint.alpha > 0.01f) hint.animate().alpha(0f).setDuration(400L).start()
    }

    private fun toggleTorch() {
        if (!flashlight.available) {
            Toast.makeText(this, R.string.no_flash, Toast.LENGTH_SHORT).show()
            return
        }
        val turnOn = !flashlight.enabled
        if (turnOn && !Flashlight.hasPermission(this)) {
            Toast.makeText(this, R.string.torch_rationale, Toast.LENGTH_LONG).show()
            requestCameraPermission()
            return
        }
        flashlight.enabled = turnOn
        prefs.edit().putBoolean(KEY_TORCH, turnOn).apply()
        setChip(torchChip, R.string.torch, turnOn)
        if (turnOn) flashlight.flash()          // 闪一下，让用户知道灯能用
    }

    private fun requestCameraPermission() {
        requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAMERA) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        flashlight.enabled = granted && torchPref
        setChip(torchChip, R.string.torch, flashlight.enabled)
        Toast.makeText(this, if (granted) R.string.torch_granted else R.string.torch_denied, Toast.LENGTH_LONG).show()
    }

    private fun toggleShake() {
        val turnOn = !shakePref
        if (turnOn) {
            val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
            if (sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) {
                Toast.makeText(this, R.string.no_accelerometer, Toast.LENGTH_SHORT).show()
                return
            }
        }
        prefs.edit().putBoolean(KEY_SHAKE, turnOn).apply()
        applyShakeSetting()
    }

    private fun applyShakeSetting() {
        val on = shakePref
        setChip(shakeChip, R.string.shake, on)
        if (on) {
            if (shakeDetector == null) shakeDetector = ShakeDetector(this) { renderer.input.shakeFire() }
            if (resumed) shakeDetector?.start()
        } else {
            shakeDetector?.stop()
        }
    }

    private fun setChip(view: TextView, label: Int, on: Boolean) {
        (view.background as? GradientDrawable)?.setColor(if (on) 0x66FF9A1F.toInt() else 0x66101216)
        view.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt())
        view.text = getString(if (on) R.string.chip_on else R.string.chip_off, getString(label))
    }

    // ================================================================ HUD

    private fun refreshHud() {
        val sim = renderer.sim
        val w = sim.weapon
        val ammo = sim.ammo
        ammoBig.text = ammo.toString()
        ammoCap.text = "/ ${w.capacity}"
        ammoBig.setTextColor(
            when {
                ammo == 0 -> 0xFFFF5252.toInt()
                ammo * 4 <= w.capacity -> 0xFFFFC069.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
        )
        statusText.text = when {
            sim.reloading -> getString(R.string.reloading_hint)
            ammo == 0 -> getString(R.string.empty_hint)
            else -> ""
        }
        weaponName.text = w.label
        val sb = StringBuilder()
        for (i in Weapons.ALL.indices) sb.append(if (i == sim.index) '●' else '○')
        weaponDots.text = sb.toString()
        val canReload = sim.canReload()
        reloadButton.isEnabled = canReload
        reloadButton.alpha = if (canReload) 1f else 0.45f
    }

    private fun yawLabel(deg: Float): String {
        val a = ((deg % 360f) + 360f) % 360f
        val name = when {
            a < 22.5f || a >= 337.5f -> getString(R.string.yaw_right)
            a < 67.5f -> getString(R.string.yaw_right_front)
            a < 112.5f -> getString(R.string.yaw_front)
            a < 157.5f -> getString(R.string.yaw_left_front)
            a < 202.5f -> getString(R.string.yaw_left)
            a < 247.5f -> getString(R.string.yaw_left_back)
            a < 292.5f -> getString(R.string.yaw_back)
            else -> getString(R.string.yaw_right_back)
        }
        val signed = if (a > 180f) a - 360f else a          // 显示成 -180..180
        val num = signed.toInt()
        return getString(R.string.yaw_format, name, if (num >= 0) "+$num" else "$num")
    }

    // ================================================================ SimHost（GL 线程调用）

    override fun playSound(res: Int, volume: Float, rate: Float) = sound.play(res, volume, rate)

    @Suppress("DEPRECATION")
    override fun vibrate(ms: Long) {
        vibrator?.vibrate(ms)
    }

    override fun torchFlash() = flashlight.flash()

    override fun hudDirty() {
        if (hudPending) return
        hudPending = true
        runOnUiThread {
            hudPending = false
            if (!isDestroyed) refreshHud()
        }
    }

    override fun onRenderError(e: Throwable) {
        // GL 线程里出的异常默认会让整个 App 闪退。这里停掉渲染（见 SceneRenderer.failed），把错误记到文件并弹出来，
        // 真机没连 adb 时也能直接看到原因。
        val glThread = Thread.currentThread()
        Log.e(TAG, "render error", e)
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            val file = try {
                CrashLog.write(this, glThread, e, "render")
            } catch (_: Throwable) {
                null
            }
            val text = TextView(this).apply {
                setTextIsSelectable(true)
                textSize = 13f
                setPadding(48, 24, 48, 24)
                text = buildString {
                    appendLine("${e.javaClass.name}: ${e.message ?: ""}")
                    appendLine()
                    e.stackTrace.filter { it.className.startsWith("com.pig810.smartpen2gun") }.take(12).forEach { appendLine("  at $it") }
                    appendLine()
                    if (file != null) append("${getString(R.string.crash_saved)} ${file.absolutePath}")
                }
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle(R.string.render_error_title)
                .setView(text)
                .setPositiveButton(R.string.retry) { _, _ -> recreate() }
                .setNegativeButton(R.string.exit) { _, _ -> finish() }
                .setCancelable(false)
                .show()
        }
    }

    override fun onYaw(deg: Float) {
        if (yawPending) return
        yawPending = true
        runOnUiThread {
            yawPending = false
            if (!isDestroyed) yawText.text = yawLabel(deg)
        }
    }

    // ================================================================ 生命周期

    override fun onResume() {
        super.onResume()
        resumed = true
        glView.onResume()
        if (shakePref) shakeDetector?.start()
        enterImmersive()
    }

    override fun onPause() {
        glView.onPause()
        resumed = false
        shakeDetector?.stop()
        flashlight.suspend()
        renderer.input.reset()
        super.onPause()
    }

    override fun onDestroy() {
        flashlight.dispose()
        sound.release()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    /** 全屏沉浸：藏掉状态栏和导航栏 */
    private fun enterImmersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    companion object {
        private const val TAG = "smartpen2gun-main"
        private const val PREFS = "smartpen2gun"
        private const val KEY_TORCH = "torch"
        private const val KEY_SHAKE = "shake"
        private const val REQ_CAMERA = 100
    }
}
