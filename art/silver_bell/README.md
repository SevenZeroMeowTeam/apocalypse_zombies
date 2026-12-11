# 银铃（silver_bell）—— 美术台账

## 真相源（只认这个，别手改它产出的 JSON）
| 产物 | 生成器 | 备注 |
|---|---|---|
| `silver_bell.bbmodel` | Blockbench 5.0 导出（外部提供，勿手改） | 70 组 / 847 方块 + 1 mesh（跳过）/ 256² 贴图 / 5 段循环动画 |
| `src/.../textures/entity/silver_bell.png` | `tools/silver_bell_build.py` | 从 bbmodel 内嵌 PNG 解出，256×256 |
| `src/.../geo/silver_bell.geo.json` | `tools/silver_bell_build.py` | 逐面 `uv/uv_size`；负尺寸 = 镜像 |
| `src/.../animations/silver_bell.animation.json` | `tools/silver_bell_build.py` | 动画名换 ASCII：walk / run / mine / hammer / water |

## 硬指标（改动后必须复跑核验）
- geo：`geometry.silver_bell`、**70 骨 / 847 方块**，全部方块逐面 UV，越界 0。
- 根骨骼名 `root`（GeckoLib 没有保留名冲突）；`head` 的父骨骼是 `body`。
- 动画：5 段全循环；`step` 只用于道具显隐（scale=0），其余 catmullrom。
- 命中盒 0.7 × 2.15（模型高 34.57u ≈ 2.16 格，新版未变）。

## 工具链跑法
```bash
py tools/silver_bell_build.py            # 三份资源一次生成（自动 .bak）
py tools/silver_bell_build.py --check    # 只校验不写
```

## 已知坑
- 动画里没有 idle / 攻击剪辑：待机靠三段家务循环，近战借「敲打」的一记挥锤（见
  `SilverBellEntity` 的 chore 控制器）。
- bbmodel 的组名 / 动画名是中文，直接用 UTF-8 读；Windows 控制台显示乱码不代表文件坏。
- 道具（银镐 / 工锤 / 洒水壶）是骨骼里的静态模型，靠动画 scale 关键帧显隐，
  不要额外挂物品层。
- 新版 bbmodel 有一块「脸 · 连续脸颊」mesh（3778 顶点）：Bedrock 1.12 几何没有
  mesh 表示，Blockbench 官方 Bedrock 导出也丢弃，转换器跳过并打印警告。
