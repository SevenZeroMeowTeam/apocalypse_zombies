package com.apocalypse.zombies.client.renderer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.apocalypse.zombies.entity.EliteAbility;

/**
 * 两只女僵尸的技能特效表 —— 一行对应源特效包里的一层。
 *
 * <p>来源是 AutoMods 出的两份 vfx 包（{@code art/autopacks/pale_lily/fx.json}、
 * {@code art/autopacks/midnight_braid/fx.json}）。那份 {@code compiled.layers[].code}
 * 是它自带预览运行时（{@code prism-field-1} / {@code field-r4.3.1}，target 写的是
 * {@code java-26.4-fabric}）的算子流，1.20.1 里没有任何东西能读它，所以这里做的是
 * <b>翻译而不是搬运</b>：把源包里能落到游戏的字段原样保留 —— 图层 id、数量 count、
 * 两个颜色 color0/color1、分拍 step、中文名 —— 再把 {@code kind}（halo/quad/point/field）
 * 与 {@code mode}（0 常规 / 12 光柱 / 13 地面阵）翻译成图元种类（{@link #GLOW} 那一组常量），把
 * {@code 模型和特效怎么对上.json} 的 attach 表翻译成挂点（{@link #HAND_R} 那一组常量）。</p>
 *
 * <p><b>对账是机器做的</b>：{@code python -I tools/autopack_import.py --check} 会把这两张表的
 * id / count / color0 / color1 / step 逐条和台账比，源包有而表里没有、表里凭空多出、
 * 参数漂移，任一项都 FAIL。也就是说「特效照搬了源包」这件事是可验证的。</p>
 *
 * <p>没照搬的部分：{@code count} 在这里当<b>密度线索</b>用而不是实例数 —— 源包一根图层动辄
 * 两三百个面片，逐帧画满会把帧率吃掉一大块，所以每个图元自己按 count 折算段数/点数
 * （见 {@link FxShapes} 顶部的换算注释）。{@code size}/{@code reach}/{@code flags}
 * 是源包没有的字段（它靠算子流自己定），按 1.20.1 的观感手工调。</p>
 */
public final class SkillFxSpec {

    /**
     * 图元种类。每一枚都在 {@link FxShapes} 里有对应的一次绘制函数。
     *
     * <p>用 int 常量而不是枚举：对账脚本要在表里看到裸名字（{@code L("id", GLOW, HAND_R, …)}），
     * 而同一编译单元里的嵌套枚举常量必须带前缀（{@code Shape.GLOW}），那个形状对账脚本认不了。</p>
     */
    public static final int GLOW = 0, FLASH = 1, DOTS = 2, CLAW = 3, ARCS = 4, RING = 5,
            SWEEP = 6, STREAK = 7, TRAIL = 8, SPIRAL = 9, SHARDS = 10, STAR = 11,
            SEAL = 12, TICKS = 13, HEX = 14, RUNES = 15, WEB = 16, LENS = 17,
            LANCE = 18, BEAM = 19, BOLT = 20, PETAL = 21, STALK = 22;

    /** 图元名（调试指令与门禁输出用，下标 == 常量值）。 */
    public static final String[] SHAPE_NAMES = {
            "GLOW", "FLASH", "DOTS", "CLAW", "ARCS", "RING", "SWEEP", "STREAK", "TRAIL", "SPIRAL",
            "SHARDS", "STAR", "SEAL", "TICKS", "HEX", "RUNES", "WEB", "LENS", "LANCE", "BEAM",
            "BOLT", "PETAL", "STALK"};

    /**
     * 挂点。前三个走 {@link SkillFxLayer}（骨骼空间，跟动画一起动），
     * 后三个走 {@link MobSkillFx}（世界空间，挂在层级渲染的 AFTER_TRANSLUCENT_BLOCKS 上）。
     */
    public static final int HAND_R = 0, HAND_L = 1, CHEST = 2, FEET = 3, FORWARD = 4, TARGET = 5;

