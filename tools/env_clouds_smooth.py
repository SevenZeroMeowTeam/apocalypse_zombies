#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""平滑云海贴图烘焙（6.6.0「蓬松云」）。

原版云是把 clouds.png 每格纹素变成 12×12×4 的方块单元格（FANCY 还有侧壁），
贴图再蓬松也是像素云。6.6.0 换掉整条渲染路径：原版云槽位装一张全透明贴图
（原版一个单元格都画不出来），由 SmoothClouds 用原版 clouds shader 画一整张
平滑云海平面（REPEAT 双线性采样，云形来自这里的贴图）。

输出（**绝不覆盖 clouds.png** —— 6.4.2 回退的 6.1.0 无缝云海仍是
sky.smooth_clouds=false 时的后备贴图，与 env_clouds_photo.py 同一条红线）：
  src/main/resources/assets/apocalypse_zombies/textures/environment/clouds_fluffy.png
      晴天蓬松积云层（1024² RGBA，双向无缝可平铺，覆盖率 ~55-60%）
  src/main/resources/assets/apocalypse_zombies/textures/environment/clouds_overcast.png
      雨天阴雨云层（1024² RGBA，可平铺，覆盖率 ~93%，大团软疙瘩）
  .zcode/clouds_fluffy_preview.png / clouds_overcast_preview.png / *_tile4.png
      预览图（天空渐变合成 + 四拼无缝自检），供人工核对。

云形 = 周期值噪声 fBm（格点按频率环绕 → 严格可平铺）+ 域扭曲（billow 蓬松感）
+ 双尺度叠层（大团积云塔 + 散落碎云）。明暗烘焙进 RGB（厚核亮、薄缘暗、
阴影微偏冷），运行时再被 ClientLevel.getCloudColor（昼夜/雨势）整体染色。
透明区 RGB 同样填云色，双线性在软边采样时不会拉出黑边。

用法：
    python tools/env_clouds_smooth.py            # 生成四张贴图 + 预览
