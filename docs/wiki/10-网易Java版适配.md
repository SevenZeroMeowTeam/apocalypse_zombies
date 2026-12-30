# 10 · 网易 Java 版（中国版）适配

**目标平台**：网易《我的世界》中国版 **Java 版 1.20** = **MC 1.20.1 + Forge 47.3.0**。
**结论**：本仓库代码**无需换语言**；唯一的硬阻断是 GeckoLib 这条 `mandatory` 依赖，处置方式只有一种能跑通 ——
**把 GeckoLib 作为独立 jar 与模组并列安装**。**绝不要内嵌 jar-in-jar**：实测会让网易客户端**静默退出**
（无异常栈、无 `hs_err_pid`、无 Windows 崩溃事件）。

---

## 〇、本次更新（1.1.46 → 1.1.47，2026-09-30）

> **追加（1.1.47）**：本线并入 1.1.47 后重发一次 —— `python tools/deploy_netease.py` **15 项判定全过**，
> 客户端 `mods/` 现为 `apocalypse_zombies-1.1.47-netease.jar`（**2,073,662 B · 259 条目**，与 `build/libs/`
> 下同名包**条目名集合相同、逐条目 CRC 全同**）+ `geckolib-forge-1.20.1-4.8.4.jar`
> （443 条目 · md5 `69531785e71b8ac219634657781b169b`）。
> 下面 1.1.46 段的取证、字节比对结论与未决事项都不变；产物版本号一律跟 `gradle.properties` 的 `mod_version` 走。

> **追加（6.4.1，2026-11-14）**：本线 rebase 跟进 main（1.1.47 → 6.4.1，跨 172 个提交）后重发一次 ——
> `python tools/deploy_netease.py --no-deploy` **包内自检 12 项全过**（装机校验跳过：网易实例已不在本机）。
> 产物 `apocalypse_zombies-6.4.1-netease.jar`（**38,238,105 B · 776 条目**，md5 `b7ca40531493…`，
> 与 `build/libs/` 下同名包逐字节相同）+ `geckolib-forge-1.20.1-4.8.4.jar`（443 条目，
> md5 `69531785e71b8ac219634657781b169b`，与 1.1.47 时代导出的**同一个上游构建**）。真机验收待网易实例恢复后补。
> API 面已核验（2026-11-15）：全项目 Forge import **46 → 67 个**，1.1.47 之后**新增 21 个 Forge API**
> （客户端渲染/事件为主：`ScreenEvent`、`RegisterShadersEvent`、`ConfigScreenHandler`、`ForgeTier`、`Tags`、
> `PlayerInteractEvent` 等，完整清单见提交记录）。对照 Forge 官方 changelog
> （`maven.minecraftforge.net` 各版本目录的 `forge-1.20.1-<ver>-changelog.txt`）：
> **47.4.0 = 47.3.39 + MC 上游 rebase，Forge API 零增删**；这 21 个类在 47.0 → 47.3.39 全程只见修改、不见新增
> ⇒ **全部在平台 47.3.0 已存在**，47.4.0 编译 → 47.3.0 运行无 API 面风险（同一 GeckoLib 4.8.4）。
> **--no-deploy**：本次给脚本加的参数 —— 只构建 + 包内自检（第 1-3 组共 12 项），跳过装机与部署后校验（13-15 项）。

> **追加（6.11.0，2026-12-23）**：本线快进跟进 main（6.7.1 → 6.11.0）后重发一次 ——
> `python tools/deploy_netease.py --no-deploy` **包内自检 12 项全过**（装机校验跳过：网易实例仍不在本机）。
> 产物 `apocalypse_zombies-6.11.0-netease.jar`（**40,975,742 B · 852 条目**，与 `build/libs/` 下同名包逐条目 CRC 全同）
> + `geckolib-forge-1.20.1-4.8.4.jar`（443 条目，md5 `69531785e71b8ac219634657781b169b`，
> 与 6.4.1 那次是**同一个上游构建**）。这次在 `main` 之外的**独立工作树**（`git worktree`）里构建，
> 保证包内只有已提交内容（当时主工作区带着未提交的美术改动）。真机验收仍待网易实例恢复后补。
> API 面已核验（6.7.1 → 6.11.0）：全项目 Forge import **68 → 72 个**，新增 4 个，全部来自 6.9.0 的清水水面
> （`FluidType`、`FluidStack`、`ForgeMod`、`IClientFluidTypeExtensions`，仅 `ClearWaterSurface` 一处使用）；
> 6.11.0 的末日肆虐档本身**零新增 Forge API**。这次不靠 changelog 推断，直接拿 **Forge 1.20.1-47.3.0 官方 jar**
> （`maven.minecraftforge.net` 上的 `forge-…-universal`、`fmlcore`、`javafmllanguage`、`lowcodelanguage`、`eventbus 6.0.5`）核对：
> 72 个 import 里 70 个在 47.3.0 的 jar 里命中；其余 2 个（`Dist` / `OnlyIn`）不在任何独立 jar 里，
> 由 Forge 运行环境自带（每个 Forge 1.20.1 客户端都有，6.4.1 基线已在用）。`ClearWaterSurface` 反射访问的私有字段
> `FluidType.renderProperties` 与 `ForgeMod.WATER_TYPE` 在 47.3.0 都在；`IClientFluidTypeExtensions` / `FluidType` /
> `FluidStack` 在 47.3.0 与 47.4.0 之间 **`javap -p` 输出逐行一致**，`ForgeMod` 只差构造器与内部 lambda 编号
> （模组只读 `WATER_TYPE` 字段，两边类型一致）⇒ 47.4.0 编译 → 47.3.0 运行无 API 面风险（同一 GeckoLib 4.8.4）。