    /** 骨骼挂点？{@code HAND_R}/{@code HAND_L}/{@code CHEST} 为真。 */
    public static boolean boneAnchor(int anchor) {
        return anchor <= CHEST;
    }

    /** 挂点 → 模型骨骼名（{@code autopack_import.py --check} 按这张表和源包 attach 对账）。 */
    public static String bone(int anchor) {
        switch (anchor) {
            case HAND_R: return "RightHandLocator";
            case HAND_L: return "LeftHandLocator";
            case CHEST: return "UpBody";
            default: return null;
        }
    }

    // 下面是 flags 的位。每层按位告诉图元「这一枚要贴地 / 要转 / 要顺着前向扇面摊开」。
    // 图元只读自己关心的位，多余的位忽略 —— 所以同一枚 flags 在两种图元里含义可以不同。
    public static final int GROUND = 1;     // 压到地面平面上画（花阵、冲击环、落势震尘）
    public static final int SPIN = 2;       // 随进度绕轴自转
    public static final int RISE = 4;       // 往上飘（火星、花粉、星尘）
    public static final int FAN = 8;        // 沿前向扇面展开，而不是整圈均匀
    public static final int TWIN = 16;      // 双重壳（源包名字里的「双层 / 双重 / 三重」）
    public static final int HOLD = 32;      // 收拍不淡出，整段技能结束才走（地面法阵）
    public static final int THIN = 64;      // 细亮：花瓣锋线、裁枪锋脊
    public static final int INWARD = 128;   // 由外向内收（聚能回旋）
    public static final int ORBIT = 256;    // 绕挂点做轨道运动（掌心星轨）
    public static final int DRIFT = 512;    // 缓慢飘落（碎瓣余韵）
    public static final int PULSE = 1024;   // 呼吸式明暗
    public static final int VERT = 2048;    // 竖直平面（破空环），默认地面图元才用 GROUND
    public static final int WING = 4096;    // 六翼金冠（源包 lanceWings）
    public static final int THORN = 8192;   // 从地面向外斜插（burstThorns）
    public static final int SPOKE = 16384;  // 辐射骨架（webSpokes 的十二道蛛丝），区别于同心弧

    /**
     * 一层特效。前七个字段必须与台账完全一致（由 {@code autopack_import.py --check} 核对），
     * 后面三个是本包自己定的表现参数。
     *
     * @param size  特征半径（格）
     * @param reach 沿前向 / 射出方向的行程（格）；0 表示原地
     * @param flags 上面的位
     */
    public record Layer(String id, int shape, int anchor, int step, int count,
                        int color0, int color1, float size, float reach, int flags, String cn) {
    }

    private SkillFxSpec() {
    }

    /**
     * {@code autopack_import.py --check} 靠 {@code L("id", SHAPE, ANCHOR, step, count, 0x…, 0x…)}
     * 这个形状抠表，所以表里的行一律走它，参数顺序不要动。
     */
    private static Layer L(String id, int shape, int anchor, int step, int count,
                           int color0, int color1, float size, float reach, int flags, String cn) {
        return new Layer(id, shape, anchor, step, count, color0, color1, size, reach, flags, cn);
    }

    /** 生物键：同时是资源文件名、{@code art/autopacks/<键>/} 目录名与实体 {@code fxKey()} 的返回值。 */
    public static final String PALE_LILY_KEY = "pale_lily";
    public static final String MIDNIGHT_BRAID_KEY = "midnight_braid";

