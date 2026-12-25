# 其它模组自动补中文 —— 覆盖率与漏网清单

> 由 `python tools/mod_lang_translate.py --write` 生成；词表在 `art/lang/glossary.json`。
> 规矩：词表没覆盖到的词一律不产出（宁可显示英文，也不编中文）。

| 命名空间 | 来自 jar | 面向玩家缺口 | 补上 | 覆盖率 |
| --- | --- | --- | --- | --- |
| `pamhc2foodextended` | [潘马斯农场2] pamhc2foodextended-1.20.4-1.0.1.jar | 872 | 676 | 78% |
| `pamhc2crops` | [潘马斯农场2] pamhc2crops-1.20-1.0.3.jar | 320 | 320 | 100% |
| `nonexistentplus` | _1.20.1_Nonexistent_5.1.4.jar | 315 | 244 | 77% |
| `regions_unexplored` | [未至之地] RegionsUnexploredForge-0.5.6+1.20.1.jar | 302 | 282 | 93% |
| `craftingdeaddecoration` | crafting-dead-decoration-1.20.1-kotlin.jar | 223 | 177 | 79% |
| `pamhc2foodcore` | [潘马斯农场2] pamhc2foodcore-1.20.4-1.0.5.jar | 182 | 177 | 97% |
| `pamhc2trees` | [潘马斯农场2] pamhc2trees-1.20-1.0.2.jar | 158 | 158 | 100% |
| `farmersrespite` | [农夫暇事] farmersrespite-1.20.1-2.1.2.jar | 81 | 78 | 96% |
| `farmersdelight` | FarmersDelight-1.20.1-1.3.4.jar | 50 | 50 | 100% |
| `craftingdeadsurvival` | crafting-dead-survival-1.20.1-kotlin.jar | 39 | 39 | 100% |
| `geckolib` | geckolib-forge-1.20.1-4.8.4.jar | 30 | 26 | 87% |
| `dropthemeat` | [肉多多] dropthemeat-1.7.1.jar | 20 | 20 | 100% |
| `biomesoplenty` | [超多生物群系] BiomesOPlenty-forge-1.20.1-19.0.0.96.jar | 3 | 3 | 100% |
| `craftingdead` | crafting-dead-core-1.20.1-1.9.5-kotlin.279-all.jar | 3 | 3 | 100% |
| `sophisticatedbackpacks` | sophisticatedbackpacks-1.20.1-3.26.27.2293.jar | 3 | 1 | 33% |
| `trashcompactor` | trashcompactor-1.20.1-1.0.2.jar | 2 | 2 | 100% |
| `sophisticatedcore` | sophisticatedcore-1.20.1-1.5.50.2543.jar | 1 | 1 | 100% |

## 没被认出的英文词（扩词表的靶子，按出现次数）

