package com.apocalypse.zombies.client.renderer;

import net.minecraft.client.renderer.entity.EntityRendererProvider;

import software.bernie.geckolib.renderer.GeoEntityRenderer;

import com.apocalypse.zombies.client.model.SilverBellGeoModel;
import com.apocalypse.zombies.entity.SilverBellEntity;

/**
 * 银铃的渲染器：GeckoLib 骨骼模型 + 网格层（镐 / 锤 / 洒水壶都画在骨骼里，
 * 由动画的 scale 关键帧决定出现与否）。
 */
public class SilverBellGeoRenderer extends GeoEntityRenderer<SilverBellEntity> {

    public SilverBellGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new SilverBellGeoModel());
        this.shadowRadius = 0.5F;
        this.addRenderLayer(new SilverBellMeshLayer(this));
    }
}
