package com.apocalypse.zombies.client.model;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.entity.SilverBellEntity;

/**
 * 银铃的 GeckoLib 模型入口：bbmodel → geo / texture / animation 三份资源。
 *
 * <p>与猫耳娘同一套贴图管线：{@code entityCutoutNoCull} —— 裙褶、刘海、缎带
 * 都是薄片，不透明管线会把缝填实，背面剔除会从裙褶内侧看穿。</p>
 */
public class SilverBellGeoModel extends GeoModel<SilverBellEntity> {

    private static final ResourceLocation MODEL = resource("geo/silver_bell.geo.json");
    private static final ResourceLocation TEXTURE = resource("textures/entity/silver_bell.png");
    private static final ResourceLocation ANIMATION = resource("animations/silver_bell.animation.json");

    private static ResourceLocation resource(String path) {
        return new ResourceLocation(ApocalypseZombies.MOD_ID, path);
    }

    @Override
    public ResourceLocation getModelResource(SilverBellEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(SilverBellEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(SilverBellEntity animatable) {
        return ANIMATION;
    }

    @Override
    public RenderType getRenderType(SilverBellEntity animatable, ResourceLocation texture) {
        return RenderType.entityCutoutNoCull(texture);
    }
}