"""
import os
import sys

import numpy as np
from PIL import Image, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ENV_DIR = os.path.join(ROOT, 'src', 'main', 'resources', 'assets',
                       'apocalypse_zombies', 'textures', 'environment')
PREVIEW_DIR = os.path.join(ROOT, '.zcode')

SIZE = 1024


# ---------------------------------------------------------------- 周期噪声

def periodic_fbm(freq, seed, octaves=6, gain=0.55, size=SIZE):
    """周期 Perlin（梯度）噪声 fBm：格点存随机梯度向量，点积 + quintic 插值。

    用梯度噪声而不是值噪声 —— 值噪声的等值线会露出格胞轮廓（成片的同心环/突起），
    梯度噪声的等值线是自然鼓包。每层格点下标按自身频率 mod，全图严格双向可平铺。
    """
    out = np.zeros((size, size), dtype=np.float64)
    amp, total = 1.0, 0.0
    f = freq
    for i in range(octaves):
        rng = np.random.default_rng(seed * 131 + i * 17 + 5)
        ang = rng.random((f, f)) * (2.0 * np.pi)          # 每格点一个随机梯度方向
        gy, gx = np.sin(ang), np.cos(ang)
        coords = np.linspace(0.0, f, size, endpoint=False)
        c0 = np.floor(coords).astype(np.int32)
        frac = coords - c0
        t = frac * frac * frac * (frac * (frac * 6.0 - 15.0) + 10.0)  # quintic
        y0 = c0 % f
        y1 = (y0 + 1) % f
        x0 = c0 % f
        x1 = (x0 + 1) % f
        # (size,size) 的四角梯度点积：dy/dx 是像素到格点的有符号距离
        Y0 = y0[:, None] * np.ones((1, size), dtype=np.int32)
        X0 = np.ones((size, 1), dtype=np.int32) * x0[None, :]
        Y1 = y1[:, None] * np.ones((1, size), dtype=np.int32)
        X1 = np.ones((size, 1), dtype=np.int32) * x1[None, :]
        dy = frac[:, None]
        dx = frac[None, :]
        n00 = gy[Y0, X0] * dy + gx[Y0, X0] * dx
        n01 = gy[Y0, X1] * dy + gx[Y0, X1] * (dx - 1.0)
        n10 = gy[Y1, X0] * (dy - 1.0) + gx[Y1, X0] * dx
        n11 = gy[Y1, X1] * (dy - 1.0) + gx[Y1, X1] * (dx - 1.0)
        tx = t[None, :]
        ty = t[:, None]
        top = n00 + (n01 - n00) * tx
        bot = n10 + (n11 - n10) * tx
        out += amp * (top + (bot - top) * ty)
        total += amp
        amp *= gain
        f *= 2
        if f > size // 2:
            break
    out = out / total / 0.7071 * 0.5 + 0.5      # Perlin 值域 ±0.707 → 0..1
    return np.clip(out, 0.0, 1.0)


def stretch(field, lo=2.0, hi=98.0):
    """百分位拉伸：2%~98% 分位映到 0~1 —— 阈值不再依赖噪声场的分布宽度。"""
    a, b = np.percentile(field, [lo, hi])
    return np.clip((field - a) / (b - a), 0.0, 1.0)


def sample_wrapped(field, dy, dx):
    """把 field 按像素位移 (dy,dx) 双线性采样（取模环绕），位移场自身可平铺 → 结果仍平铺。"""
    size = field.shape[0]
    ys = np.arange(size, dtype=np.float64)[:, None] + dy
    xs = np.arange(size, dtype=np.float64)[None, :] + dx
    y0 = np.floor(ys).astype(np.int32) % size
    x0 = np.floor(xs).astype(np.int32) % size
    y1 = (y0 + 1) % size
    x1 = (x0 + 1) % size
    fy = ys - np.floor(ys)
    fx = xs - np.floor(xs)
    v00 = field[y0, x0]
    v01 = field[y0, x1]
    v10 = field[y1, x0]
    v11 = field[y1, x1]
    return (v00 * (1 - fx) + v01 * fx) * (1 - fy) + (v10 * (1 - fx) + v11 * fx) * fy


def warped_fbm(freq, seed, warp_strength, warp_freq=3, size=SIZE):
    """域扭曲 fBm：坐标被另一张低频噪声场推挤 → 直边变圆鼓的积云疙瘩。"""
    wx = (periodic_fbm(warp_freq, seed + 101, octaves=3, size=size) - 0.5) * warp_strength
    wz = (periodic_fbm(warp_freq, seed + 707, octaves=3, size=size) - 0.5) * warp_strength
    base = periodic_fbm(freq, seed, octaves=6, size=size)
    warped = sample_wrapped(base, wz * size / freq, wx * size / freq)
    return stretch(warped)


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


# ---------------------------------------------------------------- 云层烘焙

def puff_shade(field, strength, offset=5.0):
    """固定方向假光照（浮雕）：与光源反方向上的高度差决定明暗 → 圆鼓的蓬松感。

    光从纹理上方来：当前像素比「下坡方向」的像素高 → 受光面提亮，反之压暗。
    """
    shifted = sample_wrapped(field, offset, offset * 0.35)
    return 1.0 + strength * (field - shifted)


def bake_fluffy():
    """晴天蓬松积云：大团积云塔 + 散落碎云双尺度叠层，厚核亮、薄缘暗。

    「蓬松绵密」的关键：阈值带收紧 → 团块核心 alpha 实心、边缘羽化，
    再整体 γ 压薄；域扭曲加大 → 直边变圆鼓的积云疙瘩。
    """
    big = warped_fbm(3, 31, warp_strength=0.42, warp_freq=3)      # 大团积云塔
    small = warped_fbm(6, 87, warp_strength=0.34, warp_freq=4)    # 散落碎云
    detail = periodic_fbm(20, 55, octaves=4)                      # 边缘絮化 / 亮度纹理
    haze = periodic_fbm(4, 91, octaves=3)                         # 远处薄雾补丁

    # 双尺度叠层：大团塔为主，碎云补密（绵密感）；阈值带很窄 → 大片实心疙瘩
    a_big = smoothstep(0.480, 0.610, big)
    a_small = smoothstep(0.590, 0.700, small) * 0.9
    alpha = np.maximum(a_big, a_small)
    # 边缘絮化：高频噪声把轮廓撕出羽絮（只动边，不动核心）
    alpha *= 0.88 + 0.12 * smoothstep(0.30, 0.72, detail)
    # γ 收边：软边收干净、核心推到 1；薄雾垫底压住「地平线突然干净」的断层
    alpha = np.clip(alpha, 0.0, 1.0) ** 1.15
    alpha = np.maximum(alpha, smoothstep(0.62, 0.95, haze) * 0.20)
    alpha = np.clip(alpha, 0.0, 1.0)

    # 体积感烘焙：实体核心是受光的白，只有半透明羽缘压暗成灰蓝（积云的暗底）
    hmax = np.maximum(big, small * 1.06)
    hsmooth = np.asarray(Image.fromarray(
        (np.clip(hmax, 0.0, 1.0) * 255).astype(np.uint8)).filter(
            ImageFilter.GaussianBlur(1.5))) / 255.0
    # 加性假光照：大尺度圆鼓（受光面亮/背光面暗）+ 细疙瘩纹理，不动整体亮度均值
    emboss = (puff_shade(hsmooth, 1.0, 14.0) - 1.0) * 0.38 \
        + (puff_shade(np.clip(small, 0.0, 1.0), 1.0, 6.0) - 1.0) * 0.16
    core = smoothstep(0.60, 0.98, hmax)
    fringe = 1.0 - smoothstep(0.30, 0.85, alpha)              # 越薄越暗
    lum = 0.90 + 0.14 * core - 0.24 * fringe
    lum += (detail - 0.5) * 0.06
    lum += emboss
    lum = np.clip(lum, 0.52, 1.0)

    r = lum
    g = lum * 0.993
    b = lum * 0.972 + 0.045 * fringe + 0.020 * (1.0 - core)   # 羽缘/云底微偏冷蓝
    return alpha, r, g, b


def bake_overcast():
    """雨天阴雨云：覆盖 ~92% 的大团软层毯，亮度起伏、带暗风暴斑、零星软缺口。"""
    mass = warped_fbm(3, 137, warp_strength=0.34, warp_freq=3)
    lump = warped_fbm(7, 149, warp_strength=0.28, warp_freq=4)
    storm = periodic_fbm(4, 163, octaves=3)

    # 窄阈值带 → 大面积实心软毯，只在 mass 真低处留软缺口
    alpha = smoothstep(0.340, 0.530, np.maximum(mass, lump * 0.94))
    alpha = np.clip(alpha, 0.0, 1.0) ** 1.25

    # 软疙瘩起伏 + 风暴核心压暗（运行时还有 getCloudColor 的雨幕压暗再叠一层）
    lump_s = np.asarray(Image.fromarray(
        (np.clip(lump, 0.0, 1.0) * 255).astype(np.uint8)).filter(
            ImageFilter.GaussianBlur(3.0))) / 255.0
    relief = puff_shade(lump_s, strength=0.38, offset=7.0)   # 阴雨毯的软疙瘩
    lum = 0.84 + 0.10 * smoothstep(0.45, 0.95, lump)
    lum -= 0.14 * smoothstep(0.55, 0.92, storm)
    lum -= 0.10 * (1.0 - smoothstep(0.25, 0.80, alpha))
    lum *= relief
    lum = np.clip(lum, 0.55, 0.97)

    r = lum
    g = lum * 0.99
    b = lum * 0.985
    return alpha, r, g, b


# ---------------------------------------------------------------- 落盘

def to_png(alpha, r, g, b, blur=1.0):
    """RGBA 图：透明区也填云色（双线性采样软边不拉黑边），alpha 轻微高斯软化。"""
    a8 = (np.clip(alpha, 0.0, 1.0) * 255.0).astype(np.uint8)
    img = np.dstack([
        (np.clip(r, 0.0, 1.0) * 255.0).astype(np.uint8),
        (np.clip(g, 0.0, 1.0) * 255.0).astype(np.uint8),
        (np.clip(b, 0.0, 1.0) * 255.0).astype(np.uint8),
        a8,
    ]).astype(np.uint8)
    img = Image.fromarray(img)
    if blur > 0:
        img = img.filter(ImageFilter.GaussianBlur(blur))
    return img


def sky_preview(img, path, scale=680):
    """合成到天空渐变上的人工核对预览。"""
    w, h = img.size
    top = np.array([64, 118, 188], dtype=np.float64)
    bot = np.array([168, 200, 232], dtype=np.float64)
    ys = np.linspace(0.0, 1.0, h)[:, None, None]              # (h,1,1)
    grad = (1 - ys) * top[None, None, :] + ys * bot[None, None, :]   # (h,1,3)
    grad = np.broadcast_to(grad, (h, w, 3)).copy()
    bg = Image.fromarray(grad.astype(np.uint8)).convert('RGBA')
    bg.alpha_composite(img)
    bg.thumbnail((scale, scale))
    bg.convert('RGB').save(path)


def tile_preview(img, path, scale=680):
    """四拼无缝自检：2×2 平铺后接缝处必须看不出十字。"""
    w, h = img.size
    canvas = Image.new('RGBA', (w * 2, h * 2))
    for px in (0, w):
        for py in (0, h):
            canvas.alpha_composite(img, (px, py))
    canvas.thumbnail((scale, scale))
    canvas.convert('RGB').save(path)


def main():
    os.makedirs(ENV_DIR, exist_ok=True)
    os.makedirs(PREVIEW_DIR, exist_ok=True)

    jobs = [
        ('clouds_fluffy.png', bake_fluffy, 'fluffy'),
        ('clouds_overcast.png', bake_overcast, 'overcast'),
    ]
    for name, bake, tag in jobs:
        alpha, r, g, b = bake()
        cov = float((alpha > 0.10).mean())
        img = to_png(alpha, r, g, b)
        out = os.path.join(ENV_DIR, name)
        img.save(out)
        sky_preview(img, os.path.join(PREVIEW_DIR, 'clouds_%s_preview.png' % tag))
        tile_preview(img, os.path.join(PREVIEW_DIR, 'clouds_%s_tile4.png' % tag))
        print('%s  coverage=%.3f  size=%s' % (name, cov, img.size))


if __name__ == '__main__':
    sys.exit(main())
