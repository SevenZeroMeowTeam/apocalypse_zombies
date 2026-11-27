package com.apocalypse.zombies.client.model;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.entity.BomberZombie;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/**
 * 爆破者 —— 膨胀的胖子（大肚、短腿、小头、背上一根引信管）。
 *
 * <p>它只有一套外形；自爆前摇的「膨胀」由 {@code swell} 剪辑的骨骼位移驱动，
 * <b>没有任何 scale 通道</b> —— 本项目的模型一律禁止整体 scale 假动画，
 * 生成器 {@code tools/siege_units.py} 的自校验会逐个通道验。</p>
 */
public class BomberZombieGeoModel extends GeoModel<BomberZombie> {

    private static final ResourceLocation MODEL = resource("geo/bomber_zombie.geo.json");
    private static final ResourceLocation TEXTURE = resource("textures/entity/bomber_zombie.png");
    private static final ResourceLocation ANIMATION = resource("animations/bomber_zombie.animation.json");

    private static ResourceLocation resource(String path) {
        return new ResourceLocation(ApocalypseZombies.MOD_ID, path);
    }

    @Override
    public ResourceLocation getModelResource(BomberZombie animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(BomberZombie animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(BomberZombie animatable) {
        return ANIMATION;
    }

    @Override
    public RenderType getRenderType(BomberZombie animatable, ResourceLocation texture) {
        return RenderType.entityCutoutNoCull(texture);
    }
}
