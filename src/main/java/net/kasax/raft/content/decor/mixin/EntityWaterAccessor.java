package net.kasax.raft.content.decor.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Fish renderers lay a fish on its side when it is not in water: the ones in an aquarium are told that they are. */
@Mixin(Entity.class)
public interface EntityWaterAccessor {
    @Accessor("wasTouchingWater")
    void raft$setInWater(boolean inWater);
}
