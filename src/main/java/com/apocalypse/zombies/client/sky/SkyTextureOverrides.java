package com.apocalypse.zombies.client.sky;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.client.ClientConfig;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Unit;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 把本模组的写实天空贴图（太阳 / 八相位月面 / 云层 / 雨 / 雪）强行装进原版
 * {@code minecraft:textures/environment/*} 槽位。
 *
 * <p><b>为什么不能只靠 {@code assets/minecraft/textures/environment/} 覆盖：</b>
 * 资源查找从资源栈<b>尾部</b>往回走（{@code FallbackResourceManager} 倒序），
 * {@code options.txt} 的 {@code resourcePacks} 数组<b>最后一个优先级最高</b>。
 * 本实例实测栈是 {@code mod_resources, vanilla, file/apocalypse_32x, high_contrast,
 * programmer_art} —— {@code vanilla} / {@code programmer_art} 都排在模组之后，
 * 于是 6.1.0 内置的 1024² 太阳、2048×1024 月面、无缝云层被原版 32×32 盖回去，
 * 看起来「日月云又变回原版」；方块贴图没事是因为 {@code file/apocalypse_32x}
 * 排在原版之上、且里面没有天空贴图。</p>
 *
 * <p><b>修法</b>：从 {@code apocalypse_zombies:textures/environment/} 读 PNG，做成
 * {@link DynamicTexture} 注册到原版那五个 {@link ResourceLocation}。
 * {@code TextureManager.getTexture} 命中 {@code byPath} 就直接返回，不再去问资源栈；
 * {@link DynamicTexture#load} 是空的，F3+T 重载时 {@code TextureManager.reload → reset →
 * register(this)} 不会把它冲成原版 {@link SimpleTexture}。资源重载后再 apply 一次兜底。</p>
 *
 * <p>关掉 {@code sky.texture_override} 立刻退回资源栈（原版 / 程序员艺术包 / 用户包）。</p>
 *
 * <p><b>6.6.0 平滑云模式</b>（{@code sky.smooth_clouds}，默认开）：原版云渲染器把
 * clouds.png 每格纹素变成 12×12×4 的方块单元格 —— 这是「方块云」观感的根源，贴图
 * 换成照片也救不回来。该模式下原版云槽位装一张<b>全透明</b>贴图（原版照常跑流水线，
 * 但每个片元 alpha&lt;0.1 全部 discard，一个单元格都画不出来），云海改由
 * {@link SmoothClouds} 画整张平滑平面（双线性 + REPEAT 采样蓬松贴图
 * {@code clouds_fluffy.png} / 阴雨 {@code clouds_overcast.png}，工具
 * {@code tools/env_clouds_smooth.py} 烘焙）。关掉子开关回到经典模式：
 * 原版方块单元格渲染 + clouds.png 无缝云海（6.1.0 的样子）。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SkyTextureOverrides {

    /** 原版 {@code LevelRenderer} 绑的五个槽位，与源码常量逐字相同。
     *  两参构造器而非 withDefaultNamespace：网易端运行时没有 1.19.3 的便捷静态（见 RLs）。 */
    static final ResourceLocation VANILLA_SUN =
            new ResourceLocation("minecraft", "textures/environment/sun.png");
    static final ResourceLocation VANILLA_MOON =
            new ResourceLocation("minecraft", "textures/environment/moon_phases.png");
    static final ResourceLocation VANILLA_CLOUDS =
            new ResourceLocation("minecraft", "textures/environment/clouds.png");
    static final ResourceLocation VANILLA_RAIN =
            new ResourceLocation("minecraft", "textures/environment/rain.png");
    static final ResourceLocation VANILLA_SNOW =
            new ResourceLocation("minecraft", "textures/environment/snow.png");

    /** 本模组资产路径（与 jar 内文件一一对应，不进 minecraft 命名空间，所以不怕资源栈顺序）。 */
    private static final ResourceLocation OURS_SUN = modEnv("sun.png");
    private static final ResourceLocation OURS_MOON = modEnv("moon_phases.png");
    private static final ResourceLocation OURS_CLOUDS = modEnv("clouds.png");
    /** 平滑云海的两张贴图路径 —— SmoothClouds（同包）REPEAT 采样用，包内可见。 */
    static final ResourceLocation OURS_FLUFFY = modEnv("clouds_fluffy.png");
    static final ResourceLocation OURS_OVERCAST = modEnv("clouds_overcast.png");
    private static final ResourceLocation OURS_RAIN = modEnv("rain.png");
    private static final ResourceLocation OURS_SNOW = modEnv("snow.png");

    private static boolean applied;
    /** 平滑云模式是否在生效（原版云槽位 = 全透明；云海平面由 SmoothClouds 画）。 */
    private static boolean smoothMode;
    /** 原版云槽位的全透明贴图：原版 buildClouds 照常建网格，但每个片元 alpha<0.1 全部 discard。 */
    private static DynamicTexture blankClouds;
    /** 云海平面贴图（双线性 + REPEAT），懒加载一次，F3+T 时 reset 不掉像素与过滤。 */
    private static DynamicTexture fluffyTexture;
    private static DynamicTexture overcastTexture;

    private SkyTextureOverrides() {
    }

    private static ResourceLocation modEnv(String file) {
        return new ResourceLocation(ApocalypseZombies.MOD_ID,
                "textures/environment/" + file);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(SkyTextureOverrides::apply);
    }

    @SubscribeEvent
    public static void onRegisterReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new PreparableReloadListener() {
            @Override
            public CompletableFuture<Void> reload(PreparableReloadListener.PreparationBarrier barrier,
                                                  ResourceManager resourceManager,
                                                  ProfilerFiller preparationsProfiler,
                                                  ProfilerFiller reloadProfiler,
                                                  Executor backgroundExecutor,
                                                  Executor gameExecutor) {
                // barrier 之后 TextureManager 已经按资源栈把 SimpleTexture 重装过一遍，
                // 再在主线程把 DynamicTexture 顶回去。
                return barrier.wait(Unit.INSTANCE)
                        .thenRunAsync(SkyTextureOverrides::apply, gameExecutor);
            }
        });
    }

    @SubscribeEvent
    public static void onConfig(ModConfigEvent event) {
        if (event.getConfig().getSpec() != ClientConfig.SPEC) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.execute(SkyTextureOverrides::apply);
        }
    }

    /** 按当前配置把五个槽位装成写实贴图，或退回资源栈。任何失败只 warn，不崩客户端。 */
    public static void apply() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        TextureManager textures = minecraft.getTextureManager();
        boolean want = ClientConfig.SPEC.isLoaded() && ClientConfig.REALISTIC_SKY_EFFECTS.get()
                && ClientConfig.SKY_TEXTURE_OVERRIDE.get();
        try {
            if (want) {
                bindOurs(textures, VANILLA_SUN, OURS_SUN, false);
                bindOurs(textures, VANILLA_MOON, OURS_MOON, false);
                bindOurs(textures, VANILLA_RAIN, OURS_RAIN, false);
                bindOurs(textures, VANILLA_SNOW, OURS_SNOW, false);
                smoothMode = ClientConfig.SKY_SMOOTH_CLOUDS.get();
                bindClouds(textures, smoothMode);
                if (!applied) {
                    ApocalypseZombies.LOGGER.info(
                            "[天空贴图] 已把写实太阳/月面/云层/雨雪装进原版 environment 槽位（不受 vanilla / programmer_art 资源包顺序影响）");
                }
                applied = true;
            } else if (applied) {
                smoothMode = false;
                restore(textures, VANILLA_SUN);
                restore(textures, VANILLA_MOON);
                restore(textures, VANILLA_CLOUDS);
                restore(textures, VANILLA_RAIN);
                restore(textures, VANILLA_SNOW);
                applied = false;
                ApocalypseZombies.LOGGER.info("[天空贴图] 已退回资源栈（sky.texture_override=false）");
            }
        } catch (Exception e) {
            ApocalypseZombies.LOGGER.warn("[天空贴图] 应用失败，槽位保持现状。", e);
        }
    }

    /** 平滑云是否在生效（SmoothClouds 用它决定要不要画云海平面）。 */
    public static boolean smoothCloudsActive() {
        return applied && smoothMode;
    }

    /**
     * 云槽位按模式装贴图：
     * <ul>
     *   <li><b>平滑模式</b>：原版槽位装全透明贴图（原版渲染器一个单元格都画不出来），
     *       同时把蓬松/阴雨两张云海贴图注册到本模组命名空间给 {@link SmoothClouds} 采样；</li>
     *   <li><b>经典模式</b>：原版槽位装 clouds.png 无缝云海（6.1.0 的样子，仍是方块单元格渲染）。</li>
     * </ul>
     * 用「实例身份」判断是否需要重装 —— F3+T 时 TextureManager.reset 保留同一实例，
     * 而切换 smooth_clouds 时实例不同，必须真的换。
     */
    private static void bindClouds(TextureManager textures, boolean smooth) throws IOException {
        if (smooth) {
            bindInstance(textures, VANILLA_CLOUDS, blankClouds());
            bindInstance(textures, OURS_FLUFFY, fluffyTexture());
            bindInstance(textures, OURS_OVERCAST, overcastTexture());
        } else {
            bindOurs(textures, VANILLA_CLOUDS, OURS_CLOUDS, true);
        }
    }

    private static void bindInstance(TextureManager textures, ResourceLocation slot,
                                     AbstractTexture expected) {
        if (textures.getTexture(slot, null) == expected) {
            return;
        }
        textures.register(slot, expected);
    }

    /** 全透明贴图（懒加载）：alpha 全 0，原版云片元全部 discard，视觉上等于没有云。 */
    private static AbstractTexture blankClouds() {
        if (blankClouds == null) {
            blankClouds = new DynamicTexture(16, 16, true);   // true = 清零：alpha 全 0 全透明
        }
        return blankClouds;
    }

    private static AbstractTexture fluffyTexture() throws IOException {
        if (fluffyTexture == null) {
            fluffyTexture = loadPlaneTexture(OURS_FLUFFY);
        }
        return fluffyTexture;
    }

    private static AbstractTexture overcastTexture() throws IOException {
        if (overcastTexture == null) {
            overcastTexture = loadPlaneTexture(OURS_OVERCAST);
        }
        return overcastTexture;
    }

    /** 云海平面贴图：双线性（blur）+ REPEAT（不 clamp）—— 平滑感的全部来源。 */
    private static DynamicTexture loadPlaneTexture(ResourceLocation location) throws IOException {
        DynamicTexture texture = new DynamicTexture(readPng(location));
        texture.setFilter(true, false);
        return texture;
    }

    /**
     * 已经是本模组 DynamicTexture 就不动（F3+T 时 TextureManager 会 reset 同一实例）；
     * 否则从模组命名空间读 PNG 做成新的 DynamicTexture 顶上去。
     */
    private static void bindOurs(TextureManager textures, ResourceLocation vanilla,
                                 ResourceLocation ours, boolean blur) throws IOException {
        AbstractTexture current = textures.getTexture(vanilla, null);
        if (current instanceof DynamicTexture) {
            return;
        }
        NativeImage image = readPng(ours);
        DynamicTexture texture = new DynamicTexture(image);
        texture.setFilter(blur, false);
        textures.register(vanilla, texture);
    }

    /** 退回 {@link SimpleTexture}：下次 bind 时按资源栈重读（原版 / 程序员艺术包 / 用户包）。 */
    private static void restore(TextureManager textures, ResourceLocation vanilla) {
        textures.register(vanilla, new SimpleTexture(vanilla));
    }

    private static NativeImage readPng(ResourceLocation location) throws IOException {
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        Resource resource = resources.getResource(location).orElseThrow(
                () -> new IOException("missing sky texture " + location));
        try (InputStream stream = resource.open()) {
            return NativeImage.read(stream);
        }
    }
}