    // ==== pale_lily ====
    // 苍白百合：1 交叉爪击 → 2 飞刃齐射 → 3 结阵 → 4 晶花绽放 → 5 花心绽爆。
    private static final Layer[] PALE_LILY = {
            L("rightGlow", GLOW, HAND_R, 1, 28, 0xFFF1D9, 0xFF285E, 0.42F, 0.0F, SPIN | PULSE, "右手绯红蓄光"),
            L("leftGlow", GLOW, HAND_L, 1, 28, 0xFFF5E2, 0xFF397D, 0.42F, 0.0F, SPIN | PULSE, "左手玫红蓄光"),
            L("rightTalons", CLAW, HAND_R, 1, 6, 0xFFF9DD, 0xFF527D, 0.58F, 0.95F, 0, "右手三枚光爪"),
            L("leftTalons", CLAW, HAND_L, 1, 6, 0xFFF9DD, 0xFF527D, 0.58F, 0.95F, 0, "左手三枚光爪"),
            L("crossRake", ARCS, FORWARD, 1, 288, 0xF51B58, 0xFFFDE4, 2.30F, 3.20F, SPIN, "六道交错弧形爪刃"),
            L("rakeAura", TRAIL, FORWARD, 1, 216, 0xFF225B, 0xFFAFBD, 1.90F, 3.00F, 0, "爪痕流动辉光"),
            L("rakeSparks", DOTS, FORWARD, 1, 156, 0xFFF7C9, 0xFF467B, 1.70F, 3.40F, RISE | FAN, "刀口飞散星火"),
            L("crossFlash", FLASH, FORWARD, 1, 12, 0xFFF8D1, 0xFF326D, 1.35F, 2.60F, 0, "交叉命中闪光"),
            L("bladeFan", LANCE, FORWARD, 2, 112, 0xFFFDF8, 0xFF367C, 0.95F, 6.20F, FAN, "七枚大型粉白晶刃"),
            L("bladeFlare", GLOW, CHEST, 2, 49, 0xFFF9EB, 0xFF367E, 0.80F, 0.0F, SPIN | PULSE, "粉白晶刃蓄能辉光"),
            L("bladeTips", FLASH, FORWARD, 2, 21, 0xFFFFFF, 0xFF82B5, 0.55F, 6.20F, FAN, "七刃锋尖闪芒"),
            L("bladeRibbons", STREAK, FORWARD, 2, 28, 0xFF1C68, 0xFFF4F7, 0.38F, 7.20F, FAN, "细长玫红穿刺光轨"),
            L("bladeTrails", TRAIL, FORWARD, 2, 336, 0xFFBED9, 0xFF125B, 1.30F, 6.20F, FAN, "玫红疾射发光拖尾"),
            L("bladeDust", DOTS, FORWARD, 2, 147, 0xFFF9DF, 0xFF508B, 1.10F, 6.00F, RISE | FAN, "疾射轨迹碎光"),
            L("bladeHit", FLASH, TARGET, 2, 98, 0xFFFBE7, 0xFF276A, 1.20F, 0.0F, FAN, "七重粉白命中闪光"),
            L("bladeImpactRays", STAR, TARGET, 2, 56, 0xFFFBD9, 0xFF659E, 1.70F, 0.0F, SPIN, "落刃放射命中星芒"),
            L("sealLenses", LENS, TARGET, 3, 2, 0xFF4D83, 0xFFE7AA, 3.50F, 0.0F, GROUND | HOLD, "双层花阵光环"),
            L("flowerSeal", SEAL, TARGET, 3, 180, 0xFF477A, 0xFFF0B9, 3.30F, 0.0F, GROUND | SPIN | HOLD, "六瓣绯金花纹"),
            L("sealTicks", TICKS, TARGET, 3, 72, 0xFF7B93, 0xFFF2C2, 2.70F, 0.0F, GROUND | HOLD, "花阵金色刻度"),
            L("sealInflow", SPIRAL, TARGET, 3, 132, 0xFF3271, 0xFFF2C2, 3.10F, 0.0F, INWARD | RISE, "花阵回旋聚能"),
            L("burstCore", GLOW, TARGET, 3, 36, 0xFFFBD7, 0xFF4A76, 0.95F, 0.0F, PULSE, "花心爆发闪白"),
            L("burstPillars", BEAM, TARGET, 3, 3, 0xFFF7C4, 0xFF5889, 0.55F, 9.00F, SPIN, "花心贯穿光芒"),
            L("blastRing", SWEEP, TARGET, 3, 192, 0xFF4976, 0xFFF4C5, 4.20F, 0.0F, GROUND | TWIN, "双重扩散冲击刃"),
            L("blastFoam", DOTS, TARGET, 3, 144, 0xFF3773, 0xFFDEA0, 3.20F, 0.0F, RISE, "冲击波碎光"),
            L("crystalLily", PETAL, TARGET, 4, 432, 0xE92062, 0xFFF8E5, 2.10F, 0.0F, HOLD, "十二瓣立体晶花"),
            L("lilyEdges", PETAL, TARGET, 4, 216, 0xFF9A92, 0xFFFFDC, 2.20F, 0.0F, THIN | HOLD, "花瓣金白锋线"),
            L("stamen", STALK, TARGET, 4, 12, 0xFF9452, 0xFFF7AF, 1.10F, 0.0F, 0, "六束金色花蕊"),
            L("goldAnthers", DOTS, TARGET, 4, 24, 0xFFA73E, 0xFFFFCC, 1.20F, 0.0F, RISE, "花蕊金色晶尖"),
            L("pollenGlow", GLOW, TARGET, 4, 18, 0xFFF5AA, 0xFF993C, 1.50F, 0.0F, PULSE, "花蕊微光"),
            L("burstThorns", SHARDS, TARGET, 4, 72, 0xFF326A, 0xFFE7BD, 2.70F, 0.0F, THORN, "花下放射晶刺"),
            L("flyingPetals", PETAL, TARGET, 4, 96, 0xFF4074, 0xFFF2D8, 1.70F, 0.0F, DRIFT, "飘散的晶花碎瓣"),
            L("flowerEmbers", DOTS, TARGET, 4, 260, 0xFFF0AA, 0xFF75A0, 3.40F, 0.0F, RISE, "金色花粉余韵"),
            L("finalShockRing", SWEEP, TARGET, 5, 384, 0xFF176C, 0xFFF9C9, 6.20F, 0.0F, GROUND | TWIN, "三重粉金锐锋冲击环"),
            L("finalShockGlow", GLOW, TARGET, 5, 256, 0xFF145B, 0xFFB076, 4.60F, 0.0F, GROUND, "锐锋内侧玫红辉光"),
            L("finalShockShards", SHARDS, TARGET, 5, 60, 0xFF3879, 0xFFFCD7, 5.20F, 0.0F, FAN | RISE, "外沿高速放射晶芒"),
            L("lilyNova", STAR, TARGET, 5, 48, 0xFF3679, 0xFFFAD5, 3.50F, 0.0F, SPIN, "花心爆裂放射晶锋"),
            L("novaFlash", FLASH, TARGET, 5, 24, 0xFFFDE2, 0xFF467A, 2.70F, 0.0F, 0, "绽爆瞬间金白闪光"),
            L("novaSparks", DOTS, TARGET, 5, 168, 0xFFFBC3, 0xFF528D, 5.20F, 0.0F, FAN | RISE, "高速扩散金粉星屑"),
    };

