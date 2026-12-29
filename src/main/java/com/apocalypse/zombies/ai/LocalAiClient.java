package com.apocalypse.zombies.ai;

import com.apocalypse.zombies.Config;
import com.apocalypse.zombies.entity.CatGirlRecipeTable;
import com.apocalypse.zombies.entity.worker.WorkerHost;
import com.mojang.logging.LogUtils;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 连接本机 LM Studio 的桥（OpenAI 兼容口 {@code /v1/chat/completions}）。
 *
 * <p><b>三条纪律</b>：
 * <ol>
 *   <li><b>绝不占主线程</b>：请求在工作线程跑，结果用 {@code server.execute} 回投主线程再动游戏状态。
 *       （每条动作都要碰实体/背包，只能在主线程做。）</li>
 *   <li><b>绝不抛异常进 tick</b>：连不上、超时、回包是垃圾，一律降级成一句中文提示，游戏照常跑。</li>
 *   <li><b>熔断</b>：连续失败 3 次就歇 5 分钟，避免玩家每点一次都在等一个没起来的服务。</li>
 * </ol>
 *
 * <p>模型和端点都走配置；默认是玩家点名的 Qwen3.5-4B 蒸馏版（LM Studio 里叫
 * {@code qwen3.5-4b-claude-4.6-opus-reasoning-distilled}），端点默认
 * {@code http://127.0.0.1:1234/v1}。</p>
 */
public final class LocalAiClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 请求体的对答历史，只留最近几轮（小模型上下文小，塞多了反而乱）。 */
    private static final int MAX_HISTORY = 6;
    /** 玩家一句话最多喂进去多少字（防止有人把整本书粘进聊天框）。 */
    private static final int MAX_INPUT = 200;
    private static final int FAIL_LIMIT = 3;
    private static final long COOLDOWN_MS = 5L * 60_000L;

    private static final AtomicInteger FAILS = new AtomicInteger();
    private static volatile long cooldownUntil = 0L;

    private static final Map<UUID, Deque<String[]>> HISTORY = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();

    private static HttpClient http;
    private static ExecutorService pool;

    private LocalAiClient() {
    }

    private static synchronized HttpClient http() {
        if (http == null) {
            http = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        }
        return http;
    }

    private static synchronized ExecutorService pool() {
        if (pool == null) {
            pool = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "apocalypse-catgirl-ai");
                t.setDaemon(true);
                return t;
            });
        }
        return pool;
    }

    // ------------------------------------------------------------------ 状态查询（给 /apocalypse ai status 用）

    public static boolean coolingDown() {
        return System.currentTimeMillis() < cooldownUntil;
    }

    public static int remainingCooldownSeconds() {
        long left = cooldownUntil - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) ((left + 999) / 1000);
    }

    public static String statusLine() {
        StringBuilder sb = new StringBuilder();
        sb.append("后端 ").append(AiBackend.describe());
        sb.append(" · 模型 ").append(AiBackend.model());
        sb.append(Config.CAT_GIRL_AI_ENABLED.get() ? " · 已开启" : " · 已关闭");
        sb.append(Config.CAT_GIRL_AI_ACTIONS.get() ? " · 允许动手" : " · 只说话");
        sb.append(" · 连续失败 ").append(FAILS.get());
        if (coolingDown()) {
            sb.append(" · 熔断中（还剩 ").append(remainingCooldownSeconds()).append(" 秒）");
        }
        return sb.toString();
    }

    public static void clearHistory() {
        HISTORY.clear();
    }

    /** 模型换了 / 端点换了，把熔断计数也清掉，省得玩家以为坏了。 */
    public static void resetBreaker() {
        FAILS.set(0);
        cooldownUntil = 0L;
    }

    // ------------------------------------------------------------------ 主流程

    /**
     * 玩家对她（猫耳娘 / 银铃）说了一句话。<b>必须在主线程调用</b>（要读实体、背包、周围生物）。
     *
     * <p>泛型而不是交叉类型参数：Java 不允许把 {@code Mob & WorkerHost} 写在参数位置上，只有类型参数的
     * 边界能表达「既是要读的原版实体、又是会干活的那位」。整条链路两条载体共用 —— 换的只有后端地址
     * 与提示词里的人名，她的说话方式和能做的动作完全一致。</p>
     */
    public static <W extends Mob & WorkerHost> void ask(MinecraftServer server, ServerPlayer player,
                                                        W cat, String text) {
        String who = "[" + cat.workerName() + "] ";
        if (!Config.CAT_GIRL_AI_ENABLED.get()) {
            tell(player, who, "我现在的脑子是关着的（配置 cat_girl.ai.enabled）。", ChatFormatting.GRAY);
            return;
        }
        String missing = AiBackend.missing();
        if (missing != null) {
            tell(player, who, missing, ChatFormatting.GRAY);
            return;
        }
        if (coolingDown()) {
            tell(player, who, "……我刚连不上脑子，歇 " + remainingCooldownSeconds()
                    + " 秒再叫我。（检查一下 " + AiBackend.name() + " 起没起）", ChatFormatting.GRAY);
            return;
        }
        if (!IN_FLIGHT.add(player.getUUID())) {
            tell(player, who, "别急，我还在想上一句呢……", ChatFormatting.GRAY);
            return;
        }

        String said = text.length() > MAX_INPUT ? text.substring(0, MAX_INPUT) : text;
        // 候选表要在这里先喂饱：以前只有 /apocalypse catgirl recipes 那条命令会载入它，
        // 一进游戏就跟她说话时表是空的 → 候选恒空 → 她只会回「列表为空，无法执行任何任务」。
        CatGirlRecipeTable.ensureLoaded(server);
        List<String> candidates = CatGirlAiPrompt.candidates(said,
                cat.level() instanceof ServerLevel level ? level : null);
        String userTurn = CatGirlAiPrompt.userTurn(cat, player, said, candidates);
        List<String[]> history = new ArrayList<>(HISTORY.getOrDefault(player.getUUID(), new ArrayDeque<>()));

        String model = AiBackend.model();
        int maxTokens = Config.CAT_GIRL_AI_MAX_TOKENS.get();
        boolean jsonSchema = Config.CAT_GIRL_AI_JSON_SCHEMA.get();
        boolean prefill = Config.CAT_GIRL_AI_PREFILL.get();
        String system = CatGirlAiPrompt.system(cat.workerName());
        // 两条请求体：带 prefill 的（主路）与不带的（服务端不收 prefill 时的退路）。
        String withPrefill = LmStudioWire.requestBody(model, system, CatGirlAiPrompt.FEWSHOT,
                history, userTurn, Config.CAT_GIRL_AI_NUM_CTX.get(), 0.2D, maxTokens, false,
                jsonSchema, true);
        String withoutPrefill = LmStudioWire.requestBody(model, system, CatGirlAiPrompt.FEWSHOT,
                history, userTurn, Config.CAT_GIRL_AI_NUM_CTX.get(), 0.2D, maxTokens, false,
                jsonSchema, false);

        int timeoutMs = Config.CAT_GIRL_AI_TIMEOUT_MS.get();
        UUID playerId = player.getUUID();

        tell(player, who, "（她在想……）", ChatFormatting.DARK_GRAY);

        dispatch(server, playerId, who, cat, timeoutMs,
                prefill ? withPrefill : withoutPrefill,
                prefill ? withoutPrefill : null,
                prefill, candidates, said);
    }

    /**
     * 发一轮（可能两轮）请求。<b>必须在主线程调用</b>（读的是实体/背包的实时状态）。
     *
     * @param body        这一轮真正发出去的请求体
     * @param prefillFallback prefill 被服务端顶回来时改用的请求体；{@code null} 表示不再重试
     * @param prefill     当前这轮用的是不是「带答案前缀」的请求体
     */
    private static <W extends Mob & WorkerHost> void dispatch(MinecraftServer server, UUID playerId, String who,
                                                              W cat, int timeoutMs, String body,
                                                              String prefillFallback, boolean prefill,
                                                              List<String> candidates, String said) {
        String url = LmStudioWire.chatUrl(AiBackend.endpoint());
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
        } catch (RuntimeException e) {
            IN_FLIGHT.remove(playerId);
            fail(server, playerId, who, "端点地址不对：" + url);
            return;
        }

        CompletableFuture<HttpResponse<String>> future =
                http().sendAsync(request, HttpResponse.BodyHandlers.ofString());
        future.whenComplete((response, error) -> server.execute(() -> {
            // 服务端不收「以助手开头收尾」的请求（LM Studio / llama.cpp 收，个别实现回 400）：
            // 去掉答案前缀重来一轮，别让玩家为服务端的口味买单。
            if (error == null && prefill && prefillFallback != null
                    && response.statusCode() >= 400 && response.statusCode() < 500) {
                LOGGER.info("cat_girl AI：服务端不收 prefill（HTTP {}），去掉答案前缀重来一轮",
                        response.statusCode());
                dispatch(server, playerId, who, cat, timeoutMs, prefillFallback, null, false,
                        candidates, said);
                return;
            }
            IN_FLIGHT.remove(playerId);
            ServerPlayer p = server.getPlayerList().getPlayer(playerId);
            if (p == null) {
                return; // 人跑了（掉线/换维度），这轮丢掉就好
            }
            if (error != null) {
                fail(server, playerId, who, describe(error));
                return;
            }
            if (response.statusCode() != 200) {
                fail(server, playerId, who, "模型返回 HTTP " + response.statusCode()
                        + "（模型名写错？" + AiBackend.model() + "）");
                return;
            }
            LmStudioWire.Reply reply = LmStudioWire.parse(response.body());
            if (!reply.ok()) {
                fail(server, playerId, who, reply.error());
                return;
            }
            FAILS.set(0);
            remember(playerId, said, replyJson(reply));
            // 她本人已经不在这局里了（被卸载 / 死亡），回话照读，动作就不做了
            if (cat.isRemoved()) {
                tell(p, who, reply.say().isEmpty() ? "……" : reply.say(), ChatFormatting.WHITE);
                return;
            }
            CatGirlAiActions.apply(cat, p, reply, candidates);
        }));
    }

    /** 她说话的唯一出口：前缀按载体（猫耳娘 / 银铃），正文是模型原话或硬编码中文。 */
    private static void tell(ServerPlayer player, String who, String text, ChatFormatting style) {
        player.sendSystemMessage(Component.literal(who).withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal(text).withStyle(style)));
    }

    private static void fail(MinecraftServer server, UUID playerId, String who, String why) {
        int n = FAILS.incrementAndGet();
        if (n >= FAIL_LIMIT) {
            cooldownUntil = System.currentTimeMillis() + COOLDOWN_MS;
            LOGGER.warn("{} AI 连续失败 {} 次，熔断 5 分钟：{}", AiBackend.name(), n, why);
        } else {
            LOGGER.warn("{} AI 这一轮失败（{}）：{}", AiBackend.name(), n, why);
        }
        ServerPlayer p = server.getPlayerList().getPlayer(playerId);
        if (p != null) {
            tell(p, who, "……我又想不明白了（" + why + "）。", ChatFormatting.GRAY);
        }
    }

    private static String describe(Throwable error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        if (cause instanceof java.net.http.HttpTimeoutException) {
            return "等太久了（超过 " + Config.CAT_GIRL_AI_TIMEOUT_MS.get() + " 毫秒）";
        }
        if (cause instanceof java.net.ConnectException) {
            return "连不上 " + AiBackend.describe() + "（模型起了吗？）";
        }
        String msg = cause.getMessage();
        return msg == null || msg.isBlank() ? cause.getClass().getSimpleName() : msg;
    }

    private static String replyJson(LmStudioWire.Reply reply) {
        return "{\"reply\":\"" + reply.say().replace("\\", "").replace("\"", "")
                + "\",\"action\":\"" + reply.action() + "\",\"job\":\"" + reply.job()
                + "\",\"item\":\"" + reply.item() + "\",\"count\":" + reply.count() + "}";
    }

    private static void remember(UUID playerId, String said, String answer) {
        Deque<String[]> turns = HISTORY.computeIfAbsent(playerId, k -> new ArrayDeque<>());
        turns.addLast(new String[]{said, answer});
        while (turns.size() > MAX_HISTORY) {
            turns.removeFirst();
        }
    }
}
