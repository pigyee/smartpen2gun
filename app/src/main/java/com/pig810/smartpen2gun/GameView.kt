package com.pig810.smartpen2gun

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.pig810.smartpen2gun.sim.Input

/**
 * 画面区域的手势：
 *  - 单击 → 开一枪
 *  - 横向拖动 → 枪绕 Y 轴旋转（枪口方向跟着转）
 * 按住开火钮连发由 Activity 直接置位 [Input.triggerHeld]。
 */
class GameView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    GLSurfaceView(context, attrs) {
    var input: Input? = null

    /** 用户第一次碰到画面时回调一次（用来收起操作提示） */
    var onFirstTouch: (() -> Unit)? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var pointerId = -1
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var accum = 0f      // 不足 1 像素的拖动量先攒着

    init {
        setEGLContextClientVersion(2)
        // 8 位色深，暗背景不会出色带；设备没有这种配置时 GLSurfaceView 会自动退回 565
        setEGLConfigChooser(8, 8, 8, 0, 16, 0)
        preserveEGLContextOnPause = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val input = input ?: return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onFirstTouch?.invoke().also { onFirstTouch = null }
                pointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastX = event.x
                accum = 0f
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val i = event.findPointerIndex(pointerId)
                if (i < 0) return true
                val x = event.getX(i)
                val y = event.getY(i)
                if (!dragging) {
                    val dx = x - downX
                    val dy = y - downY
                    if (dx * dx + dy * dy > slop * slop) {
                        dragging = true
                        lastX = x      // 超出阈值的那一小段不算，避免起手跳一下
                    }
                }
                if (dragging) {
                    accum += x - lastX
                    lastX = x
                    val whole = accum.toInt()
                    accum -= whole
                    if (whole != 0) input.dragYaw(whole)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP && !dragging) input.tapFire()
                dragging = false
                pointerId = -1
            }
        }
        return true
    }
}