> **追加（6.11.1，2026-12-23）**：本线 rebase 跟进 main（6.11.0 → 6.11.1，只多一条启动崩溃修复）后重发一次 ——
> `python tools/deploy_netease.py --no-deploy` **包内自检 12 项全过**（装机校验跳过：网易实例仍不在本机）。
> 产物 `apocalypse_zombies-6.11.1-netease.jar`（**40,975,918 B · 853 条目**，与 `build/libs/` 下同名包逐字节相同）
> + `geckolib-forge-1.20.1-4.8.4.jar`（443 条目，md5 `69531785e71b8ac219634657781b169b`，仍是同一个上游构建）。
> 在 `main` 之外的**独立工作树**里构建。**6.11.0 的网易包作废**：它和 6.10.2 一样，把银铃的网格数据放在 `geo/` 下，
> 装上 GeckoLib 后客户端启动即崩；6.11.1 把该文件移到 `mesh/`，并用 GeckoLib 4.8.4 的真实解析器离线预检，
> 包内 22 个模型 + 22 个动画全部通过。真机验收仍待网易实例恢复后补。
> API 面已核验（6.11.0 → 6.11.1）：修复只改了资源路径，全项目 Forge import **仍是 72 个、集合完全相同**；
> 用 Forge 1.20.1-47.3.0 官方 jar 重查一遍，结果同上（70 个命中，`Dist` / `OnlyIn` 由运行环境自带）。

> **追加（6.15.0，2026-12-27）**：本线 rebase 跟进 main（6.11.1 → 6.15.0，含 6.12 补中文、6.13/6.14 轨道炮、
> 6.15 神话工具）后**装机一次** —— `python tools/deploy_netease.py --no-build` **15 项判定全过**，客户端 `mods/`
> 现为 `apocalypse_zombies-6.15.0-netease.jar`（**41,056,529 B · 925 条目 · 366 个 class**，md5 `125d7d91298e…`，
> 与 `build/libs/` 下开发包逐字节相同）+ `geckolib-forge-1.20.1-4.8.4.jar`；旧 6.11.1 进 `mods_backup/`。
> API 面复跑 `check_netease_api.py` 也是 4 项全过（72 个 import 零缺失、29 个类做过成员差集、零命中）。
>
> **新增第三道门禁 `tools/check_netease_link.py`（原版字节码链接面）**：前两道管的是 GeckoLib 与 Forge API，
> 这一道把出货 jar 里**每一条对原版的引用**（`javap -v` 常量池的 Methodref / InterfaceMethodref / Fieldref，
> 本次 1658 条去重项 / 380 个被点名类）按 **SRG 名 + 描述符**在平台 jar 集合里沿继承链解析。
> 平台索引的 classpath 顺序就是真机的类解析优先级：**`forge-1.20.1-47.3.0-client.jar`（1370 个**打过补丁的**
> 原版类）必须排在未打补丁的 `client-…-srg.jar` 前面** —— `Entity.getPersistentData`、`BlockTags.create`、
> `Explosion.getPosition`、`BlockEntity.onChunkUnloaded` 这批 Forge 补丁成员只在补丁 jar 里，只按 srg jar
> 索引会成片误报（第一版就误报过 144 条）。反过来，**只用补丁 jar 也不行**：它只有 1370 个类。
>
> 6.15.0 首跑报出 **3 条真问题**，逐条处理后复跑 **0 条**：
>
> 1. `ResourceLocation.withDefaultNamespace(String)` / `fromNamespaceAndPath(String,String)` ——
>    平台两份 jar **都没有**（1.20.1 原版没有这两个静态，Forge 也没补），47.4.0 编译期能过纯靠开发包里的映射。
>    网易端一链接到就 `NoSuchMethodError` ⇒ 全部改两参构造器（见 `util/RLs` 的注释与网易线提交）。
>    **修正 2026-12-24 的那条记录**：同批被怀疑的 `ResourceLocation.tryParse`（SRG `m_135820_`）**平台侧是有的**，
>    缺的只有上面两个；`RLs.tryParse` 作为「不信任运行时的自由文本解析入口」保留，但它不是必需阻断项。
> 2. `RangedBowAttackGoal` 的**类型变量上界两侧不同**：开发包 `<T extends Monster & RangedAttackMob>`，
>    平台 47.3.0 补丁 `<T extends Mob & RangedAttackMob>`。`MarksmanSkeleton` 原来写菱形
>    `new RangedBowAttackGoal<>(this, …)`，构造器引用被擦成 `(Monster;DIF)V` —— 网易端**没有这个签名**，
>    生成精英骷髅时会炸。改成显式类型参数 `new RangedBowAttackGoal<MarksmanSkeleton>(…)` 后擦成
>    `(Mob;DIF)V`（与 `SoldierZombie` 弓手那条匿名子类同形），门禁确认两侧都能链接。
>
> 以上仍是**离线字节码级**结论：**没有真机目视**。验收照 §三：MCStudio 里完全退出再启动，读 DEBUG 日志的
> `Found valid mod file apocalypse_zombies-6.15.0-netease.jar` + `Found 0 mod requirements missing` 两条。

