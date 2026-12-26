package com.apocalypse.zombies.client.audio;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.client.OrbitalStrikeClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * 轨道打击配音（v6.14）。
 *
 * <p>在此之前，一次轨道打击从锁定到余烬<b>一个音都不放</b> —— 画面做得再狠，静音的打击
 * 也只是在看别人打游戏。参考包（The Shooting Star Addition）真正让人「一震」的并不是它的
 * 录音文件，而是它的<b>排布</b>，这里原样搬过来：</p>
 *
 * <ul>
 *   <li>命中前约 13 tick 先把空气抽走（一段上扬的气流声）；</li>
 *   <li>命中那一 tick <b>什么都不响</b> —— 参考包靠这个留白把「亮」和「响」拉开；</li>
 *   <li>爆炸声按声速延迟到达：{@code delay = min(30, dist / 17)} tick（17 格/tick ≈ 343 m/s，
 *       就是真实声速）。所以落点越远，画面已经炸完、声音还在路上；</li>
 *   <li>坠落段的声源从天上往地上移动，声音一路压下来；</li>
 *   <li>命中之后还有三次错落的余震，而不是响一下就安静。</li>
 * </ul>
 *
 * <p>音源全部是原版录音（雷声/爆炸/铁砧/哨音/尖啸），不引入任何第三方素材。
 * 音量走「天气」滑条，配置 {@code strike_audio=false} 可整层关掉。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, value = Dist.CLIENT)
@OnlyIn(Dist.CLIENT)
public final class OrbitalStrikeAudio {

    /** 声速（格/tick）：17 ≈ 343 m/s，与参考包 HalleyFx.SOUND_SPEED 同一口径。 */
    private static final double SOUND_SPEED = 17.0D;
    /** 最长按 30 tick（1.5 秒）延迟，再远就贴着画面响，免得声音「丢了」。 */
    private static final int MAX_SOUND_DELAY = 30;
    /** 命中前排空空气的提前量（参考包是 impact - 13）。 */
    private static final int INHALE_LEAD = 13;
    /** 锁定段的瞄准 ping 间隔。 */
    private static final int PING_EVERY = 8;
    /** 坠落段移动声源的间隔。 */
    private static final int FALL_STEP = 3;
    /** 余震：命中声之后错落 9 / 17 / 28 tick 各一次，让世界慢慢安静下来。 */
    private static final int[] RUMBLE_AFTER = {9, 17, 28};

    private static UUID cueStrike;
    private static long lastElapsed = -1L;
    private static int boomTick = -1;
    private static boolean boomFired;
    private static int thudTick = -1;
    private static int waveTick = -1;
    private static int nextRumbleTick = -1;
    /** 下一次余震是第几次（-1 = 本次打击不排余震）。 */
    private static int rumbleIndex = -1;