b:5, c:5, d:5, x:4, sleeping:2, gardening:2, jack:2, dragon's:2, ease:2, dip:2, tofabbit:2, tofacon:2, tofeak:2, toficken:2, tofish:2, tofutton:2, ground:2, blackwood:2, mauve:2, abandoned:1, campfire:1, meds:1, sewer:1, call:1, flamethrower:1, laptop:1, bad:1, entity:1, examples:1, piece:1, consuming:1, bloodthirst:1, berserk's:1, faster:1, gifts:1, am:1, lord:1, leaving:1, body:1, entering:1, lightning:1, manipulating:1, everything:1, overlord:1, peace:1, spiritualistic:1, done:1, infinity:1, temperance:1, strengthblessed:1, bloodthirsty:1, prisoner:1, nightkiller:1, omnivorous:1, dance:1, thunderer:1, weapons:1, n:1, mixing:1, p:1, trail:1, con:1, cob:1, delighted:1, deviled:1, dhal:1, dimsum:1, earl:1, edible:1, eggnog:1, parm:1, eggroll:1, benedict:1, expresso:1, etonmess:1, fairy:1, fiesta:1, firm:1, fingers:1, five:1, footlong:1, fortune:1, french:1, frosted:1, fruitcake:1, futomaki:1, garamasala:1, general:1, tso's:1, gherkin:1, grandma's:1, skewers:1, grits:1, groiled:1, guacamole:1, guiso:1, gyudon:1, haggis:1, pinapple:1, hazenut:1, hearty:1, hoisin:1, holiday:1, homestyle:1, honeycomb:1, sanwhich:1, hotdish:1, hummus:1, hush:1, puppies:1, imagawayaki:1, imitation:1, jalapeno:1, jambalaya:1, kimchi:1, kohl:1, und:1, korean:1, kungpao:1, kebab:1, lamington:1, shortbread:1, lemonaide:1, drizzle:1, liver:1, loaded:1, lox:1, chutney:1, manjuu:1, marzipan:1, meaty:1, meesua:1, bombe:1, roulade:1, merveilleux:1, mettbrotchen:1, mince:1, paste:1, mocha:1, mozzerella:1, museli:1, risotto:1, musubi:1, naan:1, neopolitan:1, topped:1, raison:1, creole:1, omurice:1, onigiri:1, rings:1, oyster:1, pam:1, bits:1, tikka:1, masala:1, paradise:1, gardenia:1, pavlova:1, pemmican:1

_因整句文案（含虚词/动词）主动放弃的条目，词频如下：_

the:48, of:19, a:13, in:6, not:4, to:3, without:2, <过长 7>:2, i:2, as:2, was:2, eaten:2, by:2, <过长 8>:1, wasn't:1, careful:1, while:1, away:1, due:1, careless:1, gave:1, all:1, than:1, like:1, may:1, be:1, you:1, no:1, more:1, need:1, now:1, i've:1, seen:1, what:1, have:1, fly:1, chop:1, down:1, specimens:1, every:1, from:1, got:1, explored:1, this:1, bleeds:1, overgrown:1

## 未补上的键（每群前 40 条）

### pamhc2foodextended（196 条）
- `item.pamhc2foodextended.breadedporkchopitem` — Breaded Pork Chop
- `item.pamhc2foodextended.broccolindipitem` — Broccoli and Dip
- `item.pamhc2foodextended.chikorollitem` — Chikoroll
- `item.pamhc2foodextended.chipsanddipitem` — Chips and Dip
- `item.pamhc2foodextended.coffeeconlecheitem` — Coffee con Leche
- `item.pamhc2foodextended.cookedtofabbititem` — Cooked Tofabbit
- `item.pamhc2foodextended.cookedtofaconitem` — Cooked Tofacon
- `item.pamhc2foodextended.cookedtofeakitem` — Cooked Tofeak
- `item.pamhc2foodextended.cookedtofickenitem` — Cooked Toficken
- `item.pamhc2foodextended.cookedtofishitem` — Cooked Tofish
- `item.pamhc2foodextended.cookedtofuttonitem` — Cooked Tofutton
- `item.pamhc2foodextended.cornonthecobitem` — Corn on the Cob
- `item.pamhc2foodextended.creamofavocadosoupitem` — Cream of Avocado Soup
- `item.pamhc2foodextended.creamofchickenitem` — Cream of Chicken
- `item.pamhc2foodextended.creamofmushroomitem` — Cream of Mushroom
- `item.pamhc2foodextended.damperitem` — Damper
- `item.pamhc2foodextended.delightedmealitem` — Delighted Meal
- `item.pamhc2foodextended.deviledeggitem` — Deviled Egg
- `item.pamhc2foodextended.dhalitem` — Dhal
- `item.pamhc2foodextended.dimsumitem` — Dimsum
- `item.pamhc2foodextended.earlgreyteaitem` — Earl Grey Tea
- `item.pamhc2foodextended.ediblerootitem` — Edible Root
- `item.pamhc2foodextended.eggnogitem` — Eggnog
- `item.pamhc2foodextended.eggplantparmitem` — Eggplant Parm
- `item.pamhc2foodextended.eggrollitem` — Eggroll
- `item.pamhc2foodextended.eggsbenedictitem` — Eggs Benedict
- `item.pamhc2foodextended.espressoitem` — Expresso
- `item.pamhc2foodextended.etonmessitem` — Etonmess
- `item.pamhc2foodextended.fairybreaditem` — Fairy Bread
- `item.pamhc2foodextended.fiestacornsaladitem` — Fiesta Corn Salad
- `item.pamhc2foodextended.firmtofuitem` — Firm Tofu
- `item.pamhc2foodextended.fishfingersandcustarditem` — Fish Fingers and Custard
- `item.pamhc2foodextended.fivespiceitem` — Five Spice
- `item.pamhc2foodextended.footlongitem` — Footlong
- `item.pamhc2foodextended.fortunecookieitem` — Fortune Cookie
- `item.pamhc2foodextended.frenchtoastitem` — French Toast
- `item.pamhc2foodextended.frosteddonutitem` — Frosted Donut
- `item.pamhc2foodextended.fruitcakeitem` — Fruitcake
- `item.pamhc2foodextended.futomakiitem` — Futomaki
- `item.pamhc2foodextended.garammasalaitem` — Garamasala