> **追加（6.18.0，2026-12-28）**：本线 rebase 跟进 main（6.15.0 → 6.18.0，含 6.16 两只精英女僵尸与表驱动特效、
> 6.17 特效去线性化 + 精英光环、6.18 逐层时间轴窗口与包络族）。重放方式
> `git rebase --onto 6c10b12 aa901df feat/netease-6.4.1`：5 个提交里 `afcaa2f`（API 面门禁）被 git 判「patch 已在上游」
> 自动丢弃 —— 核对过 `tools/check_netease_api.py` 的 blob 两边同为 `d185372`，main 在 6.16/6.17 里已经收了它；
> 剩 4 条逐条比对 `git diff <old>^ <old>` vs `git diff <new>^ <new>`（忽略 `index` 行与 `@@` 行号）
> **增删行完全一致**，其中链接修复那条只因本文档变长而 @@ 起点不同。旧端 `7ff34e3` 由 tag `v6.15.0-netease`
> 与本地 `backup/netease-6.15.0-7ff34e3` 双重保住，force-push 不丢东西。
>
> **三道门禁第一次就全绿，这三个版本没有新增一处需要改代码的兼容问题**：
> `check_netease_api.py --since afcaa2f` → 72 个 forge import 零缺失、33 个改动源文件涉及的 38 个 forge 类里
> 31 个做了成员差集（7 个同版本构件跳过）、47.4.0-only 成员**零命中**，4 项判定全过；
> `check_netease_link.py` → 出货包 **1670 条**原版成员引用（比 6.15.0 的 1658 条多 12 条）、380 个被点名类、
> 索引 516 个类，**0 条解析不到**、0 个类整体缺场；`deploy_netease.py --no-build --no-deploy` → 包内自检
> **12 项全过**（本轮**未装机**，所以部署与验收那几项没跑，不是 6.15.0 那种 15 项）。
> 6.16~6.18 的新代码没有再踩 §6.15.0 那两个坑：新类的 `ResourceLocation` 走 `util/RLs`，弓手仍用显式类型参数。
>
> 产物：`build/netease/apocalypse_zombies-6.18.0-netease.jar`（**41,407,418 B · 947 条目 · 380 个 class**，
> md5 `561240b9baaf…`，与 `build/libs/apocalypse_zombies-6.18.0.jar` **逐字节相同**）+ 并列安装的
> `geckolib-forge-1.20.1-4.8.4.jar`（443 条目 · md5 `69531785e71b…`）。工作树里那个只剩注释的
> `command/RecipeProbeCommand.java` 仍未跟踪（探针类会让网易端进世界即被静默终止，2026-12-24 实证），
> 已确认 jar 里没有 `RecipeProbe` 类。
>
> **仍未真机验证**：本轮只出包、没装客户端。验收照 §三读两条 DEBUG 日志，文件名换成
> `apocalypse_zombies-6.18.0-netease.jar`。另给「核验认条目数 + 逐条目 CRC」那条补个实证：跨机器比 jar 时，
> 本机 Windows 与云端 Linux 的差 = `MANIFEST.MF` 的 `Implementation-Timestamp` + 过 `processResources` expand 的
> 文本资源写**平台行尾**（6.18.0 实测 88 条不同：1 条 manifest + 87 条 CRLF↔LF，`kar98k.json` 1875 B vs 2020 B）；
> 两台 Linux CI 之间还有 5 个 `.class` 的 javac 布局差（JDK 补丁号不同），而源码树 sha 完全相同
> （`9cfd3ad`）⇒ 这类差异是工具链噪声，别当成代码不同。
> **追加（6.19.0，2026-12-29）**：本线 rebase 跟进 main（6.18.0 → 6.19.0：银铃接上共用工活层
> `entity/worker/WorkerHost` + `WorkerBrain`、命令一棵树两个根名、AI 后端可切 `lmstudio`/`launcher`，
> 配置 295 → 308）。重放方式 `git rebase --onto 925c8ea 6c10b12 feat/netease-6.4.1`，**5 个提交一条没被丢弃**、
> 逐条对上新端（`840e47e→83cde39`、`9b3287b→6454bfa`、`3a50b93→386a35d`、`34defd7→3cd241d`、`d714c2a→ebfb0d7`）。
>
> **本轮唯一需要改代码的兼容点，是重构搬动位置带来的**：`3a50b93` 那笔把 `CatGirlEntity` 读档里的
> `ResourceLocation.tryParse` 换成 `RLs.tryParse`，而 6.19.0 把整段存档读写从 `CatGirlEntity` 搬进了
> `WorkerBrain.read()` —— 于是 `CatGirlEntity.java` 成为本次唯一的冲突文件（两处：import 段两边都留；
> 读档段取 main 侧的 `this.brain.read(tag)`，那行 RLs 修法的落点跟着搬到
> `entity/worker/WorkerBrain.java` 的 `read()` 里，注释同源）。**这类「上游搬家、修法跟搬」的坑，
> 门禁只在 rebase 之后重跑才认得**：main 侧编译与运行都正常（1.20.1 的 Mojmaps 有这些便捷静态），
> 只有网易端链接期才炸 `NoSuchMethodError`。其余四个重叠文件（`readme.md`、`ApocalypseCommand`、
> `CatGirlCrafting`、`CatGirlHarvest`）自动合上，`RLs.` 调用点仍是 7 处，main 新增的 `bell` 子命令树
> 与 `AiBackend` 没有引入任何便捷静态。
>
> **三道门禁重跑全绿**：`check_netease_api.py` → 4 项判定全过（72 个 forge import 零缺失；自 `9833b19`
> 起 67 个改动源文件涉及 49 个 forge 类，39 个做了成员差集、10 个同版本构件跳过，47.4.0-only 成员零命中）；
> `check_netease_link.py` → 出货包 **1690 条**原版成员引用（6.18.0 是 1670 条，多出的 20 条正是 `WorkerBrain`
> 与 `SilverBellEntity` 那批新类）、380 个被点名类、索引 516 个类、**0 条解析不到**、0 个类整体缺场；
> `deploy_netease.py --no-build --no-deploy` → 包内自检 **12 项全过**（当天稍后改成包内打版本戳，见下一段，现在是 16 项）。
>
> 产物（**已改：包内版本也打 `-netease`**）：`build/netease/apocalypse_zombies-6.19.0-netease.jar`
> （**41,435,600 B · 953 条目 · 385 个 class**，md5 `450a977ddfcf…`，包内 `mods.toml` 的 version =
> `6.19.0-netease`、manifest `Implementation-Version` 同值；无 `META-INF/jarjar/`；包内确认**没有**
> `RecipeProbe` 类 —— 工作树里那个探针类仍未跟踪）+ 并列安装的
> `geckolib-forge-1.20.1-4.8.4.jar`（443 条目 · md5 `69531785e71b…`）。
>
> **为什么改**：第一版按老办法发（`neteaseJar` 只把开发包改名，41,435,589 B · md5 `0f07b4d6d63c…`，
> 与 `build/libs/apocalypse_zombies-6.19.0.jar` 逐字节相同），结果**只有文件名**带 `-netease` ——
> 客户端模组列表、DEBUG 日志的 `Found valid mod file … versions {6.19.0}`、崩溃报告里都和 main 的包一模一样，
> 装错包或两家版本对不上都看不出来。现在 `mod_version` 在构建时就是 `<ver>-netease`
> （`processResources` 只有一个变量可 expand，`mods.toml` 与 manifest 都从它来），`neteaseJar` 在
> **执行期**硬拦没后缀的调用（`doFirst` 抛 `GradleException`，不用配置期抛，免得连带 `tasks`/其他构建报错）。
> 同源证明随之从「整包 md5 相同」改成更强的**逐条目 CRC 相同、只允许 `META-INF/mods.toml` 与
> `MANIFEST.MF` 两份版本戳不同**，manifest 再单独断言只有 `Implementation-Version` /
> `Implementation-Timestamp` 两个键变了 —— 包内自检因此 **12 → 16 项**，重跑后链接门禁仍是
> 1690 条引用 0 条未解析（385 个 class、条目数与 CRC 全同 ⇒ 字节码没变，只是版本戳变了）。
>
> **本轮仍未装机**，但要说清楚一件事：中途有一次**误跑** —— `python tools/deploy_netease.py --help` 被当默认参数
> 处理（脚本只认 `--no-build` / `--no-deploy` 两个字面量，未知参数一律忽略），于是走了完整部署路径，
> 6.19.0 确实被装进过网易实例的 `mods/`。已按原样回滚：6.18.0 挪回 `mods/`（md5 `561240b9baaf…` 与装机前一致）、
> 那份 6.19.0 副本删掉（产物还在 `build/netease/`），`geckolib` 三处字节完全相同故未动。
> **教训：会装机 / 会改共享状态的脚本，别拿 `--help` 或乱猜的参数去试探，先读 `main()` 怎么解析参数。**
> 验收照 §三读两条 DEBUG 日志（完全退出再启动，`latest.log` 是 INFO 级没有模组发现段），文件名换成
> `apocalypse_zombies-6.19.0-netease.jar`。
>
> **追加（自动补中文修复 + 重发，2026-12-29 晚）**：装机启动 3 次后查出**「模组本地自动翻译」在网易端整局失效** ——
> `AutoLangPatch.read()` 把「读不到补丁表」当成结果缓存住了。`Minecraft#installBootstrapResources()` 那一轮
> `mod_resources` 还没挂载，`getResource(apocalypse_zombies:auto_lang/entries.json)` 返回空（**文件确实在包里**，
> 146,040 B），而 `table = Collections.emptyMap()` 加上开头的 `if (table != null) return;`，让后面每一轮重载、
> 以及 `tickFallback()` 与 `ModConfigEvent` 两条兜底全部提前返回 —— 一次 miss 成了永久 miss。
> 修法两件事：miss 时**留 null**（下一轮 `Reloading ResourceManager: vanilla, mod_resources` 自然重试；
> 实测这一轮在 `Found 3 language providers` 之后约 16 s 到），并加 `openTable()` 从本模组 jar 直读
> `/data/<ns>/<path>` 兜底（只用 JDK 的类加载器，不新增 forge/原版 API 面）；**真解析异常仍然缓存**，
> 坏表没必要每轮重解。
> 重发产物 `build/netease/apocalypse_zombies-6.19.0-netease.jar`：**41,435,950 B · 953 条目 · 385 个 class ·
> md5 `e3b7c851156b…`**（取代 `450a977ddfcf…` 那份；`geckolib` 仍 `69531785e71b…`）。三道门禁对新包重跑：
> api 4/4、link **1690 条 0 条未解析**（新引用的两个 `ResourceLocation` 访问器 reobf 成 `m_135827_` /
> `m_135815_`，平台侧都在，所以条数不涨）、包内自检 16/16，包内版本仍是 `6.19.0-netease`。
> 验收看 DEBUG 里出现 `[自动补中文] 补丁表载入：N 条（指纹 …）`，不再是「补丁表缺失」。
>
> **同一轮 A/B 当时把崩溃归因改成「扳机在我们 jar 里」——这一条到 12-30 又作废了**：把 12-24 / 12-29 / 12-30
> 全部 26 次进世界的会话合起来打分（`F:\mcmod\packages\netease-join-check\check.py`），**同一个
> `az-6.15.0-netease.jar` 既在 20:58 死过（0.16 s）、又在 21:06（43.7 s）和 12:20（350.9 s）活过**，
> 活/死唯一 26/26 对齐的观测是「进世界后启动器有没有回 socket 消息（cmd 8 = 皮肤应答）」，与 jar 内容无关
> ⇒ 那次「挪走我们的 jar 就能进世界」只是那一次启动器状态好；扳机在 MCStudio 自己的账号 API / SDK
> （每次登录后约 1 s 报 `ApiActivate failed` + `ApiActivate retry …, result:False`，每次启动报
> `StudioEnvSdkHelper init error! code: 201` + `Support Component cache failed`）。版本二分没有意义。
> 死亡仍然由 JVM 外部下手（无 FML 报告 / 无栈 / 无 `hs_err_pid*` / 无 WER，MCStudio 存活）。
> **另记一条构建坑**：`:jar` 会两次报 `Could not add file '…silver_bell.animation.json' to ZIP`，
> 那文件 895,105 B 完好可读 —— 是 `processResources` 刚拷完时的瞬时文件锁，重试即可；但**失败的 `:jar`
> 会删掉 `build/libs/<ver>.jar`**，随后 `neteaseJar` 就没有同源比对基准了，别只看退出码。
> **这笔修法已 forward-port 到主线**：main 的 `6.19.1` 带同一笔修复，两边 `AutoLangPatch.java` 除 ResourceLocation
> 写法外逐字节相同（主线用 `fromNamespaceAndPath`，网易线保持两参构造器 —— 运行时没有 1.19.3 的便捷静态，见 `util/RLs`）。

