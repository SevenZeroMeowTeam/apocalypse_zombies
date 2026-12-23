# 银铃（silver_bell）—— 美术台账

## 真相源（只认这个，别手改它产出的 JSON）
| 产物 | 生成器 | 备注 |
|---|---|---|
| `silver_bell.bbmodel` | Blockbench 5.0 导出（外部提供，勿手改） | 120 组 / 855 方块 + 103 mesh / 2×256² 贴图 / 12 段动画 |
| `src/.../textures/entity/silver_bell.png` | `tools/silver_bell_build.py` | bbmodel 贴图 0（布料、表情贴片），256×256 |
| `src/.../textures/entity/silver_bell_mesh.png` | `tools/silver_bell_build.py` | bbmodel 贴图 1（脸、迷你蓝鲸图集），256×256 |
| `src/.../geo/silver_bell.geo.json` | `tools/silver_bell_build.py` | 只含 cubes；逐面 `uv/uv_size`，负尺寸 = 镜像 |
| `src/.../animations/silver_bell.animation.json` | `tools/silver_bell_build.py` | 12 段；实体只播 walk / run / mine / hammer / water |
| `src/.../mesh/silver_bell_mesh.json` | `tools/silver_bell_build.py` | 103 个 mesh → 按骨骼分组的四边形（8784 面），运行时由 `SilverBellMeshLayer` 画；**必须放在 `mesh/`，不能放进 `geo/`** |
| `art/ysm/silver_bell/` + `.zip` | `tools/silver_bell_ysm.py` | Yes Steve Model 玩家模型包（不写入模组），已独立发布：`SevenZeroMeowTeam/silver-bell-ysm` |

## 硬指标（改动后必须复跑核验）
- geo：`geometry.silver_bell`、**120 骨 / 855 方块**，全部方块逐面 UV，越界 0。
- 网格：8784 面（含 1568 个三角补成退化四边形；另有 20 个零面积面被跳过），
  分布在 30 根骨骼上；
  坐标 = Blockbench 绝对坐标 / 16，UV 归一化，法线取顶点绕序叉积。
- 根骨骼名 `root`（GeckoLib 没有保留名冲突）；`head` 的父骨骼是 `body`。
- 动画：12 段（walk / run / mine / hammer / water / sleep_in / sleep_breath /
  idle_snack / idle_nap / idle_book / idle_whale / dance）；`hold` → 不循环；
  `step` 只用于道具显隐（scale=0），其余 catmullrom。
- 模型高约 38.7u ≈ 2.42 格；实体命中盒仍是 0.7 × 2.15（未改玩法参数）。

## 工具链跑法
```bash
py tools/silver_bell_build.py            # 五份资源一次生成（自动 .bak）
py tools/silver_bell_build.py --check    # 只校验并与盘上资源比对，不写
```

## 已知坑
- GeckoLib 4.8.4 会解析 `poly_mesh` 但**不渲染**：网格必须走
  `SilverBellMeshLayer`（`GeoRenderLayer.renderForBone` 的 poseStack 已在骨骼空间，
  与 cubes 同一套绝对坐标，不用镜像）。删掉这层，脸和蓝鲸会消失。
- `silver_bell_mesh.json` 必须放在 `mesh/` 而不是 `geo/`：GeckoLib 4.8.4 在资源重载时
  把 `geo/` 下**每个** `.json` 都当 Bedrock 几何解析，没有 `minecraft:geometry` 的文件
  会让它数组越界，整次重载失败、客户端启动即崩（6.10.2～6.11.0 的启动崩溃）。
- 动画里没有 idle / 攻击剪辑：待机靠三段家务循环，近战借「敲打」的一记挥锤（见
  `SilverBellEntity` 的 chore 控制器）。睡眠 / 待机 / 舞蹈七段暂未接入实体。
- bbmodel 的组名 / 动画名是中文，直接用 UTF-8 读；Windows 控制台显示乱码不代表文件坏。
- 道具（银镐 / 工锤 / 洒水壶）是骨骼里的静态模型，靠动画 scale 关键帧显隐，
  不要额外挂物品层。
- 舞蹈动画里有一个 `effects` animator 不对应任何骨骼，转换器跳过并打印警告，属正常。
