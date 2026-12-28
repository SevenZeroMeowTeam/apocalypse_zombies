package com.apocalypse.zombies.client.renderer;

import java.util.List;
import java.util.Optional;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import com.apocalypse.zombies.client.ClientConfig;
import com.apocalypse.zombies.entity.EliteAbility;
import com.apocalypse.zombies.entity.FxEliteZombie;

/**
 * 世界挂点的技能特效：脚下的落势震尘、身前甩出的飞刃扇面、目标脚下的法阵 / 蛛网 / 裁枪阵。
 *
 * <p>和 {@link SkillFxLayer} 是同一张 {@link SkillFxSpec} 表的另一半 —— 表里 {@code anchor}
 * 是骨骼的走那条路，是 FEET / FORWARD / TARGET 的走这里。</p>
 *
 * <p>画在 {@code AFTER_TRANSLUCENT_BLOCKS}：比天幕和水面反光晚，比粒子早，所以法阵能压在
 * 草地上而不是被半透明方块糊掉。坐标空间是「相对相机的世界坐标」，沿用仓库里已经验证过的
 * 那套写法（{@link OrbitalStrikeHighlighter}）：单位阵 → 平移 −相机 → 拿 {@code last().pose()}
 * 当 MVP。因此下面所有点都是<b>世界坐标</b>，不需要再乘任何矩阵。</p>
 *
 * <p>不做插值：施法期间 {@code EliteAbilityDriver} 会把怪钉在原地（清寻路 + 清移动输入），
 * 而 TARGET 锚点本来就是冻住的方块坐标。唯一会滑的是被击退的瞬间，那正好是特效该跟不上的时候。</p>
 */
public final class MobSkillFx {

    /** 超过这个距离就不画：特效最远只铺到 24 格（裁枪阵），再远玩家也看不清是什么。 */
    private static final double MAX_DISTANCE_SQR = 72.0D * 72.0D;

    private MobSkillFx() {
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        if (!ClientConfig.MOB_SKILL_FX.get()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level == null || minecraft.player == null) {
            return;
        }
        Camera camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        AABB scope = new AABB(eye.x, eye.y, eye.z, eye.x, eye.y, eye.z).inflate(MAX_DISTANCE_SQR);
        List<FxEliteZombie> mobs = level.getEntitiesOfClass(FxEliteZombie.class, scope,
                mob -> !mob.isRemoved() && !mob.getAbility().isIdle());
        if (mobs.isEmpty()) {
            return;
        }
        // 相机基：right 取水平的视线法向，up 再和两者正交；只要 up 朝上， billboard 就不会歪
        Vec3 look = camera.getEntity() == null ? new Vec3(0.0D, 0.0D, 1.0D)
                : camera.getEntity().getLookAngle();
        if (look.lengthSqr() < 1.0E-6D) {
            look = new Vec3(0.0D, 0.0D, 1.0D);
        }
        look = look.normalize();
        Vec3 right = new Vec3(look.z, 0.0D, -look.x);
        if (right.lengthSqr() < 1.0E-6D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.normalize();
        }
        Vec3 up = look.cross(right);
        if (up.y < 0.0D) {
            up = up.scale(-1.0D);
        }

        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        pose.pushPose();
        pose.setIdentity();
        pose.translate(-eye.x, -eye.y, -eye.z);
        Matrix4f matrix = pose.last().pose();
        VertexConsumer quads = buffers.getBuffer(RenderType.debugQuads());
        float brightness = ClientConfig.MOB_SKILL_FX_BRIGHTNESS.get() / 100.0F;
        double time = (level.getGameTime() + (double) event.getPartialTick()) / 20.0D;
        FxShapes.Canvas canvas = new FxShapes.Canvas(matrix, quads,
                (float) right.x, (float) right.y, (float) right.z,
                (float) up.x, (float) up.y, (float) up.z,
                (float) look.x, (float) look.y, (float) look.z, true, time);
        for (FxEliteZombie mob : mobs) {
            renderMob(canvas, mob, brightness, event.getPartialTick(), eye);
        }
        buffers.endBatch(RenderType.debugQuads());
        pose.popPose();
    }

