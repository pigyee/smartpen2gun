package com.pig810.smartpen2gun.scene

import com.pig810.smartpen2gun.gl.C
import com.pig810.smartpen2gun.gl.GunModel
import com.pig810.smartpen2gun.gl.ModelBuilder
import kotlin.math.cos
import kotlin.math.sin

/**
 * 程序化生成的枪模。全部由长方体/棱柱/多边形柱体拼成，不依赖任何模型文件。
 * 坐标单位是厘米：+X 朝枪口，Y=0 在枪管轴线上，+Z 是枪的右侧。
 */
object Models {
    private fun build(block: ModelBuilder.() -> Unit): GunModel = ModelBuilder().apply(block).build()

    /** M1911 式自动手枪 */
    val pistol: GunModel = build {
        part("body") {
            box(2.2f, 20.2f, -2.5f, -0.3f, -1.0f, 1.0f, C.STEEL)            // 套筒座
            box(2.0f, 6.2f, -2.5f, 1.4f, -1.05f, 1.05f, C.STEEL)            // 机匣尾部
            push(); translate(3.2f, -2.5f, 0f); rotateZ(-18f)               // 握把（后倾）
            box(0f, 4.6f, -8.6f, 1.5f, -1.55f, 1.55f, C.WOOD_DARK)
            pop()
            box(9.4f, 10.0f, -5.6f, -2.5f, -0.5f, 0.5f, C.STEEL)            // 扳机护圈
            box(7.0f, 10.0f, -5.6f, -5.1f, -0.5f, 0.5f, C.STEEL)
            cylX(20.2f, 21.75f, 0.9f, 0f, 0.75f, 14, C.STEEL_BRIGHT)       // 露出的枪管
            cylX(21.75f, 21.8f, 0.9f, 0f, 0.42f, 12, C.DARK)                // 膛口
        }
        part("slide") {
            box(0.8f, 21.4f, -0.5f, 2.2f, -1.1f, 1.1f, C.STEEL)
            box(20.6f, 21.2f, 2.2f, 2.75f, -0.15f, 0.15f, C.STEEL_BLACK)   // 前准星
            box(1.2f, 2.0f, 2.2f, 2.7f, -1.1f, 1.1f, C.STEEL_BLACK)        // 后照门
            box(13.2f, 16.6f, 0.2f, 1.6f, 1.06f, 1.14f, C.DARK)            // 抛壳口
            for (i in 0..4) box(1.6f + i * 0.5f, 1.85f + i * 0.5f, -0.2f, 2.0f, -1.14f, 1.14f, C.STEEL_BLACK)  // 套筒防滑槽
        }
        part("trigger") { box(8.3f, 8.8f, -4.9f, -3.2f, -0.3f, 0.3f, C.STEEL_BRIGHT) }
        part("hammer") {
            push(); translate(1.0f, -0.3f, 0f)
            box(-0.9f, 0.1f, -0.3f, 1.9f, -0.35f, 0.35f, C.STEEL_BLACK)
            pop()
        }
        part("mag") {
            push(); translate(3.2f, -2.5f, 0f); rotateZ(-18f)
            box(0.5f, 4.1f, -8.4f, 0f, -1.3f, 1.3f, C.STEEL)
            box(0.3f, 4.3f, -9.0f, -8.4f, -1.75f, 1.75f, C.STEEL_BLACK)    // 弹匣底板
            pop()
        }
        muzzle(21.8f, 0.9f, 0f)
        eject(14.8f, 1.3f, 1.3f)
        pivot("mag", 3.2f, -2.5f, 0f)
        pivot("hammer", 1.0f, -0.3f, 0f)
        pivot("trigger", 8.55f, -3.2f, 0f)
    }

