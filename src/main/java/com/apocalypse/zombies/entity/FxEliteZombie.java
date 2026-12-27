package com.apocalypse.zombies.entity;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import com.apocalypse.zombies.client.renderer.SkillFxSpec;

/**
 * 带「技能特效图层表」的精英僵尸公共层：苍白百合与午夜辫。
 *
 * <p>两只都是纯 GeckoLib 人形怪，特效都走 {@link SkillFxSpec} 的表驱动，所以把四件麻烦事
 * 收在这一层，子类只管「哪一招、什么条件、命中干什么」：</p>
 * <ul>
 *   <li><b>技能轮转</b>：驱动器只有一个槽位和一个冷却计时器（见 {@link EliteAbilityDriver}），
 *       所以每招的独立冷却得自己记账；{@link #canStartAbility()} 里再加「条件不成立就数满跳过」
 *       的兜底，否则玩家整场不贴身会把剩下的技能全部锁死（{@code BrideZombie} 6.10 就踩过）。</li>
 *   <li><b>TARGET 锚点</b>：{@link #DATA_FX_ANCHOR} 在起手那一 tick 把目标脚下的方块坐标冻结
 *       下来同步给客户端。冻结而不是逐帧跟随，是为了让法阵、蛛网、枪阵落在「起手时那个位置」——
 *       靠走位躲开地板技是有效操作，跟着人跑就不是了。</li>
 *   <li><b>近战剪辑</b>：精英的普通攻击没有走技能系统（原版 {@code MeleeAttackGoal} 直接
 *       {@code doHurtTarget}），所以另开一条 {@code melee} 控制器：命中那一 tick 把
 *       {@link #DATA_MELEE_TICK} 写成当前 tickCount，客户端在窗口内播近战剪辑。
 *       抄的是 {@code SilverBellEntity} 的 WORK_ATTACK 那套做法。</li>
 *   <li><b>动画控制器</b>：{@code movement}（idle/walk/run）+ {@code cast}（按技能切剪辑）+
 *       {@code melee}。剪辑名由子类的 {@link #castClip(EliteAbility)} / {@link #meleeClip()} /
 *       {@link #moveClip(boolean)} 给，必须与 {@code animations/<mob>.animation.json} 里的键完全
 *       一致（裸名，没有 {@code animation.} 前缀 —— {@code autopack_import.py --check} 会验）。</li>
 * </ul>
 *
 * <p>特效本身不在这里画：骨骼挂点走 {@link com.apocalypse.zombies.client.renderer.SkillFxLayer}，
 * 世界挂点走 {@link com.apocalypse.zombies.client.renderer.MobSkillFx}，两边只读
 * {@link #fxKey()} / {@link #getAbility()} / {@link #fxProgress(float)} / {@link #fxAnchorOrNone()}。</p>
 */
public abstract class FxEliteZombie extends AbstractEliteZombie implements GeoEntity {

    /** TARGET 锚点（起手瞬间冻结的目标脚下方块）。{@code OPTIONAL_BLOCK_POS} 有原版先例：潜影贝。 */
    private static final EntityDataAccessor<Optional<BlockPos>> DATA_FX_ANCHOR =
            SynchedEntityData.defineId(FxEliteZombie.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);

    /** 最近一次近战命中的 tickCount；-1 = 还没打过。客户端按它算近战剪辑该不该播。 */
    private static final EntityDataAccessor<Integer> DATA_MELEE_TICK =
            SynchedEntityData.defineId(FxEliteZombie.class, EntityDataSerializers.INT);

    /** 轮转到的槽位条件连续不成立多少 tick 就跳过（同 {@code BrideZombie} 的口径）。 */
    private static final int ROTATION_SKIP_TICKS = 60;

    /** 两次起手之间的最短间隔（tick）；每招另有独立冷却。 */
    private static final int ROTATION_GAP = 24;

    /** 近战窗口（tick）：够放最短的那段近战剪辑（swing_hand 0.4s = 8 tick）再留点余量。 */
    private static final int MELEE_WINDOW = 14;

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    /** 与 {@link #rotation()} 等长的独立冷却；首 tick 按表长补齐。 */
    private int[] skillCooldown = new int[0];
    private int rotationIndex;
    private int rotationStallTicks;

    protected FxEliteZombie(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
    }

    // ------------------------------------------------------------------ 子类契约

    /** 本生物在 {@link SkillFxSpec} 里的表键（{@code pale_lily} / {@code midnight_braid}）。 */
    public abstract String fxKey();

