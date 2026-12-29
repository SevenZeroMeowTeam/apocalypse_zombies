package com.apocalypse.zombies.ai;

import com.apocalypse.zombies.Config;

/**
 * 她的脑子接在哪 —— 本机 LM Studio，还是启动器自带的模型服务。
 *
 * <p>两条后端说<b>同一种话</b>：都是 OpenAI 兼容的 {@code POST /v1/chat/completions}，
 * 请求体与回包解析全部复用 {@link LmStudioWire}。所以「换后端」在这套代码里只是换两个字符串
 * （地址 + 模型名），她的说话风格、能做的动作、提示词一个字都不变 —— 这也正是能安全切换的前提：
 * 换后端不会把已经调好的行为再赌一次。</p>
 *
 * <p>这里只读配置、不碰网络，所以可以在主线程上调。注意生效时机：值是每次说话现读的，但 Forge 的
 * COMMON 配置只在<b>服务端启动</b>时读一次 —— 实机验过手改 toml 和 {@code /reload} 都不会改变
 * {@link #name()}，换后端要重启服务端（重启后用 {@code /apocalypse bell ai status} 确认她接的是哪一路）。</p>
 */
public final class AiBackend {

    /** 本机 LM Studio（默认）。 */
    public static final String LMSTUDIO = "lmstudio";

    /** 启动器自带的模型服务（配置里填地址；没填就直接回一句提示，不去等超时）。 */
    public static final String LAUNCHER = "launcher";

    private AiBackend() {
    }

    /** 当前后端名（配置写了别的都算 {@link #LMSTUDIO}，宁可用 defaults 也不让她变哑）。 */
    public static String name() {
        String raw = Config.CAT_GIRL_AI_BACKEND.get();
        return raw != null && LAUNCHER.equalsIgnoreCase(raw.trim()) ? LAUNCHER : LMSTUDIO;
    }

    public static boolean isLauncher() {
        return LAUNCHER.equals(name());
    }

    /** 这一路该打的地址；{@link #missing()} 为非空时结果没有意义。 */
    public static String endpoint() {
        return isLauncher() ? trim(Config.CAT_GIRL_AI_LAUNCHER_ENDPOINT.get())
                : trim(Config.CAT_GIRL_AI_ENDPOINT.get());
    }

    /** 这一路该用的模型名（launcher 没单独填就沿用 {@code cat_girl.ai.model}）。 */
    public static String model() {
        if (!isLauncher()) {
            return trim(Config.CAT_GIRL_AI_MODEL.get());
        }
        String own = trim(Config.CAT_GIRL_AI_LAUNCHER_MODEL.get());
        return own.isEmpty() ? trim(Config.CAT_GIRL_AI_MODEL.get()) : own;
    }

    /**
     * 后端选好了但地址还没有：给玩家看的那一句（返回 null 表示配置是完整的）。
     *
     * <p>只可能发生在 launcher 这一路 —— lmstudio 有默认值，填错也是连不上，走熔断那条提示。</p>
     */
    public static String missing() {
        if (!isLauncher() || !endpoint().isEmpty()) {
            return null;
        }
        return "启动器的模型服务地址还没填（配置 cat_girl.ai.launcher_endpoint）。";
    }

    /** 状态行里的一段（{@code /apocalypse catgirl ai status} 用）。 */
    public static String describe() {
        return name() + " @ " + (endpoint().isEmpty() ? "（未填）" : endpoint());
    }

    private static String trim(String raw) {
        return raw == null ? "" : raw.trim();
    }
}
