package com.pig810.smartpen2gun

import com.pig810.smartpen2gun.sim.GunSim
import com.pig810.smartpen2gun.sim.Input
import com.pig810.smartpen2gun.sim.SimHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 状态机（弹药 / 射速 / 换弹时间线）的纯 JVM 测试，按 60fps 逐帧推进。
 */
class GunSimTest {

    private class Host : SimHost {
        val sounds = ArrayList<Int>()
        var torch = 0
        var dirty = 0
        override fun playSound(res: Int, volume: Float, rate: Float) {
            sounds.add(res)
        }
        override fun vibrate(ms: Long) {}
        override fun torchFlash() {
            torch++
        }
        override fun hudDirty() {
            dirty++
        }
        override fun onYaw(deg: Float) {}
        override fun onRenderError(e: Throwable) {}
    }

    private class Rig(weapon: Int) {
        val host = Host()
        val input = Input()
        val sim = GunSim(input, host)
        var ejected = 0
        var now = 0.0

        init {
            sim.select(weapon, 0.0)
            sim.onEjectAll = { ejected++ }
        }

        /** 以 60fps 推进 seconds 秒，返回期间击发的发数 */
        fun run(seconds: Float, held: Boolean = false): Int {
            var fired = 0
            input.triggerHeld.set(held)
            val steps = Math.round(seconds * 60)
            repeat(steps) {
                now += 1.0 / 60
                if (sim.update(now, 1f / 60)) fired++
            }
            input.triggerHeld.set(false)
            return fired
        }
    }

    @Test
    fun pistolFiresAtItsRateEmptiesAndAutoReloads() {
        val r = Rig(0)                                  // M1911：8 发，350rpm
        r.run(0.3f)                                     // 过掉换枪后的短锁定
        assertEquals(0, r.host.torch)
        assertEquals(6, r.run(1.0f, held = true))       // 350rpm ≈ 每 0.171s 一发
        assertEquals(2, r.sim.ammo)
        r.run(0.5f, held = true)                        // 剩下两发打空
        assertEquals(0, r.sim.ammo)
        assertTrue(r.sim.slideLocked)
        r.run(0.8f)                                     // 打空 0.7s 后自动换弹
        assertTrue(r.sim.reloading)
        r.run(2.0f)
        assertEquals(8, r.sim.ammo)
        assertFalse(r.sim.reloading)
        assertFalse(r.sim.slideLocked)
        assertEquals("每发都要闪一次灯", 8, r.host.torch)
    }

    @Test
    fun pullingTriggerOnEmptyOnlyClicks() {
        val r = Rig(0)
        r.run(0.3f)
        r.run(1.0f, held = true)
        r.run(0.5f, held = true)                        // 打空之后扳机还扣着
        assertEquals(8, r.host.torch)                   // 空仓不再触发闪光灯
        assertEquals("空仓扣扳机只有一声'咔'", 1, r.host.sounds.count { it == R.raw.dry_fire })
        assertEquals(0, r.sim.ammo)
    }

    @Test
    fun manualReloadRestoresMagAndPlaysCues() {
        val r = Rig(3)                                  // AK-47：30 发，600rpm
        r.run(0.3f)
        val fired = r.run(0.5f, held = true)
        assertTrue(fired in 5..6)
        assertTrue(r.sim.ammo in 24..25)
        assertTrue(r.sim.canReload())
        r.input.reload()
        r.run(0.05f)
        assertTrue(r.sim.reloading)
        assertFalse(r.sim.canReload())
        r.run(2.7f)
        assertEquals(30, r.sim.ammo)
        assertFalse(r.sim.reloading)
        assertTrue(r.host.sounds.contains(R.raw.mag_out))
        assertTrue(r.host.sounds.contains(R.raw.mag_in))
        assertFalse("没打空就不该拉枪机", r.host.sounds.contains(R.raw.bolt))
    }

    @Test
    fun emptyMagReloadRacksTheBolt() {
        val r = Rig(2)                                  // MP5：30 发，800rpm
        r.run(0.3f)
        r.run(3.0f, held = true)                        // 打空
        r.run(3.0f)                                     // 自动换弹完成
        assertEquals(30, r.sim.ammo)
        assertTrue(r.host.sounds.contains(R.raw.bolt))
    }

    @Test
    fun shotgunReloadsShellByShellAndCanBeInterrupted() {
        val r = Rig(4)                                  // M870：6 发，每发装填 0.5s
        r.run(0.3f)
        assertEquals(2, r.run(1.0f, held = true))       // 65rpm ≈ 0.92s 一发
        assertEquals(4, r.sim.ammo)
        r.input.reload()
        r.run(0.05f)
        assertEquals(2, r.sim.reloadRounds)
        assertEquals(1.9f, r.sim.reloadDur, 0.001f)
        r.run(0.6f)
        assertEquals("装进去一发", 5, r.sim.ammo)
        assertTrue(r.sim.reloading)
        assertEquals(1, r.run(0.3f, held = true))       // 扣扳机打断换弹
        assertFalse(r.sim.reloading)
        assertEquals("打断的那一枪打掉一发", 4, r.sim.ammo)
    }

    @Test
    fun revolverReloadSwingsOutCylinder() {
        val r = Rig(1)                                  // Python：6 发
        r.run(0.3f)
        assertEquals(4, r.run(1.0f, held = true))       // 200rpm = 0.3s 一发
        r.input.reload()
        r.run(0.5f)
        assertTrue(r.sim.reloading)
        assertEquals(1, r.ejected)                      // 弹巢甩出时倒出一把弹壳
        r.run(3.0f)
        assertEquals(6, r.sim.ammo)
        assertFalse(r.sim.reloading)
        assertTrue(r.host.sounds.contains(R.raw.cyl_open))
        assertTrue(r.host.sounds.contains(R.raw.cyl_close))
        assertTrue(r.host.sounds.contains(R.raw.shell_in))
    }

    @Test
    fun switchingWeaponsKeepsEachMag() {
        val r = Rig(0)
        r.run(0.3f)
        r.run(0.5f, held = true)                        // 手枪打掉 3 发
        assertEquals(5, r.sim.ammo)
        r.input.switchWeapon(1)
        r.run(0.05f)
        assertEquals(1, r.sim.index)
        assertEquals(6, r.sim.ammo)
        r.input.switchWeapon(-1)
        r.run(0.05f)
        assertEquals(0, r.sim.index)
        assertEquals("切回来还是刚才的 5 发", 5, r.sim.ammo)
    }
}
