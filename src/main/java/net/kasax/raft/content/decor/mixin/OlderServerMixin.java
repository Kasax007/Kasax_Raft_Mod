package net.kasax.raft.content.decor.mixin;

import net.fabricmc.fabric.impl.registry.sync.packet.RegistrySyncPayload;
import net.kasax.raft.content.decor.client.aquarium.OlderServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Around the place where Fabric puts blocks and items in the order of the server the player joins. This is inside of
 * Fabric API: should it change one day, only the help for older servers is gone.
 */
@Pseudo
@Mixin(targets = "net.fabricmc.fabric.impl.client.registry.sync.ClientRegistrySyncHandler", remap = false)
public abstract class OlderServerMixin {
    @Inject(method = "apply(Lnet/fabricmc/fabric/impl/registry/sync/packet/RegistrySyncPayload;)V", at = @At("HEAD"),
            remap = false, require = 0)
    private static void raft$joining(RegistrySyncPayload names, CallbackInfo info) {
        OlderServer.joining(names.registryMap());
    }

    @Inject(method = "apply(Lnet/fabricmc/fabric/impl/registry/sync/packet/RegistrySyncPayload;)V", at = @At("TAIL"),
            remap = false, require = 0)
    private static void raft$joined(RegistrySyncPayload names, CallbackInfo info) {
        OlderServer.joined();
    }
}
