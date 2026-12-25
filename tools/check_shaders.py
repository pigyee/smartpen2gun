#!/usr/bin/env python3
"""在电脑上用 EGL + OpenGL ES 2.0 校验 app 里的着色器。

从 Programs.kt 里原样提取 GLSL 源码，逐个编译、链接，再用最简单的几何各画一帧并读回像素。
Mesa 的 GLSL 前端比不少手机驱动更严格，这里能过基本就能过。

用法:  python3 tools/check_shaders.py
"""
import ctypes
import os
import re
import sys
from ctypes import byref, c_char_p, c_float, c_int, c_ubyte, c_uint, c_void_p

EGL = ctypes.CDLL("libEGL.so.1")
GL = ctypes.CDLL("libGLESv2.so.2")

# ---- EGL 常量 ----
EGL_DEFAULT_DISPLAY = 0
EGL_NONE = 0x3038
EGL_SURFACE_TYPE = 0x3033
EGL_PBUFFER_BIT = 0x0001
EGL_RENDERABLE_TYPE = 0x3040
EGL_OPENGL_ES2_BIT = 0x0004
EGL_OPENGL_ES_API = 0x30A0
EGL_WIDTH, EGL_HEIGHT = 0x3057, 0x3056
EGL_CONTEXT_CLIENT_VERSION = 0x3098

# ---- GL 常量 ----
GL_VERTEX_SHADER, GL_FRAGMENT_SHADER = 0x8B31, 0x8B30
GL_COMPILE_STATUS, GL_LINK_STATUS = 0x8B81, 0x8B82
GL_ARRAY_BUFFER, GL_STATIC_DRAW = 0x8892, 0x88E4
GL_TEXTURE_2D, GL_RGBA, GL_UNSIGNED_BYTE = 0x0DE1, 0x1908, 0x1401
GL_FLOAT, GL_FALSE, GL_TRUE = 0x1406, 0, 1
GL_COLOR_BUFFER_BIT, GL_DEPTH_BUFFER_BIT = 0x4000, 0x0100
GL_NEAREST, GL_CLAMP_TO_EDGE, GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER = 0x2600, 0x812F, 0x2801, 0x2800
GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T = 0x2802, 0x2803


def fn(lib, name, restype=None, argtypes=None):
    f = getattr(lib, name)
    f.restype = restype
    f.argtypes = argtypes
    return f


eglGetDisplay = fn(EGL, "eglGetDisplay", c_void_p, [c_void_p])
eglInitialize = fn(EGL, "eglInitialize", c_uint, [c_void_p, ctypes.POINTER(c_int), ctypes.POINTER(c_int)])
eglChooseConfig = fn(EGL, "eglChooseConfig", c_uint, [c_void_p, ctypes.POINTER(c_int), ctypes.POINTER(c_void_p), c_int, ctypes.POINTER(c_int)])
eglBindAPI = fn(EGL, "eglBindAPI", c_uint, [c_uint])
eglCreateContext = fn(EGL, "eglCreateContext", c_void_p, [c_void_p, c_void_p, c_void_p, ctypes.POINTER(c_int)])
eglCreatePbufferSurface = fn(EGL, "eglCreatePbufferSurface", c_void_p, [c_void_p, c_void_p, ctypes.POINTER(c_int)])
eglMakeCurrent = fn(EGL, "eglMakeCurrent", c_uint, [c_void_p, c_void_p, c_void_p, c_void_p])
eglGetError = fn(EGL, "eglGetError", c_int)

