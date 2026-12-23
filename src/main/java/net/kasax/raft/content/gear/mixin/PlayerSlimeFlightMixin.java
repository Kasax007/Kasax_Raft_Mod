package net.kasax.raft.content.gear.mixin;

import net.kasax.raft.content.gear.SlimeBoots;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ends the slime flight: a bounce touches the ground for a tick, so only a player who stays there has landed. */
@Mixin(Player.class)
public abstract class PlayerSlimeFlightMixin {
    @Unique
    private int raft$groundTicks;

    @Inject(method = "tick", at = @At("TAIL"))
    private void raft$slimeFlight(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (!SlimeBoots.flies(self)) return;
        raft$groundTicks = SlimeBoots.grounded(self) ? raft$groundTicks + 1 : 0;
        if (raft$groundTicks > SlimeBoots.patience(self)) {
            SlimeBoots.endFlight(self);
            raft$groundTicks = 0;
        }
    }
}
