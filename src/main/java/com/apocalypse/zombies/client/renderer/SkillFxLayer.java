package com.apocalypse.zombies.client.renderer;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import com.apocalypse.zombies.client.ClientConfig;
import com.apocalypse.zombies.entity.EliteAbility;
import com.apocalypse.zombies.entity.FxEliteZombie;

/**
 * 骨骼挂点的技能特效层：掌心的绯红蓄光、胸口的晶刃辉光、爪痕那几枚跟着手走的图元。
 *
 * <p>挂在 {@link FxMobGeoRenderer} 上，GeckoLib 会按模型的每一根骨骼回调一次
 * {@link #renderForBone}；本层只认 {@link SkillFxSpec} 里点名的三根（RightHandLocator /
 * LeftHandLocator / UpBody），其它骨骼直接返回。表里没挂骨骼的层由
 * {@link MobSkillFx} 在关卡渲染阶段画，两边不重叠。</p>
 *
 * <p>这里的坐标是<b>骨骼局部空间，1 单位 = 1 格</b>（{@code poseStack} 已经停在骨骼矩阵上，
 * {@link SilverBellMeshLayer} 用同一套坐标画 Blockbench/16 的网格可以佐证），所以表里的
 * {@code size} 可以直接用：掌心一团 0.42 就是 0.42 格。</p>
 *
 * <p>拿不到干净的相机基（逆骨骼矩阵还要夹缩放），所以 {@code billboard = false}：
 * 团光在 {@link FxShapes} 里退化成三张互相垂直的面片，从哪个角度看都差不多厚。
 * 骨骼空间也没有可靠的「前向」（模型朝向在 Bedrock/Java 之间翻过面），所以传给图元的方向
 * 恒为 0 —— 带方向的层（飞刃、光柱、法阵）本来就都在世界挂点那一边。</p>
 */
public class SkillFxLayer extends GeoRenderLayer<FxEliteZombie> {

    public SkillFxLayer(GeoRenderer<FxEliteZombie> renderer) {
        super(renderer);
    }

    @Override
    public void renderForBone(PoseStack poseStack, FxEliteZombie mob, GeoBone bone, RenderType renderType,
            MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick,
            int packedLight, int packedOverlay) {
        if (bone.isHidden() || !ClientConfig.MOB_SKILL_FX.get()
                || !ClientConfig.MOB_SKILL_FX_BONE.get()) {
            return;
        }
        int anchor = anchorOf(bone.getName());
        if (anchor < 0) {
            return;
        }
        EliteAbility ability = mob.getAbility();
        float overall = mob.fxProgress(partialTick);
        if (ability.isIdle() || overall < 0.0F) {
            return;
        }
        SkillFxSpec.Layer[] layers = SkillFxSpec.layers(mob.fxKey());
        if (layers.length == 0) {
            return;
        }
        float brightness = ClientConfig.MOB_SKILL_FX_BRIGHTNESS.get() / 100.0F;
        double time = (mob.level().getGameTime() + (double) partialTick) / 20.0D;
        Matrix4f pose = poseStack.last().pose();
        FxShapes.Canvas canvas = new FxShapes.Canvas(pose,
                bufferSource.getBuffer(RenderType.debugQuads()),
                bufferSource.getBuffer(RenderType.lines()),
                1.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 0.0F, -1.0F, false, time);
        for (SkillFxSpec.Layer layer : layers) {
            if (layer.anchor() != anchor) {
                continue;
            }
            float local = SkillFxSpec.localProgress(layer, ability, overall);
            if (local < 0.0F) {
                continue;
            }
            float strength = SkillFxSpec.strength(layer, local, overall) * brightness;
            if (strength <= 0.004F) {
                continue;
            }
            FxShapes.draw(canvas, layer, Math.max(0.0F, local), strength, 0.0F, 0.0F, 0.0F,
                    0.0F, 0.0F, 0.0F);
        }
    }

    /** 骨骼名 → 挂点常量；不是挂点骨骼返回 -1。表由 {@code autopack_import.py --check} 对账。 */
    private static int anchorOf(String boneName) {
        if ("RightHandLocator".equals(boneName)) {
            return SkillFxSpec.HAND_R;
        }
        if ("LeftHandLocator".equals(boneName)) {
            return SkillFxSpec.HAND_L;
        }
        if ("UpBody".equals(boneName)) {
            return SkillFxSpec.CHEST;
        }
        return -1;
    }
}