glGetString = fn(GL, "glGetString", c_char_p, [c_uint])
glGetError = fn(GL, "glGetError", c_uint)
glViewport = fn(GL, "glViewport", None, [c_int, c_int, c_int, c_int])
glClearColor = fn(GL, "glClearColor", None, [c_float] * 4)
glClear = fn(GL, "glClear", None, [c_uint])
glEnable = fn(GL, "glEnable", None, [c_uint])
glCreateShader = fn(GL, "glCreateShader", c_uint, [c_uint])
glShaderSource = fn(GL, "glShaderSource", None, [c_uint, c_int, ctypes.POINTER(c_char_p), ctypes.POINTER(c_int)])
glCompileShader = fn(GL, "glCompileShader", None, [c_uint])
glGetShaderiv = fn(GL, "glGetShaderiv", None, [c_uint, c_uint, ctypes.POINTER(c_int)])
glGetShaderInfoLog = fn(GL, "glGetShaderInfoLog", None, [c_uint, c_int, ctypes.POINTER(c_int), c_char_p])
glCreateProgram = fn(GL, "glCreateProgram", c_uint)
glAttachShader = fn(GL, "glAttachShader", None, [c_uint, c_uint])
glLinkProgram = fn(GL, "glLinkProgram", None, [c_uint])
glGetProgramiv = fn(GL, "glGetProgramiv", None, [c_uint, c_uint, ctypes.POINTER(c_int)])
glGetProgramInfoLog = fn(GL, "glGetProgramInfoLog", None, [c_uint, c_int, ctypes.POINTER(c_int), c_char_p])
glUseProgram = fn(GL, "glUseProgram", None, [c_uint])
glGetUniformLocation = fn(GL, "glGetUniformLocation", c_int, [c_uint, c_char_p])
glGetAttribLocation = fn(GL, "glGetAttribLocation", c_int, [c_uint, c_char_p])
glUniform1f = fn(GL, "glUniform1f", None, [c_int, c_float])
glUniform1i = fn(GL, "glUniform1i", None, [c_int, c_int])
glUniform3f = fn(GL, "glUniform3f", None, [c_int] + [c_float] * 3)
glUniform4f = fn(GL, "glUniform4f", None, [c_int] + [c_float] * 4)
glUniformMatrix4fv = fn(GL, "glUniformMatrix4fv", None, [c_int, c_int, c_ubyte, ctypes.POINTER(c_float)])
glGenBuffers = fn(GL, "glGenBuffers", None, [c_int, ctypes.POINTER(c_uint)])
glBindBuffer = fn(GL, "glBindBuffer", None, [c_uint, c_uint])
glBufferData = fn(GL, "glBufferData", None, [c_uint, ctypes.c_ssize_t, c_void_p, c_uint])
glEnableVertexAttribArray = fn(GL, "glEnableVertexAttribArray", None, [c_uint])
glVertexAttribPointer = fn(GL, "glVertexAttribPointer", None, [c_uint, c_int, c_uint, c_ubyte, c_int, c_void_p])
glDrawArrays = fn(GL, "glDrawArrays", None, [c_uint, c_int, c_int])
glGenTextures = fn(GL, "glGenTextures", None, [c_int, ctypes.POINTER(c_uint)])
glBindTexture = fn(GL, "glBindTexture", None, [c_uint, c_uint])
glTexParameteri = fn(GL, "glTexParameteri", None, [c_uint, c_uint, c_int])
glTexImage2D = fn(GL, "glTexImage2D", None, [c_uint, c_int, c_int, c_int, c_int, c_int, c_uint, c_uint, c_void_p])
glActiveTexture = fn(GL, "glActiveTexture", None, [c_uint])
glReadPixels = fn(GL, "glReadPixels", None, [c_int, c_int, c_int, c_int, c_uint, c_uint, c_void_p])


def info_log(get, obj, which):
    buf = ctypes.create_string_buffer(8192)
    get(obj, 8192, None, buf)
    return buf.value.decode()


def compile_shader(kind, src, name):
    sid = glCreateShader(kind)
    srcs = (c_char_p * 1)(src.encode())
    glShaderSource(sid, 1, srcs, None)
    glCompileShader(sid)
    st = c_int()
    glGetShaderiv(sid, GL_COMPILE_STATUS, byref(st))
    log = info_log(glGetShaderInfoLog, sid, None)
    if st.value != GL_TRUE:
        raise SystemExit(f"编译失败: {name}\n{log}")
    return sid, log


