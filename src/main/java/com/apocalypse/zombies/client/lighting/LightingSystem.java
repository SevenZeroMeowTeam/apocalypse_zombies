package com.apocalypse.zombies.client.lighting;

import com.apocalypse.zombies.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 实时光照观感（v6.7.0，纯客户端）：光污染。
 *
 * <p><b>「光污染」在这里的语义</b>：夜里，一片灯火通明的基地会把低空照亮 —— 雾色和天幕
 * 偏向钨丝灯的暖黄，光越密越明显；旷野里则什么都不发生。实现不是什么后处理：每 10 tick
 * 在玩家周围采样 7 个高度上的人造光（{@code LightLayer.BLOCK}），按夜色权重折算成一个
 * 0..1 的强度，再在 {@code ComputeFogColor} 里把雾色向暖黄 lerp 过去一小段。</p>
 *
 * <p><b>为什么采样「玩家上空」而不是扫一圈火把</b>：火把光沿方块光照网络天然扩散，
 * 玩家头顶几格的 block light 已经是「周围灯光密度」的现成聚合值 —— 一次
 * {@code getBrightness} 是 O(1)，扫描半径 64 的火把清单每帧要做几百次方块查询还只算得准。
 * 样本点故意拉高到 4..10 格：贴地的光只照亮脚下，抬起来才是「城市上空的光晕」。</p>
 *
 * <p><b>与月亮事件的关系</b>：{@code ClientEvents.onComputeFogColor} 先处理月相雾色，
 * 本类后跑，两层各自 lerp 自己的份额，互不覆写。</p>
 */
@Mod.EventBusSubscriber(modid = "apocalypse_zombies", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LightingSystem {

    /** 光污染采样周期（tick）。雾色对 0.5 秒前的光况不敏感，不值得每 tick 算。 */
    private static final int SAMPLE_INTERVAL_TICKS = 10;

    /**
     * 采样点：玩家锚点上的 7 个偏移。中轴拉到 10 格高是刻意的 —— 贴地的光只算「你在屋里」，
     * 抬起来才是「这片区域亮着」。
     */
    private static final Vec3[] SAMPLE_OFFSETS = {
            new Vec3(0.0D, 4.0D, 0.0D),
            new Vec3(0.0D, 7.0D, 0.0D),
            new Vec3(0.0D, 10.0D, 0.0D),
            new Vec3(6.0D, 6.0D, 0.0D),
            new Vec3(-6.0D, 6.0D, 0.0D),
            new Vec3(0.0D, 6.0D, 6.0D),
            new Vec3(0.0D, 6.0D, -6.0D),
    };

    /** 雾色向暖黄偏移的最大份额：光污染是氛围，不能盖过月亮事件的整片红/蓝。 */
    private static final float MAX_FOG_SHIFT = 0.30F;

    /** 当前光污染强度（0..1），每 10 tick 采样一次并朝目标值缓动。 */
    private static float pollution;
    private static int sampleTimer;

    private LightingSystem() {
    }

    // ------------------------------------------------------------------ 采样

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            pollution = 0.0F;
            sampleTimer = 0;
            return;
        }
        if (--sampleTimer > 0) {
            return;
        }
        sampleTimer = SAMPLE_INTERVAL_TICKS;
        float target = samplePollution(mc.level, mc.player.blockPosition());
        // 缓动：玩家在亮基地和黑旷野之间跑时，雾色是滑过去的，不跳变
        pollution = Mth.lerp(0.35F, pollution, target);
    }

    /**
     * 一份光污染样本：夜色权重 × 周围人造光均值。
     *
     * <p>{@code getSkyDarken()} 0 = 正午、15 = 深夜；从 5 起、15 到满，正好覆盖
     * 「日落后天光还压得住」到「彻底入夜」的过渡段。白天恒为 0 —— 正午的雾色
     * 本来就亮，人造光被天光稀释，污染不显。</p>
     */
    private static float samplePollution(Level level, BlockPos anchor) {
        if (!Config.ENABLE_REALISTIC_LIGHTING.get() || !Config.ENABLE_LIGHT_POLLUTION.get()) {
            return 0.0F;
        }
        float night = Mth.clamp((level.getSkyDarken() - 5) / 10.0F, 0.0F, 1.0F);
        if (night <= 0.0F) {
            return 0.0F;
        }
        int sum = 0;
        for (Vec3 offset : SAMPLE_OFFSETS) {
            BlockPos pos = BlockPos.containing(
                    anchor.getX() + offset.x, anchor.getY() + offset.y, anchor.getZ() + offset.z);
            sum += level.getBrightness(LightLayer.BLOCK, pos);
        }
        float artificial = sum / (float) (SAMPLE_OFFSETS.length * 15);
        return night * artificial;
    }

    // ------------------------------------------------------------------ 应用

    /**
     * 把光污染混进雾色：暖黄的钨丝灯偏色，份额 = 污染强度 × {@link #MAX_FOG_SHIFT}。
     *
     * <p>enhance_contrast 开着时份额再乘 1.25 —— 它在配置里的语义就是「模组自己的
     * 环境分级再往明暗两头推一点」，这里推的是「亮处更暖、暗处衬得更冷」的亮端。</p>
     */
    @SubscribeEvent
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (pollution <= 0.01F) {
            return;
        }
        float shift = pollution * MAX_FOG_SHIFT;
        if (Config.ENHANCE_LIGHT_CONTRAST.get()) {
            shift = Math.min(MAX_FOG_SHIFT, shift * 1.25F);
        }
        event.setRed(Mth.lerp(shift, event.getRed(), 1.00F));
        event.setGreen(Mth.lerp(shift, event.getGreen(), 0.86F));
        event.setBlue(Mth.lerp(shift, event.getBlue(), 0.60F));
    }

    // ------------------------------------------------------------------ 供外部读取

    /** 当前光污染强度（0..1），给 HUD / 调试界面留个口。 */
    public static float currentPollution() {
        return pollution;
    }

    /**
     * 平方反比衰减：距离内按 {@code (1 - d/range)²} 收敛。留给将来做
     * 「动态点光源实体」时统一口径 —— 现在模组里还没有这类实体，先钉住公式。
     */
    public static float attenuation(float distance, float range) {
        if (range <= 0.0F || distance >= range) {
            return 0.0F;
        }
        float f = 1.0F - distance / range;
        return f * f;
    }
}
