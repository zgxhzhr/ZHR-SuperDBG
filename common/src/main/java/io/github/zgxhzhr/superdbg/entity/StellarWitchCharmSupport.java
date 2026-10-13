package io.github.zgxhzhr.superdbg.entity;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * 万法皆通（touhou_little_maid_spell）星之魔女「誓约信物」魂符支持。
 * <p>
 * 零编译依赖：不引用该模组任何类，而是反射调用其
 * {@code StellarWitchStarterMaid.createSoulCharm(UUID)}，直接复用官方构造逻辑
 * （读数据包模板 → 写入主人 UUID、驯服标记与星之魔女专有标记 → 升级法术书 →
 * 生成车万女仆 SMART_SLAB_HAS_MAID 魂符）。这样既不会与官方实现分叉，
 * 也能在官方调整模板或补丁逻辑后自动跟随。
 * <p>
 * 未安装万法皆通/车万女仆，或官方改动导致类与方法不可用时，整体退化为空物品，
 * 界面按钮据此隐藏或提示，不影响模组其余功能。
 */
public final class StellarWitchCharmSupport {

    /** 星之魔女 boss 的实体注册名。 */
    public static final String STELLAR_WITCH_NAMESPACE = "touhou_little_maid_spell";
    public static final String STELLAR_WITCH_PATH = "stellar_witch";

    /** 官方魂符构造类（万法皆通）。 */
    private static final String STARTER_CLASS =
            "com.github.yimeng261.maidspell.compat.touhou_little_maid.StellarWitchStarterMaid";

    private static boolean resolved;
    private static Method createSoulCharmMethod;

    private StellarWitchCharmSupport() {
    }

    /** 实体类型注册名是否为星之魔女（纯函数，便于单元测试）。 */
    public static boolean matches(ResourceLocation typeId) {
        return typeId != null
                && STELLAR_WITCH_NAMESPACE.equals(typeId.getNamespace())
                && STELLAR_WITCH_PATH.equals(typeId.getPath());
    }

    /** 目标实体是否为星之魔女。未安装万法皆通时注册表中不存在该 id，自然返回 false。 */
    public static boolean isStellarWitch(Entity entity) {
        if (entity == null) {
            return false;
        }
        return matches(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
    }

    /**
     * 构造一枚绑定 {@code ownerId} 的星之魔女魂符。
     * <p>
     * 反射调用官方实现；万法皆通或车万女仆缺失、数据包模板不可用，或官方方法变动时
     * 一律返回空物品，由调用方给出提示。
     */
    public static ItemStack createSoulCharm(UUID ownerId) {
        Method method = createMethod();
        if (method == null) {
            return ItemStack.EMPTY;
        }
        try {
            Object result = method.invoke(null, ownerId);
            return result instanceof ItemStack stack ? stack : ItemStack.EMPTY;
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }

    /** 官方方法是否可用（未安装万法皆通时为 false）。 */
    public static boolean available() {
        return createMethod() != null;
    }

    private static synchronized Method createMethod() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> clazz = Class.forName(STARTER_CLASS);
                createSoulCharmMethod = clazz.getMethod("createSoulCharm", UUID.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                createSoulCharmMethod = null;
            }
        }
        return createSoulCharmMethod;
    }
}