- **网易产物**：`build/netease/apocalypse_zombies-1.1.46-netease.jar`（2,072,194 B · 259 条目），由 `neteaseJar`
  （Copy 改名，**不重新打包**）产出 ⇒ 与 `build/libs/apocalypse_zombies-1.1.46.jar` **逐字节相同**
  （条目名集合相同、逐条目 CRC 全同 —— 脚本里是硬断言）。
  **md5 认了会踩坑，根因已定位**：`jar` 任务的 manifest 写了
  `'Implementation-Timestamp': new Date().format(...)`，这是**非确定性输入** ⇒ `jar` **永不 UP-TO-DATE**、
  每次构建重跑、md5 每次都变（实测三例：`3f301c03…`（09-30 装机首版）/ `c63cdadc…` / `119640c4…`）。
  核验认「条目数 + 逐条目 CRC」，别认 md5（与下面依赖包同一条道理）。
  内容：尸潮领主**第 3 阶段轮转死锁修复**（干等上限 → `onStarved()` 换槽兜底、`onEnd(finished)` 带参、
  亡语只清负面）+ 末尾追加 **4 招**（`CAGE_SLAM` / `PLAGUE_MIST` / `SOUL_DRAIN` / `HORDE_SCREECH`，动画 8 → 12 段）。
