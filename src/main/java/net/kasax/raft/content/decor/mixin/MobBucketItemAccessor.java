package net.kasax.raft.content.decor.mixin;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.MobBucketItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MobBucketItem.class)
public interface MobBucketItemAccessor {
    @Accessor("type")
    EntityType<? extends Mob> raft$type();

    @Accessor("emptySound")
    SoundEvent raft$emptySound();
}
