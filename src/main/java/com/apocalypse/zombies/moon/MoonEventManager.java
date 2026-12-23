package com.apocalypse.zombies.moon;

import com.apocalypse.zombies.ApocalypseEscalation;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.client.ClientMoonState;
import com.apocalypse.zombies.horde.HordeManager;
import com.apocalypse.zombies.network.MoonSyncPacket;
import com.apocalypse.zombies.network.NetworkHandler;
import com.apocalypse.zombies.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.PacketDistributor;

/**
 * Drives the apocalypse clock: rolls a moon at dusk, holds it until dawn, applies whatever that
 * moon does to the world, and forwards everything to clients.
 *
 * <p>Timeline used throughout (vanilla day time): 13000 is the moment night properly falls and
 * 23000 is first light, so "until dawn" means 23000.</p>
 */
public final class MoonEventManager {

    /** Night begins; mobs start spawning and the moon roll happens here. */
    public static final long NIGHT_START = 13000L;
    /** First light; every lunar event expires. */
    public static final long DAWN = 23000L;

    /** How often (in ticks) moon-bound buffs are refreshed. */
    private static final int EFFECT_REFRESH_INTERVAL = 40;
    /** How often crops are force-grown; super moons are faster, see {@link #cropGrowthInterval}. */
    private static final int CROP_INTERVAL = 20;

    private MoonEventManager() {
    }

    // ------------------------------------------------------------------ queries

