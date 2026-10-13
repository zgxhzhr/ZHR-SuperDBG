package io.github.zgxhzhr.superdbg.entity;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link StellarWitchCharmSupport} 的单元测试：注册名判定（星之魔女识别）与
 * 未安装万法皆通时的软兼容回退（官方方法不可用，不抛异常）。
 */
class StellarWitchCharmSupportTest {

    @Test
    void matchesStellarWitchId() {
        assertTrue(StellarWitchCharmSupport.matches(
                new ResourceLocation("touhou_little_maid_spell", "stellar_witch")));
    }

    @Test
    void rejectsOtherEntityIds() {
        assertFalse(StellarWitchCharmSupport.matches(
                new ResourceLocation("touhou_little_maid_spell", "the_retreat")));
        assertFalse(StellarWitchCharmSupport.matches(
                new ResourceLocation("touhou_little_maid", "maid")));
    }

    @Test
    void rejectsNullId() {
        assertFalse(StellarWitchCharmSupport.matches(null));
    }

    @Test
    void officialConstructorUnavailableWithoutMod() {
        // 测试环境未安装万法皆通：软兼容层应判定为不可用，而不是抛异常
        assertFalse(StellarWitchCharmSupport.available());
    }
}
