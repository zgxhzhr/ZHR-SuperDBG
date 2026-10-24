package io.github.zgxhzhr.superdbg.entity;

import io.github.zgxhzhr.superdbg.Constants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 实体状态追踪器：把指定实体（或正在与玩家交战的实体）的详细状态持续打到日志里。
 *
 * <p>用途是"打不死的 boss"这类问题的取证：只靠一次性的实体编辑器读数，看不出
 * 血量为什么停在某个值、状态机为什么没走。开启追踪后每 {@link #LOG_INTERVAL_TICKS}
 * 刻打一行完整快照（血量/上限/吸收/死亡标志/无敌帧/受击帧/target/效果/属性/NBT 键），
 * 并在关键字段变化时立刻补一行。</p>
 *
 * <p>两种开启方式：</p>
 * <ul>
 *   <li><b>手动</b>：实体编辑器 → 杂项 → 「持续追踪详细状态」勾选并确认。状态存在
 *       {@code persistentData} 里，跨存档/重启保留。</li>
 *   <li><b>自动</b>：玩家与某实体发生战斗（互相造成伤害，或该实体把玩家设为目标）时，
 *       由 {@code EntityCombatTrackerHandler} 调 {@link #markCombat} 自动追踪
 *       {@link #AUTO_TRACK_TICKS} 刻，到期自动停止。</li>
 * </ul>
 *
 * <p>全部为服务端行为；未追踪时每次 tick 只做一次 map 查空，开销可忽略。</p>
 */
public final class EntityDebugTracker {

    /** persistentData 里的开关键。 */
    public static final String KEY = "SuperDbgDebugTrack";

    /** 自动追踪的持续时长（tick）：30 秒内没有新的战斗行为就停。 */
    public static final long AUTO_TRACK_TICKS = 600L;

    /** 追踪期间每隔多少 tick 打一行快照。 */
    public static final int LOG_INTERVAL_TICKS = 20;

    /**
     * 自动追踪同时最多保留多少个实体。
     * <p>怪多的世界里 {@code LivingChangeTargetEvent} 会很频繁，不设上限会把日志刷爆；
     * 手动追踪（编辑器勾选）不受此限制。</p>
     */
    public static final int MAX_AUTO_TRACKED = 8;

    /** 属性/效果单行最多列出多少个，防止超长行。 */
    private static final int MAX_LIST_ITEMS = 24;

    /** 自动追踪：实体 UUID → 到期游戏刻（含）。 */
    private static final Map<UUID, Long> AUTO = new LinkedHashMap<>();

    /** 每个实体上一次输出的特征串（用于"变化即时补一行"）。 */
    private static final Map<UUID, String> LAST_SIGNATURE = new LinkedHashMap<>();

    /** 每个实体上一次输出的游戏刻。 */
    private static final Map<UUID, Long> LAST_LOG_TICK = new LinkedHashMap<>();

    private EntityDebugTracker() {
    }

    // ------------------------------------------------------------------
    // 开关
    // ------------------------------------------------------------------

    /** 实体是否被手动开启了持续追踪。 */
    public static boolean isTracked(LivingEntity entity) {
        return entity != null && persistentData(entity).getBoolean(KEY);
    }

    /** 设置/清除手动追踪开关。 */
    public static void setTracked(LivingEntity entity, boolean tracked) {
        if (entity == null) {
            return;
        }
        CompoundTag data = persistentData(entity);
        if (tracked) {
            data.putBoolean(KEY, true);
            Constants.LOG.info("[SuperDbg·追踪] 已开启持续追踪: {}", shortName(entity));
            logSnapshot(entity, "开启追踪");
        } else {
            data.remove(KEY);
            UUID id = entity.getUUID();
            LAST_SIGNATURE.remove(id);
            LAST_LOG_TICK.remove(id);
            Constants.LOG.info("[SuperDbg·追踪] 已关闭持续追踪: {}", shortName(entity));
        }
    }

    /**
     * 自动追踪入口：玩家与该实体发生战斗时调用，续期 {@link #AUTO_TRACK_TICKS} 刻。
     *
     * @param entity 被追踪的实体（一般是攻击玩家 / 被玩家攻击的那一方）
     * @param reason 触发原因，仅用于日志
     */
    public static void markCombat(LivingEntity entity, String reason) {
        if (entity == null || entity.level() == null || entity.level().isClientSide) {
            return;
        }
        if (entity instanceof Player) {
            return; // 玩家自身的状态由属性/血量系统覆盖，这里不追踪
        }
        UUID id = entity.getUUID();
        long now = entity.level().getGameTime();
        Long previous = AUTO.get(id);
        boolean fresh = previous == null || previous < now;
        if (fresh && AUTO.size() >= MAX_AUTO_TRACKED) {
            // 已达上限：只续期已在名单里的，不再接纳新目标（避免怪堆里刷爆日志）
            return;
        }
        AUTO.put(id, now + AUTO_TRACK_TICKS);
        LAST_LOG_TICK.putIfAbsent(id, Long.MIN_VALUE);
        if (fresh) {
            Constants.LOG.info("[SuperDbg·追踪] 检测到与玩家交战，开始自动追踪（{} 秒，原因：{}）: {}",
                    AUTO_TRACK_TICKS / 20, reason, shortName(entity));
            logSnapshot(entity, "交战开始(" + reason + ")");
        }
    }

    // ------------------------------------------------------------------
    // 每 tick 驱动
    // ------------------------------------------------------------------

    /** 由服务端 tick 事件调用；负责到期清理与周期性输出。 */
    public static void tick(ServerLevel level) {
        long now = level.getGameTime();
        // 每 LOG_INTERVAL_TICKS 刻才扫一次：扫描要遍历该维度全部实体，
        // 逐 tick 做在大世界里代价无谓（输出节奏本来也是 1 秒一次）。
        if (now % LOG_INTERVAL_TICKS != 0L) {
            return;
        }

        // 1) 到期清理（只清理本维度能查到的，避免跨维度互相误删）
        if (!AUTO.isEmpty()) {
            AUTO.entrySet().removeIf(entry -> {
                if (entry.getValue() >= now) {
                    return false;
                }
                Entity entity = level.getEntity(entry.getKey());
                if (entity != null) {
                    Constants.LOG.info("[SuperDbg·追踪] 交战追踪到期，停止: {}",
                            entity instanceof LivingEntity living ? shortName(living) : entity.getUUID());
                    LAST_SIGNATURE.remove(entry.getKey());
                    LAST_LOG_TICK.remove(entry.getKey());
                }
                return true;
            });
        }

        // 2) 收集本维度需要输出的实体：手动追踪到的 + 自动追踪未到期的
        List<LivingEntity> targets = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof LivingEntity living) || living instanceof Player) {
                continue;
            }
            UUID id = living.getUUID();
            Long autoUntil = AUTO.get(id);
            boolean autoActive = autoUntil != null && autoUntil >= now;
            if (!autoActive && !isTracked(living)) {
                continue;
            }
            targets.add(living);
        }
        if (targets.isEmpty()) {
            return;
        }

        for (LivingEntity living : targets) {
            UUID id = living.getUUID();
            Long lastTick = LAST_LOG_TICK.get(id);
            String signature = signature(living);
            String previous = LAST_SIGNATURE.get(id);
            boolean changed = !signature.equals(previous);
            boolean due = lastTick == null || lastTick == Long.MIN_VALUE
                    || now - lastTick >= LOG_INTERVAL_TICKS;
            if (!changed && !due) {
                continue;
            }
            LAST_SIGNATURE.put(id, signature);
            LAST_LOG_TICK.put(id, now);
            logSnapshot(living, changed ? "状态变化" : "周期");
        }
    }

    // ------------------------------------------------------------------
    // 输出
    // ------------------------------------------------------------------

    /** 打一行完整快照。 */
    public static void logSnapshot(LivingEntity entity, String reason) {
        if (entity == null || entity.level() == null || entity.level().isClientSide) {
            return;
        }
        Constants.LOG.info("[SuperDbg·追踪][{}] {}", reason, describe(entity));
    }

    /**
     * 生成实体的详细状态描述（单行）。
     * <p>包含：身份、位置、血量族、存活/移除/死亡标志、无敌与受击帧、AI 标志、
     * 目标与最后伤害、状态效果、全部属性值（含修饰符数量）、persistentData 键。</p>
     */
    public static String describe(LivingEntity entity) {
        StringBuilder sb = new StringBuilder(512);
        Entity self = entity;

        sb.append("name=").append(quoted(self.getName().getString()));
        sb.append(", type=").append(typeId(self));
        sb.append(", class=").append(self.getClass().getName());
        sb.append(", uuid=").append(self.getUUID());
        sb.append(", dim=").append(self.level() == null ? "null"
                : self.level().dimension().location().toString());
        sb.append(", pos=(").append(fmt(self.getX())).append(',').append(fmt(self.getY()))
                .append(',').append(fmt(self.getZ())).append(')');
        sb.append(", tick=").append(self.tickCount);

        sb.append(", hp=").append(fmt(entity.getHealth()));
        sb.append(", maxHp=").append(fmt(entity.getMaxHealth()));
        sb.append(", absorb=").append(fmt(entity.getAbsorptionAmount()));
        sb.append(", alive=").append(entity.isAlive());
        sb.append(", removed=").append(entity.isRemoved());
        sb.append(", removalReason=").append(entity.getRemovalReason());
        sb.append(", dead=").append(entity.isDeadOrDying());
        sb.append(", invuln=").append(entity.isInvulnerable());
        sb.append(", invulnTime=").append(entity.invulnerableTime);
        sb.append(", hurtTime=").append(entity.hurtTime);
        sb.append(", noAi=").append(entity instanceof Mob mob0 && mob0.isNoAi());
        sb.append(", onGround=").append(entity.onGround());

        LivingEntity target = entity.getLastHurtByMob();
        sb.append(", lastHurtBy=").append(target == null ? "无" : shortName(target));
        Entity attackTarget = entity instanceof net.minecraft.world.entity.Mob mob ? mob.getTarget() : null;
        sb.append(", target=").append(attackTarget == null ? "无"
                : attackTarget.getName().getString() + "(" + typeId(attackTarget) + ")");
        sb.append(", lastDamageSource=").append(entity.getLastDamageSource() == null
                ? "无" : entity.getLastDamageSource().getMsgId());

        sb.append(", effects=").append(effects(entity));
        sb.append(", attrs=").append(attributes(entity));
        sb.append(", dataKeys=").append(dataKeys(entity));
        return sb.toString();
    }

    /** 用于"变化检测"的轻量特征串：只取最关键的几个字段。 */
    private static String signature(LivingEntity entity) {
        return entity.getHealth() + "|" + entity.isAlive() + "|" + entity.isRemoved()
                + "|" + entity.isDeadOrDying() + "|" + entity.isInvulnerable()
                + "|" + entity.invulnerableTime + "|" + entity.hurtTime
                + "|" + entity.getRemovalReason() + "|" + entity.getMaxHealth();
    }

    private static String effects(LivingEntity entity) {
        if (entity.getActiveEffects().isEmpty()) {
            return "无";
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (MobEffectInstance instance : entity.getActiveEffects()) {
            if (i++ >= MAX_LIST_ITEMS) {
                sb.append("…(共").append(entity.getActiveEffects().size()).append(")");
                break;
            }
            if (sb.length() > 0) {
                sb.append(';');
            }
            ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(instance.getEffect());
            sb.append(id == null ? "?" : id.toString())
                    .append(":amp=").append(instance.getAmplifier())
                    .append(":dur=").append(instance.getDuration());
        }
        return sb.toString();
    }

    private static String attributes(LivingEntity entity) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int total = 0;
        for (AttributeInstance instance : entity.getAttributes().getSyncableAttributes()) {
            total++;
            if (i++ >= MAX_LIST_ITEMS) {
                continue;
            }
            ResourceLocation id = BuiltInRegistries.ATTRIBUTE.getKey(instance.getAttribute());
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(id == null ? "?" : id.toString())
                    .append('=').append(fmt(instance.getValue()))
                    .append("(base=").append(fmt(instance.getBaseValue()));
            int modifiers = 0;
            for (AttributeModifier ignored : instance.getModifiers()) {
                modifiers++;
            }
            if (modifiers > 0) {
                sb.append(",mod=").append(modifiers);
            }
            sb.append(')');
        }
        if (total > MAX_LIST_ITEMS) {
            sb.append("…(共").append(total).append(')');
        }
        return sb.isEmpty() ? "无" : sb.toString();
    }

    private static String dataKeys(LivingEntity entity) {
        CompoundTag data = persistentData(entity);
        if (data.isEmpty()) {
            return "无";
        }
        List<String> keys = new ArrayList<>(data.getAllKeys());
        if (keys.size() > MAX_LIST_ITEMS) {
            return keys.subList(0, MAX_LIST_ITEMS) + "…(共" + keys.size() + ")";
        }
        return keys.toString();
    }

    /** 简短标识：名字[类型/uuid 前 8 位]，日志里便于扫读。 */
    public static String shortName(LivingEntity entity) {
        String name = entity.getName() == null ? "?" : entity.getName().getString();
        return name + "[" + typeId(entity) + "/" + entity.getUUID().toString().substring(0, 8) + "]";
    }

    private static String typeId(Entity entity) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id == null ? entity.getType().toString() : id.toString();
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }

    /** 固定两位小数，避免日志里出现超长浮点串。 */
    private static String fmt(double value) {
        if (!Double.isFinite(value)) {
            return String.valueOf(value);
        }
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    /** 读取 persistentData（1.20.1 Forge 提供 getPersistentData）。 */
    private static CompoundTag persistentData(LivingEntity entity) {
        try {
            return (CompoundTag) Entity.class.getMethod("getPersistentData").invoke(entity);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("无法获取实体 persistentData", e);
        }
    }

    /** 供命令/界面查询当前自动追踪中的实体数量。 */
    public static int autoTrackedCount() {
        return AUTO.size();
    }

    /** 供命令/界面查询全部追踪目标（手动 + 自动）的可读列表。 */
    public static List<Component> describeActive(ServerLevel level) {
        List<Component> lines = new ArrayList<>();
        long now = level.getGameTime();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof LivingEntity living) || living instanceof Player) {
                continue;
            }
            Long autoUntil = AUTO.get(living.getUUID());
            boolean auto = autoUntil != null && autoUntil >= now;
            boolean manual = isTracked(living);
            if (!auto && !manual) {
                continue;
            }
            lines.add(Component.literal(shortName(living)
                    + (manual ? " [手动]" : "") + (auto ? " [自动]" : "")));
        }
        return lines;
    }
}
