package net.kasax.raft.content.gear.mixin;

import net.kasax.raft.content.gear.SlimeBoots;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The server's view of a landing with Slime Boots: sound and particles for everybody around. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityLandingMixin {
    @Inject(method = "causeFallDamage", at = @At("HEAD"))
    private void raft$slimeBoots(double fallDistance, float damageModifier, DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() instanceof ServerLevel level) SlimeBoots.landed(level, self, fallDistance);
    }
}