    /** 6 英寸左轮（Python 风格） */
    val revolver: GunModel = build {
        part("body") {
            box(7.0f, 15.6f, 2.0f, 2.8f, -1.15f, 1.15f, C.STEEL_BRIGHT)     // 顶部梁
            box(6.6f, 8.4f, -2.6f, 2.8f, -1.15f, 1.15f, C.STEEL_BRIGHT)     // 机匣后部（弹巢前方）
            box(13.2f, 15.6f, -2.6f, 2.8f, -1.15f, 1.15f, C.STEEL_BRIGHT)   // 弹巢后壁
            box(7.0f, 15.6f, -2.6f, -1.9f, -1.15f, 1.15f, C.STEEL_BRIGHT)   // 底部
            cylX(15.6f, 29.9f, 0f, 0f, 1.0f, 14, C.STEEL_BRIGHT)           // 枪管
            cylX(29.9f, 30.05f, 0f, 0f, 0.5f, 12, C.DARK)                  // 膛口
            box(15.6f, 29.6f, -2.5f, -0.8f, -0.95f, 0.95f, C.STEEL_BRIGHT) // 枪管下护筒
            box(28.8f, 29.6f, 1.0f, 1.7f, -0.2f, 0.2f, C.STEEL_BLACK)      // 前准星
            box(6.6f, 7.6f, 2.8f, 3.4f, -0.9f, 0.9f, C.STEEL_BLACK)        // 后照门
            push(); translate(7.2f, -2.6f, 0f); rotateZ(-20f)              // 木握把
            box(0f, 4.8f, -9.6f, 2.0f, -1.5f, 1.5f, C.WOOD)
            box(0f, 5.4f, -10.0f, -6.0f, -1.65f, 1.65f, C.WOOD)
            pop()
            box(14.2f, 14.8f, -5.9f, -2.6f, -0.6f, 0.6f, C.STEEL_BRIGHT)   // 扳机护圈
            box(10.9f, 14.8f, -5.9f, -5.3f, -0.6f, 0.6f, C.STEEL_BRIGHT)
        }
        part("cyl") {
            push(); translate(8.4f, 0f, 0f)
            cylX(-1.2f, 0f, 0f, 0f, 0.9f, 10, C.STEEL_BRIGHT)              // 退壳杆座
            cylX(0f, 4.8f, 0f, 0f, 1.9f, 12, C.STEEL_BRIGHT)               // 弹巢
            for (i in 0 until 6) {                                         // 后端面的 6 个弹膛
                val a = Math.toRadians((i * 60 + 30).toDouble())
                cylX(4.8f, 4.86f, (1.1 * cos(a)).toFloat(), (1.1 * sin(a)).toFloat(), 0.42f, 8, C.DARK)
            }
            pop()
        }
        part("trigger") { box(12.9f, 13.4f, -5.0f, -3.2f, -0.3f, 0.3f, C.STEEL_BRIGHT) }
        part("hammer") {
            push(); translate(6.0f, 0.6f, 0f)
            box(-1.5f, -0.2f, -0.3f, 2.6f, -0.3f, 0.3f, C.STEEL_BLACK)
            pop()
        }
        muzzle(30.05f, 0f, 0f)
        eject(10.8f, 0.3f, -1.4f)
        pivot("cyl", 8.4f, 0f, 0f)
        pivot("hammer", 6.0f, 0.6f, 0f)
        pivot("trigger", 13.15f, -3.2f, 0f)
    }

    /** MP5A3 式冲锋枪（伸缩托） */
    val smg: GunModel = build {
        part("body") {
            box(21.0f, 52.0f, -1.6f, 0.9f, -2.05f, 2.05f, C.STEEL_BLACK)    // 机匣
            cylX(21.0f, 52.0f, 0.9f, 0f, 2.05f, 16, C.STEEL_BLACK)         // 圆顶
            box(29.0f, 47.5f, -4.6f, -1.6f, -1.9f, 1.9f, C.POLYMER)       // 下机匣 / 扳机座
            beamX(52.0f, 62.5f, -3.6f, -0.4f, 1.95f, -3.2f, -0.4f, 1.75f, C.POLYMER)  // 护木
            cylX(52.0f, 66.5f, 0.9f, 0f, 1.05f, 12, C.STEEL_BLACK)         // 拉机柄管
            cylX(62.5f, 67.9f, 0.9f, 0f, 0.72f, 12, C.STEEL)               // 枪管
            cylX(67.9f, 68.05f, 0.9f, 0f, 0.42f, 10, C.DARK)               // 膛口
            tubeX(63.4f, 64.8f, 3.75f, 0f, 1.25f, 0.95f, 12, C.STEEL_BLACK)  // 准星护环
            box(63.9f, 64.3f, 2.6f, 3.75f, -0.15f, 0.15f, C.STEEL_BLACK)   // 准星柱
            push(); translate(45.0f, 3.1f, 0f); rotateY(90f)               // 转鼓表尺
            cylX(-0.9f, 0.9f, 0f, 0f, 0.9f, 12, C.STEEL_BLACK)
            pop()
            push(); translate(31.0f, -4.6f, 0f); rotateZ(-18f)             // 握把
            box(0f, 4.4f, -10.0f, 1.2f, -1.35f, 1.35f, C.POLYMER)
            pop()
            box(37.4f, 38.0f, -7.6f, -4.6f, -0.5f, 0.5f, C.POLYMER)       // 扳机护圈
            box(34.9f, 38.0f, -7.6f, -7.1f, -0.5f, 0.5f, C.POLYMER)
            cylX(9.0f, 21.0f, 0.2f, -1.25f, 0.35f, 8, C.STEEL)             // 伸缩枪托导杆
            cylX(9.0f, 21.0f, 0.2f, 1.25f, 0.35f, 8, C.STEEL)
            box(7.0f, 9.0f, -5.2f, 2.6f, -1.9f, 1.9f, C.POLYMER)          // 托底板
            box(43.0f, 48.0f, -0.4f, 1.5f, 2.03f, 2.1f, C.DARK)            // 抛壳口
        }
        part("bolt") {
            box(57.5f, 59.3f, 0.3f, 1.5f, -1.9f, -0.9f, C.STEEL)            // 拉机柄（左侧）
            box(43.5f, 47.5f, -0.3f, 1.4f, 1.9f, 2.08f, C.STEEL_BRIGHT)   // 抛壳口里的枪机
        }
        part("trigger") { box(36.0f, 36.5f, -5.4f, -7.0f, -0.3f, 0.3f, C.STEEL) }
        part("mag") {                                                     // 30 发弧形弹匣
            push(); translate(41.5f, -4.6f, 0f); rotateZ(14f)
            box(0f, 4.6f, -11.0f, 1.0f, -1.1f, 1.1f, C.STEEL)
            translate(0f, -11.0f, 0f); rotateZ(24f)
            box(0f, 4.6f, -9.0f, 0.3f, -1.1f, 1.1f, C.STEEL)
            pop()
        }
        muzzle(68.05f, 0.9f, 0f)
        eject(45.5f, 0.6f, 2.3f)
        pivot("mag", 41.5f, -4.6f, 0f)
        pivot("trigger", 36.25f, -5.4f, 0f)
    }

