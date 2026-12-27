package com.apocalypse.zombies.client.model;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import software.bernie.geckolib.model.GeoModel;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.entity.FxEliteZombie;

/**
 * 技能特效女僵尸共用的 GeckoLib 模型入口：一份类，按生物名指向各自的三份资源。
 *
 * <p>苍白百合与午夜辫是同一类资源（AutoMods 出的同一套导出格式：人形骨骼 + 裸名剪辑 +
 * 一张 64/128 图集），差别只在路径，所以不做两个几乎重复的类。{@code geo/} 下的文件名
 * 已经由 {@code tools/autopack_import.py} 统一改成生物名（两份源导出都叫 {@code v2.geo.json}、
 * identifier 都是 {@code geometry.v2}，直接拷进去会撞名）。</p>
 *
 * <p>渲染类型和猫耳娘/银铃一致用 {@code entityCutoutNoCull}：刘海、裙褶、缎带都是薄片，
 * 不透明管线会把缝填实、背面剔除还会从裙褶内侧看穿。</p>
 */
public class FxMobGeoModel extends GeoModel<FxEliteZombie> {

    private final ResourceLocation model;
    private final ResourceLocation texture;
    private final ResourceLocation animation;

    public FxMobGeoModel(String mobKey) {
        this.model = new ResourceLocation(ApocalypseZombies.MOD_ID, "geo/" + mobKey + ".geo.json");
        this.texture = new ResourceLocation(ApocalypseZombies.MOD_ID, "textures/entity/" + mobKey + ".png");
        this.animation = new ResourceLocation(ApocalypseZombies.MOD_ID,
                "animations/" + mobKey + ".animation.json");
    }

    @Override
    public ResourceLocation getModelResource(FxEliteZombie animatable) {
        return this.model;
    }

    @Override
    public ResourceLocation getTextureResource(FxEliteZombie animatable) {
        return this.texture;
    }

    @Override
    public ResourceLocation getAnimationResource(FxEliteZombie animatable) {
        return this.animation;
    }

    @Override
    public RenderType getRenderType(FxEliteZombie animatable, ResourceLocation texture) {
        return RenderType.entityCutoutNoCull(texture);
    }
}
