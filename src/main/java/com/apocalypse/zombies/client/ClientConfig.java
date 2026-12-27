package com.apocalypse.zombies.client;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/**
 * 纯客户端配置（v4.0 P3-c）。
 *
 * <p><b>为什么单独一份 spec 而不是塞进 {@link com.apocalypse.zombies.Config}：</b>
 * 那部分是 COMMON 配置，服务端与客户端共用、值必须一致；而「我要不要看别人的过场」
 * 是每个玩家自己的显示偏好，不该被服务器配置覆盖，也绝不能影响服务端权威逻辑。
 * Forge 的 {@link ModConfig.Type#CLIENT} 正好只存在于客户端游戏实例里。</p>
 *
 * <p><b>注册方式</b>：{@link com.apocalypse.zombies.ApocalypseZombies} 通过
 * {@code DistExecutor.unsafeRunWhenOn(Dist.CLIENT, ...)} 调 {@link #register()} ——
 * 专用服务器上这个类不会被加载，也就不会碰 {@code ModLoadingContext} 的客户端路径。</p>
 *
 * <p>目前只有一项：{@code films.broadcast_films}。默认 true（跟随服务端广播），
 * 关掉之后：仍然收到打击/相位/取消包、世界特效与 HUD 横幅照常，但镜头不会被拉去演过场 ——
 * 适合晕 3D、录屏、或只想第一时间看清脚下地形的玩家。</p>
 *
 * <p>v6.1 新增 {@code sky} 段：轻量天空/天气增强（总开关 + 太阳/月亮辉光 + 天气雾效），
 * v6.2 在同一段里加了植被色调（{@link com.apocalypse.zombies.client.VegetationTintEvents}）
 * 与全帧光照分级；v6.3.1 加 {@code texture_override}（写实日月云雨雪强行装进原版槽位，
 * 见 {@link com.apocalypse.zombies.client.sky.SkyTextureOverrides}）；6.6.0 加
 * {@code smooth_clouds}；6.7.1 加 {@code clear_water}（水下雾距外推，河水更清晰）；
 * 6.9.0 给 {@code clear_water} 补上水面透明度（见
 * {@link com.apocalypse.zombies.client.sky.ClearWaterSurface}）并新增
 * {@code water_reflections}（日月波光与天空掠射反光，见
 * {@link com.apocalypse.zombies.client.sky.WaterSurfaceGlint}）。
 * 渲染逻辑见
 * {@link com.apocalypse.zombies.client.sky.SkyWeatherEffects}。游戏内配置界面
 * （ApocalypseConfigScreen）只遍历 COMMON 的 {@code Config.values()}，本 spec 的项
 * （和 films 一样）通过 {@code config/apocalypse_zombies-client.toml} 编辑。</p>
 *
 * <p>v6.12.0 加 {@code lang.auto_translate_mod_lang}：其它模组没中文的词条自动补中文
 * （见 {@link AutoLangPatch}）。</p>
 */
public final class ClientConfig {

    public static final ForgeConfigSpec SPEC;
    /** 是否接受别人（以及自己）打击的过场镜头广播；只影响镜头，不影响任何世界效果。 */
    public static final ForgeConfigSpec.BooleanValue BROADCAST_FILMS;

    // v6.1：轻量天空/天气增强。总开关管两个子开关，渲染实现见 client/sky/SkyWeatherEffects。
    /** 轻量天空/天气增强总开关：关掉 = 完全回到原版天空与雾。 */
    public static final ForgeConfigSpec.BooleanValue REALISTIC_SKY_EFFECTS;
    /** 太阳/满月加性辉光（月亮事件激活时自动跳过月亮那层；雨天随雨势淡出）。 */
    public static final ForgeConfigSpec.BooleanValue SKY_GLOW_HALOS;
    /** 天气雾效增强：雨浓雾暗、雪雾偏白、雷暴更深，随 rainLevel 平滑过渡。 */
    public static final ForgeConfigSpec.BooleanValue WEATHER_FOG_ENHANCE;
    /** 植被色调：草方块/高草/蕨/树叶的去饱和 + 暖偏移 + 轻微压暗（末日枯黄基调）。 */
    public static final ForgeConfigSpec.BooleanValue VEGETATION_TINT;
    /** 全帧环境光分级：关卡渲染末尾一层极低 alpha 的暖/冷/血色偏，统一地面与植被观感。 */
    public static final ForgeConfigSpec.BooleanValue AMBIENT_LIGHT_GRADE;
    /**
     * 把本模组的写实太阳 / 月面 / 云层 / 雨雪强行装进原版 environment 槽位。
     * 关掉 = 退回资源栈（原版、程序员艺术包、用户资源包按 options.txt 顺序生效）。
     */
    public static final ForgeConfigSpec.BooleanValue SKY_TEXTURE_OVERRIDE;
    /**
     * 平滑蓬松云：云不再走原版「每格纹素 = 12×12×4 方块单元格」的渲染路径
     * （那是方块感的根源，贴图再蓬松也会被格子化），改由 SmoothClouds 用原版
     * clouds shader 画整张平滑云海平面（双线性采样，云形来自蓬松贴图），雨天
     * 叠一层更低的阴雨云毯。原版云槽位此时装一张全透明贴图（一个单元格都画不出）。
     * 关掉 = 原版方块云渲染 + clouds.png 无缝云海贴图（6.1.0 的样子）。
     */
    public static final ForgeConfigSpec.BooleanValue SKY_SMOOTH_CLOUDS;
    /**
     * 清澈水体：把水下视线的雾距从原版 96 格拉到两倍（并夹在有效渲染距离内），
     * 河水/湖水在水面下的空间感更清楚；天气雾效不再作用在水下。6.9.0 起同时把
     * 水面 tint alpha 降到 0.70（原版贴图 0.706 ⇒ 最终约 0.49 的不透明度），
     * 水面像一层薄玻璃，浅水区不再是蓝墙。
     */
    public static final ForgeConfigSpec.BooleanValue SKY_CLEAR_WATER;
    /**
     * 水面反光：在自然水面上叠加太阳/月亮的波光与掠射天空反光（自绘加性层，
     * 不替换原版水贴图）。昼夜方位、雨势、距离都会影响亮度。
     */
    public static final ForgeConfigSpec.BooleanValue SKY_WATER_REFLECTIONS;