    // ==== midnight_braid ====
    // 午夜辫：1 苍蓝贯拳 → 2 绯丝结网 → 3 星裁召枪 → 4 七星落地爆。
    private static final Layer[] MIDNIGHT_BRAID = {
            L("leftFist", GLOW, HAND_L, 1, 48, 0xE5FFFF, 0x168EFF, 0.45F, 0.0F, SPIN | PULSE, "左拳苍蓝蓄电"),
            L("rightFist", GLOW, HAND_R, 1, 48, 0xF4FFFF, 0x5271FF, 0.45F, 0.0F, SPIN | PULSE, "右拳雷光蓄力"),
            L("punchHelix", SPIRAL, CHEST, 1, 160, 0xBAFFFF, 0x187AFF, 0.95F, 0.0F, SPIN, "双拳螺旋气劲"),
            L("lightning", BOLT, FORWARD, 1, 80, 0xF0FFFF, 0x5ACBFF, 0.65F, 4.20F, FAN, "贯穿雷电折线"),
            L("punchWave", LENS, FORWARD, 1, 2, 0x9CFFFF, 0x537AFF, 1.15F, 3.20F, VERT | TWIN, "拳击破空环"),
            L("punchFlash", FLASH, FORWARD, 1, 12, 0xEEFFFF, 0x43B3FF, 1.45F, 3.00F, 0, "命中白炽闪光"),
            L("punchNeedles", SHARDS, FORWARD, 1, 64, 0xDFFFFF, 0x389DFF, 2.50F, 3.60F, FAN, "爆裂放射锋芒"),
            L("punchSparks", DOTS, FORWARD, 1, 112, 0xE2FFFF, 0x4E8FFF, 1.90F, 3.40F, RISE | FAN, "电弧飞散火星"),
            L("silkLeft", TRAIL, HAND_L, 2, 36, 0xFFF1FC, 0xFA238C, 0.95F, 0.0F, SPIN, "左手绯丝引光"),
            L("silkRight", TRAIL, HAND_R, 2, 36, 0xFFEBFF, 0xB630FF, 0.95F, 0.0F, SPIN, "右手紫绯引光"),
            L("crescent", ARCS, FORWARD, 2, 256, 0xFFF1FC, 0xF326A0, 2.50F, 3.60F, SPIN, "双重交叉月刃"),
            L("crescentFire", TRAIL, FORWARD, 2, 176, 0xFFCEF4, 0xD321FF, 2.30F, 3.60F, 0, "月刃流光锋线"),
            L("silkDust", DOTS, FORWARD, 2, 136, 0xFFDAF8, 0xFF3193, 2.10F, 3.60F, RISE | FAN, "绯红切割残辉"),
            L("webSpokes", WEB, TARGET, 2, 12, 0xFFF0FF, 0xFD4BB4, 2.50F, 0.0F, SPIN | SPOKE, "十二道蛛丝骨架"),
            L("webRings", WEB, TARGET, 2, 288, 0xFFB7F1, 0xD82BFF, 2.50F, 0.0F, 0, "四层弧形蛛网"),
            L("webPearls", GLOW, TARGET, 2, 48, 0xFFF2FC, 0xFC47C6, 2.40F, 0.0F, SPIN, "蛛网交点星露"),
            L("bindingHeart", GLOW, TARGET, 2, 16, 0xFFFFFF, 0xED38B8, 0.95F, 0.0F, PULSE, "绯丝束缚核心"),
            L("roseFragments", SHARDS, TARGET, 2, 48, 0xFFBDE8, 0xC942FF, 2.70F, 0.0F, FAN | RISE, "破网绯晶碎片"),
            L("judgementCircle", LENS, TARGET, 3, 2, 0xFFDC83, 0xB074FF, 3.90F, 0.0F, GROUND | HOLD, "星陨双重法阵"),
            L("astralBands", TICKS, TARGET, 3, 144, 0xFFEAB4, 0xAF6BFF, 3.70F, 0.0F, GROUND | SPIN | HOLD, "鎏金断续阵环"),
            L("starSeal", HEX, TARGET, 3, 12, 0xFFDF8D, 0xE9B9FF, 3.10F, 0.0F, GROUND | HOLD, "六芒星封锁阵"),
            L("astralRunes", RUNES, TARGET, 3, 36, 0xFFF2C4, 0xEB91FF, 2.30F, 0.0F, GROUND, "环阵菱形刻印"),
            L("risingMana", DOTS, TARGET, 3, 140, 0xFFDA80, 0x9950FF, 3.70F, 0.0F, RISE, "法阵紫金星尘"),
            L("castPalm", GLOW, HAND_R, 3, 64, 0xFFF7CF, 0xAD54FF, 0.60F, 0.0F, SPIN | PULSE, "挥臂紫金蓄力"),
            L("castOrbit", DOTS, HAND_R, 3, 80, 0xFFF4B4, 0xD28AFF, 0.75F, 0.0F, ORBIT, "掌心双旋星轨"),
            L("crystalLances", LANCE, TARGET, 3, 84, 0xFFF0B3, 0xA75AFF, 1.20F, 6.00F, FAN, "七柄立体星晶裁枪"),
            L("lanceEdges", LANCE, TARGET, 3, 42, 0xFFFBE7, 0xFFB846, 1.25F, 6.00F, THIN | FAN, "裁枪金色锋脊"),
            L("lanceWings", LANCE, TARGET, 3, 42, 0xFFF4C4, 0xE79BFF, 0.95F, 6.00F, WING | FAN, "星枪六翼金冠"),
            L("lanceAura", SPIRAL, TARGET, 3, 140, 0xFFE29A, 0xB468FF, 2.10F, 0.0F, SPIN, "裁枪环绕星芒"),
            L("fallingColumns", BEAM, TARGET, 3, 7, 0xC07DFF, 0xFFE6A3, 0.75F, 13.00F, 0, "七道星陨曳光"),
            L("impactBloom", FLASH, TARGET, 4, 84, 0xFFFFFF, 0xFFD36D, 1.70F, 0.0F, FAN, "七星落地点爆光"),
            L("impactRays", STAR, TARGET, 4, 96, 0xFFFFFF, 0xFFCD62, 2.50F, 0.0F, SPIN, "金白爆裂锋芒"),
            L("impactRings", RING, TARGET, 4, 144, 0xFFF3BE, 0xBF66FF, 2.90F, 0.0F, GROUND | TWIN, "六处落枪冲击圈"),
            L("castRecoil", DOTS, FEET, 4, 80, 0xFFE3A0, 0xAB65FF, 1.50F, 0.0F, GROUND | RISE, "施法落势震尘"),
            L("finalRay", BEAM, TARGET, 4, 1, 0xFFFFEF, 0xE4A1FF, 1.70F, 17.00F, 0, "终击贯空光柱"),
            L("finalShock", SWEEP, TARGET, 4, 192, 0xFFE58B, 0xB858FF, 5.60F, 0.0F, GROUND | TWIN, "星爆双层扩散波"),
            L("shockMist", GLOW, TARGET, 4, 192, 0xFFD274, 0xAD50FF, 5.00F, 0.0F, GROUND, "扩散紫金冲击雾"),
            L("burstCrystals", SHARDS, TARGET, 4, 876, 0xF5D8FF, 0x9334FF, 3.60F, 0.0F, FAN | RISE, "立体紫晶爆裂碎刃"),
            L("starFountain", DOTS, TARGET, 4, 248, 0xFFEFAB, 0xD898FF, 3.20F, 0.0F, RISE | FAN, "漫天星火抛射"),
            L("lastStardust", DOTS, TARGET, 4, 108, 0xFFF5CC, 0xE097FF, 2.60F, 0.0F, RISE, "金紫浮星消散"),
    };

