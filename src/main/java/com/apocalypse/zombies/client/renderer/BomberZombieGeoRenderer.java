package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.client.model.BomberZombieGeoModel;
import com.apocalypse.zombies.entity.BomberZombie;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 爆破者渲染器。影子半径给小一点：它不到两格高，0.7 的影子看起来像浮着。
 */
public class BomberZombieGeoRenderer extends GeoEntityRenderer<BomberZombie> {

    public BomberZombieGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new BomberZombieGeoModel());
        this.shadowRadius = 0.45F;
    }
}