- **打包三件套（四份文件）**：`./gradlew jar neteaseJar neteaseLibs cleanJar --offline`（17 秒出齐）。
  第一、三个并列装进客户端 `mods/`；第四个是**上架候选**（见未决 #3）。

  | 产物 | 大小 | 条目 | 用途 |
  |---|---|---|---|
  | `build/netease/apocalypse_zombies-1.1.46-netease.jar` | 2,072,194 B | 259 | **网易客户端装这份**（`-netease` 后缀，一眼区分于开发包） |
  | `build/libs/apocalypse_zombies-1.1.46.jar` | 2,072,194 B | 259 | 开发/自用包（含借用 TaCZ 音效 / 转录动画；与上一行同一份字节） |
  | `build/netease/geckolib-forge-1.20.1-4.8.4.jar` | 1,038,208 B | 443 | 并列安装的依赖（= 平台「前置组件」） |
  | `build/libs/apocalypse_zombies-1.1.46-clean.jar` | 1,408,521 B | 234 | **上架候选**：剥掉 25 条 TaCZ 派生条目，动画退回手工原创版 |

- **本地包 ≠ CI 发布件（别当同一份比对）**：包内 `META-INF/NOTICE.md` 与仓库根 `NOTICE.md`
  **逐字节一致**（md5 `8afdb6b5346aac68a75defef465044d3`，含 GeckoLib 署名）—— 这条署名只存在于工作区那份
  `NOTICE.md`（未提交），所以本地打出来的包带上它，CI 从已提交源码出的发布件没有它。
  这也正是「网易线只在工作区」的可见后果。（该状态 2026-11-14 起已解除，见本节末尾）
- **API 面核验（本次改动的 5 个类逐个查 import）**：全是 1.20.1 原生 `net.minecraft.*` + `software.bernie.geckolib.*`，
  **零 Forge API** ⇒ 开发机 47.4.23 编译出来的包，在平台 47.3.0 上**无 API 面风险**（同一 MC 版本、同一 GeckoLib 4.8.4）。
  这是「换版本要不要重新适配」的判据：只看改动类是否引入 Forge API，不引入就不需要。
- **依赖导出**：`./gradlew neteaseLibs --offline` → `build/netease/geckolib-forge-1.20.1-4.8.4.jar`。
  **必须带 `--offline`**：联网解析会挂在上游 CDN 的 443 上（实测 4 分钟零进展、`build/netease/` 一直不落盘），
  缓存命中时 23 秒完成。`tools/deploy_netease.py` 已改成默认 `--offline` + 失败才退回联网。
- **依赖包同样不能认 md5**：本次导出 `69531785e71b8ac219634657781b169b`，平台侧现存那份 `1b8bd851bc57e2b87e285b98a7d92c76`；
  实测两者 **443 个条目逐字节相同**，唯一差异是 manifest 的 `Implementation-Timestamp`
  （`2026-06-20T21:06:28+1000` vs `2026-06-20T21:07:15+1000`）⇒ **上游同一个版本号下存在两种构建**。
  核验认「条目数 + Implementation-Timestamp + modId/版本」（脚本已打印这三项），别把 md5 写进长期文档。