### nonexistentplus（71 条）
- `advancements.a_piece_of_nether_a_4.title` — A Piece of Nether
- `advancements.a_shard_of_the_deads_a_41.title` — A Shard of The Deads
- `advancements.all_consuming_bloodthirst_a_31.title` — All-Consuming Bloodthirst
- `advancements.berserks_path_a_35.title` — Berserk's Path
- `advancements.dragons_fury_a_38.title` — Dragon's Fury
- `advancements.ender_dragons_heritage_a_29.title` — Ender Dragon's Heritage
- `advancements.faster_than_a_quarry_a_16.title` — Faster Than A Quarry
- `advancements.gifts_of_god_a_15.title` — Gifts of God
- `advancements.i_am_the_fire_lord_a_33.title` — I Am The Fire Lord!
- `advancements.leaving_the_body_entering_astral_a_19.title` — Leaving the body, entering Astral
- `advancements.lighting_power_a_10.title` — Lightning Power
- `advancements.like_a_werewolf_a_25.title` — Like a Werewolf
- `advancements.magic_without_magic_wand_a_26.title` — Magic Without Magic Wand
- `advancements.manipulating_time_a_13.title` — Manipulating Time
- `advancements.may_the_force_be_with_you_a_24.title` — May The Force Be With You
- `advancements.metal_of_darkness_a_5.title` — Metal of Darkness
- `advancements.no_more_need_in_portal_a_11.title` — No More Need In Portal
- `advancements.nonexistent_a_0.title` — Nonexistent+
- `advancements.now_ive_seen_everything_a_46.title` — Now I've Seen Everything!
- `advancements.overlord_a_22.title` — Overlord
- `advancements.path_to_power_a_27.title` — Path To Power
- `advancements.peace_and_ease_a_17.title` — Peace and Ease
- `advancements.reinforced_titan_a_14.title` — The Power of Titans
- `advancements.sealed_in_darkness_a_44.title` — Sealed in Darkness
- `advancements.spiritualistic_power_a_39.title` — Spiritualistic Power
- `advancements.the_founding_titan_a_23.title` — The Founding Titan
- `advancements.the_god_of_ultimarium_a_45.title` — The God of Ultimarium
- `advancements.what_have_i_done_a_28.title` — What Have I Done?
- `advancements.white_infinity_a_6.title` — White Infinity
- `advancements.yellow_temperance_a_1.title` — Yellow Temperance
- `block.nonexistentplus.the_ultimarium_block` — The Ultimarium Block
- `effect.nonexistentplus.astral_fly` — Astral Fly
- `item.minecraft.tipped_arrow.effect.astral_exit` — Arrow of Astral Exit
- `item.nonexistentplus.distolium_ingot` — Distolium
- `item.nonexistentplus.enderium_ingot` — Enderium
- `item.nonexistentplus.kronolium_ingot` — Kronolium
- `item.nonexistentplus.netherium_ingot` — Netherium
- `item.nonexistentplus.strengthblessed` — The Strengthblessed
- `item.nonexistentplus.the_astral_powered_ultimarium_sword` — The Astral-Powered Ultimarium Sword
- `item.nonexistentplus.the_bloodthirsty` — The Bloodthirsty

