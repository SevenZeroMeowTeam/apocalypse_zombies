package com.apocalypse.zombies.client.renderer;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

import com.apocalypse.zombies.entity.FxEliteZombie;

/**
 * 技能特效女僵尸的渲染器：一份类，按生物名建模型，另外挂上骨骼特效层。
 *
 * <p>模型缩放保持 1.0 —— 和 {@code BrideGeoRenderer} 同一个理由：GeckoLib 的
 * {@code GeoEntityRenderer} 不走 {@code LivingEntityRenderer} 那套 tier 缩放，
 * 「越大越强」是僵尸进化的表现，不该塞进这里。</p>
 *
 * <p>{@link SkillFxLayer} 只画表里挂骨骼的那几层；世界挂点的层由
 * {@link MobSkillFx} 在关卡渲染阶段画（实体渲染时拿不到相机基，两条路不能互换）。</p>
 */
public class FxMobGeoRenderer extends GeoEntityRenderer<FxEliteZombie> {

    public FxMobGeoRenderer(EntityRendererProvider.Context context, String mobKey) {
        super(context, new com.apocalypse.zombies.client.model.FxMobGeoModel(mobKey));
        this.shadowRadius = 0.5F;
        this.addRenderLayer(new SkillFxLayer(this));
    }
}
