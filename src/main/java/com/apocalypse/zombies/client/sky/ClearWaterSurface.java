package com.apocalypse.zombies.client.sky;

import java.lang.reflect.Field;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.client.ClientConfig;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidType;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

/**
 * 6.9.0 水面透明度 —— 把原版水的表面不透明度压下来（按 {@code sky.clear_water} 开关）。
 *
 * <p><b>为什么改 tint 而不是贴图：</b>1.20.1 的 {@code LiquidBlockRenderer} 把
 * {@code IClientFluidTypeExtensions#getTintColor} 的 ARGB <b>整条塞进顶点色</b>
 * （alpha 也在里面），最终片元 alpha = 水贴图 alpha（{@code water_still.png} 恒为
 * 180/255 ≈ 0.706）× tint alpha。所以要「水面更透明」，唯一要动的就是 tint alpha ——
 * 换贴图那条路在本实例走不通（mod_resources 在资源栈最底，被原版/程序员艺术包盖住），
 * 而 Forge 47.4 又没有可注册水 client extensions 的事件。</p>
 *
 * <p><b>怎么拿到 Forge 的水扩展：</b>水是 Forge 自己注册的 {@code ForgeMod.WATER_TYPE}，
 * 它的 client 扩展只在构造期由 {@code initClient} 写进私有字段 {@code renderProperties}，
 * 之后没有 setter。这里在客户端 setup 阶段反射取一次，换成一个只改 tint alpha 的委托
 * 包装器：贴图、水下叠层、雾全部原样转发，唯独把 alpha 乘上 {@link #SURFACE_ALPHA}。
 * 反射失败只降级（水面保持原版不透明度），不会影响任何其它渲染。</p>
 *
 * <p><b>为什么包装器里现读配置：</b>开关是热读的 —— 玩家改 toml 后不需要重启，
 * 下一次 tint 查询（每帧、每个水面方块）就按新值算；关掉时 alpha 原样返回，
 * 和原版完全一致。</p>
 *
 * <p><b>对观感的影响：</b>原版水面最终 alpha ≈ 0.706，乘 0.70 后 ≈ 0.49 —— 河床、
 * 鱼、沉船更清楚，水面更像一层薄玻璃；配合 6.7.1 的水下清澈雾距与 6.9.0 的
 * {@link WaterSurfaceGlint} 波光，才是「透明清澈到反光」。水体侧面的 alpha 同样变低，
 * 浅水区因此不再是蓝墙。</p>
 */
public final class ClearWaterSurface {

    /** 水面 tint alpha 的缩放：0.70 × 原版贴图 0.706 ≈ 0.49 的最终不透明度。 */
    private static final float SURFACE_ALPHA = 0.70F;

    private static boolean installed;
    private static boolean failed;

    private ClearWaterSurface() {
    }

    /** 客户端 setup 阶段调用一次（由 ClientModBusEvents 的 FMLClientSetupEvent 派生）。 */
    public static void install() {
        if (installed || failed) {
            return;
        }
        try {
            Field field = FluidType.class.getDeclaredField("renderProperties");
            field.setAccessible(true);
            FluidType water = ForgeMod.WATER_TYPE.get();
            Object current = field.get(water);
            if (!(current instanceof IClientFluidTypeExtensions original)) {
                failed = true;
                ApocalypseZombies.LOGGER.warn(
                        "水的 client extensions 不是 IClientFluidTypeExtensions（实际 {}），"
                                + "水面透明度增强不启用", current);
                return;
            }
            field.set(water, new TintedWater(original));
            installed = true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            ApocalypseZombies.LOGGER.warn("反射替换水的 client extensions 失败，"
                    + "水面保持原版不透明度（其它渲染不受影响）", e);
        }
    }

    /** 水面开关：总开关 + 清澈水体（与水下雾距同一个开关，都是「水更清」的一部分）。 */
    private static boolean enabled() {
        return ClientConfig.REALISTIC_SKY_EFFECTS.get() && ClientConfig.SKY_CLEAR_WATER.get();
    }

    /** 把已有 alpha 乘上缩放；颜色不变。 */
    private static int dim(int argb) {
        if (!enabled()) {
            return argb;
        }
        int alpha = (argb >>> 24) & 0xFF;
        int scaled = Math.round(alpha * SURFACE_ALPHA);
        return (argb & 0x00FFFFFF) | (scaled << 24);
    }

    /** 只改 tint alpha 的委托包装器：其余方法一律转发给 Forge 原本的水实现。 */
    private static final class TintedWater implements IClientFluidTypeExtensions {

        private final IClientFluidTypeExtensions delegate;

        private TintedWater(IClientFluidTypeExtensions delegate) {
            this.delegate = delegate;
        }

        // 只压「世界里按方块查询」的 tint；无参/流体栈版本保持原样，
        // 免得机器储罐、GUI 里的水也跟着变淡。
        @Override
        public int getTintColor() {
            return this.delegate.getTintColor();
        }

        @Override
        public int getTintColor(FluidState state, BlockAndTintGetter getter, BlockPos pos) {
            return dim(this.delegate.getTintColor(state, getter, pos));
        }

        @Override
        public int getTintColor(FluidStack stack) {
            return this.delegate.getTintColor(stack);
        }

        @Override
        public ResourceLocation getStillTexture() {
            return this.delegate.getStillTexture();
        }

        @Override
        public ResourceLocation getFlowingTexture() {
            return this.delegate.getFlowingTexture();
        }

        @Override
        public ResourceLocation getOverlayTexture() {
            return this.delegate.getOverlayTexture();
        }

        @Override
        public ResourceLocation getStillTexture(FluidState state, BlockAndTintGetter getter, BlockPos pos) {
            return this.delegate.getStillTexture(state, getter, pos);
        }

        @Override
        public ResourceLocation getFlowingTexture(FluidState state, BlockAndTintGetter getter, BlockPos pos) {
            return this.delegate.getFlowingTexture(state, getter, pos);
        }

        @Override
        public ResourceLocation getOverlayTexture(FluidState state, BlockAndTintGetter getter, BlockPos pos) {
            return this.delegate.getOverlayTexture(state, getter, pos);
        }

        @Override
        public ResourceLocation getStillTexture(FluidStack stack) {
            return this.delegate.getStillTexture(stack);
        }

        @Override
        public ResourceLocation getFlowingTexture(FluidStack stack) {
            return this.delegate.getFlowingTexture(stack);
        }

        @Override
        public ResourceLocation getOverlayTexture(FluidStack stack) {
            return this.delegate.getOverlayTexture(stack);
        }

        @Override
        public ResourceLocation getRenderOverlayTexture(Minecraft mc) {
            return this.delegate.getRenderOverlayTexture(mc);
        }

        @Override
        public void renderOverlay(Minecraft mc, PoseStack poseStack) {
            this.delegate.renderOverlay(mc, poseStack);
        }

        @Override
        public @NotNull Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level,
                                                int renderDistance, float darkenWorldAmount,
                                                Vector3f fluidFogColor) {
            return this.delegate.modifyFogColor(camera, partialTick, level, renderDistance,
                    darkenWorldAmount, fluidFogColor);
        }

        @Override
        public void modifyFogRender(Camera camera, FogRenderer.FogMode mode, float renderDistance,
                                    float partialTick, float nearDistance, float farDistance, FogShape shape) {
            this.delegate.modifyFogRender(camera, mode, renderDistance, partialTick, nearDistance,
                    farDistance, shape);
        }
    }
}
