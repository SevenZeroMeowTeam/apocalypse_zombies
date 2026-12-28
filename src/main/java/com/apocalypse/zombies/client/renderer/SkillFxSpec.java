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
 *
 * <p><b>时间轴是量出来的</b>：{@code win0}/{@code win1}/{@code env} 三列来自源包
 * {@code *.source.json} 里每层的 alpha 表达式。做法是把 {@code let} 那套小 DSL
 * （{@code smooth}/{@code sat}/{@code frac}/{@code mix}／{@code ifpos}）按 200 格时间轴求值，
 * 取「亮度第一次越过 0.02」和「最后一次越过 0.02」作为这一层的可见窗口，再按所属那几拍的
 * 并集归一化到本技能的 0..1。源包的拍是<b>重叠</b>的（苍白百合 4.1 秒里：爪击 0.04–1.48、
 * 飞刃 1.37–2.56、结阵 1.62–3.30、绽放 2.36–4.02、绽爆 3.01–3.96 秒），
 * 所以这里不能用「每拍等宽」去近似，只能逐层给窗口。</p>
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
     * 亮度包络的族别。源包每层的 {@code value.alpha} 写法只有这几种形状，
     * 下面表里的每一枚都是把源包表达式在时间轴上真跑一遍之后归的类
     * （不是照名字猜的；同一套求值在 {@code autopack_import.py --check} 的时间轴输出里可见）。
     *
     * <ul>
     *   <li>{@link #E_FLASH} —— {@code sin(pi*sqrt(p))}：起手就过曝，25% 处见顶，一路衰减（命中爆点）</li>
     *   <li>{@link #E_SWELL} —— {@code sin(pi*p)}：起—峰—落，峰在中间（蓄光、辉光、星尘）</li>
     *   <li>{@link #E_HOLD} —— 前 22% 抬起来之后保持满值，收拍交给整段技能（地面法阵）</li>
     *   <li>{@link #E_TAPER} —— 快进慢出（落下的光柱、余韵）</li>
     *   <li>{@link #E_WINDOW} —— 旧行为：前 18% 抬起、55% 起衰减，没归类的层兜底用</li>
     * </ul>
     */
    public static final int E_FLASH = 0, E_SWELL = 1, E_HOLD = 2, E_TAPER = 3, E_WINDOW = 4;

    /**
     * 一层特效。前七个字段必须与台账完全一致（由 {@code autopack_import.py --check} 核对），
     * 后面五个是本包自己定的表现参数。
     *
     * @param size  特征半径（格）
     * @param reach 沿前向 / 射出方向的行程（格）；0 表示原地
     * @param flags 上面的位
     * @param win0  这一层在**整段技能**时间轴上的起点（0..1，从源包表达式量出来）
     * @param win1  这一层的终点；源包的拍是重叠的，所以这些窗口会互相咬住
     * @param env   亮度包络族（{@link #E_FLASH} 那一组）
     */
    public record Layer(String id, int shape, int anchor, int step, int count,
                        int color0, int color1, float size, float reach, int flags, String cn,
                        float win0, float win1, int env) {
    }

    private SkillFxSpec() {
    }

    /**
     * {@code autopack_import.py --check} 靠 {@code L("id", SHAPE, ANCHOR, step, count, 0x…, 0x…)}
     * 这个形状抠表，所以表里的行一律走它，参数顺序不要动。
     */
    private static Layer L(String id, int shape, int anchor, int step, int count,
                           int color0, int color1, float size, float reach, int flags, String cn,
                           float win0, float win1, int env) {
        return new Layer(id, shape, anchor, step, count, color0, color1, size, reach, flags, cn,
                win0, win1, env);
    }

    /** 生物键：同时是资源文件名、{@code art/autopacks/<键>/} 目录名与实体 {@code fxKey()} 的返回值。 */
    public static final String PALE_LILY_KEY = "pale_lily";
    public static final String MIDNIGHT_BRAID_KEY = "midnight_braid";

    // ==== pale_lily ====
    // 苍白百合：1 交叉爪击 → 2 飞刃齐射 → 3 结阵 → 4 晶花绽放 → 5 花心绽爆。
    private static final Layer[] PALE_LILY = {
            L("rightGlow", GLOW, HAND_R, 1, 28, 0xFFF1D9, 0xFF285E, 0.42F, 0.0F, SPIN | PULSE, "右手绯红蓄光", 0.000F, 0.507F, E_SWELL),
            L("leftGlow", GLOW, HAND_L, 1, 28, 0xFFF5E2, 0xFF397D, 0.42F, 0.0F, SPIN | PULSE, "左手玫红蓄光", 0.082F, 0.767F, E_SWELL),
            L("rightTalons", CLAW, HAND_R, 1, 6, 0xFFF9DD, 0xFF527D, 0.58F, 0.95F, 0, "右手三枚光爪", 0.027F, 0.493F, E_SWELL),
            L("leftTalons", CLAW, HAND_L, 1, 6, 0xFFF9DD, 0xFF527D, 0.58F, 0.95F, 0, "左手三枚光爪", 0.137F, 0.753F, E_SWELL),
            L("crossRake", ARCS, FORWARD, 1, 288, 0xF51B58, 0xFFFDE4, 2.30F, 3.20F, SPIN, "六道交错弧形爪刃", 0.205F, 0.904F, E_FLASH),
            L("rakeAura", TRAIL, FORWARD, 1, 216, 0xFF225B, 0xFFAFBD, 1.90F, 3.00F, 0, "爪痕流动辉光", 0.219F, 0.945F, E_FLASH),
            L("rakeSparks", DOTS, FORWARD, 1, 156, 0xFFF7C9, 0xFF467B, 1.70F, 3.40F, RISE | FAN, "刀口飞散星火", 0.233F, 1.000F, E_FLASH),
            L("crossFlash", FLASH, FORWARD, 1, 12, 0xFFF8D1, 0xFF326D, 1.35F, 2.60F, 0, "交叉命中闪光", 0.562F, 0.781F, E_FLASH),
            L("bladeFan", LANCE, FORWARD, 2, 112, 0xFFFDF8, 0xFF367C, 0.95F, 6.20F, FAN, "七枚大型粉白晶刃", 0.000F, 0.793F, E_FLASH),
            L("bladeFlare", GLOW, CHEST, 2, 49, 0xFFF9EB, 0xFF367E, 0.80F, 0.0F, SPIN | PULSE, "粉白晶刃蓄能辉光", 0.017F, 0.793F, E_SWELL),
            L("bladeTips", FLASH, FORWARD, 2, 21, 0xFFFFFF, 0xFF82B5, 0.55F, 6.20F, FAN, "七刃锋尖闪芒", 0.017F, 0.793F, E_SWELL),
            L("bladeRibbons", STREAK, FORWARD, 2, 28, 0xFF1C68, 0xFFF4F7, 0.38F, 7.20F, FAN, "细长玫红穿刺光轨", 0.345F, 0.897F, E_FLASH),
            L("bladeTrails", TRAIL, FORWARD, 2, 336, 0xFFBED9, 0xFF125B, 1.30F, 6.20F, FAN, "玫红疾射发光拖尾", 0.345F, 0.879F, E_FLASH),
            L("bladeDust", DOTS, FORWARD, 2, 147, 0xFFF9DF, 0xFF508B, 1.10F, 6.00F, RISE | FAN, "疾射轨迹碎光", 0.448F, 0.983F, E_SWELL),
            L("bladeHit", FLASH, TARGET, 2, 98, 0xFFFBE7, 0xFF276A, 1.20F, 0.0F, FAN, "七重粉白命中闪光", 0.552F, 1.000F, E_FLASH),
            L("bladeImpactRays", STAR, TARGET, 2, 56, 0xFFFBD9, 0xFF659E, 1.70F, 0.0F, SPIN, "落刃放射命中星芒", 0.552F, 0.914F, E_FLASH),
            L("sealLenses", LENS, TARGET, 3, 2, 0xFF4D83, 0xFFE7AA, 3.50F, 0.0F, GROUND | HOLD, "双层花阵光环", 0.009F, 0.681F,E_HOLD),
            L("flowerSeal", SEAL, TARGET, 3, 180, 0xFF477A, 0xFFF0B9, 3.30F, 0.0F, GROUND | SPIN | HOLD, "六瓣绯金花纹", 0.026F, 0.690F,E_HOLD),
            L("sealTicks", TICKS, TARGET, 3, 72, 0xFF7B93, 0xFFF2C2, 2.70F, 0.0F, GROUND | HOLD, "花阵金色刻度", 0.069F, 0.664F,E_HOLD),
            L("sealInflow", SPIRAL, TARGET, 3, 132, 0xFF3271, 0xFFF2C2, 3.10F, 0.0F, INWARD | RISE, "花阵回旋聚能", 0.000F, 0.414F, E_SWELL),
            L("burstCore", GLOW, TARGET, 3, 36, 0xFFFBD7, 0xFF4A76, 0.95F, 0.0F, PULSE, "花心爆发闪白", 0.276F, 0.500F, E_FLASH),
            L("burstPillars", BEAM, TARGET, 3, 3, 0xFFF7C4, 0xFF5889, 0.55F, 9.00F, SPIN, "花心贯穿光芒", 0.284F, 0.509F, E_SWELL),
            L("blastRing", SWEEP, TARGET, 3, 192, 0xFF4976, 0xFFF4C5, 4.20F, 0.0F, GROUND | TWIN, "双重扩散冲击刃", 0.302F, 0.707F, E_FLASH),
            L("blastFoam", DOTS, TARGET, 3, 144, 0xFF3773, 0xFFDEA0, 3.20F, 0.0F, RISE, "冲击波碎光", 0.302F, 0.698F, E_FLASH),
            L("crystalLily", PETAL, TARGET, 4, 432, 0xE92062, 0xFFF8E5, 2.10F, 0.0F, HOLD, "十二瓣立体晶花", 0.310F, 0.922F,E_HOLD),
            L("lilyEdges", PETAL, TARGET, 4, 216, 0xFF9A92, 0xFFFFDC, 2.20F, 0.0F, THIN | HOLD, "花瓣金白锋线", 0.310F, 0.922F,E_HOLD),
            L("stamen", STALK, TARGET, 4, 12, 0xFF9452, 0xFFF7AF, 1.10F, 0.0F, 0, "六束金色花蕊", 0.345F, 0.871F, E_SWELL),
            L("goldAnthers", DOTS, TARGET, 4, 24, 0xFFA73E, 0xFFFFCC, 1.20F, 0.0F, RISE, "花蕊金色晶尖", 0.345F, 0.879F, E_SWELL),
            L("pollenGlow", GLOW, TARGET, 4, 18, 0xFFF5AA, 0xFF993C, 1.50F, 0.0F, PULSE, "花蕊微光", 0.353F, 0.871F, E_SWELL),
            L("burstThorns", SHARDS, TARGET, 4, 72, 0xFF326A, 0xFFE7BD, 2.70F, 0.0F, THORN, "花下放射晶刺", 0.310F, 0.629F, E_FLASH),
            L("flyingPetals", PETAL, TARGET, 4, 96, 0xFF4074, 0xFFF2D8, 1.70F, 0.0F, DRIFT, "飘散的晶花碎瓣", 0.345F, 1.000F, E_SWELL),
            L("flowerEmbers", DOTS, TARGET, 4, 260, 0xFFF0AA, 0xFF75A0, 3.40F, 0.0F, RISE, "金色花粉余韵", 0.345F, 0.957F, E_SWELL),
            L("finalShockRing", SWEEP, TARGET, 5, 384, 0xFF176C, 0xFFF9C9, 6.20F, 0.0F, GROUND | TWIN, "三重粉金锐锋冲击环", 0.595F, 0.948F, E_FLASH),
            L("finalShockGlow", GLOW, TARGET, 5, 256, 0xFF145B, 0xFFB076, 4.60F, 0.0F, GROUND, "锐锋内侧玫红辉光", 0.595F, 0.940F, E_FLASH),
            L("finalShockShards", SHARDS, TARGET, 5, 60, 0xFF3879, 0xFFFCD7, 5.20F, 0.0F, FAN | RISE, "外沿高速放射晶芒", 0.603F, 0.879F, E_FLASH),
            L("lilyNova", STAR, TARGET, 5, 48, 0xFF3679, 0xFFFAD5, 3.50F, 0.0F, SPIN, "花心爆裂放射晶锋", 0.595F, 0.802F, E_FLASH),
            L("novaFlash", FLASH, TARGET, 5, 24, 0xFFFDE2, 0xFF467A, 2.70F, 0.0F, 0, "绽爆瞬间金白闪光", 0.586F, 0.707F, E_FLASH),
            L("novaSparks", DOTS, TARGET, 5, 168, 0xFFFBC3, 0xFF528D, 5.20F, 0.0F, FAN | RISE, "高速扩散金粉星屑", 0.603F, 0.983F, E_FLASH),
    };

    // ==== midnight_braid ====
    // 午夜辫：1 苍蓝贯拳 → 2 绯丝结网 → 3 星裁召枪 → 4 七星落地爆。
    private static final Layer[] MIDNIGHT_BRAID = {
            L("leftFist", GLOW, HAND_L, 1, 48, 0xE5FFFF, 0x168EFF, 0.45F, 0.0F, SPIN | PULSE, "左拳苍蓝蓄电", 0.000F, 0.383F, E_SWELL),
            L("rightFist", GLOW, HAND_R, 1, 48, 0xF4FFFF, 0x5271FF, 0.45F, 0.0F, SPIN | PULSE, "右拳雷光蓄力", 0.213F, 0.723F, E_SWELL),
            L("punchHelix", SPIRAL, CHEST, 1, 160, 0xBAFFFF, 0x187AFF, 0.95F, 0.0F, SPIN, "双拳螺旋气劲", 0.149F, 0.702F, E_SWELL),
            L("lightning", BOLT, FORWARD, 1, 80, 0xF0FFFF, 0x5ACBFF, 0.65F, 4.20F, FAN, "贯穿雷电折线", 0.149F, 0.660F, E_FLASH),
            L("punchWave", LENS, FORWARD, 1, 2, 0x9CFFFF, 0x537AFF, 1.15F, 3.20F, VERT | TWIN, "拳击破空环", 0.234F, 0.830F, E_SWELL),
            L("punchFlash", FLASH, FORWARD, 1, 12, 0xEEFFFF, 0x43B3FF, 1.45F, 3.00F, 0, "命中白炽闪光", 0.234F, 0.723F, E_SWELL),
            L("punchNeedles", SHARDS, FORWARD, 1, 64, 0xDFFFFF, 0x389DFF, 2.50F, 3.60F, FAN, "爆裂放射锋芒", 0.234F, 0.787F, E_SWELL),
            L("punchSparks", DOTS, FORWARD, 1, 112, 0xE2FFFF, 0x4E8FFF, 1.90F, 3.40F, RISE | FAN, "电弧飞散火星", 0.255F, 1.000F, E_SWELL),
            L("silkLeft", TRAIL, HAND_L, 2, 36, 0xFFF1FC, 0xFA238C, 0.95F, 0.0F, SPIN, "左手绯丝引光", 0.000F, 0.341F, E_SWELL),
            L("silkRight", TRAIL, HAND_R, 2, 36, 0xFFEBFF, 0xB630FF, 0.95F, 0.0F, SPIN, "右手紫绯引光", 0.000F, 0.273F, E_SWELL),
            L("crescent", ARCS, FORWARD, 2, 256, 0xFFF1FC, 0xF326A0, 2.50F, 3.60F, SPIN, "双重交叉月刃", 0.080F, 0.511F, E_FLASH),
            L("crescentFire", TRAIL, FORWARD, 2, 176, 0xFFCEF4, 0xD321FF, 2.30F, 3.60F, 0, "月刃流光锋线", 0.091F, 0.511F, E_FLASH),
            L("silkDust", DOTS, FORWARD, 2, 136, 0xFFDAF8, 0xFF3193, 2.10F, 3.60F, RISE | FAN, "绯红切割残辉", 0.193F, 0.557F, E_FLASH),
            L("webSpokes", WEB, TARGET, 2, 12, 0xFFF0FF, 0xFD4BB4, 2.50F, 0.0F, SPIN | SPOKE, "十二道蛛丝骨架", 0.284F, 0.795F, E_FLASH),
            L("webRings", WEB, TARGET, 2, 288, 0xFFB7F1, 0xD82BFF, 2.50F, 0.0F, 0, "四层弧形蛛网", 0.307F, 0.795F, E_SWELL),
            L("webPearls", GLOW, TARGET, 2, 48, 0xFFF2FC, 0xFC47C6, 2.40F, 0.0F, SPIN, "蛛网交点星露", 0.307F, 0.795F, E_FLASH),
            L("bindingHeart", GLOW, TARGET, 2, 16, 0xFFFFFF, 0xED38B8, 0.95F, 0.0F, PULSE, "绯丝束缚核心", 0.295F, 0.864F, E_FLASH),
            L("roseFragments", SHARDS, TARGET, 2, 48, 0xFFBDE8, 0xC942FF, 2.70F, 0.0F, FAN | RISE, "破网绯晶碎片", 0.648F, 1.000F, E_FLASH),
            L("judgementCircle", LENS, TARGET, 3, 2, 0xFFDC83, 0xB074FF, 3.90F, 0.0F, GROUND | HOLD, "星陨双重法阵", 0.010F, 0.887F,E_HOLD),
            L("astralBands", TICKS, TARGET, 3, 144, 0xFFEAB4, 0xAF6BFF, 3.70F, 0.0F, GROUND | SPIN | HOLD, "鎏金断续阵环", 0.000F, 0.876F,E_HOLD),
            L("starSeal", HEX, TARGET, 3, 12, 0xFFDF8D, 0xE9B9FF, 3.10F, 0.0F, GROUND | HOLD, "六芒星封锁阵", 0.062F, 0.835F,E_HOLD),
            L("astralRunes", RUNES, TARGET, 3, 36, 0xFFF2C4, 0xEB91FF, 2.30F, 0.0F, GROUND, "环阵菱形刻印", 0.093F, 0.856F, E_FLASH),
            L("risingMana", DOTS, TARGET, 3, 140, 0xFFDA80, 0x9950FF, 3.70F, 0.0F, RISE, "法阵紫金星尘", 0.031F, 0.773F, E_FLASH),
            L("castPalm", GLOW, HAND_R, 3, 64, 0xFFF7CF, 0xAD54FF, 0.60F, 0.0F, SPIN | PULSE, "挥臂紫金蓄力", 0.093F, 0.474F, E_SWELL),
            L("castOrbit", DOTS, HAND_R, 3, 80, 0xFFF4B4, 0xD28AFF, 0.75F, 0.0F, ORBIT, "掌心双旋星轨", 0.082F, 0.505F, E_SWELL),
            L("crystalLances", LANCE, TARGET, 3, 84, 0xFFF0B3, 0xA75AFF, 1.20F, 6.00F, FAN, "七柄立体星晶裁枪", 0.072F, 0.835F, E_FLASH),
            L("lanceEdges", LANCE, TARGET, 3, 42, 0xFFFBE7, 0xFFB846, 1.25F, 6.00F, THIN | FAN, "裁枪金色锋脊", 0.072F, 0.835F, E_FLASH),
            L("lanceWings", LANCE, TARGET, 3, 42, 0xFFF4C4, 0xE79BFF, 0.95F, 6.00F, WING | FAN, "星枪六翼金冠", 0.082F, 0.835F, E_FLASH),
            L("lanceAura", SPIRAL, TARGET, 3, 140, 0xFFE29A, 0xB468FF, 2.10F, 0.0F, SPIN, "裁枪环绕星芒", 0.072F, 0.814F, E_SWELL),
            L("fallingColumns", BEAM, TARGET, 3, 7, 0xC07DFF, 0xFFE6A3, 0.75F, 13.00F, 0, "七道星陨曳光", 0.258F, 0.680F, E_SWELL),
            L("impactBloom", FLASH, TARGET, 4, 84, 0xFFFFFF, 0xFFD36D, 1.70F, 0.0F, FAN, "七星落地点爆光", 0.351F, 0.763F, E_SWELL),
            L("impactRays", STAR, TARGET, 4, 96, 0xFFFFFF, 0xFFCD62, 2.50F, 0.0F, SPIN, "金白爆裂锋芒", 0.351F, 0.701F, E_FLASH),
            L("impactRings", RING, TARGET, 4, 144, 0xFFF3BE, 0xBF66FF, 2.90F, 0.0F, GROUND | TWIN, "六处落枪冲击圈", 0.351F, 0.577F, E_SWELL),
            L("castRecoil", DOTS, FEET, 4, 80, 0xFFE3A0, 0xAB65FF, 1.50F, 0.0F, GROUND | RISE, "施法落势震尘", 0.351F, 0.753F, E_SWELL),
            L("finalRay", BEAM, TARGET, 4, 1, 0xFFFFEF, 0xE4A1FF, 1.70F, 17.00F, 0, "终击贯空光柱", 0.608F, 0.784F, E_FLASH),
            L("finalShock", SWEEP, TARGET, 4, 192, 0xFFE58B, 0xB858FF, 5.60F, 0.0F, GROUND | TWIN, "星爆双层扩散波", 0.619F, 0.773F, E_FLASH),
            L("shockMist", GLOW, TARGET, 4, 192, 0xFFD274, 0xAD50FF, 5.00F, 0.0F, GROUND, "扩散紫金冲击雾", 0.619F, 0.784F, E_FLASH),
            L("burstCrystals", SHARDS, TARGET, 4, 876, 0xF5D8FF, 0x9334FF, 3.60F, 0.0F, FAN | RISE, "立体紫晶爆裂碎刃", 0.361F, 0.938F, E_FLASH),
            L("starFountain", DOTS, TARGET, 4, 248, 0xFFEFAB, 0xD898FF, 3.20F, 0.0F, RISE | FAN, "漫天星火抛射", 0.608F, 1.000F, E_FLASH),
            L("lastStardust", DOTS, TARGET, 4, 108, 0xFFF5CC, 0xE097FF, 2.60F, 0.0F, RISE, "金紫浮星消散", 0.649F, 0.979F, E_FLASH),
    };

    /** 生物键 → 图层表。键同时是资源名与 {@code art/autopacks/<键>/} 目录名。 */
    private static final Map<String, Layer[]> TABLES = tables();

    /**
     * 技能 → {起始拍, 结束拍}。这张表现在只回答「这一招管源包里哪几拍」，
     * 每拍在时间轴上占多宽由每层自己的 {@code win0}/{@code win1} 说了算（源包的拍互相重叠，
     * 等宽窗口会把「法阵还亮着、晶花已经开始开」排成前后两段）。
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
        map.put(EliteAbility.LILY_BLADES, new int[] {2, 2});
        map.put(EliteAbility.LILY_NOVA, new int[] {3, 5});
        map.put(EliteAbility.BRAID_JAB, new int[] {1, 1});
        map.put(EliteAbility.BRAID_WEB, new int[] {2, 2});
        map.put(EliteAbility.BRAID_LANCES, new int[] {3, 4});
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
     * 这一层在当前技能进度下是否要画，以及它自己窗口内的局部进度（0 = 刚露头，1 = 收拍）。
     *
     * <p>窗口是源包量下来的，所以同一招里几十层是<b>错开又互相咬住</b>的：法阵还亮着的时候晶花
     * 已经开始开、晶花开到一半绽爆就打了出去。留 2% 的提前量和 10% 的余量，是为了让相邻窗口
     * 接缝处不出现「上一拍已经没了、下一拍还没起来」的黑帧。</p>
     *
     * @return 窗口内局部进度；{@code < 0} 表示这一层现在不该画
     */
    public static float localProgress(Layer layer, EliteAbility ability, float progress) {
        int[] window = BEATS.get(ability);
        if (window == null) {
            return -1.0F;
        }
        if (layer.step() < window[0] || layer.step() > window[1]) {
            return -1.0F;
        }
        float w0 = layer.win0();
        float w1 = Math.max(layer.win1(), w0 + 0.02F);
        float p = Math.min(progress, 1.0F);
        if (p < w0 - 0.02F) {
            return -1.0F;
        }
        boolean holding = (layer.flags() & HOLD) != 0;
        if (p > w1 + 0.10F && !holding) {
            return -1.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, (p - w0) / (w1 - w0)));
    }

    /**
     * 这一层现在的亮度包络（0..1），按 {@link Layer#env()} 选源包里那一族的写法。
     *
     * <p>带 {@link #HOLD} 的层例外：它是地面法阵，收拍不交给本拍窗口，而是跟着<b>整段技能</b>
     * 的进度在 80%→100% 淡出，这样才「铺在地上」而不是「闪一下」。起终点都从 0 走，
     * 不做硬切 —— 每一族在第一帧和最后一帧都是 0。</p>
     *
     * @param local   {@link #localProgress} 给的本层进度
     * @param overall 整段技能的进度（0..1）
     */
    public static float strength(Layer layer, float local, float overall) {
        float l = Math.max(0.0F, Math.min(1.0F, local));
        if ((layer.flags() & HOLD) != 0) {
            float onset = l < 0.22F ? smooth(l / 0.22F) : 1.0F;
            float tail = overall < 0.8F ? 1.0F : 1.0F - smooth((overall - 0.8F) / 0.2F);
            return onset * tail;
        }
        switch (layer.env()) {
            // 过曝起手：sin(pi*sqrt(p)) —— 峰在 25% 处，之后一路压下去（命中、爆点、放射）
            case E_FLASH:
                return (float) Math.sin(Math.PI * Math.sqrt(Math.max(0.03F, l)));
            // 起—峰—落：sin(pi*p) —— 蓄光、辉光、星尘这类「亮起来再散掉」的层
            case E_SWELL:
                return (float) Math.sin(Math.PI * Math.max(0.04F, l));
            // 快进慢出 —— 落下的光柱、余韵：抬起来之后就只是变淡
            case E_TAPER:
                return (l < 0.12F ? smooth(l / 0.12F) : 1.0F) * (1.0F - smooth((l - 0.35F) / 0.65F));
            default:
                // 旧行为，兜底用
                return (l < 0.18F ? smooth(l / 0.18F) : 1.0F) * (l < 0.55F ? 1.0F : 1.0F - smooth((l - 0.55F) / 0.45F));
        }
    }

    private static float smooth(float t) {
        float k = Math.max(0.0F, Math.min(1.0F, t));
        return k * k * (3.0F - 2.0F * k);
    }
}
