# v5.0 参考包移植设计（The Shooting Star → 天陨武库）

> 授权范围：用户明确「可以复制上方文件源码」。本文件规定**复制什么、改什么、跳过什么**，
> 以及每一项的风险与回滚路径。参考包已解包到 `F:\mcmod\ref-shooting-star\the-shooting-star-decompiled`
> （只读参考，不进 git）。

---

## 1. 参考包架构（读完 34 个 GLSL + 232 个 java 后的结论）

| 层 | 参考包做法 | 我们的现状 |
|---|---|---|
| 太空场景 | `star_space.fsh` 404 行：**四层嵌套参考系**（地球帧/太阳帧/银河帧/枪），激光贯穿全部 | `orbit_sky.fsh` 单层：星空+银河带+星云+地球 |
| 世界光柱 | `star_beam.fsh` 240 行：屏幕空间**深度重建**（scenePosAt/skyAt/rayCylinderY），锁定镜、雷达扫边、实体红柱、井壁冷却、塌缩深渊 | `OrbitalStrikeHighlighter` 世界空间 quad/line 拼 |
| 后期 | `composite.fsh` 322 行：bloom（soft screen）+ 色差（r²）+ 径向变焦模糊 + 自动曝光 + 去饱和/对比分级 + 暗角 + 烧屏残影 + 胶片颗粒 + **36 种冲击帧** | `orbital.fsh` 单 pass：8 抽样径向模糊 + 4 tap bloom + 色差 + 白闪 |
| bloom | `bloom_down`（13 tap Jimenez）+ `bloom_up`（9 tap tent）+ `depth_copy` 绕开深度格式不匹配 | 4 tap 廉价 bloom |
| HUD | `white_space`：一 quad 一形状，uv 编码尺寸、color 编码形状（plate/shadow/disc/arc/wipe/shard/reticle/rule） | 逐元素 fill |
| 相机 | `CameraMixin` + 12 个 cinematic 类 | 事件相机 + 反射 |
| 共享 | `star.glsl` 177 行：`starField`（三层闪烁星）、`blackbody`、`pointGlow`、`facing`、`toLinear`、`sphereUV` | 无共享 include |

**关键洞察**：参考包的“真实感”= **黑体色温** + **线性空间色调映射** + **实体光柱的体积渐变** + **冲击帧的双色调墨线**。这四样都不依赖 FBO 数量，可以逐个移植。

---

## 2. 移植优先级（本版 = 5.0.0）

### P0 — 天幕升级（零风险，默认开启）
- 目标：`shaders/core/orbit_sky.fsh` 从“贴图级”升到“参考包级”。
- 从 `star.glsl` 复制：`starField`（三层星点 + 闪烁 + 星等分布）、`blackbody`、`pointGlow`。
- 新增：**月球**（程序化环形山，同日照方向）、**银河尘带**（fbm 暗纹 + 亮核）、
  地球加**镜面高光**（海面）+ 冰盖 + 云层涡旋。
- 顺带修一个真 bug：`GameTime` 在 fsh 里声明但 json 没声明、Java 也没 set —— 星空/星云/云
  一直是**静止的**。补上 uniform + Java 赋值，整幅天幕动起来。
- 风险：0（不碰 FBO，只改一个已验证可用的 shader）。

### P1 — 合成器升级（opt-in，带自动回退）
- 目标：`shaders/program/orbital.fsh` 对齐 `composite.fsh`。
- 复制：色差按 r² 缩放、径向变焦模糊（10 tap）、soft-screen bloom、
  去饱和 + 对比分级、暗角、胶片颗粒、白闪。
- 移植 **6 种冲击帧**（从 36 种里挑最有辨识度的）：墨线 / 反相 / 绯红 / 墨线+青饰 /
  半调网点 / 余烬线稿。算法照抄：Sobel 边缘 + **局部自适应阈值**（与周围亮度比较，
  白闪时形状仍成立）+ 旋转网点。
- 自动曝光：参考包用独立的 ExposureSampler；我们直接在 DiffuseSampler 上做 4×4 抽样（等效）。
- 安全网（4.0.3~4.0.6 黑屏的教训）：
  1. 每次 process 后 `glGetError`，非 0 即永久关闭并 warn；
  2. 新增 `/orbitpost on|off` 运行时切换，改配置不用重启；
  3. ~~默认仍关闭（`post_shader_experimental=false`），确认不黑再改默认。~~ **6.14 已完成这一步**：键改名 `post_cinema`，默认 `true`。
- 跳过：烧屏残影（需要 HoldSampler 多一张 FBO，收益/风险不成比例）。

### P2 — 实体光柱（下一轮，最大视觉增益）
- `star_beam.fsh` 的数学（heart/hot/deep/skin 四段渐变、能量条纹 fbm、空气雾、落地冲击环、
  井壁黑体冷却、塌缩深渊）**不用屏幕空间深度重建**，改用世界空间圆柱 quad + 专用
  `ShaderInstance`（`orbit_beam`），径向坐标由 quad UV 给出。绕开 depth_copy 与 FBO 深度问题。
- 这条是我们与参考包差距最大的一处，也是“真实感”的核心。

### P3 — 其余（后续）
- `star_gun`（枪体特写）+ `star_rays`（光轴）→ 世界空间 quad 版。
- `white_space` 的 uv 编码形状 → 我们的 HUD 重写（收益低，最后做）。
- `CameraMixin` → 暂不移植（事件相机已够用，冲突风险高）。

