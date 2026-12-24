# 猫耳娘配方表（自动同步）

> 由 `py tools/cat_girl_recipes_sync.py` 生成，**不要手改**。
> 数据源：原版 client.jar + 游戏实例 `mods/` 全部 jar + 本模组开发目录。

- 配方总数：**4830**
- 内容指纹：`2377f61779885fcf`（表变了它一定变；`--check` 靠它判「是否需要重新同步」）
- 游戏版本：1.20.1

## 按来源

| 来源 | 配方数 |
|---|---|
| `[农夫乐事] FarmersDelight-1.20.1-1.3.4.jar` | 165 |
| `[农夫暇事] farmersrespite-1.20.1-2.1.2.jar` | 17 |
| `[我们走过的生物群系] Oh-The-Biomes-Weve-Gone-Forge-1.8.2.jar` | 640 |
| `[拆解台] uncrafting_table-1.20.1-forge-1.1.0.jar` | 1 |
| `[捆扎方块] stackedblocks-25.02.13-1.20-forge.jar` | 102 |
| `[捆扎方块：农夫乐事] stackedblocksfarmersdelight-25.02.13-1.20-forge.jar` | 104 |
| `[斋月乐事] RamadanDelight-1.20.1-1.7.jar` | 70 |
| `[未至之地] RegionsUnexploredForge-0.5.6+1.20.1.jar` | 638 |
| `[永恒枪械工坊：零] tacz-1.20.1-1.1.8-hotfix2.jar` | 10 |
| `[潘马斯农场2] pamhc2crops-1.20-1.0.3.jar` | 177 |
| `[潘马斯农场2] pamhc2foodcore-1.20.4-1.0.5.jar` | 199 |
| `[潘马斯农场2] pamhc2foodextended-1.20.4-1.0.1.jar` | 887 |
| `[潘马斯农场2] pamhc2trees-1.20-1.0.2.jar` | 77 |
| `[精妙核心] sophisticatedcore-1.20.1-1.5.47.2523.jar` | 1 |
| `[精妙背包] sophisticatedbackpacks-1.20.1-3.26.26.2283.jar` | 47 |
| `[肉多多] dropthemeat-1.7.1.jar` | 79 |
| `[超多生物群系] BiomesOPlenty-forge-1.20.1-19.0.0.96.jar` | 269 |
| `apocalypse_zombies (dev)` | 33 |
| `crafting-dead-core-1.20.1-1.9.5-kotlin.279-all.jar` | 67 |
| `crafting-dead-survival-1.20.1-kotlin.jar` | 17 |
| `minecraft (client.jar)` | 934 |
| `superbwarfare-0.8.9.2-mc1.20.1-65d985a64-all.jar` | 296 |

## 按命名空间（前 30）

| 命名空间 | 配方数 |
|---|---|
| `minecraft` | 989 |
| `pamhc2foodextended` | 887 |
| `regions_unexplored` | 638 |
| `biomeswevegone` | 605 |
| `superbwarfare` | 296 |
| `biomesoplenty` | 269 |
| `pamhc2foodcore` | 181 |
| `pamhc2crops` | 177 |
| `farmersdelight` | 165 |
| `stackedblocksfarmersdelight` | 104 |
| `stackedblocks` | 102 |
| `dropthemeat` | 79 |
| `pamhc2trees` | 77 |
| `ramadandelight` | 70 |
| `craftingdead` | 68 |
| `sophisticatedbackpacks` | 47 |
| `apocalypse_zombies` | 33 |
| `farmersrespite` | 16 |
| `craftingdeadsurvival` | 15 |
| `tacz` | 10 |
| `sophisticatedcore` | 1 |
| `uncrafting_table` | 1 |

## 按配方类型

| 类型 | 数量 |
|---|---|
| `minecraft:crafting_shaped` | 2312 |
| `minecraft:crafting_shapeless` | 2099 |
| `minecraft:smelting` | 191 |
| `minecraft:smoking` | 96 |
| `minecraft:campfire_cooking` | 93 |
| `minecraft:blasting` | 39 |

## 剔掉的条目（她做不了，所以不进表）

| 原因 | 条数 |
|---|---|
| 要机器方块（切菜板 / 石切台 / 锅 / 研究台 / 灌注机…） | 1479 |
| 配方条件在当前实例不成立（`mod_loaded` 未安装） | 47 |
| 材料 / 产物引用未安装模组的物品 | 0 |
| 材料是生存拿不到的技术方块（屏障 / 基岩…） | 0 |
| 产物不固定（修复 / 染色 / 复制那类特殊配方） | 0 |
| 材料解析不出来 | 0 |

被剔的机器配方类型（前 12）：`farmersdelight:cutting`×569, `minecraft:stonecutting`×395, `superbwarfare:researching`×104, `minecraft:smithing_transform`×56, `farmersdelight:cooking`×48, `superbwarfare:vehicle_assembling`×44, `create:filling`×32, `create:emptying`×31, `farmersrespite:kettle_pouring`×31, `farmersrespite:brewing`×30, `sophisticatedcore:upgrade_next_tier`×22, `minecraft:smithing_trim`×16

