package com.apocalypse.zombies.client.texture;

import com.apocalypse.zombies.ApocalypseZombies;
import com.apocalypse.zombies.Config;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.Random;

/**
 * 程序化纹理生成（v6.7.0）。
 *
 * <p>本模组的爆炸观感需要两张运行期生成的贴图 —— 它们不该出现在资源包里，因为形状要跟着
 * 配置与爆炸半径走：</p>
 * <ul>
 *   <li><b>glow</b>：柔和径向辉光，白热核心 → 暖橙边缘 → 透明。爆炸中心的闪光公告板用它。</li>
 *   <li><b>scorch</b>：焦痕，深炭底 + 噪点 + 中心余烬，四周边缘降透明。
 *       爆炸后铺在弹坑底面的贴花用它（弹坑底面用 heightmap 逐格贴合）。</li>
 * </ul>
 *
 * <p><b>为什么要手写像素而不是用 NativeImage#setPixels 的 ByteBuffer</b>：
 * {@link DynamicTexture#getPixels()} 返回的是 {@link NativeImage}，它没有整块 ByteBuffer
 * 的写入口；逐像素 {@link NativeImage#setPixelRGBA(int, int, int)} 是唯一的正路。
 * 注意它吃的是 <b>ABGR</b> 打包（alpha &lt;&lt; 24 | blue &lt;&lt; 16 | green &lt;&lt; 8 | red），
 * 与常见的 ARGB 顺序相反 —— {@link #packAbgr} 统一处理，写错顺序颜色会整个对不上。</p>
 *
 * <p><b>注册时机</b>：惰性注册 —— 第一次渲染真正要用到才生成上传，必然发生在渲染线程，
 * 正好满足 {@link net.minecraft.client.renderer.texture.TextureManager} 的线程要求。
 * 退出世界不清除：贴图是内容不是状态，重进世界直接复用。</p>
 */
public final class TextureEnhancer {

    /** 辉光贴图边长（像素）。128 够一张软渐变，不必上 256。 */
    private static final int GLOW_SIZE = 128;
    /** 焦痕贴图边长。弹坑贴花会被拉伸，噪点密度按这个尺寸调。 */
    private static final int SCORCH_SIZE = 128;

    private static ResourceLocation glowTexture;
    private static ResourceLocation scorchTexture;

    private TextureEnhancer() {
    }

    // ------------------------------------------------------------------ 生成

    /**
     * 柔和径向辉光：中心白热，向外过渡到暖橙并平滑降到全透明。
     *
     * <p>透明度走平方衰减（{@code (1-d)²}），比线性衰减更聚芯 —— 爆炸闪光要的是
     * 「中心一团火、边缘化进空气」，不是一只硬边球。</p>
     */
    public static NativeImage generateGlowImage(int size) {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, size, size, false);
        float centre = (size - 1) / 2.0F;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x - centre) / centre;
                float dy = (y - centre) / centre;
                float d = Mth.clamp((float) Math.sqrt(dx * dx + dy * dy), 0.0F, 1.0F);
                float r = 1.0F;
                float g = Mth.lerp(d, 1.0F, 0.55F);
                float b = Mth.lerp(d * d, 1.0F, 0.15F);
                float a = (1.0F - d) * (1.0F - d);
                image.setPixelRGBA(x, y, packAbgr(r, g, b, a));
            }
        }
        return image;
    }

    /**
     * 焦痕：深炭底色 + 细噪点 + 中心暗红余烬，边缘半径外降透明到 0，
     * 这样铺在地上没有硬方框。固定种子 —— 每次生成的纹理一致，不随重启变花。
     */
    public static NativeImage generateScorchImage(int size) {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, size, size, false);
        Random random = new Random(42L);
        float centre = (size - 1) / 2.0F;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x - centre) / centre;
                float dy = (y - centre) / centre;
                float d = (float) Math.sqrt(dx * dx + dy * dy);

                // 炭黑底 + 噪点
                float noise = random.nextFloat() * 0.18F;
                float r = 0.10F + noise;
                float g = 0.08F + noise * 0.8F;
                float b = 0.07F + noise * 0.6F;

                // 中心余烬：暗红热斑，越靠中心越亮
                if (d < 0.35F) {
                    float ember = 1.0F - d / 0.35F;
                    r += ember * 0.28F;
                    g += ember * 0.10F;
                }

                // 边缘透明：0.82 之后平滑降到 0，避免贴花四角出硬边
                float a = d >= 0.82F ? (1.0F - (d - 0.82F) / 0.18F) : 1.0F;
                // 中心到边缘之间的零星孔洞，让焦痕不那么"像一块饼"
                if (d > 0.3F && d < 0.82F && random.nextFloat() < 0.10F) {
                    a *= 0.35F;
                }
                image.setPixelRGBA(x, y, packAbgr(r, g, b, a));
            }
        }
        return image;
    }

    /** NativeImage 吃 ABGR 打包：alpha 高位在前、red 低位在后。 */
    private static int packAbgr(float r, float g, float b, float a) {
        int ir = (int) (Mth.clamp(r, 0.0F, 1.0F) * 255.0F) & 0xFF;
        int ig = (int) (Mth.clamp(g, 0.0F, 1.0F) * 255.0F) & 0xFF;
        int ib = (int) (Mth.clamp(b, 0.0F, 1.0F) * 255.0F) & 0xFF;
        int ia = (int) (Mth.clamp(a, 0.0F, 1.0F) * 255.0F) & 0xFF;
        return (ia << 24) | (ib << 16) | (ig << 8) | ir;
    }

    // ------------------------------------------------------------------ 惰性注册

    /** 爆炸闪光的辉光贴图（第一次渲染取用时才生成上传）。 */
    public static ResourceLocation glowTexture() {
        if (glowTexture == null) {
            glowTexture = register("dynamic/explosion_glow", generateGlowImage(GLOW_SIZE));
        }
        return glowTexture;
    }

    /** 弹坑焦痕贴图（同上）。 */
    public static ResourceLocation scorchTexture() {
        if (scorchTexture == null) {
            scorchTexture = register("dynamic/explosion_scorch", generateScorchImage(SCORCH_SIZE));
        }
        return scorchTexture;
    }

    /**
     * 生成并注册一张动态贴图。 blur 由 realistic_fx.texture_filtering 控制：
     * 开 = 双线性（软渐变不打马赛克），关 = 最近邻（原版像素风）。
     * 生成的贴图不需要 mipmap —— 它们只近距离渲染，远处的爆炸会先被距离剔除。
     */
    private static ResourceLocation register(String path, NativeImage image) {
        DynamicTexture texture = new DynamicTexture(image);
        texture.setFilter(Config.ENABLE_TEXTURE_FILTERING.get(), false);
        ResourceLocation location = new ResourceLocation(ApocalypseZombies.MOD_ID, path);
        Minecraft.getInstance().getTextureManager().register(location, texture);
        return location;
    }
}
