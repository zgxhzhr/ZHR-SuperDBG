package io.github.zgxhzhr.superdbg.mixin;

import io.github.zgxhzhr.superdbg.Constants;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「星之魔女战败卡死」临时诊断 Mixin（<b>定位完即删</b>）。
 *
 * <p>现象：她权威血量停在极小正数（实测 {@code 0.0140709765}）时既不进战败流程、也打不死；
 * 而血量精确为 {@code 0.0} 时战败一切正常。限伤公式本身不会阻止下一刀归零，
 * 所以需要把<b>每一刀的账</b>打出来，分清究竟是：</p>
 * <ol>
 *   <li>{@code hurt()} 根本没被调用 / 被提前 return（受击间隔、坐姿、状态）；</li>
 *   <li>单次上限 {@code maidspell$maxDamagePerHit} 返回了 0（会把整刀伤害抹成 0）；</li>
 *   <li>伤害进了原版管道但在写血前被吸收/归零；</li>
 *   <li>写血发生了，但 {@code Math.max(previous - cap, health)} 没让它真降下去。</li>
 * </ol>
 *
 * <p>只在血量 ≤ {@link #NEAR_DEATH_HP} 时记录，避免刷屏；全部 {@code require = 0}，
 * 目标模组缺席或方法改名都不影响启动。目标类不是 Minecraft 类，故 {@code remap = false}。</p>
 */
@Pseudo
@Mixin(targets = "com.github.yimeng261.maidspell.compat.irons_spellbooks.entity.winefox.MagicalWinefoxBossEntity",
        remap = false, priority = 2000)
public final class WinefoxDefeatDiagMixin {

    /** 只在这个血量以下记录逐刀明细。 */
    private static final float NEAR_DEATH_HP = 10.0F;

    private static float hp(Object self) {
        return self instanceof LivingEntity living ? living.getHealth() : Float.NaN;
    }

    /** ① 这一刀有没有进 hurt()，进来时血量多少、伤害多少。 */
    @Inject(method = "hurt", at = @At("HEAD"), require = 0, remap = false)
    private void superdbg$logHurtIn(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        float health = hp(this);
        if (!(health <= NEAR_DEATH_HP)) {
            return;
        }
        Constants.LOG.info("[SuperDbg-Diag] hurt 进入: amount={}, hp={}, src={}",
                amount, health, source == null ? "null" : source.getMsgId());
    }

    /** ①' hurt() 的返回与退出后血量（false = 这一刀被判定无效）。 */
    @Inject(method = "hurt", at = @At("RETURN"), require = 0, remap = false)
    private void superdbg$logHurtOut(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        float health = hp(this);
        if (!(health <= NEAR_DEATH_HP)) {
            return;
        }
        Constants.LOG.info("[SuperDbg-Diag] hurt 返回={}, 退出后 hp={}, amount={}",
                cir.getReturnValue(), health, amount);
    }

    /** ② 单次受击上限的返回值（返回 0 会把整刀伤害抹平）。 */
    @Inject(method = "maidspell$maxDamagePerHit", at = @At("RETURN"), require = 0, remap = false)
    private void superdbg$logDamageCap(float finalDamage, CallbackInfoReturnable<Float> cir) {
        float health = hp(this);
        if (!(health <= NEAR_DEATH_HP)) {
            return;
        }
        Constants.LOG.info("[SuperDbg-Diag] maxDamagePerHit(final={}) 返回={}, hp={}",
                finalDamage, cir.getReturnValue(), health);
    }

    /** ②' 权威血上限（damageCap = bossMaxHealth × ratio，这里为 0 就会把上限算成 0）。 */
    @Inject(method = "maidspell$bossMaxHealth", at = @At("RETURN"), require = 0, remap = false)
    private void superdbg$logBossMaxHealth(CallbackInfoReturnable<Float> cir) {
        float health = hp(this);
        if (!(health <= NEAR_DEATH_HP)) {
            return;
        }
        Constants.LOG.info("[SuperDbg-Diag] bossMaxHealth()={}, 当前 hp={}",
                cir.getReturnValue(), health);
    }

    /** ③ 交给原版结算链的实际伤害（super.hurt 的入参）。 */
    @Inject(method = "maidspell$runVanillaDamagePipeline", at = @At("HEAD"), require = 0, remap = false)
    private void superdbg$logPipeline(DamageSource source, float amount, CallbackInfo ci) {
        float health = hp(this);
        if (!(health <= NEAR_DEATH_HP)) {
            return;
        }
        Constants.LOG.info("[SuperDbg-Diag] 进入原版结算链: amount={}, hp={}", amount, health);
    }

    /** ④ 战败流程入口。 */
    @Inject(method = "beginDefeat", at = @At("HEAD"), require = 0, remap = false)
    private void superdbg$logBeginDefeat(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        Constants.LOG.info("[SuperDbg-Diag] beginDefeat 进入: uuid={}, getHealth()={}, isRemoved={}",
                self.getUUID(), hp(this), self.isRemoved());
    }

    /** ⑤ 状态切换的返回值：false = 被状态机拒绝（非法转移）。 */
    @Inject(method = "maidspell$setEncounterState", at = @At("RETURN"), require = 0, remap = false)
    private void superdbg$logSetEncounterState(CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        Constants.LOG.info("[SuperDbg-Diag] setEncounterState 返回={}（false 表示状态机拒绝）: uuid={}, getHealth()={}",
                cir.getReturnValue(), self.getUUID(), hp(this));
    }

    /** ⑥ 血量被写到 1 以下时记录（临界值才打）。 */
    @Inject(method = "setHealth", at = @At("HEAD"), require = 0, remap = false)
    private void superdbg$logCriticalSetHealth(float health, CallbackInfo ci) {
        if (health > 1.0F) {
            return;
        }
        Entity self = (Entity) (Object) this;
        Constants.LOG.info("[SuperDbg-Diag] setHealth({}) 被调用: uuid={}, 当前 getHealth()={}",
                health, self.getUUID(), hp(this));
    }
}