    /** 其它模组的英文词条自动补中文（实现见 {@link AutoLangPatch}）。 */
    public static final ForgeConfigSpec.BooleanValue AUTO_TRANSLATE_MOD_LANG;

    // v6.16.0：GeckoLib 女僵尸（苍白百合 / 午夜辫）的技能特效，纯客户端显示。
    /** 技能特效总开关：关掉 = 两只女僵尸只播动作、不放任何特效层。 */
    public static final ForgeConfigSpec.BooleanValue MOB_SKILL_FX;
    /**
     * 骨骼挂点层（掌心、胸口那几团辉光与爪痕）。它们跟着骨骼矩阵走，
     * 在部分整合包的模型替换或低版本 GeckoLib 上最容易出问题，所以单独可关；
     * 关掉后地面法阵、冲击环、飞刃轨迹照旧。
     */
    public static final ForgeConfigSpec.BooleanValue MOB_SKILL_FX_BONE;
    /** 特效亮度（百分比，20~200）。100 = 按源包配色原样画，只缩放 alpha，不动颜色。 */
    public static final ForgeConfigSpec.IntValue MOB_SKILL_FX_BRIGHTNESS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.comment("Client-only presentation options (never synced, never affect the server).")
                .push("films");
        BROADCAST_FILMS = builder
                .comment("Play the orbital-strike cutscene when a nearby strike is broadcast to you.",
                        "False = you keep the world effects and the spectator banner, but the camera",
                        "stays in your own eyes (also affects your own strike if it is broadcast).")
                .define("broadcast_films", true);
        builder.pop();

