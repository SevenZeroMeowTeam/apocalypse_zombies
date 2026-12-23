package com.apocalypse.zombies.client.renderer;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.entity.SilverBellEntity;

/**
 * 把 bbmodel 里的网格元素（Blockbench 5.0 的 mesh：脸颊、眼片、裙侧垂链、
 * 迷你蓝鲸……）画出来。
 *
 * <p>GeckoLib 4.8.4 能反序列化 {@code poly_mesh}，但渲染路径完全不读它 —— 官方
 * 只渲染 cubes。网格数据由 {@code tools/silver_bell_build.py} 导出成
 * {@code mesh/silver_bell_mesh.json}：按骨骼分组的四边形，坐标是「格」单位
 * （Blockbench 绝对坐标 / 16），UV 已归一化，法线取顶点绕序的叉积。</p>
 *
 * <p><b>这个文件不能放进 {@code geo/}</b>：GeckoLib 在资源重载时会把 {@code geo/} 下
 * 每一个 .json 都当 Bedrock 几何解析，拿到没有 {@code minecraft:geometry} 的文件就
 * 数组越界，整次重载失败、客户端启动即崩（6.10.2～6.11.0 就栽在这里）。</p>
 *
 * <p>{@link #renderForBone} 拿到的 poseStack 已经停在骨骼空间 —— 与 cubes 用的
 * 是同一套绝对坐标，所以这里不需要任何镜像或平移；动画的位移/旋转/缩放已经
 * 在骨骼矩阵里了。</p>
 */
public class SilverBellMeshLayer extends GeoRenderLayer<SilverBellEntity> {

    private static final ResourceLocation MESH_DATA =
            new ResourceLocation(ApocalypseZombies.MOD_ID, "mesh/silver_bell_mesh.json");
    private static final ResourceLocation[] TEXTURES = {
            new ResourceLocation(ApocalypseZombies.MOD_ID, "textures/entity/silver_bell.png"),
            new ResourceLocation(ApocalypseZombies.MOD_ID, "textures/entity/silver_bell_mesh.png"),
    };
    private static MeshData cache;

    public SilverBellMeshLayer(GeoRenderer<SilverBellEntity> renderer) {
        super(renderer);
    }

    @Override
    public void renderForBone(PoseStack poseStack, SilverBellEntity animatable, GeoBone bone, RenderType renderType,
            MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick,
            int packedLight, int packedOverlay) {
        MeshData data = meshData();
        if (data == null || data.bones == null || bone.isHidden()) {
            return;
        }
        Map<String, float[][]> byTexture = data.bones.get(bone.getName());
        if (byTexture == null) {
            return;
        }
        Matrix4f pose = poseStack.last().pose();
        Matrix3f normal = poseStack.last().normal();
        for (Map.Entry<String, float[][]> entry : byTexture.entrySet()) {
            int index;
            try {
                index = Integer.parseInt(entry.getKey());
            } catch (NumberFormatException e) {
                continue;
            }
            if (index < 0 || index >= TEXTURES.length) {
                continue;
            }
            VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(TEXTURES[index]));
            for (float[] quad : entry.getValue()) {
                for (int i = 0; i < 4; i++) {
                    int o = 3 + i * 5;
                    consumer.vertex(pose, quad[o], quad[o + 1], quad[o + 2])
                            .color(255, 255, 255, 255)
                            .uv(quad[o + 3], quad[o + 4])
                            .overlayCoords(packedOverlay)
                            .uv2(packedLight)
                            .normal(normal, quad[0], quad[1], quad[2])
                            .endVertex();
                }
            }
        }
    }

    private static MeshData meshData() {
        if (cache != null) {
            return cache;
        }
        Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(MESH_DATA);
        if (resource.isEmpty()) {
            ApocalypseZombies.LOGGER.warn("银铃网格数据缺失：{}", MESH_DATA);
            cache = MeshData.EMPTY;
            return cache;
        }
        try (Reader reader = new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8)) {
            cache = new Gson().fromJson(reader, MeshData.class);
        } catch (Exception e) {
            ApocalypseZombies.LOGGER.warn("银铃网格数据读取失败：{}", MESH_DATA, e);
            cache = MeshData.EMPTY;
        }
        if (cache == null) {
            cache = MeshData.EMPTY;
        }
        return cache;
    }

    private static final class MeshData {
        static final MeshData EMPTY = new MeshData();

        @SerializedName("texture_size")
        int[] textureSize;
        Map<String, Map<String, float[][]>> bones;
    }
}