    /** AK-47 式突击步枪（木质枪托/护木） */
    val rifle: GunModel = build {
        part("body") {
            box(30.0f, 52.0f, -3.2f, 1.8f, -1.8f, 1.8f, C.STEEL)           // 机匣
            cylX(30.5f, 50.5f, 1.6f, 0f, 1.75f, 14, C.STEEL)               // 防尘盖
            cylX(63.0f, 84.5f, 0.9f, 0f, 0.78f, 12, C.STEEL)               // 枪管
            cylX(52.0f, 68.5f, 2.5f, 0f, 0.85f, 10, C.STEEL)               // 导气管
            box(68.0f, 71.0f, -0.2f, 4.2f, -0.9f, 0.9f, C.STEEL)           // 导气箍
            box(78.0f, 80.5f, -0.3f, 4.6f, -0.9f, 0.9f, C.STEEL)           // 准星座
            box(79.0f, 79.6f, 4.6f, 6.6f, -0.2f, 0.2f, C.STEEL)            // 准星柱
            cylX(84.5f, 87.4f, 0.9f, 0f, 1.05f, 12, C.STEEL)               // 枪口制退器
            cylX(87.4f, 87.55f, 0.9f, 0f, 0.45f, 10, C.DARK)               // 膛口
            box(49.0f, 51.8f, 2.6f, 4.0f, -1.2f, 1.2f, C.STEEL)            // 表尺
            cylX(62.0f, 83.5f, -0.4f, 0f, 0.22f, 6, C.STEEL)               // 通条
            beamX(52.0f, 63.0f, -3.3f, 0.2f, 1.95f, -3.3f, 0.2f, 1.8f, C.WOOD_RED)   // 下护木
            beamX(52.0f, 63.0f, 3.4f, 4.4f, 1.5f, 3.4f, 4.4f, 1.3f, C.WOOD_RED)     // 上护木
            beamX(3.5f, 30.0f, -7.4f, 0.3f, 1.75f, -3.2f, 1.8f, 1.6f, C.WOOD_RED)   // 枪托
            box(2.6f, 3.6f, -7.6f, 0.5f, -1.8f, 1.8f, C.STEEL)             // 托底板
            push(); translate(36.0f, -3.2f, 0f); rotateZ(-22f)             // 握把
            box(0f, 4.2f, -8.4f, 1.7f, -1.25f, 1.25f, C.POLYMER)
            pop()
            box(44.6f, 45.2f, -6.0f, -3.2f, -0.5f, 0.5f, C.STEEL)         // 扳机护圈
            box(39.8f, 45.2f, -6.0f, -5.5f, -0.5f, 0.5f, C.STEEL)
            box(43.5f, 48.5f, -0.6f, 1.4f, 1.78f, 1.85f, C.DARK)          // 抛壳口
        }
        part("bolt") { box(38.5f, 40.1f, 0.2f, 1.4f, 1.8f, 2.7f, C.STEEL) }  // 拉机柄（右侧）
        part("trigger") { box(40.6f, 41.1f, -3.8f, -5.4f, -0.3f, 0.3f, C.STEEL) }
        part("mag") {                                                     // 30 发弧形弹匣
            push(); translate(44.8f, -3.2f, 0f); rotateZ(12f)
            box(0f, 5.2f, -10.5f, 1.0f, -1.15f, 1.15f, C.STEEL_MAG)
            translate(0f, -10.5f, 0f); rotateZ(26f)
            box(0f, 5.2f, -8.0f, 0.3f, -1.15f, 1.15f, C.STEEL_MAG)
            translate(0f, -8.0f, 0f); rotateZ(26f)
            box(0f, 5.2f, -3.2f, 0.3f, -1.15f, 1.15f, C.STEEL_MAG)
            pop()
        }
        muzzle(87.55f, 0.9f, 0f)
        eject(46.0f, 0.6f, 2.1f)
        pivot("mag", 44.8f, -3.2f, 0f)
        pivot("trigger", 40.85f, -3.8f, 0f)
    }

