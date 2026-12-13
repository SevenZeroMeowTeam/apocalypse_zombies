# -*- coding: utf-8 -*-
"""Kar98k —— 盒式几何 + 贴图 + 全套动画生成（纯 Python）。

配套 `tools/gun_gen.py`。跑法：

    py tools/kar98k_build.py           # 重写资源（geo/animation/png/item model）
    py tools/kar98k_build.py --check   # 只校验，不写文件
    py tools/kar98k_build.py --preview # 另外画一张正交轮廓到 art/kar98k/_preview.png

坐标与现有枪一致：-z 枪口，+y 向上，+x 右手侧；1u = 1/16 格。
枪口锚点 (0, 1.75, -18.0)，弹壳静止位 (0.55, 1.95, -1.7)，全长 21.7u。
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

from gun_gen import Gun, anims, clip, kf

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources/assets/apocalypse_zombies"
ART = ROOT / "art/kar98k"

BORE = 1.75
ZM = -18.0
ZB = -3.6          # 机匣前
ZR = 0.4           # 机匣后
BUTT = 3.72

MAT = {
    "WOOD": (96, 62, 34),
    "WOOD_D": (66, 41, 22),
    "WOOD_L": (128, 88, 50),
    "BLUE": (58, 62, 68),
    "BLUE_D": (40, 43, 48),
    "STEEL": (148, 152, 158),
    "STEEL_D": (96, 100, 106),
    "DARK": (12, 12, 14),
    "SIGHT": (24, 24, 26),
    "BRS": (204, 160, 86),
    "CPR": (190, 122, 70),
}


def build():
    g = Gun("kar98k", "geometry.kar98k", 512, 12, MAT)
    g.bone("root", None, (0, BORE, -1.6))
    g.bone("move", "root", (0, BORE, -1.6))
    g.bone("body", "move", (0, BORE, -1.6))
    g.bone("barrel", "body", (0, BORE, ZB))
    g.bone("receiver", "body", (0, BORE, -1.6))
    g.bone("bolt", "body", (0, BORE, -1.5))
    g.bone("rear_sight", "body", (0, 2.45, -5.2))
    g.bone("magazine", "body", (0, 1.25, -2.0))
    g.bone("follower", "magazine", (0, 1.5, -2.0))
    g.bone("floorplate", "magazine", (0, 0.62, -2.0))
    for i in range(1, 6):
        g.bone("mag_r%d" % i, "magazine", (0.07 if i % 2 else -0.07, 1.55 + 0.22 * (i - 1), -2.0))
    g.bone("trigger", "body", (0, 0.98, -0.28))
    g.bone("stock", "body", (0, 1.5, 0.8))
    g.bone("casing", "body", (0.55, 1.98, -1.7))
    g.bone("round_in", "body", (0, 3.0, -2.25))

    # ------------------------------------------------------------ 枪管 / 准星 / 箍
    g.ring("barrel", "bbl_f", ZM, -13.0, BORE, 0.145, 0.06, "BLUE")
    g.ring("barrel", "bbl_m", -13.0, -8.4, BORE, 0.160, 0.06, "BLUE")
    g.ring("barrel", "bbl_r", -8.4, ZB, BORE, 0.185, 0.06, "BLUE")
    # 枪膛：方截面芯柱塞住内孔；前脸退后 0.01 藏在膛口环后面，避免正面露出方形
    g.box("barrel", "bore", (-0.085, BORE - 0.085, ZM + 0.01), (0.085, BORE + 0.085, -8.4), "DARK")
    g.ring("barrel", "muzzle_collar", ZM - 0.02, ZM + 0.33, BORE, 0.19, 0.05, "STEEL")
    g.box("barrel", "fs_base", (-0.15, 1.84, -17.60), (0.15, 2.28, -16.70), "BLUE")
    g.box("barrel", "fs_ear_l", (-0.16, 2.24, -17.40), (-0.10, 2.86, -16.90), "BLUE_D")
    g.box("barrel", "fs_ear_r", (0.10, 2.24, -17.40), (0.16, 2.86, -16.90), "BLUE_D")
    g.box("barrel", "fs_hood", (-0.16, 2.80, -17.40), (0.16, 2.90, -16.90), "BLUE")
    g.box("barrel", "fs_blade", (-0.03, 2.20, -17.22), (0.03, 2.72, -17.06), "STEEL")
    g.box("barrel", "fs_lug", (-0.06, 1.62, -17.45), (0.06, 1.76, -17.05), "BLUE_D")

    def collar(name, z0, z1, y0, y1, hw, mat="STEEL"):
        g.box("barrel", name + "_top", (-hw, y1 - 0.08, z0), (hw, y1, z1), mat)
        g.box("barrel", name + "_bot", (-hw, y0, z0), (hw, y0 + 0.08, z1), mat)
        g.box("barrel", name + "_l", (-hw, y0, z0), (-hw + 0.07, y1, z1), mat)
        g.box("barrel", name + "_r", (hw - 0.07, y0, z0), (hw, y1, z1), mat)

    collar("band_f", -12.65, -12.05, 0.50, 1.94, 0.40)
    collar("band_r", -7.05, -6.45, 0.46, 1.96, 0.42)
    g.box("barrel", "band_f_sling", (-0.46, 0.30, -12.55), (-0.34, 0.55, -12.15), "BLUE_D")
    g.box("barrel", "band_r_spring", (-0.05, 0.38, -6.55), (0.05, 0.48, -6.05), "STEEL_D")

    # ------------------------------------------------------------ 机匣
    g.box("receiver", "rec_floor", (-0.25, 1.40, ZB), (0.25, 1.55, ZR), "BLUE_D")
    g.box("receiver", "rec_wall_l", (-0.29, 1.50, ZB), (-0.21, 2.45, ZR), "BLUE")
    g.box("receiver", "rec_wall_r0", (0.21, 1.50, ZB), (0.29, 2.45, -2.90), "BLUE")
    g.box("receiver", "rec_wall_r1", (0.21, 1.50, -2.90), (0.29, 1.78, -1.50), "BLUE_D")
    g.box("receiver", "rec_wall_r2", (0.21, 1.50, -1.50), (0.29, 2.45, ZR), "BLUE")
    g.box("receiver", "rec_rail_l", (-0.26, 2.35, ZB), (-0.12, 2.46, ZR), "BLUE")
    g.box("receiver", "rec_rail_r", (0.12, 2.35, ZB), (0.26, 2.46, ZR), "BLUE")
    # 顶盖封住两条导轨之间，桥夹槽做成顶面凹槽贴片（不做真开腔）
    g.box("receiver", "rec_top", (-0.14, 2.42, ZB), (0.14, 2.48, ZR), "BLUE")
    g.box("receiver", "rec_top_slot", (-0.09, 2.48, -2.75), (0.09, 2.50, -1.60), "DARK")
    # 右侧抛壳口后面垫一层暗色内壁，视觉上是暗腔，不会透光
    g.box("receiver", "rec_port_liner", (-0.205, 1.78, -2.90), (-0.185, 2.43, -1.50), "DARK")
    g.ring("receiver", "rec_ring_f", ZB, ZB + 0.35, BORE, 0.30, 0.07, "BLUE", faces={"west": "BLUE_D"})
    g.ring("receiver", "rec_ring_r", ZR - 0.35, ZR, BORE, 0.30, 0.07, "BLUE", faces={"west": "BLUE_D"})
    g.box("receiver", "rec_bridge", (-0.20, 2.44, -2.75), (0.20, 2.52, -2.15), "BLUE_D")
    g.box("receiver", "rec_tang", (-0.10, 2.14, 0.42), (0.10, 2.22, 0.68), "BLUE_D")

    # ------------------------------------------------------------ 枪机（可旋转 / 后拉）
    g.ring("bolt", "bolt_body", -3.30, 0.10, BORE, 0.15, 0.15, "STEEL", faces={"west": "STEEL_D"})
    g.ring("bolt", "bolt_shroud", 0.0, 0.44, BORE, 0.19, 0.19, "STEEL_D")
    g.box("bolt", "bolt_ext", (0.11, BORE + 0.04, -3.30), (0.20, BORE + 0.12, -0.10), "STEEL_D")
    g.box("bolt", "bolt_boss", (0.16, 1.55, -1.78), (0.34, 1.96, -1.32), "BLUE")
    g.box("bolt", "bolt_stem1", (0.30, 1.36, -1.74), (0.52, 1.76, -1.36), "STEEL")
    g.box("bolt", "bolt_stem2", (0.48, 1.10, -1.70), (0.72, 1.47, -1.36), "STEEL")
    g.box("bolt", "bolt_knob", (0.68, 1.00, -1.80), (0.92, 1.28, -1.28), "STEEL")

    # ------------------------------------------------------------ 后照门
    g.box("rear_sight", "rs_base", (-0.16, 1.90, -5.35), (0.16, 2.04, -4.20), "BLUE")
    g.box("rear_sight", "rs_leaf", (-0.13, 2.02, -5.25), (0.13, 2.10, -4.25), "BLUE_D")
    g.box("rear_sight", "rs_slider", (-0.15, 1.99, -4.85), (0.15, 2.16, -4.64), "STEEL_D")
    g.box("rear_sight", "rs_ear_l", (-0.13, 2.08, -4.36), (-0.05, 2.30, -4.20), "BLUE")
    g.box("rear_sight", "rs_ear_r", (0.05, 2.08, -4.36), (0.13, 2.30, -4.20), "BLUE")
    g.box("rear_sight", "rs_notch", (-0.05, 2.08, -4.30), (0.05, 2.22, -4.20), "SIGHT")

    # ------------------------------------------------------------ 扳机护圈 / 底板
    g.box("body", "guard_front", (-0.06, 0.44, -1.22), (0.06, 0.82, -1.05), "STEEL")
    g.box("body", "guard_rear", (-0.06, 0.44, 0.80), (0.06, 0.82, 0.96), "STEEL")
    g.box("body", "guard_bar", (-0.08, 0.44, -1.22), (0.08, 0.56, 0.96), "STEEL")
    g.box("body", "guard_shoe", (-0.10, 0.44, -1.22), (0.10, 0.56, -0.90), "STEEL_D")
    g.box("trigger", "trg_blade", (-0.05, 0.60, -0.42), (0.05, 0.88, -0.24), "STEEL")
    g.box("floorplate", "fp_plate", (-0.26, 0.48, -3.15), (0.26, 0.66, -1.05), "STEEL")
    g.box("floorplate", "fp_screw", (-0.06, 0.43, -2.30), (0.06, 0.50, -2.10), "STEEL_D")

    # ------------------------------------------------------------ 枪托
    g.box("stock", "stk_belly", (-0.35, 0.52, -3.60), (0.35, 1.56, -1.00), "WOOD_D")
    g.box("stock", "stk_belly2", (-0.33, 0.80, -1.10), (0.33, 0.97, 0.74), "WOOD_D")
    g.box("stock", "trigger_slot", (-0.07, 0.795, -0.46), (0.07, 0.815, -0.20), "DARK")
    g.box("stock", "stk_belly3", (-0.30, 0.80, 0.68), (0.30, 1.56, 2.06), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_fore1", (-0.30, 0.72, -17.50), (0.30, 1.62, -12.65), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_fore2", (-0.31, 0.66, -12.65), (0.31, 1.62, -7.05), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_fore3", (-0.32, 0.60, -7.05), (0.32, 1.64, ZB), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_wrist", (-0.285, 0.95, -1.00), (0.285, 2.14, 0.70), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_comb", (-0.27, 1.55, 0.70), (0.27, 2.30, 2.05), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_butt", (-0.31, 0.70, 2.05), (0.31, 2.24, BUTT), "WOOD",
          faces={"up": "WOOD_L", "west": "WOOD_D"})
    g.box("stock", "stk_toe", (-0.28, 0.58, 2.60), (0.28, 0.92, BUTT), "WOOD_D")
    g.box("stock", "butt_plate", (-0.32, 0.62, BUTT), (0.32, 2.30, BUTT + 0.12), "STEEL")
    g.box("stock", "butt_trap", (-0.12, 1.05, BUTT + 0.10), (0.12, 1.50, BUTT + 0.13), "STEEL_D")
    g.box("stock", "sling_slot", (-0.335, 1.08, 1.90), (-0.315, 1.52, 2.55), "SIGHT")
    g.box("stock", "stock_disc", (0.29, 1.55, 1.36), (0.335, 1.95, 1.76), "STEEL_D")
    g.box("stock", "stk_grip_dark", (-0.30, 1.28, 0.05), (0.30, 1.90, 0.28), "WOOD_D")

    # ------------------------------------------------------------ 弹仓里的五发
    for i in range(1, 6):
        c = 1.55 + 0.22 * (i - 1)
        x = 0.07 if i % 2 else -0.07
        g.box("mag_r%d" % i, "r%d_case" % i, (x - 0.09, c - 0.09, -2.35), (x + 0.09, c + 0.09, -1.85), "BRS")
        g.box("mag_r%d" % i, "r%d_tip" % i, (x - 0.07, c - 0.075, -2.50), (x + 0.07, c + 0.075, -2.35), "CPR")
    g.box("follower", "fol_plate", (-0.20, 0.92, -2.72), (0.20, 1.00, -1.48), "STEEL_D")

    # ------------------------------------------------------------ 桥夹 + 五发（换弹用）
    for i, x in enumerate((-0.32, -0.16, 0.0, 0.16, 0.32)):
        g.box("round_in", "clip_r%d_case" % i, (x - 0.07, 2.72, -2.55), (x + 0.07, 2.86, -2.00), "BRS")
        g.box("round_in", "clip_r%d_tip" % i, (x - 0.055, 2.735, -2.70), (x + 0.055, 2.845, -2.55), "CPR")
    g.box("round_in", "clip_strip", (-0.40, 2.60, -2.50), (0.40, 2.72, -2.05), "STEEL_D")
    g.box("round_in", "clip_lip_l", (-0.40, 2.52, -2.30), (-0.33, 2.62, -2.10), "STEEL")
    g.box("round_in", "clip_lip_r", (0.33, 2.52, -2.30), (0.40, 2.62, -2.10), "STEEL")

    # ------------------------------------------------------------ 弹壳
    g.box("casing", "cas_body", (0.45, 1.90, -1.85), (0.62, 2.07, -1.45), "BRS")
    g.box("casing", "cas_tip", (0.47, 1.92, -1.50), (0.60, 2.05, -1.35), "CPR")

    return g


def build_anims(g):
    hide_casing = {"scale": {"0.0": {"vector": [0, 0, 0]}}}
    hide_clip = {"scale": {"0.0": {"vector": [0, 0, 0]}}}
    move = "move"

    clips = {}
    clips["static_idle"] = clip(2.0, True, {
        move: kf(rot=[(0, [0, 0, 0]), (0.6, [0.5, 0.3, 0]), (1.3, [-0.35, 0.2, 0]), (2.0, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.7, [0, -0.03, 0]), (1.5, [0, 0.02, 0]), (2.0, [0, 0, 0])]),
        "body": kf(rot=[(0, [0, 0, 0]), (1.0, [0.15, 0, 0]), (2.0, [0, 0, 0])]),
        "bolt": kf(rot=[(0, [0, 0, 0])], pos=[(0, [0, 0, 0])]),
        "trigger": kf(rot=[(0, [0, 0, 0])]),
        "casing": hide_casing,
        "round_in": hide_clip,
        **{"mag_r%d" % i: {"scale": {"0.0": {"vector": [0, 0, 0]}}} for i in range(1, 6)},
    })

    clips["draw"] = clip(0.9, False, {
        move: kf(rot=[(0, [12, -6, 3]), (0.30, [3, -1.5, 1]), (0.55, [-0.6, 0.2, 0]), (0.9, [0, 0, 0])],
                 pos=[(0, [0, -1.6, 0.5]), (0.25, [0, -0.35, 0.1]), (0.45, [0, 0.05, -0.03]), (0.9, [0, 0, 0])]),
        "body": kf(rot=[(0, [-2, 0, 0]), (0.5, [0.5, 0, 0]), (0.9, [0, 0, 0])]),
        "casing": hide_casing, "round_in": hide_clip,
        **{"mag_r%d" % i: {"scale": {"0.0": {"vector": [0, 0, 0]}}} for i in range(1, 6)},
    })

    clips["shoot"] = clip(0.6, False, {
        move: kf(rot=[(0, [0, 0, 0]), (0.06, [-3.4, 0.4, 0]), (0.25, [0.6, 0, 0]), (0.6, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.06, [0, 0.02, 0.16]), (0.20, [0, 0.01, 0.05]), (0.6, [0, 0, 0])]),
        "body": kf(rot=[(0, [0, 0, 0]), (0.08, [-1.2, 0, 0]), (0.3, [0.2, 0, 0]), (0.6, [0, 0, 0])]),
        "trigger": kf(rot=[(0, [0, 0, 0]), (0.04, [-12, 0, 0]), (0.14, [0, 0, 0])]),
        "casing": hide_casing, "round_in": hide_clip,
        **{"mag_r%d" % i: {"scale": {"0.0": {"vector": [0, 0, 0]}}} for i in range(1, 6)},
    })

    clips["bolt"] = clip(1.1, False, {
        "bolt": kf(rot=[(0, [0, 0, 0]), (0.20, [0, 0, 95]), (0.62, [0, 0, 95]), (0.90, [0, 0, 0])],
                   pos=[(0, [0, 0, 0]), (0.20, [0, 0, 0]), (0.40, [0, 0, 1.45]),
                        (0.55, [0, 0, 1.45]), (0.80, [0, 0, 0])]),
        move: kf(rot=[(0, [0, 0, 0]), (0.40, [-1.2, 1.8, 2.4]), (0.90, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.40, [0, -0.03, 0.10]), (0.85, [0, 0, 0])]),
        "casing": {"scale": {"0.0": {"vector": [0, 0, 0]}, "0.42": {"vector": [0, 0, 0]},
                             "0.47": {"vector": [1, 1, 1]}, "0.63": {"vector": [1, 1, 1]},
                             "0.68": {"vector": [0, 0, 0]}},
                   "position": {"0.42": {"vector": [0, 0, 0]}, "0.55": {"vector": [0.3, 0.8, 0.4]},
                                "0.68": {"vector": [0.65, 0.5, 0.1]}},
                   "rotation": {"0.42": {"vector": [0, 0, 0]}, "0.55": {"vector": [-45, 140, -30]},
                                "0.68": {"vector": [-120, 300, -80]}}},
        "trigger": kf(rot=[(0, [0, 0, 0])]),
        "round_in": hide_clip,
        **{"mag_r%d" % i: {"scale": {"0.0": {"vector": [0, 0, 0]}}} for i in range(1, 6)},
    })

    def reload(length, open_at, clip_in, press, rounds, close_from, close_home):
        bones = {
            "bolt": kf(rot=[(0, [0, 0, 0]), (open_at, [0, 0, 95]), (close_from, [0, 0, 95]),
                            (close_home, [0, 0, 0])],
                       pos=[(0, [0, 0, 0]), (open_at, [0, 0, 0]), (open_at + 0.15, [0, 0, 1.45]),
                            (close_from, [0, 0, 1.45]), (close_home - 0.3, [0, 0, 0])]),
            move: kf(rot=[(0, [0, 0, 0]), (open_at + 0.3, [7, 3, 2]),
                          (close_home - 0.45, [7, 3, 2]), (length, [0, 0, 0])],
                     pos=[(0, [0, 0, 0]), (open_at + 0.35, [0, -0.17, 0.28]),
                          (close_home - 0.4, [0, -0.17, 0.28]), (close_home, [0, -0.05, 0.08]),
                          (length, [0, 0, 0])]),
            "body": kf(rot=[(0, [0, 0, 0]), (open_at + 0.35, [-4, 0, 0]),
                            (close_home - 0.5, [-4, 0, 0]), (close_home, [0, 0, 0])]),
            "round_in": {"scale": {"0.0": {"vector": [0, 0, 0]}, "%.4f" % clip_in: {"vector": [0, 0, 0]},
                                   "%.4f" % (clip_in + 0.1): {"vector": [1, 1, 1]},
                                   "%.4f" % (press + 0.15): {"vector": [1, 1, 1]},
                                   "%.4f" % (press + 0.3): {"vector": [0, 0, 0]}},
                         "position": {"%.4f" % clip_in: {"vector": [0, 0.7, 0.7]},
                                      "%.4f" % press: {"vector": [0, 0.05, 0]},
                                      "%.4f" % (press + 0.3): {"vector": [0, -0.8, 0]}}},
            "trigger": kf(rot=[(0, [0, 0, 0])]),
            "casing": hide_casing,
        }
        for i, t in enumerate(rounds, start=1):
            bones["mag_r%d" % i] = {"scale": {"0.0": {"vector": [0, 0, 0]},
                                              "%.4f" % (t - 0.04): {"vector": [0, 0, 0]},
                                              "%.4f" % t: {"vector": [1, 1, 1]}}}
        return clip(length, False, bones)

    # 声音表在 Kar98kItem：24/37/48/60/72t 各一发入仓；1.2/1.85/2.4/3.0/3.6 s
    clips["reload_empty"] = reload(4.4, 0.20, 0.70, 1.10, [1.2, 1.85, 2.4, 3.0, 3.6], 4.0, 4.35)
    # 半仓：23/34/45t 三发；1.15/1.7/2.25 s
    clips["reload_tactical"] = reload(3.6, 0.20, 0.45, 0.95, [1.15, 1.70, 2.25], 3.15, 3.5)

    clips["inspect"] = clip(2.6, False, {
        move: kf(rot=[(0, [0, 0, 0]), (0.7, [2, 20, -6]), (1.7, [2, 20, -6]), (2.3, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.7, [0, -0.05, 0.05]), (1.7, [0, -0.05, 0.05]), (2.3, [0, 0, 0])]),
        "bolt": kf(rot=[(0, [0, 0, 0]), (1.0, [0, 0, 95]), (1.6, [0, 0, 95]), (1.9, [0, 0, 0])],
                   pos=[(0, [0, 0, 0]), (1.0, [0, 0, 0]), (1.2, [0, 0, 1.0]),
                        (1.5, [0, 0, 1.0]), (1.8, [0, 0, 0])]),
        "casing": hide_casing, "round_in": hide_clip,
        **{"mag_r%d" % i: {"scale": {"0.0": {"vector": [0, 0, 0]}}} for i in range(1, 6)},
    })

    return anims(*((name, body) for name, body in clips.items()))


ITEM_MODEL = {
    "parent": "builtin/entity",
    "texture_size": [512, 512],
    "display": {
        "thirdperson_righthand": {"rotation": [-4, 4, 0], "translation": [0, 2, -2],
                                  "scale": [0.55, 0.55, 0.55]},
        "thirdperson_lefthand": {"rotation": [-4, 4, 0], "translation": [0, 2, -2],
                                 "scale": [0.55, 0.55, 0.55]},
        "firstperson_righthand": {"rotation": [2, 4, 0], "translation": [0.5, -1.5, 1],
                                  "scale": [0.78, 0.78, 0.78]},
        "firstperson_lefthand": {"rotation": [2, 4, 0], "translation": [0.5, -1.5, 1],
                                 "scale": [0.78, 0.78, 0.78]},
        "gui": {"rotation": [20, 90, 0], "translation": [0, 0, 0], "scale": [0.63, 0.63, 0.63]},
        "ground": {"rotation": [0, 90, 0], "translation": [0, 2, 0], "scale": [0.25, 0.25, 0.25]},
        "fixed": {"rotation": [0, 90, 0], "translation": [0, 0, 0], "scale": [0.35, 0.35, 0.35]},
        "head": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [0.5, 0.5, 0.5]},
    },
}


def main():
    check = "--check" in sys.argv
    preview = "--preview" in sys.argv
    g = build()
    a = build_anims(g)
    g.pack()
    g.paint()
    n = g.validate(a)
    lengths = {k: v["animation_length"] for k, v in a["animations"].items()}
    print("%s: %d cubes / %d bones / %d faces; clips %s" %
          (g.name, n, len(g.bones), len(g.atlas), lengths))
    if len(a["animations"]) != 7:
        raise SystemExit("动画数量应为 7")
    expect = {"static_idle": 2.0, "draw": 0.9, "shoot": 0.6, "bolt": 1.1,
              "reload_tactical": 3.6, "reload_empty": 4.4, "inspect": 2.6}
    for k, v in expect.items():
        assert abs(lengths[k] - v) < 1e-6, (k, lengths[k], v)
    if check:
        on_disk = RES / "geo/kar98k.geo.json"
        if not on_disk.is_file() or json.loads(on_disk.read_text(encoding="utf-8")) != g.geo():
            print("--check 失败：盘上的 geo 与生成器不一致")
            return 1
        print("--check 通过（未写入）")
        return 0
    g.save(RES / "geo", ART, RES / "textures/item")
    g.save_animation(a, RES / "animations", ART)
    (RES / "models/item/kar98k.json").write_text(
        json.dumps(ITEM_MODEL, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (ART / "kar98k.item.json").write_text(
        json.dumps(ITEM_MODEL, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if preview:
        g.preview(ART / "_preview.png")
    print("已写 geo / animation / texture / item model 到 resources，副本在 art/kar98k/")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