    private OrbitalStrikeAudio() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            reset();
            return;
        }
        if (!Config.ORBITAL_STRIKE_AUDIO.get() || !OrbitalStrikeClientState.isActive()) {
            reset();
            return;
        }
        UUID id = OrbitalStrikeClientState.strikeId();
        if (!java.util.Objects.equals(id, cueStrike)) {
            reset();
            cueStrike = id;
        }
        long elapsed = OrbitalStrikeClientState.elapsed();
        if (elapsed <= lastElapsed) {
            return;
        }
        long from = Math.max(0L, lastElapsed + 1L);
        lastElapsed = elapsed;
        for (long t = from; t <= elapsed; t++) {
            step((int) t);
        }
    }

    /** 换打击 / 关掉配置 / 离开世界时把所有排期清掉（否则会留下一串孤儿 cue）。 */
    private static void reset() {
        cueStrike = null;
        lastElapsed = -1L;
        boomTick = -1;
        boomFired = false;
        thudTick = -1;
        waveTick = -1;
        nextRumbleTick = -1;
        rumbleIndex = -1;
    }

    private static void step(int t) {
        Minecraft minecraft = Minecraft.getInstance();
        BlockPos target = OrbitalStrikeClientState.target();
        if (target == null) {
            return;
        }
        int lock = OrbitalStrikeClientState.lockTicks();
        int fall = OrbitalStrikeClientState.fallTicks();
        int radius = OrbitalStrikeClientState.radius();
        int impact = lock + fall;
        double cx = target.getX() + 0.5D;
        double cy = target.getY() + 0.5D;
        double cz = target.getZ() + 0.5D;
        // 听者用相机而不是玩家本体：运镜把镜头拉走之后，距离得按镜头算才不穿帮
        Vec3 ear = minecraft.gameRenderer.getMainCamera().getPosition();
        double dist = Math.max(0.0D, ear.distanceTo(Vec3.atCenterOf(target)));
        // 弹坑越大越响；小威力打击也不会小于 0.6 倍
        float scale = Mth.clamp(radius / 40.0F, 0.6F, 3.0F);
        // 天上的声源高度：和光柱顶同一片天，听者抬头才找得到方向
        double skyY = cy + Math.max(120.0D, radius * 2.5D);

        if (t == 0) {
            // 接通链路：先是一声很远的「咔」，告诉玩家天上已经开始做事了
            play(cx, skyY, cz, SoundEvents.BEACON_ACTIVATE, 2.0F * scale, 0.55F);
            play(cx, skyY, cz, SoundEvents.SCULK_CATALYST_BLOOM, 1.4F * scale, 0.75F);
        }
        if (t < lock && t % PING_EVERY == 0) {
            // 瞄准 ping：很轻、很规律，把锁定段的等待变成「倒计时」
            play(cx, skyY, cz, SoundEvents.BEACON_POWER_SELECT, 0.9F, 1.25F);
            if (t > 0) {
                play(cx, cy, cz, SoundEvents.AMETHYST_BLOCK_CHIME, 0.55F, 0.7F);
            }
        }
        if (t == lock) {
            // 弹体出场：一声撕裂，从这里开始声音一路往下压
            play(cx, skyY, cz, SoundEvents.WARDEN_SONIC_CHARGE, 3.2F * scale, 0.75F);
        }
        if (t > lock && t < impact && (t - lock) % FALL_STEP == 0) {
            // 移动声源：位置沿「天 → 落点」下降，音调随接近升高 —— 听得出速度，而不是重复播同一声
            double k = Mth.clamp((double) (t - lock) / Math.max(1, impact - lock), 0.0D, 1.0D);
            double y = Mth.lerp(k, skyY, cy + 12.0D);
            float vol = 1.1F * scale * (0.5F + 0.9F * (float) k);
            play(cx, y, cz, SoundEvents.FIREWORK_ROCKET_BLAST, vol, 1.45F + 0.35F * (float) k);
        }
        if (t == impact - INHALE_LEAD) {
            // 抽气：命中前的一段上扬气流。它之后到命中之间我们故意什么都不放 —— 那就是留白
            play(cx, cy, cz, SoundEvents.EVOKER_CAST_SPELL, 2.4F * scale, 1.6F);
            play(cx, skyY * 0.75D + cy * 0.25D, cz, SoundEvents.ENDER_DRAGON_GROWL, 1.6F * scale, 1.7F);
        }
        if (t == impact) {
            // 命中当拍：不放任何声音（留白），只把延迟排好
            int delay = (int) Math.min(MAX_SOUND_DELAY, Math.round(dist / SOUND_SPEED));
            boomTick = t + Math.max(1, delay);
            thudTick = boomTick + 2;
            waveTick = boomTick + 5;
            rumbleIndex = 0;
            nextRumbleTick = boomTick + RUMBLE_AFTER[0];
        }
        if (!boomFired && boomTick >= 0 && t >= boomTick) {
            boomFired = true;
            // 先一道裂空的雷，再压一层爆炸本体：两者叠在一起才有「又尖又沉」的一击
            play(cx, cy, cz, SoundEvents.LIGHTNING_BOLT_THUNDER, 5.0F * scale, 0.42F);
            play(cx, cy + 1.0D, cz, SoundEvents.GENERIC_EXPLODE, 6.0F * scale, 0.32F);
        }
        if (t == thudTick) {
            // 地面闷响：比爆炸晚两拍，读起来是「先炸开、大地才沉下去」
            play(cx, cy - 1.0D, cz, SoundEvents.ANVIL_LAND, 3.2F * scale, 0.28F);
        }
        if (t == waveTick) {
            // 冲击波扫过：只在还留在爆区附近时给，远处不该感到这一下
            if (dist < radius * 3.0D) {
                play(cx, cy + 2.0D, cz, SoundEvents.WARDEN_SONIC_BOOM, 1.6F * scale, 0.4F);
            }
        }
        if (rumbleIndex >= 0 && rumbleIndex < RUMBLE_AFTER.length && t >= nextRumbleTick) {
            // 余震：落点周围随机偏移、音量递减。位置用 hash(t) 而不是真随机，
            // 这样同一 tick 的两次取样互相错开、重连后也不会变成一串重复音。
            float falloff = 1.0F - rumbleIndex * 0.28F;
            double ox = (hash(t) - 0.5D) * radius * 1.2D;
            double oz = (hash(t * 3L + 7L) - 0.5D) * radius * 1.2D;
            play(cx + ox, cy, cz + oz, SoundEvents.STONE_BREAK, 2.6F * scale * falloff, 0.42F);
            play(cx - ox * 0.6D, cy + 1.0D, cz - oz * 0.6D, SoundEvents.LAVA_EXTINGUISH,
                    1.3F * scale * falloff, 0.55F);
            rumbleIndex++;
            if (rumbleIndex < RUMBLE_AFTER.length) {
                nextRumbleTick = boomTick + RUMBLE_AFTER[rumbleIndex];
            }
        }
    }

    /** 稳定伪随机（0..1）：同一 tick 每次算出来一样，不同 strike 之间位置又不重复。 */
    private static double hash(long n) {
        long x = n * 0x5DEECE66DL + 0xBL;
        x ^= (x >>> 33);
        x *= 0xFF51AFD7ED558CCDL;
        x ^= (x >>> 33);
        return (double) (x & 0xFFFFFFL) / (double) 0x1000000L;
    }

    private static void play(double x, double y, double z, SoundEvent sound, float volume, float pitch) {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.level == null || sound == null) {
                return;
            }
            minecraft.level.playLocalSound(x, y, z, sound, SoundSource.WEATHER,
                    Mth.clamp(volume, 0.0F, 20.0F), pitch, false);
        } catch (Throwable error) {
            // 配音永远不该把游戏弄崩；真出错就静默掉这一段
            ApocalypseZombies.LOGGER.warn("[天陨] 打击配音播放失败：{}",
                    sound == null ? "?" : String.valueOf(sound.getLocation()), error);
        }
    }
}
