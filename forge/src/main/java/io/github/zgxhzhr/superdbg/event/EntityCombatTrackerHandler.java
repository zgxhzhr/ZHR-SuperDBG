package io.github.zgxhzhr.superdbg.event;

import io.github.zgxhzhr.superdbg.entity.EntityDebugTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * 交战实体的自动追踪入口。
 *
 * <p>目的是"打不死的 boss"类问题的取证：一旦某实体与玩家发生战斗，就自动把它加入
 * {@link EntityDebugTracker} 的追踪名单（持续 30 秒，可被新的战斗行为续期），
 * 由追踪器按周期把血量/状态/属性打到日志里。**不需要事先知道是哪个实体**。</p>
 *
 * <p>三个触发点：</p>
 * <ol>
 *   <li>{@link LivingHurtEvent}：玩家打中某实体 → 追踪被打的那一方；</li>
 *   <li>{@link LivingHurtEvent}：某实体打中玩家 → 追踪动手的那一方；</li>
 *   <li>{@link LivingChangeTargetEvent}：某实体把玩家设为目标 → 追踪该实体
 *       （覆盖"只索敌、还没打中"的情况）。</li>
 * </ol>
 *
 * <p>只处理服务端；玩家自己永远不被追踪（其状态用属性/血量系统看更直接）。</p>
 */
public final class EntityCombatTrackerHandler {

    /** 玩家受到伤害时，追踪伤害来源实体。 */
    @SubscribeEvent
    public void onPlayerHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide) {
            return;
        }
        Entity attacker = resolveAttacker(event.getSource());
        if (attacker instanceof LivingEntity living) {
            EntityDebugTracker.markCombat(living, "攻击玩家");
        }
    }

    /** 玩家造成伤害时，追踪被攻击的实体。 */
    @SubscribeEvent
    public void onEntityHurtByPlayer(LivingHurtEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim instanceof Player || victim.level().isClientSide) {
            return;
        }
        Entity attacker = resolveAttacker(event.getSource());
        if (attacker instanceof Player) {
            EntityDebugTracker.markCombat(victim, "被玩家攻击");
        }
    }

    /** 实体把玩家设为目标时开始追踪（尚未造成伤害也能抓到）。 */
    @SubscribeEvent
    public void onTargetChange(LivingChangeTargetEvent event) {
        LivingEntity self = event.getEntity();
        if (self == null || self.level() == null || self.level().isClientSide) {
            return;
        }
        if (event.getNewTarget() instanceof Player) {
            EntityDebugTracker.markCombat(self, "锁定玩家");
        }
    }

    /** 每 tick 驱动追踪器输出（只在 END 相位执行一次）。 */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            EntityDebugTracker.tick(level);
        }
    }

    /**
     * 解析伤害来源：优先直接来源（弹体/召唤物），其次施法者本体，
     * 并沿"所有者"链上溯一层，覆盖弹射物与召唤物。
     */
    private static Entity resolveAttacker(net.minecraft.world.damagesource.DamageSource source) {
        if (source == null) {
            return null;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof LivingEntity) {
            return direct;
        }
        Entity causer = source.getEntity();
        if (causer != null) {
            return causer;
        }
        if (direct != null) {
            Entity owner = direct.getControllingPassenger();
            if (owner == null && direct instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
                owner = projectile.getOwner();
            }
            return owner != null ? owner : direct;
        }
        return null;
    }
}