    /** 轮转表，顺序就是释放顺序。 */
    protected abstract EliteAbility[] rotation();

    /** 与 {@link #rotation()} 一一对应的独立冷却（tick）。 */
    protected abstract int[] rotationGaps();

    /** 这一槽现在条件成立吗？距离、目标、自身血量都写在这里。 */
    protected abstract boolean slotReady(int index);

    /** 该技能播哪段剪辑；返回 null 表示这一招不占动画（特效照播）。 */
    protected abstract String castClip(EliteAbility ability);

    /** 该技能的剪辑播放速度（剪辑原长和技能时长不一定相等，靠它把命中点对上）。 */
    protected abstract float castSpeed(EliteAbility ability);

    /** 普通近战播哪段剪辑。 */
    protected abstract String meleeClip();

    /** 近战剪辑的速度（剪辑原长多半不等于 {@link #MELEE_WINDOW}，靠它对齐）。默认 1.0。 */
    protected float meleeSpeed() {
        return 1.0F;
    }

    /** 常规步态：{@code running} 为真用小跑，否则走路；站定时调用方不会播。 */
    protected abstract String walkClip(boolean running);

    /** 站定时的剪辑（呼吸/摆动）。 */
    protected abstract String idleClip();

    // ------------------------------------------------------------------ 同步数据

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.getEntityData().define(DATA_FX_ANCHOR, Optional.empty());
        this.getEntityData().define(DATA_MELEE_TICK, -1);
    }

    /** 起手瞬间冻结目标脚下的方块；没目标就清空，让客户端退回「身前」。 */
    protected void freezeAnchor() {
        LivingEntity target = this.getTarget();
        if (target == null || !target.isAlive()) {
            this.getEntityData().set(DATA_FX_ANCHOR, Optional.empty());
            return;
        }
        this.getEntityData().set(DATA_FX_ANCHOR,
                Optional.of(BlockPos.containing(target.getX(), target.getY(), target.getZ())));
    }

    /** 客户端读冻结锚点；空表示没冻住（退回身前方向）。 */
    public Optional<BlockPos> fxAnchorOrNone() {
        return this.getEntityData().get(DATA_FX_ANCHOR);
    }

    /** 锚点方块的中心 X（法阵、蛛网、枪阵的落点基准）。 */
    public static double anchorX(BlockPos pos) {
        return pos.getX() + 0.5D;
    }

    /** 锚点方块的中心 Z。 */
    public static double anchorZ(BlockPos pos) {
        return pos.getZ() + 0.5D;
    }

    /** 客户端读：当前这一招的进度（0..1）；没在施法返回 -1。 */
    public float fxProgress(float partialTick) {
        EliteAbility ability = this.getAbility();
        if (ability.isIdle()) {
            return -1.0F;
        }
        float tick = (float) this.getAbilityTick() + partialTick;
        return Mth.clamp(tick / (float) ability.getDuration(), 0.0F, 1.0F);
    }

    // ------------------------------------------------------------------ 轮转

    @Override
    protected EliteAbility ability() {
        EliteAbility[] rotation = rotation();
        return rotation.length == 0 ? EliteAbility.NONE : rotation[this.rotationIndex % rotation.length];
    }

    @Override
    protected int abilityCooldownTicks() {
        return ROTATION_GAP;
    }

    /**
     * 轮转到的技能没在自己冷却 + 该槽条件成立，才允许起手。
     *
     * <p>冷却中的槽「等」而不「跳」：技能顺序不能乱。条件不成立是另一回事，数满
     * {@link #ROTATION_SKIP_TICKS} 就跳过这一槽，免得玩家在远处把她所有技能一起锁死。</p>
     */
    @Override
    protected boolean canStartAbility() {
        EliteAbility[] rotation = rotation();
        if (rotation.length == 0) {
            return false;
        }
        if (this.skillCooldown.length != rotation.length) {
            this.skillCooldown = new int[rotation.length];
        }
        int index = this.rotationIndex % rotation.length;
        if (this.skillCooldown[index] > 0) {
            this.rotationStallTicks = 0;
            return false;
        }
        if (this.slotReady(index)) {
            this.rotationStallTicks = 0;
            return true;
        }
        if (++this.rotationStallTicks >= ROTATION_SKIP_TICKS) {
            this.rotationStallTicks = 0;
            this.rotationIndex = (this.rotationIndex + 1) % rotation.length;
        }
        return false;
    }

    /** 起手那一 tick：冻结 TARGET 锚点。子类重写时记得调用 super。 */
    @Override
    protected void onAbilityStart() {
        this.freezeAnchor();
    }

    /** 收招：本招进独立冷却、轮转前进、清掉锚点（客户端才不会把法阵留在原地）。 */
    @Override
    protected void onAbilityEnd(EliteAbility finished) {
        EliteAbility[] rotation = rotation();
        int[] gaps = rotationGaps();
        if (rotation.length > 0 && this.skillCooldown.length == rotation.length) {
            int index = this.rotationIndex % rotation.length;
            if (index < gaps.length) {
                this.skillCooldown[index] = gaps[index];
            }
            this.rotationIndex = (this.rotationIndex + 1) % rotation.length;
        }
        this.getEntityData().set(DATA_FX_ANCHOR, Optional.empty());
    }

    /** 干等到锁死也换下一槽（驱动器兜底），别让整张轮转停在一招收不了手上。 */
    @Override
    protected void onAbilityStarved() {
        EliteAbility[] rotation = rotation();
        this.rotationStallTicks = 0;
        if (rotation.length > 0) {
            this.rotationIndex = (this.rotationIndex + 1) % rotation.length;
        }
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        for (int i = 0; i < this.skillCooldown.length; i++) {
            if (this.skillCooldown[i] > 0) {
                this.skillCooldown[i]--;
            }
        }
    }

    // ------------------------------------------------------------------ 近战

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hurt = super.doHurtTarget(target);
        if (hurt && !this.level().isClientSide) {
            this.getEntityData().set(DATA_MELEE_TICK, this.tickCount);
        }
        return hurt;
    }

    /** 近战剪辑的进度（0..1）；不在窗口内返回 -1。 */
    public float meleeProgress(float partialTick) {
        int since = this.getEntityData().get(DATA_MELEE_TICK);
        if (since < 0 || this.isCasting()) {
            return -1.0F;
        }
        float age = (float) this.tickCount - (float) since + partialTick;
        return age < 0.0F || age > (float) MELEE_WINDOW ? -1.0F : age / (float) MELEE_WINDOW;
    }

    // ------------------------------------------------------------------ GeckoLib

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "movement", 3, FxEliteZombie::movementAnimation));
        controllers.add(new AnimationController<>(this, "cast", 1, FxEliteZombie::castAnimation));
        controllers.add(new AnimationController<>(this, "melee", 2, FxEliteZombie::meleeAnimation));
    }

    /** 静置 / 走路 / 小跑；施法期间整体让位，免得腿和上半身各走各的。 */
    private static PlayState movementAnimation(AnimationState<FxEliteZombie> state) {
        FxEliteZombie mob = state.getAnimatable();
        if (mob.isCasting()) {
            return PlayState.STOP;
        }
        if (!state.isMoving()) {
            return state.setAndContinue(RawAnimation.begin().thenLoop(mob.idleClip()));
        }
        // 追到 9 格内改走路：模型的走/跑两段刚好对应「赶路」和「逼近」
        LivingEntity target = mob.getTarget();
        boolean run = target != null && mob.distanceToSqr(target) > 81.0D;
        state.setControllerSpeed(run ? 1.15F : 1.0F);
        return state.setAndContinue(RawAnimation.begin().thenLoop(mob.walkClip(run)));
    }

    /** 施法：轮到哪一招播哪段，速度按 {@link #castSpeed(EliteAbility)} 对齐命中点。 */
    private static PlayState castAnimation(AnimationState<FxEliteZombie> state) {
        FxEliteZombie mob = state.getAnimatable();
        EliteAbility ability = mob.getAbility();
        String clip = ability.isIdle() ? null : mob.castClip(ability);
        if (clip == null) {
            return PlayState.STOP;
        }
        state.setControllerSpeed(Mth.clamp(mob.castSpeed(ability), 0.2F, 4.0F));
        return state.setAndContinue(RawAnimation.begin().thenPlay(clip));
    }

    /** 普通近战：命中后的一小段窗口里播一次，不在窗口内就交还给 movement。 */
    private static PlayState meleeAnimation(AnimationState<FxEliteZombie> state) {
        FxEliteZombie mob = state.getAnimatable();
        if (mob.meleeProgress(0.0F) < 0.0F) {
            return PlayState.STOP;
        }
        state.setControllerSpeed(Mth.clamp(mob.meleeSpeed(), 0.2F, 4.0F));
        return state.setAndContinue(RawAnimation.begin().thenPlay(mob.meleeClip()));
    }
}
