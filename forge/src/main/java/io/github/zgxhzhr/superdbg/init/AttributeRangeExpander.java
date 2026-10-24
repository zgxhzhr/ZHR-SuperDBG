package io.github.zgxhzhr.superdbg.init;

import io.github.zgxhzhr.superdbg.Constants;
import io.github.zgxhzhr.superdbg.debug.TempDebugSwitches;
import io.github.zgxhzhr.superdbg.mixin.RangedAttributeAccessor;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;

/**
 * 启动时把全部 {@link RangedAttribute}（含模组注册属性）的上限提升到 int 最大值。
 * <p>
 * 原版属性上限多为 1024（生命、速度等）或 30/20/1（护甲类），
 * 编辑器写入的超大基础值/物品修饰符会在 {@code AttributeInstance.getValue}
 * 的 sanitizeValue 阶段被钳回，因此必须放宽注册表属性单例的 maxValue。
 * <p>
 * minValue 保持不变：负值下限保护（如最小生命 1）继续生效。
 * 1.20.1 的 maxValue 是 private final 且无 setRange，通过
 * {@link RangedAttributeAccessor} Mixin 访问器写入。
 * <p>
 * 遍历源为 {@link ForgeRegistries#ATTRIBUTES}，因此 Forge 内置属性
 * （BLOCK_REACH/ENTITY_REACH 等）以及其它模组（如 TLM 的 maid_*）注册的
 * 属性上限也会被一并放开；若只想放开部分属性，用临时开关的 whitelist 档。
 *
 * <p><b>临时调试开关</b>：实际放开哪些属性由
 * {@link TempDebugSwitches#shouldExpand(RangedAttribute)} 逐属性决定
 * （{@code attrCap=all|whitelist|off}）。放开前的原始上限通过
 * {@link RangedAttributeAccessor#superdbg$getMaxValueField()} <b>直读字段</b>备份，
 * 因此可以无损还原（不能走 {@code getMaxValue()}——那已被 Mixin 接管）。</p>
 */
@Mod.EventBusSubscriber(modid = Constants.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class AttributeRangeExpander {

    /** 属性上限：int 最大值（2147483647） */
    public static final double EXPANDED_MAX = Integer.MAX_VALUE;

    /** 一次模式切换的统计。 */
    public record ApplyResult(int expanded, int restored) {
    }

    private AttributeRangeExpander() {
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(AttributeRangeExpander::expandAll);
    }

    /**
     * 按当前临时开关档位放开属性上限（启动时调用一次）。
     */
    public static void expandAll() {
        ApplyResult result = applyCurrentMode();
        Constants.LOG.info("属性上限处理完成：档位={}，放开 {} 个，还原 {} 个（白名单 {} 项）",
                TempDebugSwitches.attributeCapMode(), result.expanded(), result.restored(),
                TempDebugSwitches.whitelist());
    }

    /**
     * 按当前档位把每个属性的上限写成"该放开/该还原"的状态，并返回统计。
     *
     * <p>逐属性处理，因此可以在不重启游戏的情况下切换档位：</p>
     * <ul>
     *   <li>{@link TempDebugSwitches#shouldExpand} 为真 → 记下原始字段值（若尚未记录）后写 int 最大值；</li>
     *   <li>为假 → 若该属性有备份且当前字段值不是备份值，写回备份值。</li>
     * </ul>
     *
     * <p>原始值一律用 {@link RangedAttributeAccessor#superdbg$getMaxValueField()} 直读，
     * 否则会读到被 Mixin 接管后的 int 最大值，备份即失真。</p>
     */
    public static ApplyResult applyCurrentMode() {
        int expanded = 0;
        int restored = 0;
        for (Attribute attribute : ForgeRegistries.ATTRIBUTES.getValues()) {
            if (!(attribute instanceof RangedAttribute ranged)) {
                continue;
            }
            RangedAttributeAccessor accessor = (RangedAttributeAccessor) ranged;
            if (TempDebugSwitches.shouldExpand(ranged)) {
                if (!TempDebugSwitches.originalAttributeMax().containsKey(ranged)) {
                    TempDebugSwitches.recordOriginalMax(ranged, accessor.superdbg$getMaxValueField());
                }
                if (accessor.superdbg$getMaxValueField() != EXPANDED_MAX) {
                    accessor.superdbg$setMaxValue(EXPANDED_MAX);
                    expanded++;
                }
            } else {
                Double original = TempDebugSwitches.originalAttributeMax().get(ranged);
                if (original != null && accessor.superdbg$getMaxValueField() != original) {
                    accessor.superdbg$setMaxValue(original);
                    restored++;
                }
            }
        }
        return new ApplyResult(expanded, restored);
    }

    /** 档位切换后同步字段（命令用）：返回统计。 */
    public static ApplyResult applyCurrentModeAndLog(String action) {
        ApplyResult result = applyCurrentMode();
        Constants.LOG.info("临时开关 attrCap={}（{}）：放开 {} 个属性上限，还原 {} 个；白名单 {}",
                TempDebugSwitches.attributeCapMode(), action,
                result.expanded(), result.restored(), TempDebugSwitches.whitelist());
        return result;
    }

    /** 当前全部已备份属性的原始上限（供命令/日志展示）。 */
    public static Map<RangedAttribute, Double> backupView() {
        return TempDebugSwitches.originalAttributeMax();
    }
}