    /** 生物键 → 图层表。键同时是资源名与 {@code art/autopacks/<键>/} 目录名。 */
    private static final Map<String, Layer[]> TABLES = tables();

    /**
     * 技能 → {起始拍, 拍数}。源包把一套招式切成几拍，这里决定它们在技能进度轴上各占多宽：
     * 第 {@code b} 拍的窗口是 {@code (b-first)/n .. (b-first+1)/n}。
     */
    private static final Map<EliteAbility, int[]> BEATS = beats();

    private static Map<String, Layer[]> tables() {
        Map<String, Layer[]> map = new HashMap<>();
        map.put(PALE_LILY_KEY, PALE_LILY);
        map.put(MIDNIGHT_BRAID_KEY, MIDNIGHT_BRAID);
        return map;
    }

    private static Map<EliteAbility, int[]> beats() {
        Map<EliteAbility, int[]> map = new HashMap<>();
        map.put(EliteAbility.LILY_RAKE, new int[] {1, 1});
        map.put(EliteAbility.LILY_BLADES, new int[] {2, 1});
        map.put(EliteAbility.LILY_NOVA, new int[] {3, 3});
        map.put(EliteAbility.BRAID_JAB, new int[] {1, 1});
        map.put(EliteAbility.BRAID_WEB, new int[] {2, 1});
        map.put(EliteAbility.BRAID_LANCES, new int[] {3, 2});
        return map;
    }

