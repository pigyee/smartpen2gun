package com.pig810.smartpen2gun.sim

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.pig810.smartpen2gun.R

/**
 * 用 SoundPool 播放短音效：延迟低、可以叠放（连发时枪声尾音互相重叠）。
 * play() 可以在任何线程调用。
 */
class SoundBank(context: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(12)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val ids = HashMap<Int, Int>()
    private val ready = HashSet<Int>()

    init {
        val res = intArrayOf(
            R.raw.shot_pistol, R.raw.shot_revolver, R.raw.shot_smg, R.raw.shot_rifle,
            R.raw.shot_shotgun, R.raw.shot_sniper, R.raw.dry_fire, R.raw.mag_out, R.raw.mag_in,
            R.raw.bolt, R.raw.pump, R.raw.cyl_open, R.raw.cyl_close, R.raw.shell_in,
            R.raw.shell_drop, R.raw.ui_click,
        )
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) synchronized(ready) { ready.add(sampleId) }
        }
        for (r in res) ids[r] = pool.load(context, r, 1)
    }

    fun play(res: Int, volume: Float = 1f, rate: Float = 1f) {
        val id = ids[res] ?: return
        synchronized(ready) { if (id !in ready) return }
        pool.play(id, volume, volume, 1, 0, rate)
    }

    fun release() {
        pool.release()
    }
}
