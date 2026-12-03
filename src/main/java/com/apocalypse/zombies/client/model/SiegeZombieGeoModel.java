package com.apocalypse.zombies.client.model;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.client.ClientZombieTiers;
import com.apocalypse.zombies.entity.SiegeZombie;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/**
 * 攻城僵尸 —— 三副外形，按进化 tier 切换。
 *
 * <p>外形是 tier 的纯函数：tier 0–1 游荡者（破布、瘦）、2–3 掘墙者（加厚肩甲、砸墙的粗臂）、
 * 4–5 攻城工兵（铁板、护目镜、背上的工具箱）。客户端只认
 * {@link ClientZombieTiers} 里 {@code ZombieTierPacket} 同步过来的数字，服务端不需要额外的
 * 外观字段 —— 这保证了「存档重进后 tier 复原 ⇒ 外形一起复原」。</p>
 *
 * <p>三套资源各自带一份动画文件，但<b>剪辑名必须完全一致</b>
 * （{@code idle / walk / attack / smash / build}）：实体类里的
 * {@link SiegeZombie} 控制器常量是单一来源，任何一套少了某个剪辑，
 * 那副外形在那个动作上都会静默退回 rest 姿态。</p>
 */
public class SiegeZombieGeoModel extends GeoModel<SiegeZombie> {

    /** 阶段边界：tier ≥ 4 是工兵，tier ≥ 2 是掘墙者，其余是游荡者。 */
    public static final int STAGE_BREAKER_FROM_TIER = 2;
    public static final int STAGE_ENGINEER_FROM_TIER = 4;

    private static final ResourceLocation[] MODELS = {
            resource("geo/siege_wanderer.geo.json"),
            resource("geo/siege_breaker.geo.json"),
            resource("geo/siege_engineer.geo.json"),
    };
    private static final ResourceLocation[] TEXTURES = {
            resource("textures/entity/siege/siege_wanderer.png"),
            resource("textures/entity/siege/siege_breaker.png"),
            resource("textures/entity/siege/siege_engineer.png"),
    };
    private static final ResourceLocation[] ANIMATIONS = {
            resource("animations/siege_wanderer.animation.json"),
            resource("animations/siege_breaker.animation.json"),
            resource("animations/siege_engineer.animation.json"),
    };

    private static ResourceLocation resource(String path) {
        return new ResourceLocation(ApocalypseZombies.MOD_ID, path);
    }

    /** 客户端按实体 id 查同步来的 tier，再折算成阶段下标。 */
    public static int stageFor(SiegeZombie zombie) {
        int tier = ClientZombieTiers.get(zombie.getId());
        if (tier >= STAGE_ENGINEER_FROM_TIER) {
            return 2;
        }
        return tier >= STAGE_BREAKER_FROM_TIER ? 1 : 0;
    }

    @Override
    public ResourceLocation getModelResource(SiegeZombie animatable) {
        return MODELS[stageFor(animatable)];
    }

    @Override
    public ResourceLocation getTextureResource(SiegeZombie animatable) {
        return TEXTURES[stageFor(animatable)];
    }

    @Override
    public ResourceLocation getAnimationResource(SiegeZombie animatable) {
        return ANIMATIONS[stageFor(animatable)];
    }

    /**
     * 体块是薄板/方盒拼的，剔背面会在内壁透出背景；贴图里没有需要硬切的半透明区域，
     * 但边角有 alpha 抠洞（破布的撕裂边），所以 cutout + 不剔背面。
     */
    @Override
    public RenderType getRenderType(SiegeZombie animatable, ResourceLocation texture) {
        return RenderType.entityCutoutNoCull(texture);
    }
}