- **平台会复位 `mods/`（手工丢包只有一次寿命）**：`game\.minecraft\mods\` 由平台按组件装配。
  启动器删测试记录（`ComponentManager.DeleteComponetInfo → TestHistoryManager.DeleteAllJavaGame`）会连坐复位该目录 ——
  2026-09-30 **17:37:39 删记录 → 17:41 手工丢进去的模组包被清掉**，只剩注册成组件的 geckolib。
  ⇒ 想让它长期在场，必须把模组也做成组件（`work.mcscfg` 的 `PreComponentIds`），不能只靠手工 copy。
- **已装入 1.1.46（2026-09-30 18:26，`python tools/deploy_netease.py`，15 项判定全过）**：客户端 `mods/` 现在是
  `apocalypse_zombies-1.1.46-netease.jar`（md5 `119640c46d74…`）+ `geckolib-forge-1.20.1-4.8.4.jar`（md5 `69531785…`），
  与本地构建产物**逐字节相同**。旧包挪到 **mods/ 同级** 的 `mods_backup/`（保 3 份，**不进 mods/**
  —— Forge 递归扫描会加载重复模组）。
- **验收必须读 DEBUG 级日志（本线踩过这个坑）**：`logs\latest.log` 是 **INFO 级**，**永远不会**出现模组发现段 ——
  只按它判断会得出「模组没加载」的错误结论。证据在 **DEBUG 级**的 `logs\debug-N.log.gz`。
  通过判据两条：`Found valid mod file apocalypse_zombies-<版本>.jar` + `Found 0 mod requirements missing (0 mandatory, 0 optional)`。
- **加载链路已实证通过（1.1.42，2026-09-30 10:34 会话，`debug-2.log.gz`）**：`Found valid mod file
  apocalypse_zombies-1.1.42-netease.jar` 与 `geckolib-forge-1.20.1-4.8.4.jar` 同在、`Found 0 mod requirements missing`，
  跑在 `forge-1.20.1-47.3.0-universal.jar` + `client-1.20.1-20230612.114412-srg.jar` 上 ⇒ 网易侧加载链路**通**。
  1.1.46 是同一链路的新包，待现场按上面两条判据复验。
- **`-netease` 后缀：文件名之外，6.19.0 起连包内版本一起打**：`build.gradle` 的 `neteaseJar`（Copy）
  把 reobf 后的交付包拷成 `apocalypse_zombies-<ver>-netease.jar` 落 `build/netease/`，与依赖包同位，脚本装的就是这一份。
  **刻意不写 `build/libs`**：Copy 会把整个目录声明成输出，与 `jar` 任务的输出目录重叠会被 Gradle 拒绝。
  后缀要在**构建时**给（`-Pmod_version=<ver>-netease`），不是事后改包：包内 `mods.toml` 的 version 与 manifest 的
  `Implementation-Version` 都来自同一个 `mod_version`，事后改名会让模组列表与 DEBUG 日志把它报成 main 的那个版本。
  `neteaseJar` 的 `doFirst` 会拒绝没后缀的调用；`tools/deploy_netease.py` 已经改成两轮构建（第一轮出开发包、第二轮出网易包）。
  将来要做差异化构建（例如网易版剥掉借用资源）就在该任务的 `from` 里加过滤。
- **客户端本身可用（排除环境问题）**：18:14:30 那次会话（当时 `mods/` 里没有我们的包）走到
  `Setting user: 七零喵团队` → 18:15:45「加入了游戏」，正常进世界。
- ~~本页与 `tools/deploy_netease.py`、`build.gradle` 的网易改动**只在工作区**：不提交、不推送。~~
  **2026-11-14 起该临时状态解除**：网易线维护在 `feat/netease-java-adapt` 分支（rebase 跟进 main，不进 main）。

---

## 一、目标平台的事实（2026-09-30 实测，非推测）

| 项 | 值 | 取证位置 |
|---|---|---|
| 客户端 | `F:\MCStudioDownload\game\.minecraft` | MCStudio 下载目录 |
| Minecraft | `1.20.1` | 启动日志 `--fml.mcVersion, 1.20.1` |
| Forge | **`47.3.0`**（开发机实例是 47.4.23） | 启动日志 `--fml.forgeVersion, 47.3.0` |
| JDK | 17（Adoptium 17.0.2） | 启动日志 |
| ModLauncher | `10.1.0+0+MinecraftChina_10.1.40fc820b`（**魔改版**） | 启动日志 |
| 官方组件 | `mods/4673366195655796690@3@0.jar` = `netease_official-studio-1.20.jar` | 包内 `META-INF/mods.toml`：`modId=netease_official`、`loaderVersion="[47,)"`、`minecraft [1.20.1,1.21)` |
| 官方 API 包名 | `com.netease.mc.mod`（`NeteaseOfficialMod` / `Config` / `filter` 聊天过滤 / `authlib` / `departmod`） | 官方 jar 条目 |
| Java 工程分类 | `F:\MCStudioDownload\work\<账号>\Java\{AddOn,GamePlay,Map,Mod}` | MCStudio 工作区 |
| 工程配置 | `work\<账号>\Java\Mod\<uuid>\work.mcscfg`（`Language:1` / `Versions:["1.20"]` / **`PreComponentIds`** / **`IsPreCom`**） | 组件目录 |

> `mods.toml` 里的 `forge [47,)` / `minecraft [1.20.1,1.21)` 两条依赖本来就满足中国版运行时。
> `PreComponentIds` / `IsPreCom` 说明平台原生就有「前置组件」概念 —— 这正是并列安装依赖的官方形态。

## 二、唯一的硬阻断：GeckoLib 是 mandatory 依赖

中国版客户端的 `mods/` 由平台分发（官方组件 + 你的组件），**没有 GeckoLib，玩家也无法自行安装第三方库**。
于是加载期被 ModSorter 拒绝（`F:\MCStudioDownload\game\.minecraft\logs\latest.log` 原文）：

```text
[main/ERROR] [net.minecraftforge.fml.loading.ModSorter/LOADING]: Missing or unsupported mandatory dependencies:
	Mod ID: 'geckolib', Requested by: 'apocalypse_zombies', Expected range: '[4.8.4,)', Actual version: '[MISSING]'
```

来源是 `src/main/resources/META-INF/mods.toml` 里这段（**保留**：并列安装的依赖正是用来满足它）：

```toml
[[dependencies.apocalypse_zombies]]
    modId="geckolib"
    mandatory=true
    versionRange="[4.8.4,)"
    ordering="AFTER"
    side="BOTH"
```

## 三、处置：并列安装 GeckoLib（`neteaseLibs`）

两种做法都真机跑过（同一台机器、同一天、同一个客户端）：

| 做法 | 结果 | 日志证据 |
|---|---|---|
| ✗ 打进 `META-INF/jarjar/`（jar-in-jar） | **客户端静默退出**，界面弹 `启动失败，请稍后重试` | 加载器已认出 `Found valid mod file geckolib-forge-1.20.1-4.8.4.jar`，死点在 `oshi.util.FileUtil`，无异常栈 |
| ✓ `mods/` 里并列一个顶层 `geckolib-forge-1.20.1-4.8.4.jar` | **正常加载并进入游戏游玩** | `Setting user`、`apocalypse_zombies-common.toml` 被 `modloading-worker-0` 加载、游戏内出现本模组的死亡提示 |

并且顶层 jar 在场时，Forge 的 `JarSelector` 会**优先用顶层那个**，连包里残留的内嵌副本都不碰：

```text
[WARN] [net.minecraftforge.jarjar.selection.JarSelector/]: Attempted to select a dependency jar for
       JarJar which was passed in as source: geckolib. Using Mod File: ...\mods\geckolib-forge-1.20.1-4.8.4.jar
