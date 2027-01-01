package kr.br.mixin;

import kr.br.Game;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @ModifyVariable(method = "damage", at = @At("HEAD"), argsOnly = true)
    private float br$modify(float value, DamageSource source, float amount) {
        LivingEntity self = (LivingEntity) (Object) this;
        return self.getWorld().isClient ? value : Game.modifyDamage(self, source, value);
    }

    @Inject(method = "damage", at = @At("RETURN"))
    private void br$after(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.getWorld().isClient && cir.getReturnValue()) Game.afterDamage(self, source, amount);
    }
}
