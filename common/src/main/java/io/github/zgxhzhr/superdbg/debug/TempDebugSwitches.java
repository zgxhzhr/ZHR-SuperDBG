package io.github.zgxhzhr.superdbg.debug;

import net.minecraft.world.entity.ai.attributes.RangedAttribute;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 临时调试开关（用于二分定位"本模组与其它模组的行为冲突"）。
 *
 * <p><b>临时设施：定位完即删。</b>它只控制本模组两个"无门槛、对全体实体生效"的全局改动，
 * 以便在实机里逐个关掉、看问题是否消失，从而判断某个现象到底是不是本模组造成的。</p>
 *
 * <p>受控项：</p>
 * <ul>
 *   <li>{@code attrCap} —— 全局属性上限放开（{@code AttributeRangeExpander} 写上限字段 +
 *       {@code RangedAttributeMaxMixin} 覆写 {@code getMaxValue()}/{@code sanitizeValue()}）。
 *       三档：{@code all}（全部属性，本模组原行为）、{@code whitelist}（只放开白名单属性）、
 *       {@code off}（完全不放开）。</li>
 *   <li>{@code mthCeil} —— {@code Mth.ceil(float)} 溢出修正（{@code MthCeilMixin}）。</li>
 * </ul>
 *
 * <p>切换方式（二选一，可同时用）：</p>
 * <ol>
 *   <li>游戏内命令：{@code /superdbg toggles} 查看；
 *       {@code /superdbg toggle attrCap all|whitelist|off}；立即生效、无需重启；</li>
 *   <li>启动参数（JVM）：{@code -Dsuperdbg.temp.attrCap=whitelist}、
 *       {@code -Dsuperdbg.temp.attrCapWhitelist=attribute.name.generic.maxHealth,...}、
 *       {@code -Dsuperdbg.temp.mthCeil=false}。</li>
 * </ol>
 *
 * <p>开关状态以 static volatile 保存，两个 Mixin 每次调用都会读一次，所以命令切换即时起效。
 * 属性上限还会被 {@code AttributeRangeExpander} 按同一判据写回/还原字段。</p>
 */
public final class TempDebugSwitches {

    /** {@code attrCap} 的档位。 */
    public enum Mode {
        /** 放开全部已注册属性（本模组原行为）。 */
        ALL,
        /** 只放开白名单里的属性，其余保持原版/模组自己的上限。 */
        WHITELIST,
        /** 完全不放开。 */
        OFF
    }

    /** 白名单模式下的默认属性（按 descriptionId 匹配，避免依赖任何加载器的注册表 API）。 */
    private static final Set<String> DEFAULT_WHITELIST = Set.of(
            "attribute.name.generic.maxHealth");

    private static final Set<String> WHITELIST = readWhitelist();

    /** 属性上限放开的档位。默认 {@code ALL}（保持本模组原有行为）。 */
    private static volatile Mode attributeCapMode = readMode("superdbg.temp.attrCap");

    /** {@code Mth.ceil} 溢出修正。默认开。 */
    private static volatile boolean mthCeilFix = readProperty("superdbg.temp.mthCeil", true);

    /**
     * 属性被放开之前的原始上限备份（属性单例 → 原 maxValue）。
     * 关掉或不放开时用它把上限还原；重新打开时再写回放开值。
     * 键是属性单例本身（与注册表同名同实例），故跨维度/跨存档一致。
     */
    private static final Map<RangedAttribute, Double> ORIGINAL_ATTRIBUTE_MAX = new LinkedHashMap<>();

    private TempDebugSwitches() {
    }

    private static boolean readProperty(String key, boolean fallback) {
        String raw = System.getProperty(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "false", "0", "off", "no", "disable", "disabled" -> false;
            default -> true;
        };
    }

    private static Mode readMode(String key) {
        String raw = System.getProperty(key);
        return raw == null || raw.isBlank() ? Mode.ALL : parseMode(raw);
    }

    /** 解析档位字符串；无法识别时按 {@link Mode#ALL} 处理。 */
    public static Mode parseMode(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "off", "false", "0", "no", "disable", "disabled" -> Mode.OFF;
            case "whitelist", "white", "list", "only" -> Mode.WHITELIST;
            default -> Mode.ALL;
        };
    }

    private static Set<String> readWhitelist() {
        String raw = System.getProperty("superdbg.temp.attrCapWhitelist");
        if (raw == null || raw.isBlank()) {
            return DEFAULT_WHITELIST;
        }
        Set<String> parsed = new LinkedHashSet<>();
        for (String part : raw.split("[,;\\s]+")) {
            if (!part.isBlank()) {
                parsed.add(part.trim());
            }
        }
        return parsed.isEmpty() ? DEFAULT_WHITELIST : Collections.unmodifiableSet(parsed);
    }

    public static Mode attributeCapMode() {
        return attributeCapMode;
    }

    public static void setAttributeCapMode(Mode mode) {
        attributeCapMode = mode == null ? Mode.OFF : mode;
    }

    /** 是否处于"会放开某些属性上限"的状态（{@code ALL} 或 {@code WHITELIST}）。 */
    public static boolean attributeCapExpansion() {
        return attributeCapMode != Mode.OFF;
    }

    /**
     * 该属性是否应被放开上限。
     * {@code ALL} 全放开；{@code WHITELIST} 只放开白名单；{@code OFF} 都不放开。
     */
    public static boolean shouldExpand(RangedAttribute attribute) {
        if (attribute == null) {
            return false;
        }
        return switch (attributeCapMode) {
            case ALL -> true;
            case WHITELIST -> isWhitelisted(attribute);
            case OFF -> false;
        };
    }

    /** 白名单判据：按 {@code descriptionId} 匹配（如 {@code attribute.name.generic.maxHealth}）。 */
    public static boolean isWhitelisted(RangedAttribute attribute) {
        String id = attribute.getDescriptionId();
        return id != null && WHITELIST.contains(id);
    }

    /** 当前白名单内容（用于日志/命令输出）。 */
    public static Set<String> whitelist() {
        return WHITELIST;
    }

    public static boolean mthCeilFix() {
        return mthCeilFix;
    }

    public static void setMthCeilFix(boolean enabled) {
        mthCeilFix = enabled;
    }

    /** 记录某属性"放开前"的上限（只记第一次，重复放开不会覆盖备份）。 */
    public static void recordOriginalMax(RangedAttribute attribute, double originalMax) {
        ORIGINAL_ATTRIBUTE_MAX.putIfAbsent(attribute, originalMax);
    }

    /** 放开前的原始上限备份（只读视图）。 */
    public static Map<RangedAttribute, Double> originalAttributeMax() {
        return Collections.unmodifiableMap(ORIGINAL_ATTRIBUTE_MAX);
    }

    /** 供日志/命令输出的一行状态。 */
    public static String describe() {
        return "attrCap=" + attributeCapMode.name().toLowerCase(Locale.ROOT)
                + "（白名单 " + WHITELIST.size() + " 项）"
                + ", mthCeil=" + mthCeilFix
                + ", 已备份原始上限 " + ORIGINAL_ATTRIBUTE_MAX.size() + " 个属性";
    }
}
