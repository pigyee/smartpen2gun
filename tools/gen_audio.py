#!/usr/bin/env python3
"""合成 smartpen2gun 用到的全部音效（48kHz / 16bit / 单声道 WAV）。

用法:  python3 tools/gen_audio.py [输出目录]
默认输出到 app/src/main/res/raw/。只需要 numpy。

枪声 = 瞬态爆裂(crack) + 扫频带通噪声主体(body) + 下滑低频砰响(boom) + 卷积混响尾音(tail)，
最后过软削波增加密度。
"""
import os
import sys
import wave

import numpy as np

SR = 48000          # 多数手机的音频 HAL 原生采样率，免得重采样、拿不到低延迟通道
rng = np.random.default_rng(20261226)


def axis(dur):
    n = int(dur * SR)
    return n, np.arange(n) / SR


def conv(x, h):
    """FFT 卷积，结果长度与 x 相同。"""
    n = len(x) + len(h) - 1
    N = 1 << (n - 1).bit_length()
    y = np.fft.irfft(np.fft.rfft(x, N) * np.fft.rfft(h, N), N)
    return y[: len(x)]


def lp(x, fc):
    """一阶低通；fc 为标量或与 x 等长的数组(Hz)。"""
    fc = np.asarray(fc, dtype=np.float64)
    if fc.ndim == 0:
        a = 1.0 - np.exp(-2.0 * np.pi * float(fc) / SR)
        taps = max(8, int(6 / a))
        return conv(x, a * (1.0 - a) ** np.arange(taps))
    a = 1.0 - np.exp(-2.0 * np.pi * fc / SR)
    y = np.empty_like(x)
    acc = 0.0
    for i in range(len(x)):
        acc += a[i] * (x[i] - acc)
        y[i] = acc
    return y


def hp(x, fc):
    return x - lp(x, fc)


def bp(x, fc, ratio=0.4):
    lp_x = lp(x, fc)
    return lp_x - lp(lp_x, np.asarray(fc) * ratio)


def fade(x, fin=0.0005, fout=0.02):
    n = len(x)
    env = np.ones(n)
    a = int(fin * SR)
    b = int(fout * SR)
    if a:
        env[:a] = np.linspace(0, 1, a)
    if b:
        env[-b:] *= np.linspace(1, 0, b)
    return x * env


def normalize(x, peak=0.92):
    m = np.max(np.abs(x))
    return x * (peak / m) if m > 0 else x


def write_wav(path, x):
    x = np.clip(x, -1.0, 1.0)
    pcm = (x * 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())


def gunshot(dur, crack=1.0, body_tau=0.04, body_f0=1800, body_f1=380, boom_f0=150, boom_f1=48,
            boom_tau=0.07, boom=1.0, tail_tau=0.25, tail_gain=0.35, drive=2.5):
    n, t = axis(dur)
    noise = rng.standard_normal(n)

    # 1) crack：几毫秒内衰减完的宽带瞬态
    cr = noise * np.exp(-t / 0.0035)
    cr[0] += 4.0
    cr = hp(cr, 900)

    # 2) body：带通噪声，中心频率快速下扫
    fc = body_f1 + (body_f0 - body_f1) * np.exp(-t / 0.045)
    body = bp(noise, fc) * np.exp(-t / body_tau)
    body = body / (np.max(np.abs(body)) + 1e-9)

    # 3) boom：下滑正弦 + 低频噪声
    f = boom_f1 + (boom_f0 - boom_f1) * np.exp(-t / 0.07)
    phase = 2 * np.pi * np.cumsum(f) / SR
    thump = np.sin(phase) * np.exp(-t / boom_tau)
    rumble = lp(noise, 160) * np.exp(-t / (boom_tau * 2.0))
    rumble = rumble / (np.max(np.abs(rumble)) + 1e-9)
    boom_sig = 0.9 * thump + 1.2 * rumble

    direct = 0.8 * crack * cr / 4.0 + 0.9 * body + 0.9 * boom * boom_sig

    # 4) tail：用指数衰减的低通噪声当冲激响应做卷积混响
    ir_n = int(min(dur * 0.8, tail_tau * 3.5) * SR)
    ir_t = np.arange(ir_n) / SR
    ir = rng.standard_normal(ir_n) * np.exp(-ir_t / tail_tau)
    ir = lp(ir, 3200)
    pre = int(0.012 * SR)          # 12ms 预延迟，让爆裂音在前、回声在后
    ir = np.concatenate([np.zeros(pre), ir])
    # 只把直达声的前 ~150ms 送进混响：否则长枪的尾音会在一两百毫秒后越积越响（轰鸣渐强）
    send = direct * np.exp(-t / 0.05)
    tail = conv(send, ir)
    # 按能量配平：尾音起始的 RMS = tail_gain × 直达声起始的 RMS（这样瞬态突出、尾音自然衰减）
    w = int(0.06 * SR)
    r_direct = np.sqrt(np.mean(direct[:w] ** 2)) + 1e-9
    r_tail = np.sqrt(np.mean(tail[pre:pre + w] ** 2)) + 1e-9
    tail *= tail_gain * r_direct / r_tail

    mix = direct + tail
    out = np.tanh(mix * drive)
    out = fade(out, 0.0, 0.03)
    return normalize(out)


def click(freqs=(1900, 3200, 4700), tau=0.02, dur=0.12, noise_amp=1.0, ring_amp=0.6, lp_noise=6000):
    n, t = axis(dur)
    nz = hp(rng.standard_normal(n), 1500)
    nz = lp(nz, lp_noise) * np.exp(-t / 0.0035) * noise_amp
    ring = np.zeros(n)
    for i, f in enumerate(freqs):
        ring += np.sin(2 * np.pi * f * t + i) * np.exp(-t / (tau * (1 - 0.15 * i)))
    ring *= ring_amp / len(freqs) * 2.2
    x = nz + ring
    x *= 1.0 - np.exp(-t / 0.0004)
    return fade(x, 0.0, 0.01)