### craftingdeaddecoration（46 条）
- `block.craftingdeaddecoration.abandoned_campfire_with_pot` — Abandoned Campfire With Pot
- `block.craftingdeaddecoration.black_military_plastic_crate_1x1` — Black Military Plastic Crate 1x1
- `block.craftingdeaddecoration.bottle_of_meds` — Bottle of Meds
- `block.craftingdeaddecoration.box_of_bullets` — Boxes Of Bullets
- `block.craftingdeaddecoration.boxes_of_shotgun_shells_blue` — Boxes of Shotgun Shell Blue
- `block.craftingdeaddecoration.boxes_of_shotgun_shells_green` — Boxes of Shotgun Shell Green
- `block.craftingdeaddecoration.boxes_of_shotgun_shells_red` — Boxes of Shotgun Shell Red
- `block.craftingdeaddecoration.boxs_of_bullets` — Boxes of Bullets
- `block.craftingdeaddecoration.boxs_of_shotgun_shells` — Boxes of Shotgun Shells
- `block.craftingdeaddecoration.brown_stained_glass` — Sewer Opening
- `block.craftingdeaddecoration.computer_no_case` — Computer without Case
- `block.craftingdeaddecoration.concrete_road_block_with_ripped_stripe_line` — Concrete Road Block with Ripped Stripe Line
- `block.craftingdeaddecoration.cracked_concrete_road_block_with_ripped_stripe_line` — Cracked Concrete Road Block with Ripped Stripe Line
- `block.craftingdeaddecoration.cracked_concrete_road_block_with_stripe_line` — Cracked Concrete Road Block with Stripe Line
- `block.craftingdeaddecoration.elevator_call_button` — Elevator Call Button
- `block.craftingdeaddecoration.flamethrower` — Flamethrower
- `block.craftingdeaddecoration.l_traffic_signs_notsafe` — Not Safe Sign
- `block.craftingdeaddecoration.laptop_destroyed` — Destroyed Laptop
- `block.craftingdeaddecoration.military_plastic_crate_1x1` — Military Plastic Crate 1x1
- `block.craftingdeaddecoration.r_traffic_signs_notsafe` — Not Safe Sign
- `block.craftingdeaddecoration.radar_terminal_a1` — Radar Terminal A1
- `block.craftingdeaddecoration.radar_terminal_a2` — Radar Terminal A2
- `block.craftingdeaddecoration.radar_terminal_a3` — Radar Terminal A3
- `block.craftingdeaddecoration.radar_terminal_a4` — Radar Terminal A4
- `block.craftingdeaddecoration.radar_terminal_a5` — Radar Terminal A5
- `block.craftingdeaddecoration.radar_terminal_b1` — Radar Terminal B1
- `block.craftingdeaddecoration.radar_terminal_b2` — Radar Terminal B2
- `block.craftingdeaddecoration.radar_terminal_b3` — Radar Terminal B3
- `block.craftingdeaddecoration.radar_terminal_b4` — Radar Terminal B4
- `block.craftingdeaddecoration.radar_terminal_b5` — Radar Terminal B5
- `block.craftingdeaddecoration.radar_terminal_c1` — Radar Terminal C1
- `block.craftingdeaddecoration.radar_terminal_c2` — Radar Terminal C2
- `block.craftingdeaddecoration.radar_terminal_c3` — Radar Terminal C3
- `block.craftingdeaddecoration.radar_terminal_c4` — Radar Terminal C4
- `block.craftingdeaddecoration.radar_terminal_c5` — Radar Terminal C5
- `block.craftingdeaddecoration.radar_terminal_d1` — Radar Terminal D1
- `block.craftingdeaddecoration.radar_terminal_d2` — Radar Terminal D2
- `block.craftingdeaddecoration.radar_terminal_d3` — Radar Terminal D3
- `block.craftingdeaddecoration.radar_terminal_d4` — Radar Terminal D4
- `block.craftingdeaddecoration.radar_terminal_d5` — Radar Terminal D5

