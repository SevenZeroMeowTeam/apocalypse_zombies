package com.apocalypse.zombies.world;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.registry.ModBiomeModifiers;
import com.apocalypse.zombies.registry.ModEntities;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.common.world.MobSpawnSettingsBuilder;
import net.minecraftforge.common.world.ModifiableBiomeInfo;

/**
 * 把攻城僵尸加进主世界的怪物刷新池。
 *
 * <p>和 {@link EliteSpawnBiomeModifier} 分开一个修饰器，是为了让「攻城僵尸的稀有度」
 * 有一个独立的旋钮（{@code siege.spawn_weight}），关掉它不影响其它精英。权重同样现读
 * config，而不是写死在 {@code forge:add_spawns} 的数据包 JSON 里。</p>
 *
 * <p>一次 1 只（minCount = maxCount = 1）：它靠的是身上的能力，不是数量。成群出现的地方是
 * 血月波和尸潮，那边由 {@code MoonEventManager} / {@code HordeManager} 按比例投放。</p>
 */
public record SiegeSpawnBiomeModifier(HolderSet<Biome> biomes) implements BiomeModifier {

    public static final Codec<SiegeSpawnBiomeModifier> CODEC = RecordCodecBuilder.create(builder -> builder.group(
            Biome.LIST_CODEC.fieldOf("biomes").forGetter(SiegeSpawnBiomeModifier::biomes)
    ).apply(builder, SiegeSpawnBiomeModifier::new));

    @Override
    public void modify(Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
        if (phase != Phase.ADD || !this.biomes.contains(biome) || !Config.SIEGE_NATURAL_SPAWN.get()) {
            return;
        }
        int weight = Config.SIEGE_SPAWN_WEIGHT.get();
        if (weight <= 0) {
            return;
        }
        MobSpawnSettingsBuilder spawns = builder.getMobSpawnSettings();
        spawns.addSpawn(MobCategory.MONSTER,
                new MobSpawnSettings.SpawnerData(ModEntities.SIEGE_ZOMBIE.get(), weight, 1, 1));
    }

    @Override
    public Codec<? extends BiomeModifier> codec() {
        return ModBiomeModifiers.SIEGE_SPAWNS.get();
    }
}
