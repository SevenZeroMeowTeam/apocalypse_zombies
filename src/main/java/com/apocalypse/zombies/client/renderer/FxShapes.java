package com.apocalypse.zombies.client.renderer;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.VertexConsumer;

import static com.apocalypse.zombies.client.renderer.SkillFxSpec.ARCS;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.BEAM;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.BOLT;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.CLAW;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.DOTS;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.DRIFT;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.FAN;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.FLASH;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.GLOW;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.GROUND;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.HEX;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.HOLD;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.INWARD;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.LENS;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.ORBIT;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.PETAL;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.PULSE;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.RISE;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.RING;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.RUNES;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.SEAL;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.SHARDS;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.SPIRAL;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.SPOKE;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.SPIN;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.STALK;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.STAR;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.TICKS;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.LANCE;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.STREAK;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.SWEEP;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.THIN;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.THORN;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.TRAIL;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.TWIN;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.VERT;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.WEB;
import static com.apocalypse.zombies.client.renderer.SkillFxSpec.WING;

import com.apocalypse.zombies.client.renderer.SkillFxSpec.Layer;

/**
 * 技能特效的图元库：{@link SkillFxSpec} 表里每一枚 {@code shape} 对应这里的一次绘制。
 *
 * <p>全部走 {@code RenderType.debugQuads()}（POSITION_COLOR，不剔面、半透明、写主帧缓冲），
 * 不用自定义 shader、也不用贴图 —— 和 {@link OrbitalStrikeHighlighter} 同一套已经在这台摩尔线程
 * MTT S70 + Embeddium 上验证过的路径。仓库里另外两套现成做法在这里刻意没采用：
 * {@code RenderType.lightning()} 画到天气 FBO 上，晴天看不见；{@code post_cinema} 那条 FBO
 * 后期链只对轨道炮开放。{@code RenderType.lines()} 也不用了：它固定 1 像素宽，远看或对着镜头
 * 的边就退化成一根头发丝（这正是「特效显示成线性」的由来），所以每一笔都画成有实际宽度的面片带。</p>
 *
 * <p><b>count 的换算</b>：源特效包一层给到两三百个面片，逐帧画满不值钱的是显卡、值钱的是帧率。
 * 所以每枚图元自己把台账里的 {@code count} 折算成实例数/段数，量级保持源包的相对关系
 * （密的一层确实比疏的多几倍），上限压在几十：</p>
 * <ul>
 *   <li>点状（{@link #dots}／{@link #spiral}／{@link #shards}）：{@code clamp(count/12, 4, 20)}</li>
 *   <li>环形分段（{@link #ring}／{@link #sweep}／{@link #ticks}）：{@code clamp(count/6, 12, 48)}</li>
 *   <li>刃片（{@link #arcs}／{@link #streak}／{@link #lance}）：{@code clamp(count/40, 3, 12)}</li>
 * </ul>
 *
 * <p>坐标一律是 {@link Canvas} 那个空间里的「格」：世界挂点时是相对相机的世界坐标，
 * 骨骼挂点时是骨骼局部坐标（GeckoLib 的 {@code renderForBone} 已经把 1 单位定成 1 格）。</p>
 */
public final class FxShapes {

    private FxShapes() {
    }

    /**
     * 一次绘制的画布。
     *
     * @param billboard 面片能不能朝向相机。世界层为真；骨骼层为假 —— 骨骼空间里拿不到干净的
     *                  相机基（要逆骨骼旋转矩阵，还夹着缩放），所以那里的辉光改用三张互相垂直的
     *                  面片叠出「各方向都一样厚」的感觉，`rx/ry/rz` 等就填骨骼自己的轴。
     */
    public record Canvas(Matrix4f pose, VertexConsumer quads,
                         float rx, float ry, float rz, float ux, float uy, float uz,
                         float fx, float fy, float fz, boolean billboard, double time) {
    }

    // ------------------------------------------------------------------ 入口