    /** M870 式泵动霰弹枪 */
    val shotgun: GunModel = build {
        part("body") {
            box(33.0f, 51.5f, -3.0f, 1.2f, -2.2f, 2.2f, C.STEEL_BLACK)     // 机匣
            cylX(33.0f, 51.5f, 1.2f, 0f, 2.2f, 14, C.STEEL_BLACK)         // 机匣圆顶
            cylX(51.5f, 105.9f, 1.6f, 0f, 1.05f, 14, C.STEEL_BLACK)       // 枪管
            cylX(105.9f, 106.05f, 1.6f, 0f, 0.62f, 12, C.DARK)            // 膛口
            box(52.0f, 105.0f, 2.55f, 2.85f, -0.25f, 0.25f, C.STEEL_BLACK)  // 顶部肋条
            box(104.8f, 105.4f, 2.85f, 3.45f, -0.3f, 0.3f, C.BRASS)       // 珠形准星
            cylX(51.5f, 88.0f, -1.4f, 0f, 0.95f, 12, C.STEEL_BLACK)       // 管状弹仓
            cylX(87.5f, 89.0f, -1.4f, 0f, 1.2f, 12, C.STEEL)              // 弹仓帽
            beamX(2.5f, 33.0f, -8.0f, 0.6f, 1.95f, -3.0f, 1.2f, 1.8f, C.WOOD)  // 枪托
            box(1.3f, 2.6f, -8.3f, 0.9f, -2.0f, 2.0f, C.RUBBER)           // 后坐垫
            box(40.2f, 40.8f, -5.8f, -3.0f, -0.5f, 0.5f, C.STEEL_BLACK)   // 扳机护圈
            box(34.6f, 40.8f, -5.8f, -5.3f, -0.5f, 0.5f, C.STEEL_BLACK)
            box(44.0f, 50.3f, -1.4f, 1.2f, 2.23f, 2.3f, C.DARK)           // 抛壳口
        }
        part("pump") {                                                    // 木制前托（泵动）
            beamX(63.0f, 81.0f, -4.6f, 0.6f, 2.05f, -4.6f, 0.6f, 2.05f, C.WOOD)
            for (i in 0..5) box(64.6f + i * 2.8f, 65.2f + i * 2.8f, -4.75f, 0.75f, -2.2f, 2.2f, C.WOOD_DARK)
        }
        part("trigger") { box(36.2f, 36.7f, -3.6f, -5.2f, -0.3f, 0.3f, C.STEEL_BLACK) }
        part("shell") {                                                   // 装填时能看到的霰弹
            cylX(0f, 5.5f, 0f, 0f, 0.95f, 12, C.HULL_RED)
            cylX(-0.8f, 0f, 0f, 0f, 0.98f, 12, C.BRASS)
        }
        muzzle(106.05f, 1.6f, 0f)
        eject(47.2f, 0.0f, 2.4f)
        pivot("trigger", 36.45f, -3.6f, 0f)
    }