def link(vs, fs, name):
    pid = glCreateProgram()
    glAttachShader(pid, vs)
    glAttachShader(pid, fs)
    glLinkProgram(pid)
    st = c_int()
    glGetProgramiv(pid, GL_LINK_STATUS, byref(st))
    log = info_log(glGetProgramInfoLog, pid, None)
    if st.value != GL_TRUE:
        raise SystemExit(f"链接失败: {name}\n{log}")
    return pid, log


def vbo(floats):
    ids = (c_uint * 1)()
    glGenBuffers(1, ids)
    arr = (c_float * len(floats))(*floats)
    glBindBuffer(GL_ARRAY_BUFFER, ids[0])
    glBufferData(GL_ARRAY_BUFFER, ctypes.sizeof(arr), arr, GL_STATIC_DRAW)
    return ids[0]


def attrib(loc, size, stride, offset=0):
    glEnableVertexAttribArray(loc)
    glVertexAttribPointer(loc, size, GL_FLOAT, GL_FALSE, stride, offset)


def u(pid, name):
    return glGetUniformLocation(pid, name.encode())


def pixel(x, y):
    buf = (c_ubyte * 4)()
    glReadPixels(x, y, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, buf)
    return tuple(buf)


def check_no_gl_error(where):
    e = glGetError()
    if e != 0:
        raise SystemExit(f"{where}: glGetError = 0x{e:x}")


def extract_shaders(path):
    src = open(path, encoding="utf-8").read()
    out = {}
    for m in re.finditer(r'val (\w+) = """\n(.*?)""".trimIndent\(\)', src, re.S):
        out[m.group(1)] = m.group(2)
    return out


