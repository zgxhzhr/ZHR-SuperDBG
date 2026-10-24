package io.github.zgxhzhr.superdbg;

import io.github.zgxhzhr.superdbg.compat.GameRuleRegistry;
import io.github.zgxhzhr.superdbg.command.TempDebugSwitchCommand;
import io.github.zgxhzhr.superdbg.debug.TempDebugSwitches;
import io.github.zgxhzhr.superdbg.init.ModMenus;
import io.github.zgxhzhr.superdbg.network.NetworkHandler;
import io.github.zgxhzhr.superdbg.event.LevelLifecycleHandler;
import io.github.zgxhzhr.superdbg.event.PlayerInteractHandler;
import io.github.zgxhzhr.superdbg.event.PseudoCreativeHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * 超级调试器模组 Forge 入口。
 */
@Mod(Constants.MOD_ID)
public class SuperDebuggerMod {

    public SuperDebuggerMod() {
        Constants.LOG.info("Loading {} Forge module", Constants.MOD_NAME);

        CommonClass.init();

        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModMenus.MENU_TYPES.register(modBus);

        NetworkHandler.register();

        MinecraftForge.EVENT_BUS.register(new PlayerInteractHandler());
        MinecraftForge.EVENT_BUS.register(new LevelLifecycleHandler());
        MinecraftForge.EVENT_BUS.register(new PseudoCreativeHandler());
        // 交战实体自动追踪：玩家与实体开打时自动把它的详细状态打进日志（打不死的 Boss 类问题取证）
        MinecraftForge.EVENT_BUS.register(new io.github.zgxhzhr.superdbg.event.EntityCombatTrackerHandler());

        // 服务端启动时遍历注册全部 gamerule（含模组自定义），构建 id→Key 映射表
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> GameRuleRegistry.build());

        // 临时调试开关命令（二分定位模组冲突用，定位完即删）
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent e) ->
                TempDebugSwitchCommand.register(e.getDispatcher()));
        Constants.LOG.info("[SuperDbg] 临时调试开关（可用 /{} toggle ... 实时切换）: {}",
                Constants.MOD_ID, TempDebugSwitches.describe());
    }
}
