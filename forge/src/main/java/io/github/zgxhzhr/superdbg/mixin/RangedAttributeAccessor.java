package io.github.zgxhzhr.superdbg.mixin;

import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 放宽 {@link RangedAttribute} 上限的访问器。
 * <p>
 * 1.20.1 中 maxValue 为 private final 且无 setRange 方法，
 * 编辑器需要把全部属性上限提升到 int 最大值，只能通过 Mixin
 * 生成可变字段访问器（@Mutable 允许写 final 字段）。
 * minValue 保持不动，下限保护（如最小生命 1）仍然有效。
 *
 * <p>{@link #superdbg$getMaxValueField()} 直接读 {@code maxValue} <b>字段</b>，
 * 不经过 {@link RangedAttribute#getMaxValue()}——后者被
 * {@code RangedAttributeMaxMixin} 在 HEAD 接管后恒返回 int 最大值，
 * 若用它做"放开前的原上限"备份，会把 int 最大值本身记成原值，
 * 于是临时开关关闭时"还原"出来的上限并没有变小。</p>
 */
@Mixin(RangedAttribute.class)
public interface RangedAttributeAccessor {

    @Mutable
    @Accessor("maxValue")
    void superdbg$setMaxValue(double maxValue);

    /** 直读字段，绕开被 Mixin 接管的 {@code getMaxValue()}。 */
    @Accessor("maxValue")
    double superdbg$getMaxValueField();
}