### regions_unexplored（20 条）
- `advancements.regions_unexplored.ancient_specimens.title` — Ancient Specimens
- `advancements.regions_unexplored.blind_as_a_bat.title` — Blind as a Bat
- `advancements.regions_unexplored.downer.title` — Downer
- `advancements.regions_unexplored.every_bit_of_the_rainbow.title` — Every Bit of the Rainbow
- `advancements.regions_unexplored.from_the_tree_tops.title` — From the Tree Tops
- `advancements.regions_unexplored.got_wood.title` — Got Wood?
- `advancements.regions_unexplored.light_as_a_frog.title` — Light as a Frog
- `advancements.regions_unexplored.regions_explored.title` — Regions Explored
- `advancements.regions_unexplored.this_tree_bleeds_red.title` — This Tree Bleeds Red
- `block.regions_unexplored.blackwood_hanging_sign` — Blackwood Hanging Sign
- `block.regions_unexplored.blackwood_shrub` — Blackwood Shrub
- `block.regions_unexplored.bleeding_heart` — Bleeding Heart
- `block.regions_unexplored.dusktrap` — Dusktrap
- `block.regions_unexplored.mauve_hanging_sign` — Mauve Hanging Sign
- `block.regions_unexplored.mauve_shrub` — Mauve Shrub
- `block.regions_unexplored.overgrown_bone_block` — Overgrown Bone Block
- `block.regions_unexplored.spanish_moss_plant` — Spanish Moss
- `block.regions_unexplored.tall_cobalt_earlight` — Tall Cobalt Earlight
- `death.attack.dusk_trap` — %s was eaten by a Dusktrap
- `death.attack.dusk_trap.player` — %s was eaten by a Dusktrap

### pamhc2foodcore（5 条）
- `item.pamhc2foodcore.macncheeseitem` — Mac n Cheese
- `item.pamhc2foodcore.mixingbowlitem` — Mixing Bowl
- `item.pamhc2foodcore.p8juiceitem` — P8 Juice
- `item.pamhc2foodcore.smoresitem` — Smores
- `item.pamhc2foodcore.trailmixitem` — Trail Mix

### geckolib（4 条）
- `entity.geckolib.mutant_zombie.equip` — Gave %1$s to the entity
- `item.geckolib.jack_in_the_box` — Jack-in-the-Box
- `item.geckolib.jack_in_the_box.opening` — Opening the Jack-in-the-Box!
- `itemGroup.geckolib.geckolib_examples` — Geckolib Examples

### farmersrespite（3 条）
- `death.attack.farmersrespite.wither_root` — %1$s wasn't careful while gardening
- `death.attack.farmersrespite.wither_root.player` — %2$s withered away due to %1$s's careless gardening
- `item.farmersrespite.coffee_cake_slice` — Slice of Coffee Cake

### sophisticatedbackpacks（2 条）
- `item.sophisticatedbackpacks.sleeping_bag_preview` — Sleeping Bag Preview
- `item.sophisticatedbackpacks.sleeping_upgrade` — Sleeping Upgrade
