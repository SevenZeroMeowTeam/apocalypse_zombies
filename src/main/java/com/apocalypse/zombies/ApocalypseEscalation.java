package com.apocalypse.zombies;

import com.apocalypse.zombies.entity.AbstractEliteZombie;
import com.apocalypse.zombies.entity.CharmedZombie;
import com.apocalypse.zombies.horde.HordeManager;
import com.apocalypse.zombies.moon.MoonEventManager;
import com.apocalypse.zombies.zombie.EvolutionTier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 末日肆虐档 —— 「存活越久，末日越凶」的那条成长线。
 *
 * <p>进化等级走到 {@code max_evolution_level} 就到头了（默认 3 天一级，第 15 天封顶），之后的世界日复一日
 * 一个样。这条线接在它后面：世界每存活 {@code escalation_days} 天 +1 档，每一档同时推三件事 ——</p>
 * <ul>
 *   <li><b>血月更凶</b>：血月尸潮多一波（{@link #hordeWaves}），血月自己刷出来的怪更硬
 *       （{@link #enrage}）；</li>
 *   <li><b>僵尸更强、更进阶</b>：所有敌方僵尸（不限血月）按档位加生命 / 攻击 / 移速
 *       （{@link #fortify}），进化上限也会被抬到尸王之上（{@link #evolutionCap}）；</li>
 *   <li><b>僵尸更聪明</b>：破门率、索敌范围、同伴共享仇恨的范围、必中率都随档位上涨
 *       （{@link #doorBreakChance} 一族，由 {@code MobAiEnhanced} 取用）。</li>
 * </ul>
 *
 * <p>档位只看世界天数，不数血月来了几次；第 0 档就是旧行为，数值一点没动。</p>
 *
 * <p>属性加成是<b>固定的 UUID</b> 永久修饰符（与进化 tier 各占各的 UUID，互不覆盖）：同一只怪重复套用
 * 只会替换、不会叠加，于是僵尸每次进入世界（出生 / 区块重载）都按<b>当时</b>的档位对齐一次 ——
 * 世界变老了，老僵尸也不会永远停在出生那一档。只有血月的加成是出生时定死的，因为「是不是血月刷的」
 * 只在出生那一刻知道。</p>
 */
public final class ApocalypseEscalation {

    private static final String MODIFIER_PREFIX = ApocalypseZombies.MOD_ID + ":escalation_";

    private ApocalypseEscalation() {
    }

    // ------------------------------------------------------------------ queries

    /**
     * 当前档位：世界天数 ÷ 每档天数，封顶于 {@code escalation_max_steps}；关掉成长线时恒为 0。
     *
     * <p>天数以<b>主世界</b>为准：下界 / 末地的 {@code dayTime} 是钉死的，直接读会让那边的僵尸永远停在
     * 第 0 档。</p>
     */
    public static int getStep(Level level) {
        int daysPerStep = Config.ESCALATION_DAYS.get();
        if (daysPerStep <= 0) {
            return 0;
        }
        if (level instanceof ServerLevel server && !server.dimension().equals(Level.OVERWORLD)) {
            level = server.getServer().overworld();
        }
        long step = MoonEventManager.getWorldDay(level) / daysPerStep;
        return (int) Math.min(step, Math.max(0, Config.ESCALATION_MAX_STEPS.get()));
    }

    /** 血月之夜的档位：不是血月（含超级血月）就当 0 档，血月自己刷的怪走这条。 */
    public static int getBloodMoonStep(Level level) {
        return MoonEventManager.getMoonEvent(level).isBloodMoon() ? getStep(level) : 0;
    }

    /**
     * 这一夜血月尸潮的总波数：{@code horde_waves} + 档位 × {@code blood_moon_extra_waves_per_step}，
     * 不超过 {@link HordeManager#MAX_WAVES}，也永远不会低于配置值本身。
     */
    public static int hordeWaves(Level level) {
        int base = Config.HORDE_WAVES.get();
        int extra = getStep(level) * Config.ESCALATION_BLOOD_MOON_EXTRA_WAVES.get();
        return Mth.clamp(base + extra, base, HordeManager.MAX_WAVES);
    }

    /**
     * 世界当前的进化上限：{@code max_evolution_level}，再每 {@code zombie_tier_every_steps} 档抬 1 阶
     * （尸王 → 尸帝 → 尸祖），封顶于 {@link EvolutionTier#MAX_TIER}。
     */
    public static int evolutionCap(Level level) {
        int cap = Math.max(0, Config.MAX_EVOLUTION_LEVEL.get());
        int every = Config.ESCALATION_ZOMBIE_TIER_EVERY_STEPS.get();
        if (every > 0) {
            cap += getStep(level) / every;
        }
        return Math.min(EvolutionTier.MAX_TIER, cap);
    }

    /**
     * 这只怪吃不吃「僵尸变强 / 变聪明」的档位加成：走进化天梯的僵尸才吃。
     * 手调数值的精英（尖啸者 / 碎颅者 / 爆破者…）不进天梯，照旧不吃；美女僵尸的召奍只打僵尸、
     * 是替玩家出力的，更不能跟着变强。
     */
    public static boolean isEscalating(Entity entity) {
        return entity instanceof Zombie zombie
                && !(zombie instanceof AbstractEliteZombie)
                && !(zombie instanceof CharmedZombie);
    }

    // ------------------------------------------------------------------ attributes

    /** 血月自己刷出来的怪（尸潮的波 + 主动刷怪）按今晚的档位再加一层；0 档什么都不做。 */
    public static void enrage(Mob mob, int step) {
        if (step <= 0) {
            return;
        }
        apply(mob, "blood_moon_", step,
                Config.ESCALATION_BLOOD_MOON_HEALTH.get(),
                Config.ESCALATION_BLOOD_MOON_DAMAGE.get(),
                Config.ESCALATION_BLOOD_MOON_SPEED.get());
    }

    /** 所有敌方僵尸按当前档位加生命 / 攻击 / 移速；0 档、或不吃加成的僵尸（见 {@link #isEscalating}）什么都不做。 */
    public static void fortify(Zombie zombie, int step) {
        if (step <= 0 || !isEscalating(zombie)) {
            return;
        }
        apply(zombie, "zombie_", step,
                Config.ESCALATION_ZOMBIE_HEALTH.get(),
                Config.ESCALATION_ZOMBIE_DAMAGE.get(),
                Config.ESCALATION_ZOMBIE_SPEED.get());
    }

    /**
     * 把 {@code step} 档的倍率烙到一只怪身上：三项各占一把固定的 UUID，数值没变就跳过。
     *
     * @return 这次有没有改动属性
     */
    private static boolean apply(Mob mob, String slot, int step,
                                 double healthPerStep, double damagePerStep, double speedPerStep) {
        float before = mob.getMaxHealth();
        boolean changed = setModifier(mob, Attributes.MAX_HEALTH, slot + "health", step * healthPerStep);
        changed |= setModifier(mob, Attributes.ATTACK_DAMAGE, slot + "damage", step * damagePerStep);
        changed |= setModifier(mob, Attributes.MOVEMENT_SPEED, slot + "speed", step * speedPerStep);
        if (changed && mob.getHealth() > 0.0F) {
            // 生命上限变了，当前血量按原来的比例跟上：刚出生的仍是满血，带伤的也不会白捡一次治疗。
            float ratio = before > 0.0F ? mob.getHealth() / before : 1.0F;
            mob.setHealth(Mth.clamp(mob.getMaxHealth() * ratio, 1.0F, mob.getMaxHealth()));
        }
        return changed;
    }

    /** Deterministic modifier UUID per slot so repeated applications replace rather than stack. */
    private static boolean setModifier(Mob mob, Attribute attribute, String key, double amount) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance == null || amount <= 0.0D) {
            return false;
        }
        UUID id = modifierId(key);
        AttributeModifier existing = instance.getModifier(id);
        if (existing != null) {
            if (existing.getAmount() == amount) {
                return false;
            }
            instance.removeModifier(id);
        }
        instance.addPermanentModifier(new AttributeModifier(id, MODIFIER_PREFIX + key,
                amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
        return true;
    }

    private static UUID modifierId(String key) {
        return UUID.nameUUIDFromBytes((MODIFIER_PREFIX + key).getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ smarts
    //
    // 下面四个都是「ai_enhance 的基础值 + 档位加成」。两条共同的规矩：
    //   1. 只给走进化天梯的僵尸（{@link #isEscalating}），精英与召奍拿到的仍是基础值；
    //   2. 基础概率 / 开关是 0 就原样返回 0 —— 管理员关掉的东西，成长线不替他打开。

    /** 破门率：血月那一档（或平日那一档），再加上档位加成，封顶 100%。 */
    public static double doorBreakChance(Zombie zombie, boolean bloodMoon) {
        double base = bloodMoon ? Config.AI_DOOR_BREAK_BLOOD_MOON.get() : Config.AI_DOOR_BREAK_CHANCE.get();
        if (base <= 0.0D || !isEscalating(zombie)) {
            return base;
        }
        return Math.min(1.0D, base + getStep(zombie.level()) * Config.ESCALATION_AI_DOOR_BREAK.get());
    }

    /** 索敌范围在 {@code ai_enhance.follow_range} 之上每档多出多少格（0 = 不多）。 */
    public static double followRangeBonus(Zombie zombie) {
        return isEscalating(zombie) ? getStep(zombie.level()) * Config.ESCALATION_AI_FOLLOW_RANGE.get() : 0.0D;
    }

    /** 同伴共享仇恨的范围：{@code ai_enhance.aggro_radius} + 档位加成。 */
    public static double aggroRadius(Monster monster) {
        double base = Config.AI_AGGRO_RADIUS.get();
        return monster instanceof Zombie zombie && isEscalating(zombie)
                ? base + getStep(zombie.level()) * Config.ESCALATION_AI_AGGRO_RADIUS.get()
                : base;
    }

    /** 必中率：{@code ai_enhance.sure_hit_chance} + 档位加成，封顶 100%。 */
    public static double sureHitChance(Mob mob) {
        double base = Config.AI_SURE_HIT_CHANCE.get();
        if (base <= 0.0D || !(mob instanceof Zombie zombie) || !isEscalating(zombie)) {
            return base;
        }
        return Math.min(1.0D, base + getStep(zombie.level()) * Config.ESCALATION_AI_SURE_HIT.get());
    }
}