    /** The moon above the given level. Only the overworld has a sky worth talking about. */
    public static MoonEvent getMoonEvent(Level level) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return MoonEvent.NONE;
        }
        if (level.isClientSide()) {
            return ClientMoonState.getMoonEvent();
        }
        return ApocalypseData.get((ServerLevel) level).getMoonEvent();
    }

    /** How far the zombie population has evolved; derived from the world's age in days. */
    public static int getEvolutionLevel(ServerLevel level) {
        return ApocalypseData.get(level).getEvolutionLevel();
    }

    public static int getEvolutionLevel(Level level) {
        return level instanceof ServerLevel server ? getEvolutionLevel(server) : ClientMoonState.getEvolutionLevel();
    }

    /** Days the world has been running, counting the first day as day zero. */
    public static long getWorldDay(Level level) {
        return level.getDayTime() / 24000L;
    }

    // ------------------------------------------------------------------ ticking

    /** Called once per level tick on the logical server. */
    public static void tick(ServerLevel level) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        ApocalypseData data = ApocalypseData.get(level);

        long time = level.getDayTime();
        long day = time / 24000L;
        long timeOfDay = time % 24000L;
        boolean night = timeOfDay >= NIGHT_START && timeOfDay < DAWN;

        if (night) {
            if (data.getLastRolledDay() != day) {
                data.setLastRolledDay(day);
                // 默认走 Crafting Dead 的 28 天日历（forDay 是 1 起始天数口径，故 +1）；
                // 关掉开关才退回旧的随机掷骰。
                MoonEvent tonight = Config.LUNAR_SCHEDULE_ENABLED.get()
                        ? MoonEvent.forDay(day + 1L)
                        : roll(level.getRandom());
                raiseMoon(level, data, tonight, true);
            }
        } else if (data.getMoonEvent().isActive()) {
            lowerMoon(level, data);
        }

        // 进化等级按天数爬到 max_evolution_level 为止；末日肆虐档走到了，上限还会继续往上抬（尸帝 / 尸祖）。
        int expectedEvolution = Math.min(ApocalypseEscalation.evolutionCap(level),
                (int) (day / Math.max(1, Config.DAYS_PER_EVOLUTION_LEVEL.get())));
        if (expectedEvolution != data.getEvolutionLevel()) {
            data.setEvolutionLevel(expectedEvolution);
            sync(level, data);
        }

        MoonEvent active = data.getMoonEvent();
        if (active.isActive()) {
            switch (active.getEffect()) {
                case LUCK -> applyLuck(level, active);
                case CROP_GROWTH -> growCrops(level, active);
                default -> {
                }
            }
            if (active.isBloodMoon()) {
                spawnBloodMoonWave(level);
            }
        }
    }

    /** 上一次血月刷怪的 tick（全局节流）。 */
    private static long lastBloodSpawn;

    /**
     * 血月的「主动刷怪」：按 {@code blood_moon_spawn_interval} 节流，在每名玩家周围 20~40 格外
     * 找能站人的位置放 {@code blood_moon_spawn_count} 只僵尸。
     *
     * <p>刷出来的怪会吃尸潮进化系统的倍率，所以血月夜里这些家伙自然比平时凶；存活越久
     * 肆虐档越高，它们还会再硬一点（{@link ApocalypseEscalation}）。</p>
     */
    private static void spawnBloodMoonWave(ServerLevel level) {
        if (!Config.BLOOD_MOON_SPAWN_ENABLED.get()) {
            return;
        }
        long now = level.getGameTime();
        if (now - lastBloodSpawn < Config.BLOOD_MOON_SPAWN_INTERVAL.get()) {
            return;
        }
        lastBloodSpawn = now;
        int perPlayer = Config.BLOOD_MOON_SPAWN_COUNT.get();
        for (ServerPlayer player : level.players()) {
            for (int i = 0; i < perPlayer; i++) {
                net.minecraft.util.RandomSource random = level.getRandom();
                double angle = random.nextDouble() * Math.PI * 2.0D;
                double dist = 20.0D + random.nextDouble() * 20.0D;
                int x = net.minecraft.util.Mth.floor(player.getX() + Math.cos(angle) * dist);
                int z = net.minecraft.util.Mth.floor(player.getZ() + Math.sin(angle) * dist);
                int y = level.getHeight(
                        net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(x, y, z);
                if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above()) || level.isEmptyBlock(pos.below())) {
                    continue;
                }
                // 血月是攻城单位的主场：按进化等级掺入爆破者与攻城僵尸，剩下的仍是普通僵尸
                // （普通僵尸靠进化系统的倍率自然变凶）。
                net.minecraft.world.entity.monster.Zombie zombie = createBloodMoonMob(level, random, pos);
                if (zombie == null) {
                    continue;
                }
                zombie.moveTo(x + 0.5D, y, z + 0.5D, random.nextFloat() * 360.0F, 0.0F);
                zombie.finalizeSpawn(level, level.getCurrentDifficultyAt(pos),
                        net.minecraft.world.entity.MobSpawnType.EVENT, null, null);
                // 存活越久血月越凶：按今晚的肆虐档烙上加成（第 0 档什么都不做）。
                ApocalypseEscalation.enrage(zombie, ApocalypseEscalation.getBloodMoonStep(level));
                level.addFreshEntity(zombie);
            }
        }
    }

    /** 血月一波里刷出来的那一只：爆破者 > 攻城僵尸 > 普通僵尸，按配置概率与进化等级决定。 */
    private static net.minecraft.world.entity.monster.Zombie createBloodMoonMob(
            ServerLevel level, RandomSource random, net.minecraft.core.BlockPos pos) {
        int evolution = getEvolutionLevel(level);
        if (evolution >= Config.BOMBER_FROM_EVOLUTION_LEVEL.get()
                && random.nextDouble() < Config.BOMBER_BLOOD_MOON_CHANCE.get()) {
            net.minecraft.world.entity.monster.Zombie bomber = ModEntities.BOMBER.get().create(level);
            if (bomber != null) {
                return bomber;
            }
        }
        if (random.nextDouble() < Config.SIEGE_BLOOD_MOON_SHARE.get()) {
            net.minecraft.world.entity.monster.Zombie siege = ModEntities.SIEGE_ZOMBIE.get().create(level);
            if (siege != null) {
                return siege;
            }
        }
        return net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
    }

    /** Rolls the night's moon using the configured weights; whatever is left is an ordinary night. */
    public static MoonEvent roll(RandomSource random) {
        double roll = random.nextDouble();
        double cursor = 0.0D;
        cursor += Config.BLOOD_MOON_CHANCE.get();
        if (roll < cursor) {
            return MoonEvent.BLOOD_MOON;
        }
        cursor += Config.SUPER_BLOOD_MOON_CHANCE.get();
        if (roll < cursor) {
            return MoonEvent.SUPER_BLOOD_MOON;
        }
        cursor += Config.YELLOW_MOON_CHANCE.get();
        if (roll < cursor) {
            return MoonEvent.YELLOW_MOON;
        }
        cursor += Config.SUPER_YELLOW_MOON_CHANCE.get();
        if (roll < cursor) {
            return MoonEvent.SUPER_YELLOW_MOON;
        }
        cursor += Config.BLUE_MOON_CHANCE.get();
        if (roll < cursor) {
            return MoonEvent.BLUE_MOON;
        }
        cursor += Config.SUPER_BLUE_MOON_CHANCE.get();
        if (roll < cursor) {
            return MoonEvent.SUPER_BLUE_MOON;
        }
        return MoonEvent.NONE;
    }

    /** Forces a specific moon (commands, tests) without rolling. */
    public static void forceMoon(ServerLevel level, MoonEvent event) {
        ApocalypseData data = ApocalypseData.get(level);
        data.setLastRolledDay(getWorldDay(level));
        raiseMoon(level, data, event, false);
    }

    private static void raiseMoon(ServerLevel level, ApocalypseData data, MoonEvent event, boolean rolled) {
        data.setMoonEvent(event);
        sync(level, data);
        if (!event.isActive()) {
            return;
        }
        announce(level, event);
        maybeStartHorde(level, event);
    }

    private static void lowerMoon(ServerLevel level, ApocalypseData data) {
        MoonEvent previous = data.getMoonEvent();
        data.setMoonEvent(MoonEvent.NONE);
        sync(level, data);
        HordeManager.stop(level, false);
        if (previous.isActive()) {
            for (ServerPlayer player : level.players()) {
                player.sendSystemMessage(Component.translatable("moon.apocalypse_zombies.set",
                        previous.getDisplayName()));
            }
        }
    }

    // ------------------------------------------------------------------ world effects

    /** Blue moon blessing: Luck, refreshed so it lasts exactly as long as the moon does. */
    private static void applyLuck(ServerLevel level, MoonEvent moon) {
        if (level.getGameTime() % EFFECT_REFRESH_INTERVAL != 0) {
            return;
        }
        int amplifier = moon.getEffectAmplifier();
        for (ServerPlayer player : level.players()) {
            player.addEffect(new MobEffectInstance(MobEffects.LUCK,
                    EFFECT_REFRESH_INTERVAL * 3, amplifier, false, true, true));
        }
    }

    /**
     * Yellow moon blessing: crops in the area around every player are force-grown all night.
     * Super yellow moons reach further and fire more often.
     */
    private static void growCrops(ServerLevel level, MoonEvent moon) {
        int interval = moon.isSuperMoon() ? CROP_INTERVAL : CROP_INTERVAL * 2;
        if (level.getGameTime() % interval != 0) {
            return;
        }
        boolean big = moon.isSuperMoon();
        int radius = big ? 32 : 20;
        int attempts = big ? 60 : 28;

        RandomSource random = level.getRandom();
        for (ServerPlayer player : level.players()) {
            for (int i = 0; i < attempts; i++) {
                BlockPos pos = player.blockPosition().offset(
                        random.nextInt(radius * 2 + 1) - radius,
                        random.nextInt(13) - 6,
                        random.nextInt(radius * 2 + 1) - radius);
                if (!level.hasChunkAt(pos)) {
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                if (state.getBlock() instanceof BonemealableBlock bonemealable
                        && bonemealable.isValidBonemealTarget(level, pos, state, false)
                        && bonemealable.isBonemealSuccess(level, random, pos, state)) {
                    bonemealable.performBonemeal(level, random, pos, state);
                }
            }
        }
    }

    // ------------------------------------------------------------------ hordes

    private static void maybeStartHorde(ServerLevel level, MoonEvent moon) {
        if (!Config.HORDES_ENABLED.get() || HordeManager.isActive()) {
            return;
        }
        boolean start;
        if (moon.isBloodMoon()) {
            start = Config.HORDE_ON_EVERY_BLOOD_MOON.get();
        } else {
            start = level.getRandom().nextDouble() < Config.HORDE_ON_OTHER_MOON_CHANCE.get();
        }
        if (start) {
            // 血月尸潮的波数随存活天数上涨（见 ApocalypseEscalation）；其余月亮照旧用配置值。
            HordeManager.start(level, moon.isBloodMoon() ? ApocalypseEscalation.hordeWaves(level) : Config.HORDE_WAVES.get());
        }
    }

    // ------------------------------------------------------------------ networking

    /** Pushes the current state to every client. */
    public static void sync(ServerLevel level, ApocalypseData data) {
        NetworkHandler.CHANNEL.send(PacketDistributor.ALL.noArg(),
                new MoonSyncPacket(data.getMoonEvent(), data.getEvolutionLevel()));
    }

    public static void sync(ServerLevel level) {
        sync(level, ApocalypseData.get(level));
    }

    public static void syncTo(ServerPlayer player) {
        ApocalypseData data = ApocalypseData.get((ServerLevel) player.level());
        NetworkHandler.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new MoonSyncPacket(data.getMoonEvent(), data.getEvolutionLevel()));
    }

    // ------------------------------------------------------------------ messaging

    private static void announce(ServerLevel level, MoonEvent moon) {
        SoundEvent sound = soundFor(moon);
        for (ServerPlayer player : level.players()) {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(12, 60, 24));
            player.connection.send(new ClientboundSetTitleTextPacket(moon.getDisplayName()));
            player.connection.send(new ClientboundSetSubtitleTextPacket(
                    Component.translatable(subtitleKey(moon))));
            player.sendSystemMessage(moon.getRiseMessage());
            // 存活越久血月越凶：第 0 档（旧行为）不提，免得每个血月都多一行废话。
            int step = ApocalypseEscalation.getBloodMoonStep(level);
            if (step > 0) {
                player.sendSystemMessage(Component.translatable("moon.apocalypse_zombies.menace", step));
            }
            player.playNotifySound(sound, SoundSource.AMBIENT, 1.0F, 1.0F);
        }
    }

    private static String subtitleKey(MoonEvent moon) {
        return switch (moon) {
            case BLOOD_MOON, SUPER_BLOOD_MOON -> "moon.apocalypse_zombies.subtitle.blood";
            case YELLOW_MOON, SUPER_YELLOW_MOON -> "moon.apocalypse_zombies.subtitle.yellow";
            case BLUE_MOON, SUPER_BLUE_MOON -> "moon.apocalypse_zombies.subtitle.blue";
            default -> "moon.apocalypse_zombies.subtitle.none";
        };
    }

    private static SoundEvent soundFor(MoonEvent moon) {
        return switch (moon) {
            case BLOOD_MOON -> SoundEvents.ENDER_DRAGON_GROWL;
            case SUPER_BLOOD_MOON -> SoundEvents.WITHER_SPAWN;
            case YELLOW_MOON, SUPER_YELLOW_MOON -> SoundEvents.PLAYER_LEVELUP;
            case BLUE_MOON, SUPER_BLUE_MOON -> SoundEvents.AMETHYST_BLOCK_CHIME;
            default -> SoundEvents.AMBIENT_CAVE.value();
        };
    }
}