---

## 3. 明确不做

| 项 | 原因 |
|---|---|
| 完整 FBO 链（bloom_down/up ×5 级 + depth_copy） | Embeddium 下黑屏风险；我们用 1 张 swap 的单 pass 近似 |
| `white_space` HUD 引擎 | 重写全部 HUD，收益/工作量不成比例 |
| Mixin 相机 | 与镜头/优化模组冲突，且事件相机已满足 |
| 参考包的贴图/音效/字体/文案 | 只取算法与结构，资产一律自绘 |

---

## 4. 验证

| 阶段 | 命令 / 检查 |
|---|---|
| 构建 | `gradlew build cleanJar --offline` |
| 门禁 | `tools/check_skyfall.py`（新增 orbit_sky 新 uniform、orbital 新 uniform 声明检查） |
| 天幕 | 进 `/apocalypse orbit laser` 抬头看：星星闪烁、银河尘带、月球、地球镜面高光 |
| 合成器 | 主世界打一发 → `/orbitpost on` → 看冲击帧/bloom/色差；若黑屏自动关闭并 warn |
| 回退 | `/orbitpost off`（运行时秒关）或 `post_cinema=false`（6.14 起默认 `true`） |
| 专服 | `skyfall_probe.py`（世界侧不受影响） |

---

## 5. 6.13.0 —— SS-01 轨道炮观感补齐（P2 收尾 + 冲击序列）

参考包解包在 `%TEMP%\sstar\demo161\`（只读，不进 git）。这一轮只搬**做法与系数口径**，
`star_beam.fsh` / `composite.fsh` 的贴图、文案、音效、模型一律不引用；新代码全部自写。

| 参考包段落 | 它的做法 | 我们的落地 | 差异原因 |
|---|---|---|---|
| P1.x 竖直束 | 深度重建求 `raySegmentDist`，芯宽 `max(几何, 距离×像素×0.7)`，双层指数外晕 + 43/29Hz 闪动 | `orbit_beam.fsh` 新增 `MinPix`（Java 给「一像素等于多少世界格」），芯宽取几何与像素下限的大者，撑宽时按 `geo*2.5/w+0.35` 压暗 | 我们没有深度副本；但**像素下限**这件事不需要深度，收益最大（远景柱子不再退化成闪没的子像素线） |
| P1.w 实体红柱 | 柱顶在 `Target.y+3000` 与坑底之间随能量插值 | 焚城命中段柱高 56 → 约 328 格（平台之上），`TopFade=0` 柱顶不淡出 | 参考包靠深度将柱子断在天上；我们直接插进天幕，视觉上是同一件事 |
| P0.w 落点热斑 | `exp(-sqr(d/0.35+1.5p))` 白热芯 + `exp(-d/(1.8+6p))` 绯晕 + 地面压红 | 新增 `orbit_flare` 着色器，Java 画面向相机 quad，尺寸按世界格换算成像素 | 同一 shader 复用给三种光斑，省一遍深度 |
| P1.z 天空闪光 | 投影 `Target.y + 20 + 8980×(1-p)^1.5` 那一点，画 `(1.2+3.5g)`px 芯、`(0.03+0.3g²)`×屏高十字臂、45° 斜叉、`6+40g`px 晕 | `orbit_flare` 的像素参数完全一致；位置由 Java 投影，相机背后不画（等价于它的 `z>0` 判据） | 参考包是全屏 pass 里投影；我们只画一张 quad，省掉整遍全屏 |
| P3.x / P1.y 锁定标 | 4 道旋转长划（`abs(cos(spin*2))>0.72`）、24 格短划、72 记刻度、`exp(-fract(θ/TAU-t*0.35)*14)` 雷达尾迹、中心 1.2~3.8 环带十字 | `OrbitalStrikeHighlighter` 新增 `drawDashCircle` / `drawTicks` / `drawSweep`，角度门限与衰减式子照抄 | 我们用线段而不是像素覆盖：深度无关，且本来 `RenderType.lines()` 就是 1px |
| P2.x 冲击环 | `R + age×160`，`exp(-abs(r-R_age)/(4+age×5))`，颜色 mix(绯白, accent) | `renderImpactRings` 增加一圈 30t 的超快细环，速度按弹坑半径折算 | 直接抄 160 会把环甩到 400 格外，看不见也白算 |
| composite 冲击序列 | `Impact.y` 走 50 多格漫画换拍（红→橙→黄→白→青→品红 + 反相脉冲） | `OrbitalPostFx` 按 2 tick 一拍换 `ImpactMode`（反相 → 与半调网点交替 → 回本弹种主样式），强度跟着起伏 | 我们只有 6 种已验证的样式；换拍而不是加样式，风险为零 |

**仍然不移植**：`star_gun.fsh` 的 941 行枪体（我们已有 `orbit_gun.fsh` 自绘 SDF 炮）、
井壁黑体冷却与塌缩深渊（要深度）、天空压暗（要 sky 掩码，用 `renderColorGrade` 近似）、
`title.glsl` 的 3D 标题字卡（那是演示片头，不是武器）。

**验证**：`tools/glsl_check.py` 在本机 OpenGL 3.3（Moore Threads MTT S70）真编译 10/10 通过，
`orbit_flare` 的 14 条 uniform 在链接后的 program 上全部查得到。游戏内目视**未验证**（本机起不了图形客户端）。
