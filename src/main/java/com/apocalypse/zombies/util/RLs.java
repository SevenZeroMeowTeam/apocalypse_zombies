package com.apocalypse.zombies.util;

import java.util.Locale;

import net.minecraft.resources.ResourceLocation;

/**
 * ResourceLocation 解析工具 —— 网易《我的世界》中国版 Java 版兼容用。
 *
 * <p>网易端运行时的原版代码缺 {@code ResourceLocation} 在 1.19.3 才加入的那批便捷静态
 * （{@code fromNamespaceAndPath} / {@code withDefaultNamespace} / {@code tryParse}，
 * 2026-12-24 真机实证：一链接到就 {@code NoSuchMethodError}）。它们的等价写法里只有
 * <b>两参构造器 {@code new ResourceLocation(ns, path)}</b> 在所有版本、两套运行时里都有
 * ——本工具类与项目里的资源路径构造一律用它。</p>
 *
 * <p>解析配置 / NBT 里的自由文本 id 时用 {@link #tryParse}：语义照原版复刻（小写化、
 * 冒号切分、字符校验，解析不出来返回 {@code null} 而不是抛异常），但只依赖两参构造器
 * ——校验在进构造器之前做完，坏输入不会走到构造器抛异常的那条路，也就不会链接到
 * 版本差异不明的异常类。</p>
 */
public final class RLs {

    private RLs() {
    }

    /**
     * 等价于原版 {@code ResourceLocation.tryParse}（1.19.3 才有的静态方法，网易端没有）：
     * 合法 id 原样解析（没有冒号时补 {@code minecraft:} 前缀），不合法返回 {@code null}。
     */
    public static ResourceLocation tryParse(String text) {
        if (text == null) {
            return null;
        }
        String s = text.toLowerCase(Locale.ROOT);
        String ns;
        String path;
        int colon = s.indexOf(':');
        if (colon < 0) {
            ns = "minecraft";
            path = s;
        } else if (colon == 0 || colon == s.length() - 1 || s.indexOf(':', colon + 1) >= 0) {
            // 开头冒号 / 结尾冒号 / 多个冒号，与原版一样判为不合法
            return null;
        } else {
            ns = s.substring(0, colon);
            path = s.substring(colon + 1);
        }
        // 空段与坏字符都拦在构造器外：原版构造器对坏输入会抛异常（异常类网易端未核验），
        // tryParse 的契约是不抛——所以这里返回 null
        if (ns.isEmpty() || path.isEmpty()
                || !ns.chars().allMatch(RLs::validNamespaceChar)
                || !path.chars().allMatch(RLs::validPathChar)) {
            return null;
        }
        return new ResourceLocation(ns, path);
    }

    /** 命名空间合法字符：{@code [a-z0-9_.-]}（与原版 isValidNamespace 一致）。 */
    private static boolean validNamespaceChar(int c) {
        return c == '_' || c == '-' || c == '.' || c >= '0' && c <= '9' || c >= 'a' && c <= 'z';
    }

    /** 路径合法字符：{@code [a-z0-9/._-]}（与原版 isValidPath 一致）。 */
    private static boolean validPathChar(int c) {
        return c == '_' || c == '-' || c == '.' || c == '/'
                || c >= '0' && c <= '9' || c >= 'a' && c <= 'z';
    }
}
