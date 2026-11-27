package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.client.model.SiegeZombieGeoModel;
import com.apocalypse.zombies.entity.SiegeZombie;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 攻城僵尸渲染器。
 *
 * <p>不做任何按 tier 的模型缩放：体型放大由 {@code ZombieRenderEvents} 统一按
 * {@code EvolutionTier#getRenderScale} 施加（和原版僵尸同一套），这里再加一层会乘两遍。
 * 三副外形的「大小差异」写进几何本身（游荡者 30u / 掘墙者 33u / 工兵 36u）。</p>
 */
public class SiegeZombieGeoRenderer extends GeoEntityRenderer<SiegeZombie> {

    public SiegeZombieGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new SiegeZombieGeoModel());
        this.shadowRadius = 0.5F;
    }
}
