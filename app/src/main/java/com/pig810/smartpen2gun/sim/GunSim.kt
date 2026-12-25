package com.pig810.smartpen2gun.sim

import com.pig810.smartpen2gun.Kind
import com.pig810.smartpen2gun.R
import com.pig810.smartpen2gun.Weapon
import com.pig810.smartpen2gun.Weapons
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** 渲染线程向 Activity 发出的回调：声音、振动、闪光灯、刷新 HUD */
interface SimHost {
    fun playSound(res: Int, volume: Float = 1f, rate: Float = 1f)
    fun vibrate(ms: Long)
    fun torchFlash()
    fun hudDirty()
    /** 枪绕 Y 轴的角度变了（度）：0 = 枪口朝右，90 = 朝前，180 = 朝左，270 = 朝镜头 */
    fun onYaw(deg: Float)

    /** GL 线程里出了异常。默认会让整个 App 闪退，所以渲染器接住之后交给界面层记录并展示 */
    fun onRenderError(e: Throwable)
}

/**
 * 跨线程输入。UI 线程（或传感器线程）只负责置位，GL 线程每帧把它们取走。
 */
class Input {
    val triggerHeld = AtomicBoolean(false)
    private val tapFire = AtomicBoolean(false)
    private val shakeFire = AtomicBoolean(false)
    private val reload = AtomicBoolean(false)
    private val switchDir = AtomicInteger(0)
    private val select = AtomicInteger(-1)
    private val yawPx = AtomicInteger(0)

    fun tapFire() = tapFire.set(true)
    fun shakeFire() = shakeFire.set(true)
    fun reload() = reload.set(true)
    fun switchWeapon(dir: Int) = switchDir.set(dir)
    fun selectWeapon(index: Int) = select.set(index)

    /** 手指横向拖动了 px 像素，用来改变绕 Y 轴的角度 */
    fun dragYaw(px: Int) {
        if (px != 0) yawPx.getAndAdd(px)
    }

    fun consumeTapFire() = tapFire.getAndSet(false)
    fun consumeShakeFire() = shakeFire.getAndSet(false)
    fun consumeReload() = reload.getAndSet(false)
    fun consumeSwitch() = switchDir.getAndSet(0)
    fun consumeSelect() = select.getAndSet(-1)
    fun consumeYawPx() = yawPx.getAndSet(0)

    fun reset() {
        triggerHeld.set(false)
        tapFire.set(false)
        shakeFire.set(false)
        reload.set(false)
        switchDir.set(0)
        select.set(-1)
        yawPx.set(0)
    }
}

/**
 * 武器状态机：弹药、射速、换弹时间线。只跑在 GL 线程里。
 */
class GunSim(val input: Input, private val host: SimHost) {
    private class Cue(val t: Float, val run: () -> Unit)

    val weapons: List<Weapon> = Weapons.ALL
    private val mags = IntArray(weapons.size) { weapons[it].capacity }

    var index = 0
        private set
    val weapon: Weapon get() = weapons[index]

    @Volatile
    var ammo = mags[0]
        private set

    @Volatile
    var reloading = false
        private set
    var reloadT = 0f
        private set          // 换弹已经进行的时间（秒）
    var reloadDur = 0f
        private set
    var reloadRounds = 0
        private set          // 这次换弹开始时缺多少发

    var cycleT = 99f
        private set          // 距上一发击发过了多久（秒）
    var slideLocked = false
        private set          // 打空后套筒/枪机挂在后方
    var shots = 0
        private set          // 本武器累计击发数（左轮弹巢按它转）

    /** 左轮换弹打开弹巢时回调一次（渲染层借此抛出一把弹壳） */
    var onEjectAll: (() -> Unit)? = null

    private var nextFireAt = 0.0
    private var lockUntil = 0.0
    private var autoReloadAt = -1.0
    private val cues = ArrayList<Cue>()
    private var cueIdx = 0
    private val rnd = Random()

    /** 每帧调用；返回这一帧是否击发了一发 */
    fun update(now: Double, dt: Float): Boolean {
        var fired = false
        cycleT += dt
        if (now >= lockUntil) {
            if (input.consumeTapFire()) fired = fire(now) || fired
            if (input.consumeShakeFire()) fired = fire(now) || fired
            if (input.triggerHeld.get()) fired = fire(now) || fired
        }
        if (input.consumeReload()) reload(now)
        val dir = input.consumeSwitch()
        if (dir != 0) switch(dir, now)
        val sel = input.consumeSelect()
        if (sel in weapons.indices) select(sel, now)
        if (autoReloadAt > 0 && now >= autoReloadAt) {
            autoReloadAt = -1.0
            reload(now)
        }
        if (reloading) {
            reloadT += dt
            while (cueIdx < cues.size && cues[cueIdx].t <= reloadT) {
                cues[cueIdx].run()
                cueIdx++
            }
            if (reloadT >= reloadDur) {
                reloading = false
                slideLocked = false
                host.hudDirty()
            }
        }
        return fired
    }