def thud(fc=420, tau=0.02, dur=0.1, amp=1.0):
    n, t = axis(dur)
    return amp * lp(rng.standard_normal(n), fc) * np.exp(-t / tau)


def place(base, x, at):
    i = int(at * SR)
    end = min(len(base), i + len(x))
    if i < len(base):
        base[i:end] += x[: end - i]
    return base


def mix(*parts):
    n = max(len(p) for p in parts)
    out = np.zeros(n)
    for p in parts:
        out[: len(p)] += p
    return out


def build_sounds():
    s = {}
    s["shot_pistol"] = gunshot(0.9, crack=1.0, body_tau=0.035, body_f0=2200, body_f1=420,
                               boom_f0=160, boom_f1=55, boom_tau=0.055, boom=0.8,
                               tail_tau=0.20, tail_gain=0.18, drive=1.9)
    s["shot_revolver"] = gunshot(1.3, crack=1.1, body_tau=0.06, body_f0=1700, body_f1=300,
                                 boom_f0=130, boom_f1=42, boom_tau=0.10, boom=1.25,
                                 tail_tau=0.34, tail_gain=0.22, drive=1.8)
    s["shot_smg"] = gunshot(0.6, crack=1.0, body_tau=0.022, body_f0=2600, body_f1=520,
                            boom_f0=190, boom_f1=70, boom_tau=0.04, boom=0.55,
                            tail_tau=0.14, tail_gain=0.12, drive=2.0)
    s["shot_rifle"] = gunshot(1.5, crack=1.25, body_tau=0.045, body_f0=2300, body_f1=360,
                              boom_f0=150, boom_f1=45, boom_tau=0.085, boom=1.2,
                              tail_tau=0.40, tail_gain=0.24, drive=1.8)
    s["shot_shotgun"] = gunshot(1.6, crack=0.8, body_tau=0.07, body_f0=1300, body_f1=220,
                                boom_f0=115, boom_f1=36, boom_tau=0.15, boom=1.5,
                                tail_tau=0.46, tail_gain=0.22, drive=1.7)
    s["shot_sniper"] = gunshot(2.2, crack=1.4, body_tau=0.05, body_f0=2400, body_f1=330,
                               boom_f0=140, boom_f1=40, boom_tau=0.11, boom=1.35,
                               tail_tau=0.62, tail_gain=0.26, drive=1.8)

    # ---- 机械音 ----
    s["dry_fire"] = mix(click((2300, 3700, 5100), tau=0.006, dur=0.10, ring_amp=0.5),
                        thud(900, 0.006, 0.05, 0.6))
    s["mag_out"] = mix(click((950, 1600, 2500), tau=0.014, dur=0.14, ring_amp=0.5),
                       thud(420, 0.022, 0.12, 0.9))
    s["mag_in"] = mix(click((2600, 4100, 5900), tau=0.022, dur=0.16, ring_amp=0.8),
                      place(np.zeros(int(0.16 * SR)), thud(600, 0.018, 0.08, 1.0), 0.012))
    bolt = np.zeros(int(0.30 * SR))
    place(bolt, click((1100, 1800, 2700), tau=0.012, dur=0.12, ring_amp=0.4), 0.0)
    place(bolt, thud(700, 0.02, 0.08, 0.8), 0.0)
    place(bolt, click((3100, 4900, 6800), tau=0.028, dur=0.14, ring_amp=0.9), 0.11)
    s["bolt"] = fade(bolt, 0.0, 0.02)
    pump = np.zeros(int(0.46 * SR))
    place(pump, click((700, 1200, 1900), tau=0.012, dur=0.12, ring_amp=0.35), 0.0)
    place(pump, thud(380, 0.03, 0.10, 1.1), 0.0)
    place(pump, click((1500, 2300, 3400), tau=0.018, dur=0.14, ring_amp=0.6), 0.27)
    place(pump, thud(500, 0.025, 0.10, 1.0), 0.27)
    s["pump"] = fade(pump, 0.0, 0.02)
    s["cyl_open"] = mix(click((1200, 2100, 3100), tau=0.03, dur=0.18, ring_amp=0.5),
                        thud(350, 0.03, 0.12, 0.5))
    s["cyl_close"] = mix(click((1700, 2900, 4300), tau=0.028, dur=0.18, ring_amp=0.8),
                         thud(520, 0.02, 0.10, 1.0))
    s["shell_in"] = click((3800, 5600, 7200), tau=0.012, dur=0.10, noise_amp=0.7, ring_amp=0.7)
    drop = np.zeros(int(0.32 * SR))
    for at, k in ((0.0, 1.0), (0.095, 0.55), (0.16, 0.3), (0.21, 0.16)):
        place(drop, click((4200, 6100, 8300), tau=0.014, dur=0.10, noise_amp=0.4, ring_amp=0.9) * k, at)
    s["shell_drop"] = fade(drop, 0.0, 0.02)
    s["ui_click"] = mix(click((1500, 2500), tau=0.008, dur=0.08, ring_amp=0.4), thud(800, 0.006, 0.05, 0.5))
    return s


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                                                "..", "app", "src", "main", "res", "raw")
    os.makedirs(out, exist_ok=True)
    for name, x in build_sounds().items():
        x = normalize(x)
        write_wav(os.path.join(out, name + ".wav"), x)
        rms = np.sqrt(np.mean(x ** 2))
        print(f"{name:14s} {len(x) / SR:5.2f}s  peak {np.max(np.abs(x)):.2f}  rms {rms:.3f}")


if __name__ == "__main__":
    main()
