package com.pig810.smartpen2gun

import com.pig810.smartpen2gun.gl.GunModel
import com.pig810.smartpen2gun.scene.Models

enum class Kind { PISTOL, REVOLVER, SMG, RIFLE, SHOTGUN, SNIPER }

/**
 * 一把武器的全部参数。
 * @param rpm     射速（发/分）。半自动武器按住扳机也按这个节奏打；泵动/栓动武器用它表示整个循环时间。
 * @param kick    后坐位移（场景单位）  @param pitch 后坐上跳角度（度）  @param shake 镜头抖动幅度
 * @param flash   枪口焰大小倍率
 */
class Weapon(
    val id: String,
    val label: String,
    val kind: Kind,
    val capacity: Int,
    val rpm: Float,
    val auto: Boolean,
    val reloadTime: Float,
    val shotSound: Int,
    val shotVolume: Float,
    val vibrateMs: Long,
    val kick: Float,
    val pitch: Float,
    val shake: Float,
    val flash: Float,
    val model: GunModel,
)

object Weapons {
    val ALL: List<Weapon> = listOf(
        Weapon(
            "M1911", "M1911 · 自动手枪", Kind.PISTOL, capacity = 8, rpm = 350f, auto = false, reloadTime = 1.9f,
            shotSound = R.raw.shot_pistol, shotVolume = 0.9f, vibrateMs = 40,
            kick = 0.10f, pitch = 2.5f, shake = 0.020f, flash = 0.9f, model = Models.pistol,
        ),
        Weapon(
            "Python .357", "Python .357 · 左轮", Kind.REVOLVER, capacity = 6, rpm = 200f, auto = false, reloadTime = 3.2f,
            shotSound = R.raw.shot_revolver, shotVolume = 1.0f, vibrateMs = 70,
            kick = 0.16f, pitch = 4.0f, shake = 0.035f, flash = 1.2f, model = Models.revolver,
        ),
        Weapon(
            "MP5", "MP5 · 冲锋枪", Kind.SMG, capacity = 30, rpm = 800f, auto = true, reloadTime = 2.3f,
            shotSound = R.raw.shot_smg, shotVolume = 0.75f, vibrateMs = 28,
            kick = 0.06f, pitch = 1.4f, shake = 0.012f, flash = 0.75f, model = Models.smg,
        ),
        Weapon(
            "AK-47", "AK-47 · 突击步枪", Kind.RIFLE, capacity = 30, rpm = 600f, auto = true, reloadTime = 2.6f,
            shotSound = R.raw.shot_rifle, shotVolume = 1.0f, vibrateMs = 45,
            kick = 0.11f, pitch = 2.8f, shake = 0.024f, flash = 1.1f, model = Models.rifle,
        ),
        Weapon(
            "M870", "M870 · 泵动霰弹枪", Kind.SHOTGUN, capacity = 6, rpm = 65f, auto = false, reloadTime = 0.5f,
            shotSound = R.raw.shot_shotgun, shotVolume = 1.0f, vibrateMs = 90,
            kick = 0.20f, pitch = 5.0f, shake = 0.040f, flash = 1.5f, model = Models.shotgun,
        ),
        Weapon(
            "AWM", "AWM · 栓动狙击枪", Kind.SNIPER, capacity = 5, rpm = 40f, auto = false, reloadTime = 3.4f,
            shotSound = R.raw.shot_sniper, shotVolume = 1.0f, vibrateMs = 80,
            kick = 0.18f, pitch = 4.5f, shake = 0.040f, flash = 1.4f, model = Models.sniper,
        ),
    )
}