    /** 某只生物的全部图层；未知键返回空表（宁可没特效，也别让渲染崩）。 */
    public static Layer[] layers(String mobKey) {
        Layer[] table = TABLES.get(mobKey);
        return table == null ? new Layer[0] : table;
    }

    /** 某个骨骼挂点上的图层（{@link SkillFxLayer} 每根骨骼调一次；表只有几十行，直接扫）。 */
    public static List<Layer> boneLayers(String mobKey, int anchor) {
        List<Layer> out = new ArrayList<>();
        for (Layer layer : layers(mobKey)) {
            if (layer.anchor() == anchor) {
                out.add(layer);
            }
        }
        return out;
    }

    /** 只取世界挂点的那几层（{@link MobSkillFx} 用）。 */
    public static List<Layer> worldLayers(String mobKey) {
        List<Layer> out = new ArrayList<>();
        for (Layer layer : layers(mobKey)) {
            if (!boneAnchor(layer.anchor())) {
                out.add(layer);
            }
        }
        return out;
    }

    /**
     * 该层在当前进度下是否要画，以及它的局部进度（0 = 这一拍刚开始，1 = 这一拍结束）。
     *
     * <p>提前 6% 起手，让相邻两拍有重叠，法阵不会在换拍时闪一下；带 {@link #HOLD} 的层
     * 收拍不淡出，一直亮到整段技能结束（地面法阵就是靠这条才「铺在地上」而不是「闪一下」）。</p>
     *
     * @return 局部进度；{@code < 0} 表示这一层现在不该画
     */
    public static float localProgress(Layer layer, EliteAbility ability, float progress) {
        int[] window = BEATS.get(ability);
        if (window == null) {
            return -1.0F;
        }
        int first = window[0];
        int count = window[1];
        if (layer.step() < first || layer.step() > first + count - 1) {
            return -1.0F;
        }
        float span = 1.0F / (float) count;
        float from = (float) (layer.step() - first) * span;
        float local = (progress - from) / span;
        if (local < -0.06F) {
            return -1.0F;
        }
        if (local > 1.0F && (layer.flags() & HOLD) == 0) {
            return -1.0F;
        }
        return Math.min(local, 1.0F);
    }