def mat_mul(a, b):
    """4x4 列主序：a · b"""
    r = [0.0] * 16
    for i in range(4):
        for j in range(4):
            r[i * 4 + j] = sum(a[k * 4 + j] * b[i * 4 + k] for k in range(4))
    return r


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    kt = os.path.join(here, "..", "app", "src", "main", "java", "com", "pig810", "smartpen2gun", "gl", "Programs.kt")
    sh = extract_shaders(kt)
    expected = {"MESH_VS", "MESH_FS", "SPRITE_VS", "SPRITE_FS", "BG_VS", "BG_FS", "GROUND_VS", "GROUND_FS"}
    if set(sh) != expected:
        raise SystemExit(f"提取到的着色器不对: {sorted(sh)}")

    dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    if not dpy:
        raise SystemExit("eglGetDisplay 失败（没有可用的图形会话？）")
    if not eglInitialize(dpy, byref(c_int()), byref(c_int())):
        raise SystemExit(f"eglInitialize 失败: 0x{eglGetError():x}")
    cfgs = (c_void_p * 1)()
    n = c_int()
    eglChooseConfig(dpy, (c_int * 5)(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE), cfgs, 1, byref(n))
    eglBindAPI(EGL_OPENGL_ES_API)
    ctx = eglCreateContext(dpy, cfgs[0], None, (c_int * 3)(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE))
    surf = eglCreatePbufferSurface(dpy, cfgs[0], (c_int * 5)(EGL_WIDTH, 64, EGL_HEIGHT, 64, EGL_NONE))
    if not eglMakeCurrent(dpy, surf, surf, ctx):
        raise SystemExit(f"eglMakeCurrent 失败: 0x{eglGetError():x}")
    print("GL_VERSION   :", glGetString(0x1F02).decode())
    print("GL_RENDERER  :", glGetString(0x1F01).decode())
    glViewport(0, 0, 64, 64)

    quad = vbo([-1, -1, 1, -1, -1, 1, -1, 1, 1, -1, 1, 1])
    identity = (c_float * 16)(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1)
    failures = 0

    # ---------------- bg ----------------
    vs, l1 = compile_shader(GL_VERTEX_SHADER, sh["BG_VS"], "BG_VS")
    fs, l2 = compile_shader(GL_FRAGMENT_SHADER, sh["BG_FS"], "BG_FS")
    pid, _ = link(vs, fs, "bg")
    glUseProgram(pid)
    glBindBuffer(GL_ARRAY_BUFFER, quad)
    attrib(glGetAttribLocation(pid, b"aPos"), 2, 8)
    glUniform3f(u(pid, "uTop"), 0.105, 0.135, 0.195)
    glUniform3f(u(pid, "uBottom"), 0.032, 0.040, 0.064)
    glUniform1f(u(pid, "uAspect"), 1.0)
    glUniform3f(u(pid, "uFlash"), 0, 0, 0)
    glDrawArrays(0x0004, 0, 6)
    top, bottom = pixel(32, 60), pixel(32, 3)
    glUniform3f(u(pid, "uFlash"), 0.09, 0.072, 0.05)
    glDrawArrays(0x0004, 0, 6)
    flashed = pixel(32, 60)
    check_no_gl_error("bg")
    ok = top[2] > bottom[2] + 15 and flashed[0] > top[0] + 10
    failures += not ok
    print(f"bg      : {'OK ' if ok else 'BAD'} 上={top} 下={bottom} 闪光后={flashed}  {l1.strip()} {l2.strip()}")

    # ---------------- sprite ----------------
    vs, l1 = compile_shader(GL_VERTEX_SHADER, sh["SPRITE_VS"], "SPRITE_VS")
    fs, l2 = compile_shader(GL_FRAGMENT_SHADER, sh["SPRITE_FS"], "SPRITE_FS")
    pid, _ = link(vs, fs, "sprite")
    tex = (c_uint * 1)()
    glGenTextures(1, tex)
    glBindTexture(GL_TEXTURE_2D, tex[0])
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    white = (c_ubyte * (8 * 8 * 4))(*[255] * (8 * 8 * 4))
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 8, 8, 0, GL_RGBA, GL_UNSIGNED_BYTE, white)
    glActiveTexture(0x84C0)
    glUseProgram(pid)
    glUniformMatrix4fv(u(pid, "uVP"), 1, GL_FALSE, identity)
    glUniform3f(u(pid, "uOrigin"), 0, 0, 0)
    glUniform3f(u(pid, "uAxisX"), 1, 0, 0)
    glUniform3f(u(pid, "uAxisY"), 0, 1, 0)
    glUniform4f(u(pid, "uColor"), 1, 0.5, 0.2, 0.5)
    glUniform1i(u(pid, "uTex"), 0)
    glBindBuffer(GL_ARRAY_BUFFER, quad)
    attrib(glGetAttribLocation(pid, b"aPos"), 2, 8)
    glDrawArrays(0x0004, 0, 6)
    c = pixel(32, 32)
    check_no_gl_error("sprite")
    # 只比较 RGB：帧缓冲通常没有 alpha 通道，alpha 读回来恒为 255
    ok = all(abs(c[i] - e) <= 4 for i, e in enumerate((255, 127, 51)))
    failures += not ok
    print(f"sprite  : {'OK ' if ok else 'BAD'} 中心像素={c[:3]}（应为 255,127,51）  {l1.strip()} {l2.strip()}")

    # ---------------- mesh ----------------
    vs, l1 = compile_shader(GL_VERTEX_SHADER, sh["MESH_VS"], "MESH_VS")
    fs, l2 = compile_shader(GL_FRAGMENT_SHADER, sh["MESH_FS"], "MESH_FS")
    pid, _ = link(vs, fs, "mesh")
    tri = vbo([
        -0.8, -0.8, 0, 0, 0, 1, 0.3, 0.3, 0.3, 0,
        0.8, -0.8, 0, 0, 0, 1, 0.3, 0.3, 0.3, 0,
        0, 0.8, 0, 0, 0, 1, 0.3, 0.3, 0.3, 0,
    ])
    glClearColor(0, 1, 0, 1)
    glClear(GL_COLOR_BUFFER_BIT)
    glUseProgram(pid)
    glUniformMatrix4fv(u(pid, "uVP"), 1, GL_FALSE, identity)
    glUniformMatrix4fv(u(pid, "uModel"), 1, GL_FALSE, identity)
    glUniform3f(u(pid, "uLightDir"), 0, 0, 1)
    glUniform3f(u(pid, "uCamPos"), 0, 0, 5)
    glUniform3f(u(pid, "uPointPos"), 0, 0, 10)
    glUniform3f(u(pid, "uPointColor"), 0, 0, 0)
    glUniform3f(u(pid, "uTint"), 1, 1, 1)
    glUniform1f(u(pid, "uAlpha"), 1)
    glUniform1f(u(pid, "uEmissive"), 0)
    glBindBuffer(GL_ARRAY_BUFFER, tri)
    stride = 40
    attrib(glGetAttribLocation(pid, b"aPos"), 3, stride, 0)
    attrib(glGetAttribLocation(pid, b"aNormal"), 3, stride, 12)
    attrib(glGetAttribLocation(pid, b"aColor"), 4, stride, 24)
    glDrawArrays(0x0004, 0, 3)
    c = pixel(32, 28)
    # 枪口焰点光源：灰色三角面被照亮后应偏橙（R 的增量大于 B 的增量）
    glUniform3f(u(pid, "uPointColor"), 2.4, 1.7, 0.85)
    glUniform3f(u(pid, "uPointPos"), 0, 0, 1)
    glDrawArrays(0x0004, 0, 3)
    lit = pixel(32, 28)
    corner = pixel(2, 2)
    check_no_gl_error("mesh")
    ok = (all(abs(c[i] - 90) <= 6 for i in range(3)) and lit[0] > c[0] + 15
          and (lit[0] - c[0]) > (lit[2] - c[2]) + 8 and corner[1] > 240 and corner[0] < 10)
    failures += not ok
    print(f"mesh    : {'OK ' if ok else 'BAD'} 灰=({c[0]},{c[1]},{c[2]}) 点光后=({lit[0]},{lit[1]},{lit[2]}) 角落={corner[:3]}  {l1.strip()} {l2.strip()}")

    # ---------------- ground ----------------
    vs, l1 = compile_shader(GL_VERTEX_SHADER, sh["GROUND_VS"], "GROUND_VS")
    fs, l2 = compile_shader(GL_FRAGMENT_SHADER, sh["GROUND_FS"], "GROUND_FS")
    pid, _ = link(vs, fs, "ground")
    floor = vbo([-10, -1.55, -20, 10, -1.55, -20, -10, -1.55, 20, -10, -1.55, 20, 10, -1.55, -20, 10, -1.55, 20])
    f = 1.0
    near, far = 0.1, 100.0
    proj = [f, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + near) / (near - far), -1, 0, 0, 2 * far * near / (near - far), 0]
    view = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, -2, -6, 1]       # 相机在 (0,2,6) 看向 -Z
    glClearColor(0, 1, 0, 1)
    glClear(GL_COLOR_BUFFER_BIT)
    glUseProgram(pid)
    glUniformMatrix4fv(u(pid, "uVP"), 1, GL_FALSE, (c_float * 16)(*mat_mul(proj, view)))
    glUniform3f(u(pid, "uCamPos"), 0, 2, 6)
    glUniform3f(u(pid, "uHorizon"), 0.032, 0.040, 0.064)
    glUniform3f(u(pid, "uFloor"), 0.075, 0.090, 0.130)
    glUniform3f(u(pid, "uGrid"), 0.35, 0.55, 0.85)
    glUniform3f(u(pid, "uPointPos"), 0, 0, 10)
    glUniform3f(u(pid, "uPointColor"), 0, 0, 0)
    glBindBuffer(GL_ARRAY_BUFFER, floor)
    attrib(glGetAttribLocation(pid, b"aPos"), 3, 12)
    glDrawArrays(0x0004, 0, 6)
    low, high = pixel(32, 6), pixel(32, 60)
    check_no_gl_error("ground")
    ok = low[1] < 200 and low[2] > low[1] and high[1] > 240 and high[0] < 10
    failures += not ok
    print(f"ground  : {'OK ' if ok else 'BAD'} 地面处={low[:3]} 上方（应仍是清屏色）={high[:3]}  {l1.strip()} {l2.strip()}")

    print("\n全部通过" if failures == 0 else f"\n{failures} 项失败")
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
