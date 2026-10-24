package io.github.zgxhzhr.superdbg.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.github.zgxhzhr.superdbg.Constants;
import io.github.zgxhzhr.superdbg.debug.TempDebugSwitches;
import io.github.zgxhzhr.superdbg.init.AttributeRangeExpander;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * 临时调试开关命令（二分定位模组间冲突用，定位完即删）。
 *
 * <pre>
 * /superdbg toggles                            查看当前开关状态
 * /superdbg toggle attrCap all|whitelist|off   属性上限放开档位（不填则 all↔off 取反）
 * /superdbg toggle mthCeil [on|off]            Mth.ceil 溢出修正
 * </pre>
 *
 * <p>切换立即生效，无需重启：两个 Mixin 每次调用都逐属性读一次开关；
 * 属性上限还会顺带把注册表里属性单例的 maxValue 字段一起放开/还原
 * （原值用访问器直读字段备份，可无损还原）。</p>
 *
 * <p>需要 OP 等级 ≥ 2（与其它管理类命令一致）。</p>
 */
public final class TempDebugSwitchCommand {

    private TempDebugSwitchCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(Constants.MOD_ID)
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("toggles")
                        .executes(ctx -> {
                            reply(ctx, "临时调试开关：" + TempDebugSwitches.describe());
                            reply(ctx, "用法：/" + Constants.MOD_ID
                                    + " toggle attrCap all|whitelist|off —— 属性上限放开档位"
                                    + "（whitelist 只放开 " + TempDebugSwitches.whitelist() + "）");
                            reply(ctx, "　　　/" + Constants.MOD_ID
                                    + " toggle mthCeil on|off —— Mth.ceil 溢出修正");
                            reply(ctx, "提示：off 之后 MAX_HEALTH 会被原版上限 1024 钳回，"
                                    + "编辑器将无法再设 int 最大值。");
                            return 1;
                        }))
                .then(Commands.literal("toggle")
                        .then(Commands.literal("attrCap")
                                .executes(ctx -> toggleAttrCap(ctx, null))
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .executes(ctx -> toggleAttrCap(ctx,
                                                StringArgumentType.getString(ctx, "mode")))))
                        .then(Commands.literal("mthCeil")
                                .executes(ctx -> toggleMthCeil(ctx, null))
                                .then(Commands.argument("state", StringArgumentType.word())
                                        .executes(ctx -> toggleMthCeil(ctx,
                                                StringArgumentType.getString(ctx, "state")))))));
    }

    private static int toggleAttrCap(CommandContext<CommandSourceStack> ctx, String rawMode) {
        TempDebugSwitches.Mode mode;
        if (rawMode == null) {
            // 不填参数：all <-> off 取反（whitelist 需要显式指定）
            mode = TempDebugSwitches.attributeCapMode() == TempDebugSwitches.Mode.OFF
                    ? TempDebugSwitches.Mode.ALL
                    : TempDebugSwitches.Mode.OFF;
        } else {
            mode = TempDebugSwitches.parseMode(rawMode);
        }
        TempDebugSwitches.setAttributeCapMode(mode);
        AttributeRangeExpander.ApplyResult result =
                AttributeRangeExpander.applyCurrentModeAndLog("命令切换");
        reply(ctx, "attrCap = " + mode.name().toLowerCase(Locale.ROOT)
                + "（放开 " + result.expanded() + " 个属性上限，还原 " + result.restored() + " 个）");
        if (mode == TempDebugSwitches.Mode.OFF) {
            reply(ctx, "注意：只还原了属性上限字段；已写入实体的超大属性值会在下一次写入时"
                    + "被原版上限钳回（MAX_HEALTH → 1024）。若编辑器仍显示旧值，重新提交一次属性即可。");
        } else if (mode == TempDebugSwitches.Mode.WHITELIST) {
            reply(ctx, "白名单：" + TempDebugSwitches.whitelist()
                    + "（其余属性已还原成各自原版/模组上限）");
        }
        return 1;
    }

    private static int toggleMthCeil(CommandContext<CommandSourceStack> ctx, String state) {
        boolean target = state == null
                ? !TempDebugSwitches.mthCeilFix()
                : parseOn(state);
        TempDebugSwitches.setMthCeilFix(target);
        reply(ctx, "mthCeil = " + target + "（" + (target ? "已恢复溢出修正" : "已交回原版实现")
                + "）");
        Constants.LOG.info("[SuperDbg] 临时开关 mthCeil={}", target);
        return 1;
    }

    private static boolean parseOn(String state) {
        String value = state.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "off", "false", "0", "no", "disable", "disabled" -> false;
            default -> true;
        };
    }

    private static void reply(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendSuccess(() -> Component.literal(message), false);
    }
}
