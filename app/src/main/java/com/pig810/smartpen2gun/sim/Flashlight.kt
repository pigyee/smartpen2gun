package com.pig810.smartpen2gun.sim

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log

/**
 * 用手机后置 LED 闪光灯当枪口焰：开枪时点亮一下。
 * 走 CameraManager.setTorchMode()，不需要真正打开相机。
 *
 * 「哪个相机能当手电筒」以系统回调 onTorchStatusChanged() 为准——这个状态直接来自 native 相机服务。
 * 不能依赖 getCameraCharacteristics()：有些老 HAL 1.0 的机器上它会把相机参数映射成一个非法的
 * 帧率范围然后直接抛 IllegalArgumentException（实测 G6PRO/Android 8.1 就是这样，连系统自带的手电筒
 * 开关都因此初始化失败），但 setTorchMode 本身是好用的。
 *
 * 老机器上从调用 setTorchMode(true) 到 LED 真正亮起来可能有一百多毫秒，所以不是"请求后 N 毫秒关灯"，
 * 而是等 onTorchModeChanged 回调确认灯亮了再开始计时；另有一个兜底定时器防止回调不来时灯一直亮着。
 * 连发时每一发都会重新计时，所以灯会一直亮到停火。
 *
 * 这些跨进程调用偶尔会卡几十毫秒，全部放到单独的线程上做，免得拖慢渲染。
 * 需要 CAMERA 运行时权限；没有权限或设备没有闪光灯时 flash() 什么都不做。
 */
class Flashlight(context: Context) {
    private val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val declaredFlash = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    private val thread = HandlerThread("torch").apply { start() }
    private val handler = Handler(thread.looper)

    /** 用户开关（UI 线程写，其它线程读） */
    @Volatile
    var enabled = true

    /** 这台设备有没有能用的闪光灯（torch 线程写，其它线程读） */
    @Volatile
    var available = false
        private set

    /** 点灯失败时回调一次（torch 线程），让界面层提示用户 */
    var onFailure: ((String) -> Unit)? = null

    // 以下这些只在本类自己的线程上访问
    private var candidateId: String? = null
    private var requestedOn = false
    private var reportedFailure = false
    private val torchOk = HashMap<String, Boolean>()

    private val offTask = Runnable { setTorch(false) }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeUnavailable(id: String) {
            torchOk[id] = false
            Log.i(TAG, "torch unavailable: id=$id")
        }

        override fun onTorchModeChanged(id: String, on: Boolean) {
            // 注册时系统会对每个相机回调一次：收到的是这个（而不是 onTorchModeUnavailable）就说明它能当手电筒
            if (torchOk[id] == null) torchOk[id] = true
            if (candidateId == null && torchOk[id] == true) {
                candidateId = id
                available = true
            }
            Log.i(TAG, "torch mode: id=$id on=$on")
            if (id != candidateId) return
            if (on) {
                // 灯真的亮了：从这一刻起再亮 ON_MS
                handler.removeCallbacks(offTask)
                handler.postDelayed(offTask, ON_MS.toLong())
            } else {
                requestedOn = false
            }
        }
    }

    init {
        try {
            // 注册后系统会立刻把每个相机的手电筒可用状态回调过来（排在同一个 handler 上）
            cm.registerTorchCallback(torchCallback, handler)
        } catch (e: Exception) {
            Log.w(TAG, "registerTorchCallback failed", e)
        }
        handler.post { pickCamera() }
    }

    /** 选一个能当手电筒的相机。按可靠程度依次尝试，任何一步失败都只当"不知道" */
    private fun pickCamera() {
        val ids = try {
            cm.cameraIdList
        } catch (e: Exception) {
            Log.w(TAG, "cameraIdList failed", e)
            emptyArray()
        }
        // 1) 系统回调说这个相机能当手电筒（最可靠）
        for (id in ids) {
            if (torchOk[id] == true) {
                candidateId = id
                break
            }
        }
        // 2) camera2 特性：后置 + 有闪光灯。部分机器上这里会抛异常，逐个包住
        if (candidateId == null) {
            for (id in ids) {
                try {
                    val ch = cm.getCameraCharacteristics(id)
                    val flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    val back = ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                    if (flash && back) {
                        candidateId = id
                        break
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "getCameraCharacteristics($id) failed: $e")
                }
            }
        }
        // 3) 系统声明了有闪光灯（pm feature android.hardware.camera.flash）但上面没选出来：直接用第一个相机试
        if (candidateId == null && declaredFlash && ids.isNotEmpty()) {
            candidateId = ids[0]
        }
        available = candidateId != null
        Log.i(TAG, "picked camera=$candidateId available=$available declaredFlash=$declaredFlash ids=${ids.joinToString()}")
    }

    /** 开火时调用（任意线程）：亮一下。灯还亮着的时候再来一发就继续保持亮。 */
    fun flash() {
        if (!enabled || !available) return
        handler.removeCallbacks(offTask)
        handler.post { setTorch(true) }
        // 兜底：万一设备不回调，也保证会关
        handler.postDelayed(offTask, (ON_MS + FALLBACK_MS).toLong())
    }

    /** 页面退到后台时调用：马上关灯 */
    fun suspend() {
        handler.removeCallbacks(offTask)
        handler.post { setTorch(false) }
    }

    fun dispose() {
        handler.removeCallbacks(offTask)
        handler.post {
            setTorch(false)
            try {
                cm.unregisterTorchCallback(torchCallback)
            } catch (_: Exception) {
            }
            thread.quitSafely()
        }
    }

    private fun setTorch(on: Boolean) {
        val id = candidateId ?: return
        try {
            cm.setTorchMode(id, on)
            requestedOn = on
        } catch (e: Exception) {
            // 相机被别的程序占用 / 真没有闪光灯等情况：记下来并告诉界面层，画面里的枪口焰不受影响
            requestedOn = false
            if (on) {
                Log.e(TAG, "setTorchMode(true) failed for camera $id", e)
                if (!reportedFailure) {
                    reportedFailure = true
                    onFailure?.invoke("${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
    }

    companion object {
        private const val TAG = "smartpen2gun-torch"

        /** 灯真正亮起之后保持的时长；连发时因为不断续期，会一直亮到停火 */
        const val ON_MS = 90

        /** 请求之后最多等多久就强制关灯（设备不回调时的兜底） */
        const val FALLBACK_MS = 250

        fun hasPermission(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
}