```

### 构建

```bash
./gradlew jar neteaseLibs
# → build/libs/apocalypse_zombies-<ver>.jar              本模组（默认 jar，reobfJar 产出）
# → build/netease/geckolib-forge-1.20.1-<glver>.jar      依赖（生产版，原文件名）
```

`neteaseLibs` 刻意输出到 `build/netease/` 而不是 `build/libs/`：与 `reobfJar` 共用输出目录会触发
Gradle 的隐式依赖校验而构建失败。文件名保持 `geckolib-forge-1.20.1-<ver>.jar` 原样 ——
顶层 jar 的识别与 `JarSelector` 的选源都依赖它。

### 部署到网易客户端

```bash
python tools/deploy_netease.py            # 两轮构建 + 包内自检(16 项) + 装入网易 mods/
python tools/deploy_netease.py --no-build # 复用已有产物，只做出货与部署
```

脚本做三件事（判据是退出码，与 `tools/` 其余门禁一致）：

1. **包内自检**：硬断言**本模组 jar 内不含 `META-INF/jarjar/`**（含了就会静默退出）；`mods.toml`
   仍是 `modId=apocalypse_zombies` + `geckolib` 且 `mandatory=true`；依赖 jar 的 modId/版本自洽、
   抽样含 SRG 符号（证明是线上生产版而非开发编译版）、自带 `LICENSE`。
2. **装载**：`mods/` 里旧的 `apocalypse_zombies-*` / `geckolib-*` 一律挪到 mods/ **同级**的 `mods_backup/`
   （保最新 3 份；在 `mods/` 外面，Forge 不扫），拷入两个新包并逐字节复核 md5，最后断言"恰好一个模组 + 一个依赖"。
   > 游戏没退出时 jar 被进程持久持有（禁删/改名），脚本会**拒绝继续**而不是留下新旧两份同 modId 的包。
3. **验收指引**：打印客户端日志路径与通过标准。

平台侧（MCStudio）等价做法：把 GeckoLib jar **也作为一个组件导入**，与模组组件一起选中 ——
对应 `work.mcscfg` 的「前置组件」。手工丢进 `mods/` 也能跑（实测可行），但走组件流程更贴近发布形态；
而且**平台删测试记录/重新装配时会把手工信手丢进去的包清掉**（见〇节 17:41 那次复位），所以手工丢包只够当场跑一次。

## 四、许可边界（分发 GeckoLib 之后的 NOTICE 义务）

- GeckoLib 4.8.4 是 **MIT**：随包分发**合法**，前提是附许可与版权声明。
  导出的依赖 jar 顶层自带 `LICENSE`（`deploy_netease.py` 会断言这一点），`NOTICE.md` 里也单独记一笔。
- 本模组 jar 目前是**开发包**（含 TaCZ 转录动画这一项借用，CC BY-NC-ND；音效自 1.1.93 起为自备录音）。
  **要上架网易平台必须改用 clean 基线**（见下节待办）。

## 五、未决事项 / 后续轨道

| # | 事项 | 说明 |
|---|---|---|
| 1 | 网易审核是否允许「前置组件」携带第三方库 | 本地无网易 Java 版审核规范文档（开发者平台需登录）。若不允许，转轨道 2 |
| 2 | **去 GeckoLib**（备用轨道） | 把 `geo/*.geo.json`（本身已是 Bedrock 几何格式 `format_version 1.12.0`）烘焙成原版 `ModelPart` 层级 + 自写关键帧驱动，替代 7 个 `*GeoModel` / 8 个渲染器 / 第一人称姿态层 |
| 3 | 网易版 clean 产物 | 出货改用 clean 基线（剥离 TaCZ 音效与转录动画），供上架 |
| 4 | 逐子系统真机验证 | 进化 6 阶 / 尸潮 4 波 / 7 种月相 / 6 只特殊怪 / 5 把枪。**已验证到「模组能加载并跑起玩法」这一步**，逐项验收仍未做；1.1.46 的第 3 阶段修复 + 4 新招也在待验收之列（见〇节） |
| 5 | **把模组做成平台组件**（而不是手工丢 `mods/`） | 手工丢包会被平台复位 `mods/` 时清掉（〇节 17:41 实证）；组件化后由 `PreComponentIds` 装配，才是可重复的发布形态 |
| 6 | 依赖包锁指纹 | 上游 4.8.4 有两个构建（〇节）⇒ 若要求可复现，给 `neteaseBundledLibs` 加 Gradle 依赖校验元数据，或把 dep jar 冻结进工作区 |

## 六、启动失败排查（含一次误判的复盘）

**现象**：MCStudio 启动 Java 版 1.20 后弹 `启动失败，请稍后重试`，游戏进程静默消失。

**判"静默死"而不是崩溃的方法**（这部分仍然有效）：日志无异常栈、`crash-reports/` 无新文件、
`hs_err_pid*.log` 不存在、Windows 应用程序日志在同一时间窗内没有 `Application Error` / WER 事件
⇒ 进程是被 `exit()`/外部终止的，不是 JVM 崩溃。

**定位过程（二分）**

| 步骤 | 结果 |
|---|---|
| 全部 mods 只剩官方组件 | ✅ 正常进游戏 |
| 单独放 `geckolib-forge-1.20.1-4.8.4.jar`（普通顶层 jar） | ✅ 正常进游戏 |
| 放内嵌了 GeckoLib 的 `-netease.jar` | ❌ 静默退出 |
| 内嵌包 + 顶层 GeckoLib 同时在场 | ✅ 正常（`JarSelector` 用了顶层那个，没碰内嵌副本） |

⇒ 根因是 **jar-in-jar 本身**，与 GeckoLib、与本模组代码都无关。

**⚠ 一次误判的复盘**：中途做过"把 jar 从 MCStudio 组件目录 + 游戏 mods 目录都移走"的对照实验，
结果是"仍然失败"，于是**错误地**得出了"与包无关、是启动器环境问题"的结论。
实际情况是：把 jar 从**组件目录**移走会让启动器在装配阶段就失败（与游戏加载是两回事）。
教训：对照实验**一次只动一个变量**，且要确认被移走的对象属于哪一环（装配 vs 加载）。

**另外并存但非本次根因的干扰项**（若将来遇到"什么都对却起不来"可回来查）：
启动器会话日志 `%LOCALAPPDATA%\Netease\MCStudio\log\<日期>\<时间戳>.log` 里的
`Support Component cache failed for unknown reason`、`StudioEnvSdkHelper init error! code: 201 initialize download error`；
以及事件日志里的 `NVIDIA OpenGL driver failed DxPresent (createDevice)`。

### 追加：「模组本地自动翻译」在 1.20.1 上其实一直没生效（2026-12-29 查明）

**现象**：网易端实测 DEBUG 日志停在 `[自动补中文] 当前语言表不可写，跳过本轮`，一屏英文。
`AutoLangPatch` 从 v6.12.0 起就是「拿 `Language.getInstance().getLanguageData()` 直接
`putIfAbsent`」——**这条路在 1.20.1 上根本写不进去，dev 与网易端都一样**，不是网易的差异：

| 字节码事实（`javap -p -c` 实测） | 结论 |
|---|---|
| 网易 `forge-1.20.1-47.3.0-client.jar` 的 `ClientLanguage#m_264420_`（load）末尾是 `158: new ClientLanguage` + `163: ImmutableMap.copyOf` | 活的语言表是 guava 不可变表 |
| 未打补丁的 `client-1.20.1-…-srg.jar` 同一方法 **偏移量完全相同**（158/163） | 这是 **1.20.1 原版行为**，不是网易改的 |
| `ClientLanguage#getLanguageData()` = `getfield f_118910_; areturn` | Forge 那个「取活表」的入口返回的就是这张不可变表 |
| `Language#getLanguageData()`（基类）= `ImmutableMap.of()`；兜底实例 `Language$1` 覆写返回自己那个 `HashMap` | 引导期兜底实例反而可写，但它随后会被真实例换掉，写进去等于白写 |

顺带还有一个把一次失败放大成整局失败的 bug：`written = live` 记在**尝试写之前**，于是
`tickFallback()` 之后每 tick 都比对同一个表并提前返回，连「下一次重载换实例再试」的机会都没了。

**改法**（`client/AutoLangPatch`）：写之前先做一次无害探针写（`putIfAbsent` + `remove`），
不可写就把 `ClientLanguage` 内部那张表换成 `HashMap` 副本 —— **只换内部表、不换实例**，
`instanceof`、Forge 与别的模组的读取都不受影响。字段是**按「类型是 `Map` 的非静态字段」认的**，
不写死名字：开发环境是官方映射、出货包是 SRG `f_118910_`，写死哪个都会在另一侧失效；
`ClientLanguage` 只有那一个 Map 字段，同一层里出现第二个就认不准、直接罢手。
`written` 改到拿到可写表之后才记，换表失败的实例记进 `unfixable`，每实例只试一次、只喊一次。

**为什么这样写是安全的**（本机 `jdk-17` 17.0.12+8-LTS-286 —— 与网易客户端同一个 JVM 构建 —— 实跑验证）：
`private final` 的**实例**字段在 `setAccessible(true)` 后反射写入不抛异常，`getLanguageData()` 与
`getOrDefault` 两条读路径都看到新表，且改写之后 500 万次热循环读仍然全部命中新值
（HotSpot 默认不把非静态 final 当常量折叠，`TrustFinalNonStaticFields` 默认关闭）；
旧那张不可变表本身不动，别处若缓存过它只是看不到新增词条，不会读到坏数据。

**门禁与状态**：api 4/4 · link **0 条未解析 / 1690 条** · deploy **16/16**（本改动没碰任何
forge/原版 API 面，只用 `java.lang.reflect`）。已装进网易测试实例（`mods/apocalypse_zombies-6.19.0-netease.jar`，
41,437,134 B，md5 `c355aca7b194…`），**真机验收已做**（12-30 22:09 那次进世界后活了 205 秒）：DEBUG 里三行齐全 ——
`[自动补中文] 补丁表载入：2257 条（指纹 cd7108676c4356e9）` →
`[自动补中文] 语言表是不可变副本（7378 条），已换成可写副本` →
`[自动补中文] 语言 zh_cn：表内 2257 条，本次补 2231 条（模组自带中文优先）`。
main 线同一个文件带同样的 bug（该功能在 dev 上同样是空转），已随 **6.19.1** forward-port 并发版。

## 七、相关文件

| 文件 | 关系 |
|---|---|
| `build.gradle` | `neteaseBundledLibs` 配置 + `neteaseLibs` 任务（文件末尾），含"为什么不能内嵌"的实证注释 |
| `tools/deploy_netease.py` | 网易出货脚本：两轮构建（网易包 `-Pmod_version=<ver>-netease`）+ 16 项包内自检 + 并列安装两个 jar |
| `tools/check_netease_api.py` | **Forge API 面**门禁：72 个 forge import 逐个查平台 jar + 改动文件的成员差集（47.4.0 编译 → 47.3.0 运行） |
| `tools/check_netease_link.py` | **原版字节码链接面**门禁：出货 jar 的每条 `net/minecraft` 引用按 SRG 名 + 描述符在平台 jar 集合里按继承链解析；平台 classpath **把 `forge-*-client.jar`（打过补丁的原版类）排在未打补丁的 srg jar 前** |
| `src/main/resources/META-INF/mods.toml` | geckolib 依赖声明（**不要删**） |
| `NOTICE.md` | 产物许可表、GeckoLib 随包分发说明 |
| `readme.md` | 构建命令与产物表 |