        // v6.1：轻量天空/天气增强（渲染实现见 client/sky/SkyWeatherEffects）。
        builder.comment("Lightweight sky / weather presentation (v6.1), client-only.",
                        "realistic_sky_effects is the master switch for everything below.")
                .push("sky");
        REALISTIC_SKY_EFFECTS = builder
                .comment("Master switch for the sky/weather enhancements (glow halos, weather fog).",
                        "False = vanilla sky and fog, nothing else.")
                .define("realistic_sky_effects", true);
        SKY_GLOW_HALOS = builder
                .comment("Additive glow halos around the sun and the full moon, drawn on vanilla's own",
                        "sky transform. The moon halo is skipped while a lunar event is active",
                        "(ClientEvents owns the moon then) and both halos fade out with rain intensity.",
                        "Needs realistic_sky_effects.")
                .define("sky_glow_halos", true);
        WEATHER_FOG_ENHANCE = builder
                .comment("Denser, darker fog while raining and whiter fog while snowing; thunderstorms go",
                        "further. Strength follows the rain level smoothly. Natural-sky dimensions only",
                        "(never the Nether, the End or the orbit dimension). Needs realistic_sky_effects.")
                .define("weather_fog_enhance", true);
        VEGETATION_TINT = builder
                .comment("Desaturate and warm the biome colour of grass, tall grass, ferns and every",
                        "leaf block, so the ground reads as dry and sun-bleached. Biome differences",
                        "are kept (the adjustment is the same affine shift for every biome).",
                        "The result is baked into chunk meshes: rebuilding a chunk picks up a change.",
                        "Needs realistic_sky_effects.")
                .define("vegetation_tint", true);
        AMBIENT_LIGHT_GRADE = builder
                .comment("A very low-alpha full-frame colour grade at the end of the level render:",
                        "warm at dawn/dusk, cold blue at night, red during a blood moon, greyer and",
                        "dimmer in rain. Gives the ground and the vegetation one shared ambient",
                        "light. Drawn during level rendering only, so the GUI and chat are never",
                        "tinted. Needs realistic_sky_effects.")
                .define("ambient_light_grade", true);
        SKY_TEXTURE_OVERRIDE = builder
                .comment("Force this mod's realistic sun / moon / clouds / rain / snow into vanilla's",
                        "environment texture slots (minecraft:textures/environment/*), so vanilla,",
                        "programmer_art and high_contrast packs cannot cover them — those packs sit",
                        "above mod_resources in the resource stack on this instance.",
                        "False = fall back to the resource stack (vanilla discs). Needs realistic_sky_effects.")
                .define("texture_override", true);
        SKY_SMOOTH_CLOUDS = builder
                .comment("Fluffy smooth clouds: replace vanilla's per-texel blocky cloud cells",
                        "(each texture pixel becomes a 12x12x4 slab - that IS the blocky look) with a",
                        "smooth scrolling cloud-sea plane rendered by SmoothClouds using vanilla's own",
                        "clouds shader (bilinear sampling, volume shading baked in the texture). While",
                        "raining, a second denser overcast deck fades in below. Needs texture_override.",
                        "False = vanilla blocky cloud rendering with the clouds.png seamless texture.")
                .define("smooth_clouds", true);
        SKY_CLEAR_WATER = builder
                .comment("Clearer water: push the underwater fog out to twice vanilla's 96 blocks",
                        "(clamped to the effective render distance, cylindrical fog shape), so rivers",
                        "and lakes read clearly below the surface. Also scales the water tint alpha",
                        "to 0.70 (vanilla texture alpha is 0.706, so the surface drops to roughly",
                        "49% opacity: rivers and lakes read like thin glass). Weather fog no longer",
                        "tightens the fog while the camera is underwater. Needs realistic_sky_effects.")
                .define("clear_water", true);
        SKY_WATER_REFLECTIONS = builder
                .comment("Water reflections: an additive client-side layer on natural water surfaces",
                        "- a grazing-angle sky sheen plus sun/moon glitter that follows the reflected",
                        "light path across the water. Vanilla's water texture is not replaced; the",
                        "layer is masked to water surfaces via depth and fades out with rain, thunder",
                        "and distance. Natural-sky dimensions only. Needs realistic_sky_effects.")
                .define("water_reflections", true);
        builder.pop();

        // v6.12.0：整合包里其它模组没给中文的词条，用离线生成的补丁表补上。
        builder.comment("Automatic Chinese names for other mods' untranslated entries (v6.12.0).")
                .push("lang");
        AUTO_TRANSLATE_MOD_LANG = builder
                .comment("Fill in Chinese names for items / blocks / creative tabs of the other mods in",
                        "this pack that ship no zh_cn strings, from a table generated offline by",
                        "tools/mod_lang_translate.py. Entries are added with putIfAbsent, so anything a",
                        "mod author or a resource pack already translated keeps its own wording, and a",
                        "name we could not compose with full confidence simply stays English (no invented",
                        "names). Client-side display only; needs the game language to be zh_cn / zh_tw.")
                .define("auto_translate_mod_lang", true);
        builder.pop();

        // v6.16.0：两只 GeckoLib 女僵尸的技能特效（实现见 client/renderer/{SkillFxLayer, MobSkillFx}）。
        builder.comment("Skill effects of the two GeckoLib girl zombies (pale lily / midnight braid),",
                        "client-only presentation (v6.16.0).")
                .push("mob_skill_fx");
        MOB_SKILL_FX = builder
                .comment("Master switch for the skill effects: bone-anchored glows, ground seals, claw",
                        "arcs, impact rings and lance fields. False = the two mobs still play their",
                        "attack animations, just no drawn effects. Damage and AI are unaffected either way.")
                .define("skill_fx", true);
        MOB_SKILL_FX_BONE = builder
                .comment("Bone-anchored layers (palm glow, chest flare, claw marks). They ride the",
                        "GeckoLib bone matrices, so they are the part most likely to look wrong with a",
                        "replaced model. False keeps every world-anchored layer (seals, rings, blades).",
                        "Needs skill_fx.")
                .define("bone_layers", true);
        MOB_SKILL_FX_BRIGHTNESS = builder
                .comment("Effect brightness in percent (20-200). 100 = the colours from the source",
                        "pack as-is; only the alpha is scaled, never the hue. Needs skill_fx.")
                .defineInRange("brightness_percent", 100, 20, 200);
        builder.pop();
        SPEC = builder.build();
    }

    private ClientConfig() {
    }

    /** 只应在客户端模组构造阶段调用（由主类的 DistExecutor 分支进来）。 */
    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SPEC,
                "apocalypse_zombies-client.toml");
    }
}