    /** 整段技能一共几拍（{@code localProgress} 的分母，也给门禁当自检用）。 */
    public static int beatCount(EliteAbility ability) {
        int[] window = BEATS.get(ability);
        return window == null ? 0 : window[1];
    }

    /**
     * 这一层现在的亮度包络（0..1）。
     *
     * <p>起手在前 18% 里 smoothstep 抬起来（源包的蓄力层都是渐显，直接 1.0 开闪得太硬），
     * 收尾分两种：普通层从 55% 起衰减到 0；带 {@link #HOLD} 的层在本拍内保持满值，
     * 由**整段技能**的进度在 80%→100% 淡出 —— 地面法阵靠这条铺在地上而不是闪一下。</p>
     *
     * @param local    {@link #localProgress} 给的本拍进度
     * @param overall  整段技能的进度（0..1）
     */
    public static float strength(Layer layer, float local, float overall) {
        float l = Math.max(0.0F, Math.min(1.0F, local));
        float onset = l < 0.18F ? smooth(l / 0.18F) : 1.0F;
        float tail;
        if ((layer.flags() & HOLD) != 0) {
            tail = overall < 0.8F ? 1.0F : 1.0F - smooth((overall - 0.8F) / 0.2F);
        } else {
            tail = l < 0.55F ? 1.0F : 1.0F - smooth((l - 0.55F) / 0.45F);
        }
        return onset * tail;
    }

    private static float smooth(float t) {
        float k = Math.max(0.0F, Math.min(1.0F, t));
        return k * k * (3.0F - 2.0F * k);
    }
}