    private static void renderMob(FxShapes.Canvas canvas, FxEliteZombie mob, float brightness,
            float partialTick, Vec3 eye) {
        EliteAbility ability = mob.getAbility();
        float overall = mob.fxProgress(partialTick);
        if (ability.isIdle() || overall < 0.0F) {
            return;
        }
        double mx = mob.getX();
        double my = mob.getY();
        double mz = mob.getZ();
        Vec3 flat = mobLook(mob, partialTick);
        Vec3 chest = new Vec3(mx, my + 1.25D, mz);
        Optional<BlockPos> anchor = mob.fxAnchorOrNone();
        for (SkillFxSpec.Layer layer : SkillFxSpec.layers(mob.fxKey())) {
            if (SkillFxSpec.boneAnchor(layer.anchor())) {
                continue;
            }
            float local = SkillFxSpec.localProgress(layer, ability, overall);
            if (local < 0.0F) {
                continue;
            }
            float strength = SkillFxSpec.strength(layer, local, overall) * brightness;
            if (strength <= 0.004F) {
                continue;
            }
            double px, py, pz, dx, dy, dz;
            switch (layer.anchor()) {
                case SkillFxSpec.FEET: {
                    px = mx;
                    py = my + 0.05D;
                    pz = mz;
                    dx = dy = dz = 0.0D;
                    break;
                }
                case SkillFxSpec.TARGET: {
                    // 冻住的落点；没冻住（目标跑了/被清）就退回身前 4 格，别把大招放没
                    if (anchor.isPresent()) {
                        BlockPos pos = anchor.get();
                        px = FxEliteZombie.anchorX(pos);
                        py = pos.getY() + 0.05D;
                        pz = FxEliteZombie.anchorZ(pos);
                    } else {
                        px = chest.x + flat.x * 4.0D;
                        py = my + 0.05D;
                        pz = chest.z + flat.z * 4.0D;
                    }
                    dx = flat.x;
                    dy = 0.0D;
                    dz = flat.z;
                    break;
                }
                default: {
                    // FORWARD：胸口高度沿视线走，光柱类（BOLT / STREAK）也从这里起头
                    px = chest.x;
                    py = chest.y;
                    pz = chest.z;
                    dx = flat.x;
                    dy = 0.06D;
                    dz = flat.z;
                    break;
                }
            }
            // 贴脸淡出（源包 Grain.place 里的 sat((dist - .21) / .72)）：相机钻进图元内部时，
            // 一整面不透明的光板糊住屏幕比特效本身难看得多。留 0.35 的底，正常距离该亮还是亮。
            double nx = px - eye.x, ny = py - eye.y, nz = pz - eye.z;
            double near = Math.sqrt(nx * nx + ny * ny + nz * nz);
            float nearFade = 0.35F + 0.65F * Math.max(0.0F, Math.min(1.0F, (float) ((near - 1.10D) / 1.30D)));
            FxShapes.draw(canvas, layer, Math.max(0.0F, local), strength * nearFade,
                    (float) px, (float) py, (float) pz, (float) dx, (float) dy, (float) dz);
        }
    }

    /** 怪的水平朝向（客户端的 rot 已经是插值过的）。 */
    private static Vec3 mobLook(FxEliteZombie mob, float partialTick) {
        float yRot = Mth.lerp(partialTick, mob.yRotO, mob.getYRot()) * Mth.DEG_TO_RAD;
        Vec3 look = new Vec3(-Mth.sin(yRot), 0.0D, Mth.cos(yRot));
        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive()) {
            double dx = target.getX() - mob.getX();
            double dz = target.getZ() - mob.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 1.0E-3D) {
                return new Vec3(dx / len, 0.0D, dz / len);
            }
        }
        return look;
    }
}