    /** 按表里的 {@code shape} 分发一次绘制。{@code t} 是本拍局部进度，{@code a} 是包络强度。 */
    public static void draw(Canvas c, Layer layer, float t, float a,
                            float x, float y, float z, float dx, float dy, float dz) {
        switch (layer.shape()) {
            case GLOW -> glow(c, layer, t, a, x, y, z);
            case FLASH -> flash(c, layer, t, a, x, y, z);
            case DOTS -> dots(c, layer, t, a, x, y, z);
            case CLAW -> claw(c, layer, t, a, x, y, z);
            case ARCS -> arcs(c, layer, t, a, x, y, z, dx, dy, dz);
            case RING -> ring(c, layer, t, a, x, y, z);
            case SWEEP -> sweep(c, layer, t, a, x, y, z);
            case STREAK -> streak(c, layer, t, a, x, y, z, dx, dy, dz);
            case TRAIL -> trail(c, layer, t, a, x, y, z, dx, dy, dz);
            case SPIRAL -> spiral(c, layer, t, a, x, y, z, dx, dy, dz);
            case SHARDS -> shards(c, layer, t, a, x, y, z);
            case STAR -> star(c, layer, t, a, x, y, z);
            case SEAL -> seal(c, layer, t, a, x, y, z);
            case TICKS -> ticks(c, layer, t, a, x, y, z);
            case HEX -> hex(c, layer, t, a, x, y, z);
            case RUNES -> runes(c, layer, t, a, x, y, z);
            case WEB -> web(c, layer, t, a, x, y, z);
            case LENS -> lens(c, layer, t, a, x, y, z);
            case LANCE -> lance(c, layer, t, a, x, y, z, dx, dy, dz);
            case BEAM -> beam(c, layer, t, a, x, y, z);
            case BOLT -> bolt(c, layer, t, a, x, y, z, dx, dy, dz);
            case PETAL -> petal(c, layer, t, a, x, y, z);
            case STALK -> stalk(c, layer, t, a, x, y, z);
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ 团光 / 闪光

    /**
     * 软团光：三层同心壳，由内向外从 color0 过渡到 color1。
     * 源包所有 {@code kind=halo} 的层都落到这里（蓄光、辉光、冲击雾、星芒底）。
     */
    public static void glow(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int shells = (l.flags() & TWIN) != 0 ? 4 : 3;
        float grow = 0.55F + 0.55F * ease(t);
        float pulse = (l.flags() & PULSE) != 0 ? 0.82F + 0.18F * flick(c.time(), 3.1F) : 1.0F;
        boolean flat = (l.flags() & GROUND) != 0;
        for (int i = 0; i < shells; i++) {
            float k = shells <= 1 ? 0.0F : (float) i / (float) (shells - 1);
            float size = l.size() * grow * (1.0F - 0.26F * k);
            float alpha = a * pulse * (0.42F - 0.11F * i);
            if (alpha <= 0.003F) {
                continue;
            }
            int color = mix(l.color0(), l.color1(), k);
            if (flat) {
                // 贴地：压成一张扁盘，边缘再摊开一点（冲击雾、地面余辉）
                disc(c, x, y + 0.03F, z, size * (1.0F + 0.35F * k), size * 0.55F, color, alpha, 20);
            } else {
                puff(c, x, y, z, size, color, alpha);
            }
        }
    }

    /**
     * 命中闪光：一个过曝核心 + 一叉放射。比 {@link #glow} 亮得多、也短得多，
     * 包络靠调用方给的 {@code t}（闪光类的 decay 收得快）。
     */
    public static void flash(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        float kick = 1.0F - t;
        int color = mix(l.color0(), l.color1(), t);
        puff(c, x, y, z, l.size() * (0.5F + 0.9F * ease(t)), color, a * 0.75F * kick);
        int spikes = 6;
        double spin = spinAngle(l, c, x, y, z);
        for (int i = 0; i < spikes; i++) {
            double angle = spin + i * Math.PI * 2.0D / spikes;
            float ca = (float) Math.cos(angle);
            float sa = (float) Math.sin(angle);
            float len = l.size() * (0.8F + 2.2F * ease(t)) * (i % 2 == 0 ? 1.0F : 0.62F);
            needle(c, x, y, z, ca, sa, len, l.size() * 0.16F * kick, color, a * 0.85F * kick);
        }
    }

    // ------------------------------------------------------------------ 点状

    /**
     * 碎光／星屑：确定性伪随机的点云（同一个 index 每帧位置一致，不会抖成雪花）。
     * 读 {@code RISE}（上飘）／{@code FAN}（沿前向扇面）／{@code ORBIT}（绕挂点轨道）／{@code GROUND}。
     */
    public static void dots(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = clampDiv(l.count(), 12, 4, 20);
        boolean orbit = (l.flags() & ORBIT) != 0;
        boolean rise = (l.flags() & RISE) != 0;
        boolean fan = (l.flags() & FAN) != 0;
        boolean ground = (l.flags() & GROUND) != 0;
        int salt = Math.abs(l.id().hashCode());
        for (int i = 0; i < n; i++) {
            float u = rnd(salt, i);
            float v = rnd(salt, i + 977);
            float w = rnd(salt, i + 5209);
            float tp = stagger(t, u, 0.28F);
            if (tp < 0.0F) {
                continue;
            }
            float travel = ease(tp * (0.55F + 0.75F * u));
            float px, py, pz;
            if (orbit) {
                // 掌心星轨：两圈反向的轨道，半径随 u 分层
                double ring = 0.62D + 0.55D * u;
                double ang = spinAngle(l, c, x, y, z) + i * Math.PI / (orbitDiv(n)) + t * (i % 2 == 0 ? 5.2D : -4.1D);
                px = x + (float) (Math.cos(ang) * l.size() * ring);
                py = y + (float) (Math.sin(ang * 0.7D) * l.size() * 0.45D);
                pz = z + (float) (Math.sin(ang) * l.size() * ring);
            } else if (fan) {
                float ax = c.fx() * l.reach() * travel;
                float ay = c.fy() * l.reach() * travel;
                float az = c.fz() * l.reach() * travel;
                float ox = (u * 2.0F - 1.0F) * l.size();
                float oy = (v * 2.0F - 1.0F) * l.size() * 0.7F;
                px = x + ax + c.rx() * ox + c.ux() * oy;
                py = y + ay + c.ry() * ox + c.uy() * oy;
                pz = z + az + c.rz() * ox + c.uz() * oy;
            } else {
                double ang = u * Math.PI * 2.0D;
                float rad = l.size() * (0.25F + 0.9F * travel);
                px = x + (float) Math.cos(ang) * rad;
                pz = z + (float) Math.sin(ang) * rad;
                py = ground ? y + 0.04F + w * 0.12F
                        : y + (rise ? (travel * l.size() * 1.6F + v * 0.5F) : (v * 2.0F - 1.0F) * l.size() * 0.6F);
            }
            float size = l.size() * (0.05F + 0.09F * w) + 0.03F;
            float alpha = a * (0.35F + 0.5F * u) * (1.0F - tp * 0.7F);
            int color = mix(l.color0(), l.color1(), v);
            if (c.billboard()) {
                dot(c, px, py, pz, size, color, alpha);
            } else {
                puff(c, px, py, pz, size * 2.4F, color, alpha * 0.7F);
            }
        }
    }

    /** 螺旋聚能：一圈圈绕轴排开的面片。{@code INWARD} 表示由外向内收（花阵聚能）。 */
    public static void spiral(Canvas c, Layer l, float t, float a, float x, float y, float z,
                              float dx, float dy, float dz) {
        int n = clampDiv(l.count(), 12, 6, 22);
        int turns = (l.flags() & INWARD) != 0 ? 3 : 2;
        float radius = l.size() * ((l.flags() & INWARD) != 0 ? 1.0F - 0.75F * ease(t) : 0.45F + 0.7F * ease(t));
        double base = spinAngle(l, c, x, y, z);
        for (int i = 0; i < n; i++) {
            float k = (float) i / (float) n;
            double ang = base + (k * turns) * Math.PI * 2.0D;
            float rr = radius * (0.35F + 0.75F * k);
            float px = x + (float) Math.cos(ang) * rr + dx * l.reach() * k * ease(t);
            float py = y + (k - 0.5F) * l.size() * 1.1F + dy * l.reach() * k * ease(t);
            float pz = z + (float) Math.sin(ang) * rr + dz * l.reach() * k * ease(t);
            int color = mix(l.color0(), l.color1(), k);
            puff(c, px, py, pz, l.size() * (0.30F - 0.16F * k), color, a * 0.34F * (1.0F - 0.55F * k));
        }
    }

    // ------------------------------------------------------------------ 刃片

    /** 三枚短爪：在骨骼自己的平面上呈 120° 张开，双向可见（图元不剔面，所以不必管正反面）。 */
    public static void claw(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int blades = 3;
        float grow = 0.35F + 0.85F * ease(t);
        for (int i = 0; i < blades; i++) {
            double ang = i * Math.PI * 2.0D / blades + t * 0.8D;
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            float len = l.reach() * grow;
            float ox = ca * len;
            float oy = sa * len;
            int color = mix(l.color0(), l.color1(), (float) i / blades);
            blade(c, x, y, z, x + ox, y + oy, z, l.size() * 0.26F * (1.0F - 0.4F * t), color,
                    a * (0.75F - 0.25F * t));
        }
    }

    /**
     * 交错弧刃：若干条新月形刀光绕前向轴分布（六道交错爪刃 / 双重交叉月刃）。
     * 每条弧带用「沿弧推进 + 两端收窄」的四边形链画。
     */
    public static void arcs(Canvas c, Layer l, float t, float a, float x, float y, float z,
                            float dx, float dy, float dz) {
        int arcs = clampDiv(l.count(), 40, 3, 8);
        int segments = clampDiv(l.count(), 6, 12, 44);
        float sweep = (float) (arcs % 2 == 0 ? Math.PI * 1.15D : Math.PI * 0.95D);
        double spin = spinAngle(l, c, x, y, z);
        float travel = l.reach() * ease(t);
        for (int i = 0; i < arcs; i++) {
            double tilt = spin + i * Math.PI / arcs;
            float cx = (float) Math.cos(tilt);
            float cy = (float) Math.sin(tilt);
            int color = mix(l.color0(), l.color1(), (float) i / Math.max(1, arcs - 1));
            float radius = l.size() * (0.72F + 0.16F * (i % 3));
            float fade = a * (0.62F - 0.3F * t) * (0.55F + 0.45F * flick(c.time(), 1.0F + i * 0.31F));
            for (int s = 0; s < segments; s++) {
                float k0 = (float) s / segments;
                float k1 = (float) (s + 1) / segments;
                float taper = (float) Math.sin(Math.PI * Math.min(1.0F, (k0 + k1) * 0.5F));
                float w = radius * 0.30F * taper * (1.0F - 0.45F * t);
                float a0 = (float) (-sweep * 0.5D + sweep * k0);
                float a1 = (float) (-sweep * 0.5D + sweep * k1);
                // 弧在 (右, 上) 平面上绕「前向轴」倾斜：cx/cy 决定这条弧的朝向
                float px0 = (float) Math.cos(a0) * radius;
                float py0 = (float) Math.sin(a0) * radius;
                float px1 = (float) Math.cos(a1) * radius;
                float py1 = (float) Math.sin(a1) * radius;
                float ox0 = x + c.ux() * px0 + c.rx() * py0 * cy - dx * travel;
                float oy0 = y + c.uy() * px0 + c.ry() * py0 * cy - dy * travel;
                float oz0 = z + c.uz() * px0 + c.rz() * py0 * cy - dz * travel;
                float ox1 = x + c.ux() * px1 + c.rx() * py1 * cy - dx * travel;
                float oy1 = y + c.uy() * px1 + c.ry() * py1 * cy - dz * travel;
                float oz1 = z + c.uz() * px1 + c.rz() * py1 * cy - dz * travel;
                band(c, ox0, oy0, oz0, ox1, oy1, oz1, w, color, fade);
            }
        }
    }

    /** 穿刺光轨：几条又细又长的直线刃（细長玫红穿刺光轨）。 */
    public static void streak(Canvas c, Layer l, float t, float a, float x, float y, float z,
                              float dx, float dy, float dz) {
        int n = clampDiv(l.count(), 4, 4, 12);
        int salt = Math.abs(l.id().hashCode());
        float head = l.reach() * ease(t);
        for (int i = 0; i < n; i++) {
            float u = rnd(salt, i) * 2.0F - 1.0F;
            float v = rnd(salt, i + 313) * 2.0F - 1.0F;
            float px = x + c.rx() * u * l.size() * 0.7F + c.ux() * v * l.size() * 0.5F;
            float py = y + c.ry() * u * l.size() * 0.7F + c.uy() * v * l.size() * 0.5F;
            float pz = z + c.rz() * u * l.size() * 0.7F + c.uz() * v * l.size() * 0.5F;
            float len = l.reach() * (0.25F + 0.35F * rnd(salt, i + 71)) ;
            int color = mix(l.color0(), l.color1(), rnd(salt, i + 901));
            blade(c, px - dx * head, py - dy * head, pz - dz * head,
                    px - dx * (head + len), py - dy * (head + len), pz - dz * (head + len),
                    l.size() * 0.14F, color, a * 0.7F * (1.0F - t * 0.6F));
        }
    }

    /** 流动拖尾：沿一条弧线铺的宽带（爪痕辉光 / 月刃流光 / 绯丝引光）。 */
    public static void trail(Canvas c, Layer l, float t, float a, float x, float y, float z,
                             float dx, float dy, float dz) {
        int segments = clampDiv(l.count(), 12, 10, 34);
        float radius = l.size();
        double spin = spinAngle(l, c, x, y, z);
        for (int s = 0; s < segments; s++) {
            float k = (float) s / segments;
            if (k > t * 1.15F) {
                continue;
            }
            double ang = spin + (k - 0.5F) * Math.PI * 1.1D;
            float px = x + (float) Math.cos(ang) * radius - dx * l.reach() * k * ease(t);
            float py = y + (float) Math.sin(ang * 0.55D) * radius * 0.45F - dy * l.reach() * k * ease(t);
            float pz = z + (float) Math.sin(ang) * radius - dz * l.reach() * k * ease(t);
            float w = radius * 0.22F * (0.25F + k) * (1.0F - 0.5F * t);
            int color = mix(l.color0(), l.color1(), k);
            dot(c, px, py, pz, w, color, a * 0.30F * (1.0F - k * 0.7F));
        }
    }

    /** 晶刃／裁枪：带锋脊的长条刃片，沿前向（或从中心向外）射出。 */
    public static void lance(Canvas c, Layer l, float t, float a, float x, float y, float z,
                             float dx, float dy, float dz) {
        int n = clampDiv(l.count(), 12, 3, 9);
        boolean wing = (l.flags() & WING) != 0;
        boolean edge = (l.flags() & THIN) != 0;
        int salt = Math.abs(l.id().hashCode());
        float head = l.reach() * ease(t);
        for (int i = 0; i < n; i++) {
            float u = n == 1 ? 0.0F : (2.0F * i / (n - 1) - 1.0F);
            float spread = u * l.size() * 1.35F;
            float lift = rnd(salt, i + 17) * l.size() * 0.5F;
            float px = x + c.rx() * spread + dx * 0.2F;
            float py = y + lift + c.ry() * spread;
            float pz = z + c.rz() * spread + dz * 0.2F;
            float len = l.size() * (edge ? 2.6F : 1.9F) * (0.7F + 0.5F * rnd(salt, i + 221));
            float width = l.size() * (edge ? 0.10F : 0.26F);
            int color = mix(l.color0(), l.color1(), (float) i / n);
            float fade = a * (edge ? 0.85F : 0.6F) * (1.0F - 0.35F * t);
            bladeAlong(c, px, py, pz, dx, dy, dz, head, len, width, color, fade);
            if (wing) {
                // 六翼金冠：枪头两侧各三片短翼
                for (int w = 0; w < 3; w++) {
                    float off = (w - 1) * width * 1.6F;
                    float alpha = fade * 0.55F;
                    blade(c, px, py + off, pz, px - dx * len * 0.35F, py + off + len * 0.3F,
                            pz - dz * len * 0.35F, width * 0.7F, color, alpha);
                }
            }
            if (!edge) {
                puff(c, px - dx * head, py - dy * head, pz - dz * head, l.size() * 0.55F, color, fade * 0.5F);
            }
        }
    }

    /** 放射晶芒／晶刺：从中心向外飞的碎片。{@code THORN} 改成从地里斜插出来。 */
    public static void shards(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = clampDiv(l.count(), 12, 4, 18);
        boolean thorn = (l.flags() & THORN) != 0;
        boolean fan = (l.flags() & FAN) != 0;
        int salt = Math.abs(l.id().hashCode());
        for (int i = 0; i < n; i++) {
            double ang = rnd(salt, i) * Math.PI * 2.0D;
            float u = (float) Math.cos(ang);
            float v = (float) Math.sin(ang);
            float bias = 0.25F + 0.75F * rnd(salt, i + 401);
            float tp = stagger(t, bias, 0.30F);
            if (tp < 0.0F) {
                continue;
            }
            float reach = l.size() * (thorn ? 0.65F : 1.0F) * ease(tp) * (0.4F + bias);
            float px = x + (fan ? c.rx() * reach * u : u * reach);
            float pz = z + (fan ? c.rz() * reach * u : v * reach);
            float py;
            if (thorn) {
                py = y + 0.05F + reach * 0.75F;
            } else if ((l.flags() & RISE) != 0) {
                py = y + reach * 0.6F;
            } else {
                py = y + (rnd(salt, i + 913) * 2.0F - 1.0F) * l.size() * 0.5F;
            }
            float len = l.size() * (thorn ? 0.55F : 0.34F) * (0.6F + bias);
            int color = mix(l.color0(), l.color1(), bias);
            float fade = a * (0.7F - 0.45F * tp);
            if (thorn) {
                blade(c, px, y, pz, px + u * 0.25F, py, pz + v * 0.25F, len * 0.3F, color, fade * 0.8F);
                blade(c, px, y + 0.02F, pz, px, py + len, pz, len * 0.22F, color, fade);
            } else {
                blade(c, x, y, z, px, py, pz, len * 0.22F, color, fade * 0.75F);
                dot(c, px, py, pz, len * 0.22F, color, fade);
            }
        }
    }

    /** 星芒：若干根长针从中心放射（命中星芒 / 花心爆裂晶锋）。 */
    public static void star(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = clampDiv(l.count(), 8, 6, 14);
        double spin = spinAngle(l, c, x, y, z);
        for (int i = 0; i < n; i++) {
            double ang = spin + i * Math.PI * 2.0D / n;
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            float len = l.size() * (i % 2 == 0 ? 1.0F : 0.66F) * (0.35F + 1.0F * ease(t));
            int color = mix(l.color0(), l.color1(), (float) i / n);
            needle(c, x, y, z, ca, sa, len, l.size() * 0.11F * (1.0F - t * 0.6F), color, a * 0.7F * (1.0F - t));
        }
        puff(c, x, y, z, l.size() * 0.5F * (1.0F - t * 0.5F), l.color0(), a * 0.5F * (1.0F - t));
    }

    // ------------------------------------------------------------------ 环形 / 地面

    /** 单个环：分段的扁带。{@code GROUND} 铺在地面，{@code VERT} 立在竖直面上。 */
    public static void ring(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int segments = clampDiv(l.count(), 6, 12, 44);
        int shells = (l.flags() & TWIN) != 0 ? 2 : 1;
        boolean ground = (l.flags() & GROUND) != 0;
        for (int s = 0; s < shells; s++) {
            float radius = l.size() * (0.35F + 0.75F * ease(t)) * (1.0F - s * 0.32F);
            float width = l.size() * 0.13F * (1.0F - 0.4F * t);
            int color = mix(l.color0(), l.color1(), (float) s / Math.max(1, shells));
            float alpha = a * (0.7F - 0.28F * s) * (1.0F - 0.45F * t);
            ringAt(c, x, y + (ground ? 0.05F : 0.0F), z, radius, width, color, alpha, segments, ground);
        }
    }

    /** 冲击波：一圈向外推的「刃墙」——地面环 + 一小段立起来的壁（双重扩散冲击刃）。 */
    public static void sweep(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int segments = clampDiv(l.count(), 8, 16, 48);
        int shells = l.count() > 250 ? 3 : ((l.flags() & TWIN) != 0 ? 2 : 1);
        for (int s = 0; s < shells; s++) {
            float phase = Math.max(0.0F, t - s * 0.14F) / Math.max(0.2F, 1.0F - s * 0.14F);
            if (phase <= 0.0F) {
                continue;
            }
            float radius = l.size() * (0.25F + 1.05F * ease(Math.min(1.0F, phase)));
            float height = l.size() * 0.34F * (1.0F - phase * 0.6F);
            int color = mix(l.color0(), l.color1(), (float) s / shells);
            float alpha = a * (0.62F - 0.16F * s) * (1.0F - phase * 0.75F);
            wall(c, x, y + 0.06F, z, radius, height, color, alpha, segments);
            ringAt(c, x, y + 0.04F, z, radius, l.size() * 0.07F, color, alpha * 0.9F, segments, true);
        }
    }

    /** 双层透镜：同心的地面（或竖直）光盘，源包 {@code kind=field / mode=13} 的落点。 */
    public static void lens(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int discs = Math.max(2, Math.min(3, l.count() * 2));
        boolean vertical = (l.flags() & VERT) != 0;
        for (int i = 0; i < discs; i++) {
            float k = (float) i / discs;
            float radius = l.size() * (1.0F - k * 0.42F) * (0.45F + 0.65F * ease(t));
            int color = mix(l.color0(), l.color1(), k);
            float alpha = a * (0.34F - 0.09F * i) * (1.0F - 0.25F * t);
            if (vertical) {
                discFace(c, x, y, z, radius, radius * 0.9F, color, alpha, 26);
            } else {
                disc(c, x, y + 0.04F, z, radius, radius * 0.92F, color, alpha, 26);
            }
        }
    }

    /** 地面法阵：六瓣花纹 + 内外两道圆环（flowerSeal 那种「六瓣绯金花纹」）。 */
    public static void seal(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int petals = 6;
        double spin = spinAngle(l, c, x, y, z);
        float radius = l.size() * (0.35F + 0.7F * Math.min(1.0F, t * 2.2F));
        int color = mix(l.color0(), l.color1(), 0.5F);
        ringAt(c, x, y + 0.05F, z, radius, l.size() * 0.05F, color, a * 0.55F, 40, true);
        ringAt(c, x, y + 0.05F, z, radius * 0.62F, l.size() * 0.035F, l.color1(), a * 0.45F, 32, true);
        for (int i = 0; i < petals; i++) {
            double ang = spin + i * Math.PI * 2.0D / petals;
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            float inner = radius * 0.16F;
            float outer = radius * 0.95F;
            float wide = radius * 0.26F;
            // 一片花瓣 = 两个对称四边形拼成梭形
            quad4(c,
                    x + ca * inner - sa * wide, y + 0.06F, z + sa * inner + ca * wide,
                    x + ca * outer - sa * wide * 0.35F, y + 0.06F, z + sa * outer + ca * wide * 0.35F,
                    x + ca * outer, y + 0.06F, z + sa * outer,
                    x + ca * inner, y + 0.06F, z + sa * inner,
                    mix(l.color0(), l.color1(), 0.3F), a * 0.5F);
            quad4(c,
                    x + ca * inner + sa * wide, y + 0.06F, z + sa * inner - ca * wide,
                    x + ca * outer + sa * wide * 0.35F, y + 0.06F, z + sa * outer - ca * wide * 0.35F,
                    x + ca * outer, y + 0.06F, z + sa * outer,
                    x + ca * inner, y + 0.06F, z + sa * inner,
                    mix(l.color0(), l.color1(), 0.7F), a * 0.5F);
        }
    }

    /** 断续刻度环：一圈短刻线（花阵金色刻度 / 鎏金断续阵环）。 */
    public static void ticks(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = clampDiv(l.count(), 6, 10, 36);
        double spin = spinAngle(l, c, x, y, z);
        float radius = l.size() * (0.5F + 0.5F * Math.min(1.0F, t * 2.5F));
        float bar = Math.max(0.025F, radius * 0.018F);
        for (int i = 0; i < n; i++) {
            double ang = spin + i * Math.PI * 2.0D / n;
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            float long1 = (i % 3 == 0) ? radius * 0.18F : radius * 0.09F;
            int color = mix(l.color0(), l.color1(), (float) (i % 3) / 2.0F);
            float alpha = a * (0.6F - 0.25F * t) * (0.6F + 0.4F * flick(c.time(), 1.0F + i * 0.19F));
            floorBar(c, x + ca * radius, z + sa * radius, x + ca * (radius - long1),
                    z + sa * (radius - long1), y + 0.05F, bar, color, alpha);
        }
        ringAt(c, x, y + 0.05F, z, radius, l.size() * 0.03F, l.color1(), a * 0.35F, 40, true);
    }

    /** 六芒星封锁阵：两个反向三角形的描边 + 淡淡的填充。 */
    public static void hex(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        float radius = l.size() * (0.45F + 0.6F * Math.min(1.0F, t * 2.0F));
        double spin = spinAngle(l, c, x, y, z);
        float bar = Math.max(0.03F, radius * 0.022F);
        for (int tri = 0; tri < 2; tri++) {
            int color = mix(l.color0(), l.color1(), tri);
            for (int i = 0; i < 3; i++) {
                double ang0 = spin + tri * Math.PI / 3.0D + i * Math.PI * 2.0D / 3.0D;
                double ang1 = spin + tri * Math.PI / 3.0D + (i + 1) * Math.PI * 2.0D / 3.0D;
                floorBar(c, x + (float) Math.cos(ang0) * radius, z + (float) Math.sin(ang0) * radius,
                        x + (float) Math.cos(ang1) * radius, z + (float) Math.sin(ang1) * radius,
                        y + 0.05F, bar, color, a * 0.85F);
            }
        }
        disc(c, x, y + 0.04F, z, radius * 0.9F, radius * 0.9F, l.color1(), a * 0.10F, 30);
    }

    /** 环阵刻印：一圈菱形浮标（astralRunes 那种断续菱形）。 */
    public static void runes(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = clampDiv(l.count(), 3, 6, 14);
        double spin = spinAngle(l, c, x, y, z);
        float radius = l.size() * (0.5F + 0.5F * Math.min(1.0F, t * 2.0F));
        for (int i = 0; i < n; i++) {
            double ang = spin + i * Math.PI * 2.0D / n;
            float px = x + (float) Math.cos(ang) * radius;
            float pz = z + (float) Math.sin(ang) * radius;
            float py = y + 0.55F + (float) Math.sin(c.time() * 1.6D + i) * 0.10F;
            float size = l.size() * 0.13F;
            int color = mix(l.color0(), l.color1(), (float) i / n);
            float alpha = a * 0.7F * (0.55F + 0.45F * flick(c.time(), 1.0F + i * 0.27F));
            diamond(c, px, py, pz, size, color, alpha);
        }
    }

    /**
     * 蛛网：{@code SPOKE} 画辐射丝，否则画同心弧；两者叠起来就是源包的「四层弧形蛛网」。
     *
     * <p>网面铺在画布平面里（世界层＝正对相机），坠度沿 up 轴反向；丝本身是等宽带而不是
     * 1 像素线 —— 之前整张网由 {@code RenderType.lines()} 的细线拼成，远看就是一团乱线。</p>
     */
    public static void web(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        boolean spoke = (l.flags() & SPOKE) != 0;
        double spin = spinAngle(l, c, x, y, z);
        float radius = l.size() * (0.3F + 0.85F * Math.min(1.0F, t * 1.6F));
        int color = mix(l.color0(), l.color1(), 0.5F);
        float strand = Math.max(0.012F, l.size() * 0.035F);
        float cy = y + 0.5F;
        if (spoke) {
            int n = Math.max(6, Math.min(16, l.count()));
            for (int i = 0; i < n; i++) {
                double ang = spin + i * Math.PI * 2.0D / n;
                Vec dir = planeVec(c, (float) Math.cos(ang), (float) Math.sin(ang));
                float drop = radius * 0.35F;
                band(c, x + dir.x() * radius * 0.1F, cy + dir.y() * radius * 0.1F, z + dir.z() * radius * 0.1F,
                        x + dir.x() * radius, cy + dir.y() * radius - drop, z + dir.z() * radius,
                        strand, color, a * 0.7F);
            }
        } else {
            int rings = 4;
            int segments = clampDiv(l.count(), 8, 14, 40);
            for (int i = 0; i < rings; i++) {
                float rr = radius * (float) (i + 1) / rings;
                float sag = rr * 0.30F;
                float alpha = a * (0.62F - 0.1F * i);
                for (int s = 0; s < segments; s++) {
                    double a0 = spin + s * Math.PI * 2.0D / segments;
                    double a1 = spin + (s + 1) * Math.PI * 2.0D / segments;
                    Vec v0 = planeVec(c, (float) Math.cos(a0), (float) Math.sin(a0));
                    Vec v1 = planeVec(c, (float) Math.cos(a1), (float) Math.sin(a1));
                    // 坠度按 |sin(2a)| 分布：网心垂、挂点紧
                    float d0 = sag * (1.0F - (float) Math.abs(Math.sin(a0 * 2.0D)));
                    float d1 = sag * (1.0F - (float) Math.abs(Math.sin(a1 * 2.0D)));
                    band(c, x + v0.x() * rr, cy + v0.y() * rr - d0, z + v0.z() * rr,
                            x + v1.x() * rr, cy + v1.y() * rr - d1, z + v1.z() * rr, strand, color, alpha);
                }
            }
        }
    }

    // ------------------------------------------------------------------ 立体花 / 蕊

    /**
     * 晶花瓣：绕中心一圈花瓣，铺在画布平面里（花面正对看的人），{@code THIN} 只画锋脊带，
     * {@code DRIFT} 让它飘散落下。原来花瓣落在世界 XZ 平面上，指向镜头前后的那几瓣被侧成细线。
     */
    public static void petal(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        boolean thin = (l.flags() & THIN) != 0;
        boolean drift = (l.flags() & DRIFT) != 0;
        int petals = drift ? clampDiv(l.count(), 8, 6, 14) : 12;
        double spin = spinAngle(l, c, x, y, z);
        float open = drift ? 1.0F : Math.min(1.0F, t * 1.9F);
        for (int i = 0; i < petals; i++) {
            double ang = spin + i * Math.PI * 2.0D / petals;
            float ca = (float) Math.cos(ang);
            float sa = (float) Math.sin(ang);
            Vec dir = planeVec(c, ca, sa);
            Vec side = planeVec(c, -sa, ca);
            float len = l.size() * (thin ? 0.95F : 0.8F) * open;
            float wide = l.size() * (thin ? 0.075F : 0.22F) * open;
            float lift = l.size() * (drift ? -0.25F - t * 0.9F : 0.30F * open);
            float bx = x + dir.x() * len * 0.35F, by = y + dir.y() * len * 0.35F + lift,
                    bz = z + dir.z() * len * 0.35F;
            float tx = x + dir.x() * len, ty = y + dir.y() * len + lift + len * 0.35F,
                    tz = z + dir.z() * len;
            int color = mix(l.color0(), l.color1(), (float) i / petals);
            float alpha = a * (thin ? 0.8F : 0.42F) * (1.0F - t * (drift ? 0.7F : 0.25F));
            if (thin) {
                band(c, bx, by, bz, tx, ty, tz, wide, color, alpha);
                continue;
            }
            quad4(c,
                    bx - side.x() * wide, by - side.y() * wide, bz - side.z() * wide,
                    tx - side.x() * wide * 0.3F, ty - side.y() * wide * 0.3F, tz - side.z() * wide * 0.3F,
                    tx + side.x() * wide * 0.3F, ty + side.y() * wide * 0.3F, tz + side.z() * wide * 0.3F,
                    bx + side.x() * wide, by + side.y() * wide, bz + side.z() * wide,
                    color, alpha);
            // 瓣心一道亮脉，才看得出花瓣是鼓起来的
            band(c, bx, by, bz, tx, ty, tz, wide * 0.16F, l.color1(), alpha * 0.8F);
        }
    }

    /** 花蕊：几根往上顶的细茎，尖端一枚亮点（六束金色花蕊）。 */
    public static void stalk(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = clampDiv(l.count(), 2, 3, 8);
        double spin = spinAngle(l, c, x, y, z);
        for (int i = 0; i < n; i++) {
            double ang = spin + i * Math.PI * 2.0D / n;
            Vec dir = planeVec(c, (float) Math.cos(ang), (float) Math.sin(ang));
            Vec side = planeVec(c, -(float) Math.sin(ang), (float) Math.cos(ang));
            float lean = 0.32F + 0.2F * (i % 2);
            float topX = x + dir.x() * l.size() * lean;
            float topY = y + dir.y() * l.size() * lean;
            float topZ = z + dir.z() * l.size() * lean;
            float rise = l.size() * (0.9F + 0.25F * (i % 3)) * Math.min(1.0F, t * 2.4F);
            int color = mix(l.color0(), l.color1(), (float) i / n);
            // 花蕊本体是一条窄带：1 像素线在远处直接消失，整层就看不见了
            band(c, x, y + 0.1F, z, topX, topY + rise, topZ, Math.max(0.02F, l.size() * 0.045F),
                    color, a * 0.75F);
            band(c, topX, topY + rise, topZ, topX + side.x() * 0.08F, topY + rise + 0.14F,
                    topZ + side.z() * 0.08F, Math.max(0.015F, l.size() * 0.03F), l.color1(), a * 0.6F);
            dot(c, topX, topY + rise + 0.06F, topZ, l.size() * 0.10F, l.color1(),
                    a * 0.9F * flick(c.time(), 1.0F + i));
        }
    }

    // ------------------------------------------------------------------ 柱 / 雷

    /**
     * 光柱：{@code count} 根立柱排开，柱头有一枚沿柱身跑的光球。
     * 默认光球自上而下（星陨曳光 / 终击贯空光柱），带 {@code RISE} 则自下而上（花心贯穿光芒）。
     */
    public static void beam(Canvas c, Layer l, float t, float a, float x, float y, float z) {
        int n = Math.max(1, Math.min(7, l.count()));
        int segments = 14;
        for (int i = 0; i < n; i++) {
            double ang = n == 1 ? 0.0D : spinAngle(l, c, x, y, z) + i * Math.PI * 2.0D / n;
            float off = n == 1 ? 0.0F : l.size() * 2.1F;
            float px = x + (float) Math.cos(ang) * off;
            float pz = z + (float) Math.sin(ang) * off;
            float height = l.reach() * Math.min(1.0F, t * 1.8F);
            float radius = l.size() * (0.4F + 0.25F * (i % 2));
            float fade = a * (0.55F - 0.1F * (i % 3)) * (1.0F - 0.35F * t);
            int color = mix(l.color0(), l.color1(), (float) i / n);
            wall(c, px, y, pz, radius, height, color, fade * 0.55F, segments);
            disc(c, px, y + height, pz, radius * 1.5F, radius, color, fade * 0.5F, segments);
            double k = ((l.flags() & RISE) != 0) ? t : 1.0F - t;
            float headY = y + (float) Math.max(0.0D, Math.min(1.0D, k)) * height;
            puff(c, px, headY, pz, radius * 2.2F, color, fade * 0.8F);
        }
    }

    /**
     * 折线雷：几条从挂点劈向目的地的锯齿链（贯穿雷电折线）。
     * 雷体是面片带、抖动方向落在画布平面内 —— 用 {@code RenderType.lines()} 画的话，
     * 一道 1 像素的线在屏幕上一闪就像根头发，完全撑不起「贯穿雷电」。
     */
    public static void bolt(Canvas c, Layer l, float t, float a, float x, float y, float z,
                            float dx, float dy, float dz) {
        int bolts = clampDiv(l.count(), 16, 2, 6);
        int steps = 9;
        int salt = Math.abs(l.id().hashCode());
        float len = l.reach() * Math.min(1.0F, t * 2.2F);
        Vec zig = widthDir(c, dx, dy, dz);
        for (int i = 0; i < bolts; i++) {
            float u = rnd(salt, i) * 2.0F - 1.0F;
            float v = rnd(salt, i + 211) * 2.0F - 1.0F;
            float sx = x + c.rx() * u * 0.4F + c.ux() * v * 0.3F;
            float sy = y + c.ry() * u * 0.4F + c.uy() * v * 0.3F;
            float sz = z + c.rz() * u * 0.4F + c.uz() * v * 0.3F;
            float ex = sx + dx * len;
            float ey = sy + dy * len;
            float ez = sz + dz * len;
            int color = mix(l.color0(), l.color1(), (float) i / Math.max(1, bolts));
            float alpha = a * 0.85F * (1.0F - t * 0.55F) * (0.55F + 0.45F * flick(c.time(), 3.0F + i * 0.7F));
            float px = sx, py = sy, pz = sz;
            for (int s = 1; s <= steps; s++) {
                float k = (float) s / steps;
                float jitter = (s == steps) ? 0.0F : (rnd(salt + s, i) * 2.0F - 1.0F) * l.size() * 0.5F;
                float nx = sx + (ex - sx) * k + zig.x() * jitter;
                float ny = sy + (ey - sy) * k + zig.y() * jitter;
                float nz = sz + (ez - sz) * k + zig.z() * jitter;
                float w = Math.max(0.02F, l.size() * 0.16F) * (1.0F - 0.55F * k);
                band(c, px, py, pz, nx, ny, nz, w, color, alpha);
                // 每隔几段岔一支短叉，折线才像电而不是像棍子
                if (s % 3 == 0) {
                    float fork = (rnd(salt + 40 + s, i) * 2.0F - 1.0F) * l.size() * 0.8F;
                    band(c, nx, ny, nz, nx + zig.x() * fork, ny + zig.y() * fork - l.size() * 0.3F,
                            nz + zig.z() * fork, w * 0.55F, color, alpha * 0.6F);
                }
                px = nx;
                py = ny;
                pz = nz;
            }
        }
    }

    // ------------------------------------------------------------------ 低层图元

    /** 团光面片：能朝向相机就一张，否则三张互相垂直的（骨骼空间）。 */
    private static void puff(Canvas c, float x, float y, float z, float size, int color, float alpha) {
        if (alpha <= 0.003F || size <= 0.0F) {
            return;
        }
        if (c.billboard()) {
            face(c, x, y, z, size, size, color, alpha);
            return;
        }
        face(c, x, y, z, size, size, color, alpha * 0.7F);
        disc(c, x, y, z, size, size, color, alpha * 0.45F, 12);
        faceZ(c, x, y, z, size, size, color, alpha * 0.45F);
    }

    /** 朝向相机的一张方形面片（用画布的 right/up 基）。 */
    private static void face(Canvas c, float x, float y, float z, float w, float h, int color, float alpha) {
        float hw = w * 0.5F;
        float hh = h * 0.5F;
        float x1 = x - c.rx() * hw - c.ux() * hh, y1 = y - c.ry() * hw - c.uy() * hh,
                z1 = z - c.rz() * hw - c.uz() * hh;
        float x2 = x + c.rx() * hw - c.ux() * hh, y2 = y + c.ry() * hw - c.uy() * hh,
                z2 = z + c.rz() * hw - c.uz() * hh;
        float x3 = x + c.rx() * hw + c.ux() * hh, y3 = y + c.ry() * hw + c.uy() * hh,
                z3 = z + c.rz() * hw + c.uz() * hh;
        float x4 = x - c.rx() * hw + c.ux() * hh, y4 = y - c.ry() * hw + c.uy() * hh,
                z4 = z - c.rz() * hw + c.uz() * hh;
        quad4(c, x1, y1, z1, x2, y2, z2, x3, y3, z3, x4, y4, z4, color, alpha);
    }

    /** 竖直但面向 ±X 的一张面片（骨骼空间的交叉团光用）。 */
    private static void faceZ(Canvas c, float x, float y, float z, float w, float h, int color, float alpha) {
        quad4(c, x - w * 0.5F, y - h * 0.5F, z, x + w * 0.5F, y - h * 0.5F, z,
                x + w * 0.5F, y + h * 0.5F, z, x - w * 0.5F, y + h * 0.5F, z, color, alpha);
    }

    /** 水平圆盘（贴地光盘、环的封口）。 */
    private static void disc(Canvas c, float x, float y, float z, float rx, float rz,
                             int color, float alpha, int segments) {
        if (alpha <= 0.003F) {
            return;
        }
        for (int i = 0; i < segments; i++) {
            double a0 = i * Math.PI * 2.0D / segments;
            double a1 = (i + 1) * Math.PI * 2.0D / segments;
            quad4(c, x, y, z,
                    x + (float) Math.cos(a0) * rx, y, z + (float) Math.sin(a0) * rz,
                    x + (float) Math.cos(a1) * rx, y, z + (float) Math.sin(a1) * rz,
                    x + (float) Math.cos(a1) * rx, y, z + (float) Math.sin(a1) * rz,
                    color, alpha);
        }
    }

    /** 竖直圆盘（面向相机的光盘，破空环 / 竖直透镜用）。 */
    private static void discFace(Canvas c, float x, float y, float z, float rw, float rh,
                                 int color, float alpha, int segments) {
        if (alpha <= 0.003F) {
            return;
        }
        for (int i = 0; i < segments; i++) {
            double a0 = i * Math.PI * 2.0D / segments;
            double a1 = (i + 1) * Math.PI * 2.0D / segments;
            quad4(c, x, y, z,
                    x + (float) Math.cos(a0) * c.rx() * rw + (float) Math.sin(a0) * c.ux() * rh,
                    y + (float) Math.cos(a0) * c.ry() * rw + (float) Math.sin(a0) * c.uy() * rh,
                    z + (float) Math.cos(a0) * c.rz() * rw + (float) Math.sin(a0) * c.uz() * rh,
                    x + (float) Math.cos(a1) * c.rx() * rw + (float) Math.sin(a1) * c.ux() * rh,
                    y + (float) Math.cos(a1) * c.ry() * rw + (float) Math.sin(a1) * c.uy() * rh,
                    z + (float) Math.cos(a1) * c.rz() * rw + (float) Math.sin(a1) * c.uz() * rh,
                    x + (float) Math.cos(a1) * c.rx() * rw + (float) Math.sin(a1) * c.ux() * rh,
                    y + (float) Math.cos(a1) * c.ry() * rw + (float) Math.sin(a1) * c.uy() * rh,
                    z + (float) Math.cos(a1) * c.rz() * rw + (float) Math.sin(a1) * c.uz() * rh,
                    color, alpha);
        }
    }

    /**
     * 一圈扁带：{@code ground} 铺在地板上（法阵、刻度环），否则立在画布平面里正对相机
     * （破空环、竖直透镜）。非贴地的环以前也按世界 XZ 画，玩家眼平看过去整圈侧成一条线。
     */
    private static void ringAt(Canvas c, float x, float y, float z, float radius, float width,
                               int color, float alpha, int segments, boolean ground) {
        if (alpha <= 0.003F || radius <= 0.0F) {
            return;
        }
        float width2 = Math.max(0.02F, width);
        // 环所在平面的两根轴：贴地 = 世界 X/Z，否则 = 画布的 right/up
        float ax = ground ? 1.0F : c.rx(), ay = ground ? 0.0F : c.ry(), az = ground ? 0.0F : c.rz();
        float bx = ground ? 0.0F : c.ux(), by = ground ? 0.0F : c.uy(), bz = ground ? 1.0F : c.uz();
        annulus(c, x, y, z, Math.max(0.02F, radius - width2), radius, color, alpha, segments,
                ax, ay, az, bx, by, bz);
        // 两道向外的软边（源包的 band4 = exp(-|d| * w)）：只有本体时一圈在远处就是
        // 一根描线，加完才像有厚度的光带。叠加是加法混合，中心不会变脏。
        annulus(c, x, y, z, radius, radius + width2 * 1.5F, color, alpha * 0.30F, segments,
                ax, ay, az, bx, by, bz);
        annulus(c, x, y, z, radius + width2 * 1.5F, radius + width2 * 3.4F, color, alpha * 0.11F,
                Math.max(12, segments / 2), ax, ay, az, bx, by, bz);
    }

    /** {@link #ringAt} 的一段圆环：内半径 inner、外半径 outer，铺在 (a, b) 张成的平面里。 */
    private static void annulus(Canvas c, float x, float y, float z, float inner, float outer,
                                int color, float alpha, int segments,
                                float ax, float ay, float az, float bx, float by, float bz) {
        if (alpha <= 0.003F || outer <= inner) {
            return;
        }
        for (int i = 0; i < segments; i++) {
            double a0 = i * Math.PI * 2.0D / segments;
            double a1 = (i + 1) * Math.PI * 2.0D / segments;
            float c0 = (float) Math.cos(a0);
            float s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);
            float o0 = c0 * outer, p0 = s0 * outer;
            float o1 = c1 * outer, p1 = s1 * outer;
            float i0 = c0 * inner, q0 = s0 * inner;
            float i1 = c1 * inner, q1 = s1 * inner;
            quad4(c,
                    x + o0 * ax + p0 * bx, y + o0 * ay + p0 * by, z + o0 * az + p0 * bz,
                    x + o1 * ax + p1 * bx, y + o1 * ay + p1 * by, z + o1 * az + p1 * bz,
                    x + i1 * ax + q1 * bx, y + i1 * ay + q1 * by, z + i1 * az + q1 * bz,
                    x + i0 * ax + q0 * bx, y + i0 * ay + q0 * by, z + i0 * az + q0 * bz, color, alpha);
        }
    }

    /** 空心柱壁：从地面向上高 height（冲击波的「刃墙」、光柱本体）。 */
    private static void wall(Canvas c, float x, float y, float z, float radius, float height,
                            int color, float alpha, int segments) {
        if (alpha <= 0.003F || height <= 0.02F) {
            return;
        }
        float top = y + height;
        for (int i = 0; i < segments; i++) {
            double a0 = i * Math.PI * 2.0D / segments;
            double a1 = (i + 1) * Math.PI * 2.0D / segments;
            float x0 = x + (float) Math.cos(a0) * radius;
            float z0 = z + (float) Math.sin(a0) * radius;
            float x1 = x + (float) Math.cos(a1) * radius;
            float z1 = z + (float) Math.sin(a1) * radius;
            quad4(c, x0, top, z0, x1, top, z1, x1, y, z1, x0, y, z0, color, alpha);
        }
    }

    /** 两点之间的一片带（刃/茎/拖尾都是它），末端收成尖。 */
    private static void blade(Canvas c, float x0, float y0, float z0, float x1, float y1, float z1,
                              float width, int color, float alpha) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        if (alpha <= 0.003F || isZero(dx, dy, dz)) {
            return;
        }
        Vec p = widthDir(c, dx, dy, dz);
        float hw = width * 0.5F;
        // 末端收窄成尖，看着才是「刃」而不是一条布
        quad4(c, x0 - p.x() * hw, y0 - p.y() * hw, z0 - p.z() * hw,
                x1, y1, z1,
                x1, y1, z1,
                x0 + p.x() * hw, y0 + p.y() * hw, z0 + p.z() * hw, color, alpha);
    }