    fun canReload() = !reloading && ammo < weapon.capacity

    private fun fire(now: Double): Boolean {
        val w = weapon
        if (reloading) {
            // 霰弹枪是逐发装填的：只要已经有弹就能打断换弹开火
            if (!(w.kind == Kind.SHOTGUN && ammo > 0)) return false
            cancelReload()
        }
        if (now < nextFireAt) return false
        if (ammo <= 0) {
            host.playSound(R.raw.dry_fire, 0.8f)
            nextFireAt = now + 0.3
            if (autoReloadAt <= 0) autoReloadAt = now + 0.4
            return false
        }
        ammo--
        shots++
        cycleT = 0f
        slideLocked = ammo == 0 && (w.kind == Kind.PISTOL || w.kind == Kind.SMG || w.kind == Kind.RIFLE)
        nextFireAt = now + 60.0 / w.rpm
        // 枪声固定原速播放：SoundPool 的变速靠重采样实现，一旦变速就拿不到系统的低延迟通道
        host.playSound(w.shotSound, w.shotVolume)
        host.vibrate(w.vibrateMs)
        host.torchFlash()
        if (ammo == 0) autoReloadAt = now + 0.7
        host.hudDirty()
        return true
    }

    private fun reload(now: Double): Boolean {
        val w = weapon
        if (reloading || ammo >= w.capacity || now < lockUntil) return false
        autoReloadAt = -1.0
        reloading = true
        reloadT = 0f
        cueIdx = 0
        cues.clear()
        val missing = w.capacity - ammo
        reloadRounds = missing
        when (w.kind) {
            Kind.SHOTGUN -> {
                // 一发一发往管状弹仓里塞，每发 reloadTime 秒；塞完拉一次前托
                val per = w.reloadTime
                reloadDur = missing * per + 0.9f
                for (i in 0 until missing) {
                    val at = i * per
                    cues.add(Cue(at + per * 0.72f) { host.playSound(R.raw.shell_in, 0.8f, 0.95f + rnd.nextFloat() * 0.1f) })
                    cues.add(Cue(at + per * 0.9f) { ammo++; host.hudDirty() })
                }
                cues.add(Cue(missing * per + 0.25f) { host.playSound(R.raw.pump, 0.9f) })
            }
            Kind.REVOLVER -> {
                // 甩出弹巢 → 逐个弹膛装弹 → 合上
                reloadDur = w.reloadTime
                cues.add(Cue(0.3f) { host.playSound(R.raw.cyl_open, 0.9f); onEjectAll?.invoke() })
                for (i in 0 until missing) {
                    val at = 0.8f + i * 0.28f
                    cues.add(Cue(at) { host.playSound(R.raw.shell_in, 0.7f, 0.95f + rnd.nextFloat() * 0.1f) })
                    cues.add(Cue(at + 0.1f) { ammo++; host.hudDirty() })
                }
                cues.add(Cue(reloadDur - 0.25f) { host.playSound(R.raw.cyl_close, 0.9f) })
            }
            Kind.SNIPER -> {
                // 开栓 → 插弹匣 → 关栓
                reloadDur = w.reloadTime
                cues.add(Cue(0.12f) { host.playSound(R.raw.bolt, 0.8f) })
                cues.add(Cue(reloadDur * 0.58f) { ammo = w.capacity; host.playSound(R.raw.mag_in, 0.9f); host.hudDirty() })
                cues.add(Cue(reloadDur * 0.86f) { host.playSound(R.raw.bolt, 0.9f) })
            }
            else -> {
                // 拔弹匣 → 插新弹匣 → （打空时）上膛
                reloadDur = w.reloadTime
                val rack = ammo == 0
                cues.add(Cue(0.10f) { host.playSound(R.raw.mag_out, 0.9f) })
                cues.add(Cue(reloadDur * 0.62f) { ammo = w.capacity; host.playSound(R.raw.mag_in, 1f); host.hudDirty() })
                if (rack) {
                    cues.add(Cue(reloadDur * 0.80f) {
                        host.playSound(if (w.kind == Kind.PISTOL) R.raw.mag_in else R.raw.bolt, 0.8f, 1.1f)
                    })
                }
            }
        }
        host.hudDirty()
        return true
    }

    private fun cancelReload() {
        if (!reloading) return
        reloading = false
        cues.clear()
        host.hudDirty()
    }

    private fun switch(dir: Int, now: Double) = select((index + dir + weapons.size) % weapons.size, now)

    fun select(i: Int, now: Double) {
        mags[index] = ammo
        cancelReload()
        index = i
        ammo = mags[index]
        shots = 0
        cycleT = 99f
        slideLocked = ammo == 0
        nextFireAt = 0.0
        autoReloadAt = -1.0
        lockUntil = now + 0.2
        host.playSound(R.raw.ui_click, 0.7f)
        host.hudDirty()
    }
}
