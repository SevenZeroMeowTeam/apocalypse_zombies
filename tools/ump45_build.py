# -*- coding: utf-8 -*-
"""UMP45 —— 盒式几何 + 贴图 + 全套动画生成（纯 Python）。

配套 `tools/gun_gen.py`。跑法：

    py tools/ump45_build.py           # 重写资源（geo/animation/png/item model）
    py tools/ump45_build.py --check   # 只校验，不写文件
    py tools/ump45_build.py --preview # 另外画一张正交轮廓到 art/ump45/_preview.png

坐标与现有枪一致：-z 枪口，+y 向上，+x 右手侧；1u = 1/16 格。
枪口锚点 (0, 2.05, -9.8)，弹壳静止位 (0.35, 2.32, 0.8)，全长 16.2u。
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

from gun_gen import Gun, anims, clip, kf

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources/assets/apocalypse_zombies"
ART = ROOT / "art/ump45"

BORE = 2.05
ZM = -9.8
ZR = 2.2
BUTT = 6.4

MAT = {
    "POLY": (46, 48, 52),
    "POLY_D": (30, 31, 34),
    "POLY_L": (62, 65, 70),
    "STEEL": (120, 124, 130),
    "STEEL_D": (78, 82, 88),
    "DARK": (10, 10, 12),
    "SIGHT": (20, 20, 22),
    "BRS": (204, 160, 86),
    "CPR": (190, 122, 70),
}


def build():
    g = Gun("ump45", "geometry.ump45", 512, 12, MAT)
    g.bone("root", None, (0, 1.9, 0))
    g.bone("move", "root", (0, 1.9, 0))
    g.bone("body", "move", (0, 1.9, 0))
    g.bone("receiver", "body", (0, BORE, -1.2))
    g.bone("barrel", "body", (0, BORE, -4.6))
    g.bone("bolt", "body", (0, 2.3, -2.4))
    g.bone("sight", "body", (0, 2.85, 1.75))
    g.bone("magazine", "body", (0, 1.05, -2.6))
    for i in range(1, 4):
        g.bone("mag_r%d" % i, "magazine", (0, 0.85 - 0.2 * (i - 1), -2.6))
    g.bone("trigger_group", "body", (0, 1.0, 1.25))
    g.bone("stock", "body", (0, 1.7, 2.4))
    g.bone("casing", "body", (0.35, 2.32, 0.8))

    # ------------------------------------------------------------ 上机匣 / 护木 / 导轨
    g.box("receiver", "rcv_main", (-0.55, 1.55, -4.60), (0.55, 2.55, ZR), "POLY")
    g.box("receiver", "rcv_top", (-0.50, 2.55, -3.60), (0.50, 2.78, ZR), "POLY_D")
    g.box("receiver", "rcv_low", (-0.50, 0.95, -1.40), (0.50, 1.55, 1.85), "POLY_D")
    g.box("receiver", "rcv_tail", (-0.45, 1.20, 1.85), (0.45, 2.55, ZR), "POLY")
    g.box("receiver", "rcv_rib_l", (-0.58, 1.68, -4.55), (-0.55, 1.82, 1.10), "POLY_L")
    g.box("receiver", "rcv_rib_r", (0.55, 1.68, -4.55), (0.58, 1.82, 1.10), "POLY_L")
    g.box("receiver", "port", (0.55, 1.86, -2.30), (0.575, 2.40, -0.30), "POLY_D")
    g.box("receiver", "port_lip", (0.55, 2.38, -2.30), (0.60, 2.46, -0.30), "STEEL_D")
    g.box("receiver", "rail_r", (0.56, 2.10, -6.60), (0.62, 2.28, -5.10), "POLY_D")
    g.box("receiver", "rail_l", (-0.62, 2.10, -6.60), (-0.56, 2.28, -5.10), "POLY_D")
    g.box("receiver", "selector", (-0.57, 1.05, 0.55), (-0.55, 1.30, 0.95), "STEEL_D")

    # 机匣顶部散热/防滑槽
    for i in range(4):
        z = -3.25 + 0.55 * i
        g.box("receiver", "vent_%d" % i, (-0.34, 2.77, z), (0.34, 2.80, z + 0.28), "DARK")

    # ------------------------------------------------------------ 枪管 / 准星
    g.ring("barrel", "bbl", ZM, -4.60, BORE, 0.22, 0.09, "STEEL_D")
    g.ring("barrel", "bbl_root", -5.10, -4.60, BORE, 0.30, 0.10, "POLY_D")
    g.ring("barrel", "muzzle", -9.95, ZM + 0.10, BORE, 0.245, 0.05, "STEEL")
    # 方截面芯柱塞住膛口内孔，前脸退到膛口环后面
    g.box("barrel", "bore", (-0.12, BORE - 0.12, -9.79), (0.12, BORE + 0.12, -8.90), "DARK")
    # 护木整圈包住枪管（上沿 2.34，枪管顶 2.27），枪口只露出 0.9u
    g.box("barrel", "handguard", (-0.50, 1.50, -8.90), (0.50, 2.34, -4.55), "POLY",
          faces={"up": "POLY_L", "down": "POLY_D"})
    g.box("barrel", "hg_top", (-0.32, 2.34, -9.00), (0.32, 2.44, -4.55), "POLY_D")
    g.box("barrel", "hg_step", (-0.42, 2.44, -4.95), (0.42, 2.54, -4.55), "POLY")
    for i in range(3):
        y = 1.62 + 0.22 * i
        g.box("barrel", "hg_rib_l%d" % i, (-0.525, y, -8.75), (-0.50, y + 0.10, -4.75), "POLY_D")
        g.box("barrel", "hg_rib_r%d" % i, (0.50, y, -8.75), (0.525, y + 0.10, -4.75), "POLY_D")
    g.box("barrel", "fs_base", (-0.16, 2.34, -9.20), (0.16, 2.50, -8.50), "POLY_D")
    g.box("barrel", "fs_ear_l", (-0.16, 2.44, -9.10), (-0.09, 2.92, -8.90), "POLY_D")
    g.box("barrel", "fs_ear_r", (0.09, 2.44, -9.10), (0.16, 2.92, -8.90), "POLY_D")
    g.box("barrel", "fs_post", (-0.03, 2.44, -9.05), (0.03, 2.86, -8.95), "STEEL")
    g.box("barrel", "sling_loop", (-0.07, 1.36, -7.95), (0.07, 1.52, -7.55), "STEEL_D")

    # ------------------------------------------------------------ 拉机柄 / 枪机
    g.box("bolt", "bolt_core", (-0.30, 2.30, -3.20), (0.10, 2.52, 0.60), "STEEL_D")
    g.box("bolt", "charge_slot", (-0.575, 2.26, -0.60), (-0.55, 2.44, 1.00), "DARK")
    g.box("bolt", "charge_stem", (-0.92, 2.28, 0.55), (-0.55, 2.46, 0.95), "STEEL")
    g.box("bolt", "charge_knob", (-1.08, 2.18, 0.45), (-0.90, 2.54, 1.05), "STEEL_D")

    # ------------------------------------------------------------ 照门
    g.box("sight", "rs_base", (-0.30, 2.78, 1.35), (0.30, 2.88, 2.10), "POLY_D")
    g.box("sight", "rs_ear_l", (-0.18, 2.86, 1.80), (-0.10, 3.04, 2.05), "POLY_D")
    g.box("sight", "rs_ear_r", (0.10, 2.86, 1.80), (0.18, 3.04, 2.05), "POLY_D")
    g.box("sight", "rs_notch", (-0.10, 2.86, 1.86), (0.10, 2.98, 2.02), "SIGHT")

    # ------------------------------------------------------------ 握把 / 扳机组
    g.box("body", "grip_upper", (-0.40, 1.00, 0.60), (0.40, 1.62, 1.50), "POLY")
    g.box("body", "grip_lower", (-0.36, 0.26, 0.82), (0.36, 1.02, 1.66), "POLY")
    g.box("body", "grip_panel_l", (-0.41, 0.55, 0.90), (-0.38, 1.35, 1.45), "POLY_D")
    g.box("body", "grip_panel_r", (0.38, 0.55, 0.90), (0.41, 1.35, 1.45), "POLY_D")
    g.box("body", "grip_cap", (-0.34, 0.20, 0.88), (0.34, 0.28, 1.62), "POLY_D")
    g.box("body", "guard_front", (-0.06, 0.66, 0.66), (0.06, 1.00, 0.82), "POLY_D")
    g.box("body", "guard_rear", (-0.06, 0.66, 1.94), (0.06, 1.00, 2.10), "POLY_D")
    g.box("body", "guard_bar", (-0.09, 0.58, 0.66), (0.09, 0.70, 2.10), "POLY_D")
    g.box("trigger_group", "trg", (-0.045, 0.68, 1.16), (0.045, 1.02, 1.31), "STEEL")

    # ------------------------------------------------------------ 弹匣（可掉落 / 换新）
    g.box("body", "well_front", (-0.57, 0.94, -3.92), (0.57, 1.58, -3.62), "POLY_D")
    g.box("body", "well_rear", (-0.57, 0.94, -1.58), (0.57, 1.58, -1.28), "POLY_D")
    g.box("body", "well_l", (-0.57, 0.94, -3.92), (-0.55, 1.58, -1.28), "POLY_D")
    g.box("body", "well_r", (0.55, 0.94, -3.92), (0.57, 1.58, -1.28), "POLY_D")
    g.box("magazine", "mag_body", (-0.52, -0.42, -3.56), (0.52, 1.56, -1.64), "POLY")
    g.box("magazine", "mag_base", (-0.56, -0.55, -3.66), (0.56, -0.40, -1.54), "POLY_D")
    for i in range(3):
        y = -0.12 + 0.34 * i
        g.box("magazine", "mag_rib_%d" % i, (-0.545, y, -3.48), (0.545, y + 0.08, -1.72), "POLY_D")
    g.box("magazine", "mag_witness", (0.52, 0.16, -3.30), (0.545, 0.66, -1.90), "DARK")
    for i in range(1, 4):
        y = 0.85 - 0.20 * (i - 1)
        g.box("mag_r%d" % i, "r%d_case" % i, (-0.09, y - 0.09, -2.86), (0.09, y + 0.09, -2.40), "BRS")
        g.box("mag_r%d" % i, "r%d_tip" % i, (-0.07, y - 0.075, -3.02), (0.07, y + 0.075, -2.86), "CPR")

    # ------------------------------------------------------------ 折叠枪托
    g.box("stock", "stk_hinge", (-0.42, 1.30, 2.15), (0.42, 2.45, 2.65), "POLY_D")
    g.box("stock", "stk_rail_bot", (-0.30, 1.46, 2.60), (0.30, 1.76, 6.10), "POLY_D")
    g.box("stock", "stk_rail_top", (-0.24, 2.06, 2.65), (0.24, 2.30, 6.05), "POLY")
    g.box("stock", "stk_tube", (-0.15, 2.30, 2.60), (0.15, 2.44, 6.12), "POLY_D")
    g.box("stock", "stk_strut", (-0.10, 1.76, 3.30), (0.10, 2.06, 3.46), "STEEL_D")
    g.box("stock", "stk_butt", (-0.34, 1.28, 6.10), (0.34, 2.52, BUTT), "POLY_D")
    g.box("stock", "stk_pad", (-0.34, 1.28, BUTT), (0.34, 2.52, BUTT + 0.12), "POLY")

    # ------------------------------------------------------------ 弹壳
    g.box("casing", "cas_body", (0.26, 2.23, 0.55), (0.42, 2.39, 0.95), "BRS")
    g.box("casing", "cas_tip", (0.28, 2.25, 0.95), (0.40, 2.37, 1.10), "CPR")

    return g


def build_anims(g):
    hide_casing = {"scale": {"0.0": {"vector": [0, 0, 0]}}}
    hide_rounds = {"scale": {"0.0": {"vector": [0, 0, 0]}}}
    move = "move"

    clips = {}
    clips["static_idle"] = clip(2.0, True, {
        move: kf(rot=[(0, [0, 0, 0]), (0.55, [0.4, 0.3, 0]), (1.35, [-0.3, 0.2, 0]), (2.0, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.75, [0, -0.025, 0]), (1.5, [0, 0.02, 0]), (2.0, [0, 0, 0])]),
        "body": kf(rot=[(0, [0, 0, 0]), (1.0, [0.18, 0, 0]), (2.0, [0, 0, 0])]),
        "bolt": kf(pos=[(0, [0, 0, 0])]),
        "trigger_group": kf(rot=[(0, [0, 0, 0])]),
        "casing": hide_casing,
        **{"mag_r%d" % i: hide_rounds for i in range(1, 4)},
    })

    clips["draw"] = clip(1.0, False, {
        move: kf(rot=[(0, [14, -7, 4]), (0.32, [3.2, -1.6, 1]), (0.6, [-0.5, 0.2, 0]), (1.0, [0, 0, 0])],
                 pos=[(0, [0, -2.2, 0.55]), (0.30, [0, -0.45, 0.12]), (0.5, [0, 0.05, -0.03]), (1.0, [0, 0, 0])]),
        "body": kf(rot=[(0, [-2.4, 0, 0]), (0.55, [0.4, 0, 0]), (1.0, [0, 0, 0])]),
        "bolt": kf(pos=[(0, [0, 0, 0]), (0.55, [0, 0, 1.05]), (0.75, [0, 0, 0])]),
        "casing": hide_casing,
        **{"mag_r%d" % i: hide_rounds for i in range(1, 4)},
    })

    clips["shoot"] = clip(0.6, False, {
        move: kf(rot=[(0, [0, 0, 0]), (0.05, [-2.2, 0.3, 0]), (0.22, [0.5, 0, 0]), (0.6, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.05, [0, 0.015, 0.14]), (0.2, [0, 0.01, 0.04]), (0.6, [0, 0, 0])]),
        "body": kf(rot=[(0, [0, 0, 0]), (0.05, [-1.0, 0, 0]), (0.25, [0.2, 0, 0]), (0.6, [0, 0, 0])]),
        "bolt": kf(pos=[(0, [0, 0, 0]), (0.15, [0, 0, 1.0]), (0.45, [0, 0, 0])]),
        "trigger_group": kf(rot=[(0, [0, 0, 0]), (0.04, [-12, 0, 0]), (0.12, [0, 0, 0])]),
        "casing": {"scale": {"0.0": {"vector": [0, 0, 0]}, "0.24": {"vector": [0, 0, 0]},
                             "0.27": {"vector": [1, 1, 1]}, "0.44": {"vector": [1, 1, 1]},
                             "0.48": {"vector": [0, 0, 0]}},
                   "position": {"0.24": {"vector": [0, 0, 0]}, "0.35": {"vector": [0.45, 0.55, 0.2]},
                                "0.48": {"vector": [0.9, 0.25, -0.15]}},
                   "rotation": {"0.24": {"vector": [0, 0, 0]}, "0.35": {"vector": [-50, 160, -40]},
                                "0.48": {"vector": [-130, 340, -90]}}},
        **{"mag_r%d" % i: hide_rounds for i in range(1, 4)},
    })

    clips["shoot_auto"] = clip(1 / 12.0, False, {
        move: kf(rot=[(0, [0, 0, 0]), (0.0417, [-1.2, 0.2, 0]), (0.0833, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.0417, [0, 0.01, 0.08]), (0.0833, [0, 0, 0])]),
        "body": kf(rot=[(0, [0, 0, 0]), (0.0417, [-0.8, 0, 0]), (0.0833, [0, 0, 0])]),
        "bolt": kf(pos=[(0, [0, 0, 0]), (0.0417, [0, 0, 1.0]), (0.0833, [0, 0, 0])]),
        "trigger_group": kf(rot=[(0, [-12, 0, 0])]),
        "casing": {"scale": {"0.0": {"vector": [0, 0, 0]}, "0.015": {"vector": [0, 0, 0]},
                             "0.035": {"vector": [1, 1, 1]}, "0.06": {"vector": [1, 1, 1]},
                             "0.0833": {"vector": [0, 0, 0]}},
                   "position": {"0.015": {"vector": [0, 0, 0]}, "0.05": {"vector": [0.5, 0.4, 0.1]}},
                   "rotation": {"0.015": {"vector": [0, 0, 0]}, "0.05": {"vector": [-70, 180, -50]}}},
        **{"mag_r%d" % i: hide_rounds for i in range(1, 4)},
    })

    clips["bolt"] = clip(1.2667, False, {
        "bolt": kf(pos=[(0, [0, 0, 0]), (0.40, [0, 0, 1.30]), (0.68, [0, 0, 1.30]), (0.95, [0, 0, 0])]),
        move: kf(rot=[(0, [0, 0, 0]), (0.40, [1.6, -0.6, 0.4]), (0.95, [0, 0, 0])],
                 pos=[(0, [0, 0, 0]), (0.40, [0, -0.03, 0.06]), (0.9, [0, 0, 0])]),
        "body": kf(rot=[(0, [0, 0, 0]), (0.40, [0.7, 0, 0]), (0.95, [0, 0, 0])]),
        "trigger_group": kf(rot=[(0, [0, 0, 0])]),
        "casing": hide_casing,
        **{"mag_r%d" % i: hide_rounds for i in range(1, 4)},
    })

    def reload(length, drop_at, seat_at, bolt_back, bolt_home):
        return clip(length, False, {
            "magazine": {"position": {"0.0": {"vector": [0, 0, 0]},
                                      "%.4f" % (drop_at * 0.55): {"vector": [0, -0.2, 0.05]},
                                      "%.4f" % drop_at: {"vector": [0, -5.4, 0.35]},
                                      "%.4f" % (seat_at - 0.05): {"vector": [0, -5.4, 0.3]},
                                      "%.4f" % seat_at: {"vector": [0, 0, 0]}},
                         "scale": {"0.0": {"vector": [1, 1, 1]},
                                   "%.4f" % (seat_at - 0.06): {"vector": [1, 1, 1]},
                                   "%.4f" % (seat_at - 0.05): {"vector": [0, 0, 0]},
                                   "%.4f" % seat_at: {"vector": [0, 0, 0]},
                                   "%.4f" % (seat_at + 0.02): {"vector": [1, 1, 1]}}},
            "bolt": kf(pos=[(0, [0, 0, 0]), (bolt_back, [0, 0, 1.30]),
                            (bolt_home - 0.2, [0, 0, 1.30]), (bolt_home, [0, 0, 0])]),
            move: kf(rot=[(0, [0, 0, 0]), (drop_at * 0.6, [3, 1.5, 0.6]),
                          (bolt_back, [4, 2, 0.8]), (length, [0, 0, 0])],
                     pos=[(0, [0, 0, 0]), (drop_at * 0.6, [0, -0.12, 0.12]),
                          (seat_at, [0, -0.10, 0.10]), (length, [0, 0, 0])]),
            "body": kf(rot=[(0, [0, 0, 0]), (drop_at * 0.6, [-2.5, 0, 0]),
                            (seat_at, [-2, 0, 0]), (length, [0, 0, 0])]),
            "trigger_group": kf(rot=[(0, [0, 0, 0])]),
            "casing": hide_casing,
            **{"mag_r%d" % i: hide_rounds for i in range(1, 4)},
        })

    # 声音表在 Ump45Item：13t 卸匣 / 26t 入匣 / 38~40t 拉栓复位
    clips["reload_tactical"] = reload(2.6, 0.65, 1.30, 1.58, 2.05)
    # 空仓：20t 卸匣 / 35t 入匣 / 42t 拉栓 / 55t 复位
    clips["reload_empty"] = reload(3.3, 1.05, 1.75, 2.10, 2.75)

    clips["ADS_up"] = clip(0.18, False, {
        move: kf(rot=[(0, [0, 0, 0]), (0.18, [0.8, 0, 0])], pos=[(0, [0, 0, 0]), (0.18, [0, 0.06, 0])]),
        "casing": hide_casing,
    })
    clips["ADS_down"] = clip(0.18, False, {
        move: kf(rot=[(0, [0.8, 0, 0]), (0.18, [0, 0, 0])], pos=[(0, [0, 0.06, 0]), (0.18, [0, 0, 0])]),
        "casing": hide_casing,
    })

    return anims(*((name, body) for name, body in clips.items()))


ITEM_MODEL = {
    "parent": "builtin/entity",
    "texture_size": [512, 512],
    "display": {
        "thirdperson_righthand": {"rotation": [-4, 4, 0], "translation": [0, 2, -2],
                                  "scale": [0.60, 0.60, 0.60]},
        "thirdperson_lefthand": {"rotation": [-4, 4, 0], "translation": [0, 2, -2],
                                 "scale": [0.60, 0.60, 0.60]},
        "firstperson_righthand": {"rotation": [2, 4, 0], "translation": [0.5, -1.4, 1],
                                  "scale": [0.90, 0.90, 0.90]},
        "firstperson_lefthand": {"rotation": [2, 4, 0], "translation": [0.5, -1.4, 1],
                                 "scale": [0.90, 0.90, 0.90]},
        "gui": {"rotation": [18, 90, 0], "translation": [0, 0, 0], "scale": [0.68, 0.68, 0.68]},
        "ground": {"rotation": [0, 90, 0], "translation": [0, 2, 0], "scale": [0.28, 0.28, 0.28]},
        "fixed": {"rotation": [0, 90, 0], "translation": [0, 0, 0], "scale": [0.38, 0.38, 0.38]},
        "head": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [0.55, 0.55, 0.55]},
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
    if len(a["animations"]) != 9:
        raise SystemExit("动画数量应为 9")
    expect = {"static_idle": 2.0, "draw": 1.0, "shoot": 0.6, "shoot_auto": 0.0833,
              "bolt": 1.2667, "reload_tactical": 2.6, "reload_empty": 3.3,
              "ADS_up": 0.18, "ADS_down": 0.18}
    for k, v in expect.items():
        assert abs(lengths[k] - v) < 1e-6, (k, lengths[k], v)
    if check:
        on_disk = RES / "geo/ump45.geo.json"
        if not on_disk.is_file() or json.loads(on_disk.read_text(encoding="utf-8")) != g.geo():
            print("--check 失败：盘上的 geo 与生成器不一致")
            return 1
        print("--check 通过（未写入）")
        return 0
    g.save(RES / "geo", ART, RES / "textures/item")
    g.save_animation(a, RES / "animations", ART)
    (RES / "models/item/ump45.json").write_text(
        json.dumps(ITEM_MODEL, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (ART / "ump45.item.json").write_text(
        json.dumps(ITEM_MODEL, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if preview:
        g.preview(ART / "_preview.png")
    print("已写 geo / animation / texture / item model 到 resources，副本在 art/ump45/")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
