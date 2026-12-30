package com.apocalypse.zombies.client;

import com.apocalypse.zombies.ApocalypseZombies;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Unit;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 把整合包里其它模组的英文词条补成中文（v6.12.0）。
 *
 * <p><b>问题</b>：潘马斯农场2、未至之地、Nonexistent、Crafting Dead 装饰这一票模组只发了
 * {@code en_us.json}（或只发了一部分中文），中文客户端里创造标签页、物品悬停名、进度标题
 * 就是一屏英文。等作者补译不现实，塞第三方语言资源包又会盖掉本模组自己的中文与后续更新。</p>
 *
 * <p><b>词表怎么来的</b>：{@code tools/mod_lang_translate.py} 离线扫描实例 {@code mods/} 顶层
 * jar，拿「同一键在官方 en_us 与官方 zh_cn 里都有」的对照挖译名，再叠一份手写词表
 * （{@code art/lang/glossary.json}），逐词组合出译文，产出
 * {@code data/apocalypse_zombies/auto_lang/entries.json}（随 jar 打包）。规矩是<b>宁可显示
 * 英文也不编中文</b>：条目里每一个英文词都必须被认出（或是明确登记的专名），出现 the / of /
 * 动词过去式这类句子痕迹就整条放弃，所以不会出现「Got 木质?」这种半英半中的怪话。</p>
 *
 * <p><b>运行期只补空位</b>：Forge 给 {@link Language} 加了 {@code getLanguageData()}。但 1.20.1
 * 原版 {@code ClientLanguage#load} 收尾是 {@code new ClientLanguage(ImmutableMap.copyOf(map), …)}
 * ——<b>活的语言表是不可变的</b>（dev 的 47.4.0 与网易端 47.3.0 字节码一致，都是 guava
 * {@code ImmutableMap}），直接写必抛 {@code UnsupportedOperationException}。所以先用一次无害探针写
 * 判断可写不可写，不可写就把 {@code ClientLanguage} 那个 {@code Map} 字段换成 {@code HashMap} 副本
 * （见 {@link #makeWritable}）：对象身份不变，只换内部那张表，之后 {@code getLanguageData()} 与
 * {@code getOrDefault} 走的都是新表。写入全程 {@code putIfAbsent}：模组自己补的中文、玩家资源包的
 * 中文、我们后装的中文，优先级依次递减 —— 哪天上游作者自己译了，我们这条自动让位。</p>
 *
 * <p><b>时机</b>：走 {@link RegisterClientReloadListenersEvent}。原版把语言读进
 * {@code ClientLanguage} 的那个监听器注册在我们前面，barrier 之后它的 apply 已经跑完，
 * {@code Language.getInstance()} 就是这一轮重载的最终实例；换语言 / F3+T 都会再来一遍。
 * {@code ModConfigEvent} 那一路是为了改完配置立刻见效，不必等一次重载。</p>
 *
 * <p><b>进游戏那一次不保险</b>：{@code Minecraft#installBootstrapResources()} 里已经跑过一轮
 * 重载（{@code Language.getInstance()} 那时还是空表兜底实例），而真正装载中文的那次
 * {@code reloadResources} 在进主菜单时才发生 —— 谁先谁后取决于注册顺序之外的加载细节。
 * 所以记住自己写进过哪个 {@code Map}，主线程 tick 发现语言表被换掉了就再补一次；
 * 换语言、F3+T 之后同理自动跟上。同一轮读不到补丁表也不算失败（网易端实测引导期
 * {@code mod_resources} 尚未挂载）：既不缓存「缺失」、留待下一轮重载重试，也从本模组 jar 兜底读一次。</p>
 *
 * <p><b>只管客户端显示</b>：不改任何物品、方块、实体数据，也不碰服务端（服务端不需要翻译）。
 * 关掉 {@code lang.auto_translate_mod_lang} 或把游戏语言切回非中文，名字立刻回到原样。</p>
 */
@Mod.EventBusSubscriber(modid = ApocalypseZombies.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class AutoLangPatch {

    /** 补丁表：由 tools/mod_lang_translate.py --write 生成，别手改。 */
    private static final ResourceLocation TABLE =
            // 两参构造器而非 fromNamespaceAndPath：网易端运行时没有 1.19.3 的便捷静态（见 util/RLs）。
            new ResourceLocation(ApocalypseZombies.MOD_ID, "auto_lang/entries.json");

    /** 解析一次就够：内容来自我们自己的 jar，重载不会变。 */
    private static volatile Map<String, String> table;
    /** 上一次写进的是哪个语言表实例；被换掉就说明补过的词条跟着旧实例一起丢了。 */
    private static volatile Map<String, String> written;
    /** 真正被我们塞进去的键（撤回时用）；跨实例累积没关系，撤回按值匹配。 */
    private static volatile Set<String> inserted = Collections.emptySet();
    /** 探针写用的键，试完立刻删。 */
    private static final String PROBE_KEY = "apocalypse_zombies:auto_lang.probe";
    /** 换不动表的实例：每个实例只试一次、只喊一次，免得每 tick 重试刷日志。 */
    private static volatile Language unfixable;

    private AutoLangPatch() {
    }

    @SubscribeEvent
    public static void onRegisterReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new PreparableReloadListener() {
            @Override
            public CompletableFuture<Void> reload(PreparableReloadListener.PreparationBarrier barrier,
                                                  ResourceManager resourceManager,
                                                  ProfilerFiller preparationsProfiler,
                                                  ProfilerFiller reloadProfiler,
                                                  Executor backgroundExecutor,
                                                  Executor gameExecutor) {
                // 读文件与解 JSON 放后台；写语言表回主线程，且在 barrier 之后 ——
                // 那时原版的语言监听器已经把这一轮的 ClientLanguage 装好了。
                return CompletableFuture.supplyAsync(() -> {
                    read(resourceManager);
                    return Unit.INSTANCE;
                }, backgroundExecutor)
                        .thenCompose(barrier::wait)
                        .thenRunAsync(AutoLangPatch::apply, gameExecutor);
            }
        });
    }

    /** 改配置（含游戏内改完保存）就重新补一次，不用等下一次资源重载。 */
    @SubscribeEvent
    public static void onConfig(ModConfigEvent event) {
        if (event.getConfig().getSpec() != ClientConfig.SPEC || table == null) {
            return;
        }
        Minecraft.getInstance().execute(AutoLangPatch::apply);
    }

    /**
     * 语言表换人了没的兜底判断（取个引用比一次身份），换过就重补。
     *
     * <p>由 {@code ClientEvents.onClientTick}（FORGE 总线）调用 —— 本类挂在 MOD 总线上，
     * 在这里直接订阅 {@code TickEvent} 会让 Forge 在模组扫描阶段就抛
     * {@code IllegalArgumentException}，整个模组加载失败。</p>
     */
    static void tickFallback() {
        if (table == null || table.isEmpty()) {
            return;
        }
        try {
            if (Language.getInstance().getLanguageData() == written) {
                return;
            }
        } catch (Exception e) {
            return;   // 还在装配期，语言实例没就位；下一 tick 再看
        }
        apply();
    }

    private static void read(ResourceManager resourceManager) {
        if (table != null) {
            return;
        }
        try (InputStream in = openTable(resourceManager)) {
            if (in == null) {
                ApocalypseZombies.LOGGER.info(
                        "[自动补中文] 这一轮资源包里没读到补丁表（{}），留到下一次重载再试", TABLE);
                return;   // 不能缓存「找不到」，否则后面每一轮都被 if (table != null) 挡掉，整局都不补
            }
            JsonObject root = GsonHelper.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            Map<String, String> flat = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> ns :
                    GsonHelper.getAsJsonObject(root, "namespaces").entrySet()) {
                for (Map.Entry<String, JsonElement> entry : ns.getValue().getAsJsonObject().entrySet()) {
                    if (entry.getValue().isJsonPrimitive()) {
                        flat.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            }
            String digest = GsonHelper.getAsString(root, "digest", "?");
            table = flat;
            ApocalypseZombies.LOGGER.info("[自动补中文] 补丁表载入：{} 条（指纹 {}）", flat.size(), digest);
        } catch (Exception e) {
            ApocalypseZombies.LOGGER.warn("[自动补中文] 补丁表读取失败，本次不补词条", e);
            table = Collections.emptyMap();
        }
    }

    /**
     * 先按资源管理器读（正常路径）。读不到时直接从本模组 jar 兜底：
     * {@code Minecraft#installBootstrapResources()} 那一轮里 mod_resources 可能还没挂上，
     * 而这份表是随 jar 打包的静态内容，跟资源包挂载顺序无关。
     *
     * <p>兜底只用 JDK 的类加载器，不引新的 forge/原版 API 面（网易端那些面要过门禁）。</p>
     */
    private static InputStream openTable(ResourceManager resourceManager) {
        try {
            Optional<Resource> found = resourceManager.getResource(TABLE);
            if (found.isPresent()) {
                return found.get().open();
            }
        } catch (Exception e) {
            ApocalypseZombies.LOGGER.warn("[自动补中文] 资源管理器读补丁表失败，改用 jar 直读", e);
        }
        return AutoLangPatch.class.getResourceAsStream(
                "/data/" + TABLE.getNamespace() + "/" + TABLE.getPath());
    }

    /** 把补丁表里那些「谁都没给过中文」的键补进语言表。任何失败只 warn，不影响进游戏。 */
    private static void apply() {
        Map<String, String> entries = table;
        Minecraft minecraft = Minecraft.getInstance();
        if (entries == null || entries.isEmpty() || minecraft == null) {
            return;
        }
        Language lang;
        Map<String, String> live;
        try {
            lang = Language.getInstance();
            live = lang.getLanguageData();
        } catch (Exception e) {
            return;   // 语言实例还没装配好，这一轮整个跳过
        }
        if (live == written) {
            return;   // 这张表已经补过了（tick 兜底每 tick 调一次，别重复走一遍全表）
        }
        live = writable(lang, live);
        if (live == null) {
            return;   // 换不了表；可写判断与 makeWritable 各自已经留过日志
        }
        written = live;   // 拿到可写表才算「对着这张表看过」
        try {
            String selected = minecraft.getLanguageManager().getSelected();
            if (!ClientConfig.SPEC.isLoaded() || !ClientConfig.AUTO_TRANSLATE_MOD_LANG.get()
                    || selected == null || !selected.toLowerCase(Locale.ROOT).startsWith("zh")) {
                undo(live);   // 玩家没在玩中文 / 关了开关：把上一轮补的撤掉，名字回到英文原名
                return;
            }
            int added = 0;
            Set<String> ours = null;
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                String key = entry.getKey();
                if (live.putIfAbsent(key, entry.getValue()) != null) {
                    continue;   // 模组自己有条目（或玩家资源包有中文），让位
                }
                added++;
                if (ours == null) {
                    ours = new LinkedHashSet<>(inserted);   // 真有新增才复制一次
                }
                ours.add(key);
            }
            if (ours != null) {
                inserted = Collections.unmodifiableSet(ours);
            }
            ApocalypseZombies.LOGGER.info("[自动补中文] 语言 {}：表内 {} 条，本次补 {} 条（模组自带中文优先）",
                    selected, entries.size(), added);
        } catch (UnsupportedOperationException e) {
            // 探针说可写、真写却挨抛（并发换表之类的边角）：认输，别每 tick 重来。
            unfixable = lang;
            written = null;
            ApocalypseZombies.LOGGER.warn("[自动补中文] 当前语言表不可写，跳过本轮", e);
        } catch (Exception e) {
            ApocalypseZombies.LOGGER.warn("[自动补中文] 补词条未完成，界面照常使用原名", e);
        }
    }

    /** 要写之前先确认这张表写得进去；写不进去就换一张，换不动返回 {@code null}（这一轮整个跳过）。 */
    private static Map<String, String> writable(Language lang, Map<String, String> live) {
        try {
            live.putIfAbsent(PROBE_KEY, PROBE_KEY);
            live.remove(PROBE_KEY);
            return live;
        } catch (UnsupportedOperationException e) {
            // 预期路径：1.20.1 的 ClientLanguage 装的就是 ImmutableMap，见类注释。
        } catch (Exception e) {
            ApocalypseZombies.LOGGER.warn("[自动补中文] 语言表探针失败，跳过本轮", e);
            return null;
        }
        if (lang == unfixable) {
            return null;   // 这个实例换过一次没换成，等下一次重载换实例再说
        }
        Map<String, String> copy = makeWritable(lang);
        if (copy == null) {
            unfixable = lang;
        }
        return copy;
    }

    /**
     * 把 {@code ClientLanguage} 内部那张不可变的表换成 {@code HashMap} 副本。
     *
     * <p>按「类型是 {@code Map} 的非静态字段」找，不写死字段名：开发环境是官方映射、出货包是 SRG
     * （{@code f_118910_}），写死哪个都会在另一侧失效；{@code ClientLanguage} 只有那一个 Map 字段，
     * 同一层里若出现第二个就认不准、直接罢手。只换内部表、不换实例，所以 {@code instanceof}、
     * Forge 与别的模组的读取都不受影响；换实例（改语言 / F3+T）后由 tick 兜底再来一遍。</p>
     */
    private static Map<String, String> makeWritable(Language lang) {
        try {
            for (Class<?> c = lang.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                Field target = null;
                boolean ambiguous = false;
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType() != Map.class) {
                        continue;
                    }
                    if (target != null) {
                        ambiguous = true;
                        break;
                    }
                    target = f;
                }
                if (ambiguous) {
                    break;
                }
                if (target == null) {
                    continue;   // 这一层没有表，去父类找（ClientLanguage 的表在自身，父类 Language 无字段）
                }
                target.setAccessible(true);
                @SuppressWarnings("unchecked")
                Map<String, String> old = (Map<String, String>) target.get(lang);
                Map<String, String> copy = new HashMap<>(old);
                target.set(lang, copy);
                ApocalypseZombies.LOGGER.info("[自动补中文] 语言表是不可变副本（{} 条），已换成可写副本", old.size());
                return copy;
            }
            ApocalypseZombies.LOGGER.warn("[自动补中文] 没在 {} 里认出语言表字段，本次不补词条",
                    lang.getClass().getName());
        } catch (Throwable t) {
            ApocalypseZombies.LOGGER.warn("[自动补中文] 语言表换成可写副本失败，本次不补词条", t);
        }
        return null;
    }

    /**
     * 撤回我们塞进去的条目。只撤「当前值仍等于我们那条」的键（{@code remove(k, v)}），
     * 万一别的模组后来写了同一个键，不会把它的译文一起删掉。删掉之后原版走 en_us 兜底，
     * 显示回英文名，不会露出 {@code item.pamhc2crops.orangejuice} 这种键串。
     */
    private static void undo(Map<String, String> live) {
        Set<String> ours = inserted;
        if (ours.isEmpty()) {
            return;
        }
        int removed = 0;
        for (String key : ours) {
            String mine = table.get(key);
            if (mine != null && live.remove(key, mine)) {
                removed++;
            }
        }
        inserted = Collections.emptySet();
        if (removed > 0) {
            ApocalypseZombies.LOGGER.info("[自动补中文] 撤回 {} 条（开关关闭或语言不是中文）", removed);
        }
    }

}