    /** 等宽带：弧刃的一段、蛛丝、折线雷的本体都用它；外侧再摊一道淡边才不像描线。 */
    private static void band(Canvas c, float x0, float y0, float z0, float x1, float y1, float z1,
                             float w, int color, float alpha) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        if (alpha <= 0.003F || isZero(dx, dy, dz)) {
            return;
        }
        Vec p = widthDir(c, dx, dy, dz);
        strip(c, x0, y0, z0, x1, y1, z1, w, color, alpha, p);
        strip(c, x0, y0, z0, x1, y1, z1, w * 2.2F, color, alpha * 0.28F, p);
    }

    /** 沿 {@code p} 摊开半宽 {@code w} 的一片带。 */
    private static void strip(Canvas c, float x0, float y0, float z0, float x1, float y1, float z1,
                              float w, int color, float alpha, Vec p) {
        if (alpha <= 0.003F) {
            return;
        }
        float px = p.x() * w, py = p.y() * w, pz = p.z() * w;
        quad4(c, x0 - px, y0 - py, z0 - pz, x1 - px, y1 - py, z1 - pz,
                x1 + px, y1 + py, z1 + pz, x0 + px, y0 + py, z0 + pz, color, alpha);
    }

    /**
     * 一截线段该往哪个方向摊开宽度。
     *
     * <p>取 {@code seg × 画布法向}：结果同时垂直于线段和画布法向，所以一定躺在画布平面里，
     * 这片带从哪个角度看都是「正对」的。原来取的是 {@code seg × 相机 up}，于是竖直向上的刃
     * （爪刃上挥、光柱、裁枪）叉积退化，整片带子侧过去 —— 眼平视角看就压成一条线。</p>
     */
    private static Vec widthDir(Canvas c, float dx, float dy, float dz) {
        float cx = dy * c.fz() - dz * c.fy();
        float cy = dz * c.fx() - dx * c.fz();
        float cz = dx * c.fy() - dy * c.fx();
        float cn = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
        // 线段正对/背对镜头时叉积为 0，此时任何方向都一样，取画布的 up
        return cn < 1.0E-4F ? new Vec(c.ux(), c.uy(), c.uz())
                : new Vec(cx / cn, cy / cn, cz / cn);
    }

    /** 画布平面上「沿 right 走 cos、沿 up 走 sin」的单位方向，用来铺环、星芒、菱形。 */
    private static Vec planeVec(Canvas c, float cos, float sin) {
        return new Vec(c.rx() * cos + c.ux() * sin,
                c.ry() * cos + c.uy() * sin,
                c.rz() * cos + c.uz() * sin);
    }

    private static boolean isZero(float x, float y, float z) {
        return x * x + y * y + z * z < 1.0E-8F;
    }

    /** 一个方向向量（只在图元内部活几行，不值得引 joml）。 */
    private record Vec(float x, float y, float z) {
    }

    /** 一段「沿方向推进的刃」：起点在挂点，朝 (dx,dy,dz) 飞出 len，头在 head 处。 */
    private static void bladeAlong(Canvas c, float x, float y, float z, float dx, float dy, float dz,
                                   float head, float len, float width, int color, float alpha) {
        float tail = Math.max(0.0F, head - len);
        blade(c, x + dx * tail, y + dy * tail, z + dz * tail,
                x + dx * head, y + dy * head, z + dz * head, width, color, alpha);
    }

    /** 一个菱形浮标：长轴沿画布 up、短轴沿画布 right，所以永远正对着看的人。 */
    private static void diamond(Canvas c, float x, float y, float z, float size, int color, float alpha) {
        quad4(c, x + c.ux() * size, y + c.uy() * size, z + c.uz() * size,
                x + c.rx() * size * 0.6F, y + c.ry() * size * 0.6F, z + c.rz() * size * 0.6F,
                x - c.ux() * size, y - c.uy() * size, z - c.uz() * size,
                x - c.rx() * size * 0.6F, y - c.ry() * size * 0.6F, z - c.rz() * size * 0.6F,
                color, alpha);
    }

    /**
     * 一根放射尖针：从挂点沿画布平面的 {@code (cos, sin)} 方向长出 {@code len}，根部宽、尖端窄。
     * 命中星芒和闪光都用它 —— 铺在画布平面上，从哪个角度看都是一颗星，而不是侧过去的一条线。
     */
    private static void needle(Canvas c, float x, float y, float z, float cos, float sin, float len,
                              float width, int color, float alpha) {
        Vec dir = planeVec(c, cos, sin);
        Vec side = planeVec(c, -sin, cos);
        float hx = x + dir.x() * len, hy = y + dir.y() * len, hz = z + dir.z() * len;
        quad4(c, x - side.x() * width, y - side.y() * width, z - side.z() * width,
                hx - side.x() * width * 0.18F, hy - side.y() * width * 0.18F, hz - side.z() * width * 0.18F,
                hx + side.x() * width * 0.18F, hy + side.y() * width * 0.18F, hz + side.z() * width * 0.18F,
                x + side.x() * width, y + side.y() * width, z + side.z() * width, color, alpha);
    }

    /** 小亮点（星屑、花蕊尖、网交点）。 */
    private static void dot(Canvas c, float x, float y, float z, float size, int color, float alpha) {
        if (alpha <= 0.003F) {
            return;
        }
        if (c.billboard()) {
            face(c, x, y, z, size, size, color, alpha);
        } else {
            disc(c, x, y, z, size, size, color, alpha, 6);
        }
    }

    private static void quad4(Canvas c, double x1, double y1, double z1, double x2, double y2, double z2,
                              double x3, double y3, double z3, double x4, double y4, double z4,
                              int color, float alpha) {
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        Matrix4f m = c.pose();
        VertexConsumer buf = c.quads();
        buf.vertex(m, (float) x1, (float) y1, (float) z1).color(r, g, b, alpha).endVertex();
        buf.vertex(m, (float) x2, (float) y2, (float) z2).color(r, g, b, alpha).endVertex();
        buf.vertex(m, (float) x3, (float) y3, (float) z3).color(r, g, b, alpha).endVertex();
        buf.vertex(m, (float) x4, (float) y4, (float) z4).color(r, g, b, alpha).endVertex();
    }

    /** 地面上的一条扁带（刻度、六芒星描边）：贴地铺，宽度沿切向，不再是 1 像素细线。 */
    private static void floorBar(Canvas c, float x0, float z0, float x1, float z1, float y, float w,
                                 int color, float alpha) {
        float dx = x1 - x0;
        float dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4F || alpha <= 0.003F) {
            return;
        }
        // 本体 + 两道两侧衰减的软边：刻度与描边只有本体时，站远一点整圈就成铅笔画的
        floorStrip(c, x0, z0, x1, z1, y, dx, dz, len, w, color, alpha);
        floorStrip(c, x0, z0, x1, z1, y, dx, dz, len, w * 2.3F, color, alpha * 0.32F);
        floorStrip(c, x0, z0, x1, z1, y, dx, dz, len, w * 4.6F, color, alpha * 0.11F);
    }

    /** {@link #floorBar} 的一道：半宽 {@code w}，垂直方向取水平切线的法线。 */
    private static void floorStrip(Canvas c, float x0, float z0, float x1, float z1, float y,
                                   float dx, float dz, float len, float w, int color, float alpha) {
        if (alpha <= 0.003F) {
            return;
        }
        float px = -dz / len * w;
        float pz = dx / len * w;
        quad4(c, x0 + px, y, z0 + pz, x1 + px, y, z1 + pz, x1 - px, y, z1 - pz, x0 - px, y, z0 - pz,
                color, alpha);
    }

    // ------------------------------------------------------------------ 小工具

    /** 0xRRGGBB 两端颜色按 k 线性混合。 */
    private static int mix(int from, int to, float k) {
        float clamp = Math.max(0.0F, Math.min(1.0F, k));
        int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * clamp);
        int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * clamp);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * clamp);
        return (r << 16) | (g << 8) | b;
    }

    private static float ease(float t) {
        float k = Math.max(0.0F, Math.min(1.0F, t));
        return k * k * (3.0F - 2.0F * k);
    }

    /** 慢一拍再冲出去的运动曲线（比线性更像「甩」而不是「平移」）。 */
    private static float flick(double time, float rate) {
        return 0.5F + 0.5F * (float) Math.sin(time * 6.28318530718D * rate * 0.35D);
    }

    /** 整数除法夹到区间，用于把源包 count 折算成实例数/段数。 */
    private static int clampDiv(int count, int divisor, int min, int max) {
        return Math.max(min, Math.min(max, count / divisor));
    }

    /** 两个点一组，轨道半径分层用。 */
    private static int orbitDiv(int n) {
        return Math.max(2, n / 2);
    }

    /**
     * 旋转相位：带 {@code SPIN} 的层随时间转，不带的用一个由 id 定出来的固定偏角。
     * 固定偏角是按层错开的，免得十几层同心图元的瓣全叠在同一根线上。
     */
    private static double spinAngle(Layer layer, Canvas c, float x, float y, float z) {
        double base = ((layer.id().hashCode() & 0xFFFF) % 3600) * Math.PI / 1800.0D;
        if ((layer.flags() & (SPIN | HOLD)) == 0 && (layer.flags() & INWARD) == 0) {
            return base;
        }
        return base + c.time() * 0.42D;
    }

    /** 确定性伪随机：同一个 (salt, index) 永远给同一个 0..1，特效才不会每帧重掷一次。 */
    private static float rnd(int salt, int index) {
        int h = salt * 374761393 + index * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return (h & 0xFFFFFF) / 16777216.0F;
    }

    /**
     * 逐实例错拍（源包每层的 {@code delay} + {@code frac(j * 0.618)} 打散）。
     *
     * <p>整层用同一个 {@code t} 时，一蓬碎光会「整块蹦出来」再整块消失；把每枚的时间轴按
     * 它的随机数平移 {@code span}，出场与消散才连成一片。返回负数 = 这一枚还没到出场时间。</p>
     */
    private static float stagger(float t, float rand, float span) {
        float s = (t - span * rand) / (1.0F - span);
        return s <= 0.0F ? -1.0F : Math.min(1.0F, s);
    }
}