    /** AWM 式栓动狙击步枪（带瞄准镜） */
    val sniper: GunModel = build {
        part("body") {
            beamX(0.0f, 46.0f, -8.5f, 1.8f, 1.9f, -6.4f, 3.0f, 1.9f, C.OLIVE)    // 枪托
            box(6.0f, 24.0f, 1.8f, 4.6f, -1.3f, 1.3f, C.OLIVE)            // 贴腮板
            box(-1.0f, 0.0f, -8.7f, 2.0f, -2.0f, 2.0f, C.RUBBER)          // 托底
            beamX(46.0f, 78.0f, -6.4f, 2.2f, 1.9f, -3.4f, 1.8f, 1.5f, C.OLIVE)  // 前托
            cylX(46.0f, 66.0f, 3.2f, 0f, 1.7f, 14, C.STEEL)               // 机匣
            box(46.0f, 66.0f, 1.5f, 3.2f, -1.7f, 1.7f, C.STEEL)
            cylX(66.0f, 114.5f, 3.2f, 0f, 1.25f, 14, C.STEEL)             // 枪管
            cylX(114.5f, 120.9f, 3.2f, 0f, 1.5f, 12, C.STEEL)             // 制退器
            for (i in 0..2) box(115.5f + i * 1.8f, 116.3f + i * 1.8f, 1.9f, 4.5f, -1.55f, 1.55f, C.DARK)
            cylX(120.9f, 121.05f, 3.2f, 0f, 0.6f, 10, C.DARK)             // 膛口
            cylX(36.0f, 60.0f, 8.2f, 0f, 1.7f, 16, C.STEEL_BLACK)         // 瞄准镜筒
            cylX(60.0f, 70.0f, 8.2f, 0f, 2.2f, 16, C.STEEL_BLACK)         // 物镜端
            cylX(33.0f, 36.0f, 8.2f, 0f, 1.95f, 16, C.STEEL_BLACK)        // 目镜端
            cylX(69.9f, 70.06f, 8.2f, 0f, 1.85f, 16, C.LENS)
            cylX(32.94f, 33.1f, 8.2f, 0f, 1.6f, 16, C.LENS)
            box(42.0f, 46.0f, 4.6f, 6.6f, -1.0f, 1.0f, C.STEEL_BLACK)     // 镜架
            box(56.0f, 60.0f, 4.6f, 6.6f, -1.0f, 1.0f, C.STEEL_BLACK)
            tubeX(42.3f, 45.7f, 8.2f, 0f, 2.05f, 1.75f, 14, C.STEEL_BLACK)  // 镜环
            tubeX(56.3f, 59.7f, 8.2f, 0f, 2.05f, 1.75f, 14, C.STEEL_BLACK)
            push(); translate(49.0f, 8.2f, 0f); rotateZ(90f)              // 高低转螺
            cylX(0f, 2.4f, 0f, 0f, 1.0f, 12, C.STEEL_BLACK)
            pop()
            push(); translate(49.0f, 8.2f, 0f); rotateY(-90f)             // 风偏转螺
            cylX(0f, 2.4f, 0f, 0f, 1.0f, 12, C.STEEL_BLACK)
            pop()
            push(); translate(36.5f, -6.4f, 0f); rotateZ(-24f)            // 握把
            box(0f, 4.6f, -9.2f, 1.5f, -1.35f, 1.35f, C.OLIVE)
            pop()
            box(52.2f, 52.8f, -8.9f, -6.4f, -0.5f, 0.5f, C.STEEL)         // 扳机护圈
            box(41.6f, 52.8f, -8.9f, -8.3f, -0.5f, 0.5f, C.STEEL)
            box(50.0f, 57.0f, 2.2f, 4.2f, 1.6f, 1.74f, C.DARK)            // 抛壳口
        }
        part("bolt") {
            push(); translate(48.0f, 3.2f, 0f)
            cylX(-2.0f, 6.0f, 0f, 0f, 1.3f, 12, C.STEEL_BRIGHT)           // 枪机
            push(); translate(0f, 0f, 1.6f); rotateY(-90f)                // 拉机柄（右侧）
            cylX(0f, 3.0f, 0f, 0f, 0.38f, 8, C.STEEL_BRIGHT)
            cylX(3.0f, 4.0f, 0f, 0f, 0.75f, 10, C.STEEL_BLACK)
            pop()
            pop()
        }
        part("trigger") { box(44.6f, 45.1f, -7.0f, -8.6f, -0.3f, 0.3f, C.STEEL) }
        part("mag") {
            box(54.0f, 61.0f, -10.2f, -4.5f, -1.7f, 1.7f, C.STEEL)
            box(53.6f, 61.4f, -10.9f, -10.2f, -1.9f, 1.9f, C.POLYMER)
        }
        muzzle(121.05f, 3.2f, 0f)
        eject(52.5f, 4.6f, 1.8f)
        pivot("bolt", 48.0f, 3.2f, 0f)
        pivot("mag", 57.5f, -6.4f, 0f)
        pivot("trigger", 44.85f, -7.0f, 0f)
    }
}
