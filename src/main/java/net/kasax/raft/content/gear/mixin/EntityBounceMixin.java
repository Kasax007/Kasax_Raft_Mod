package net.kasax.raft.content.gear.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.kasax.raft.content.gear.SlimeBoots;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Slime Boots bounce on every block: the game asks this only when an entity hits the ground and does not sneak. */
@Mixin(Entity.class)
public abstract class EntityBounceMixin {
    @ModifyReturnValue(method = "getBlockBounciness", at = @At("RETURN"))
    private double raft$slimeBoots(double ofTheBlock) {
        return SlimeBoots.bounciness((Entity) (Object) this, ofTheBlock);
    }
}
