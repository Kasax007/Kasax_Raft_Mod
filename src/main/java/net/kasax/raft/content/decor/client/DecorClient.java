package net.kasax.raft.content.decor.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.kasax.raft.content.decor.DecorBlocks;
import net.kasax.raft.content.decor.DecorEntities;
import net.kasax.raft.content.decor.client.aquarium.AquariumClock;
import net.kasax.raft.content.decor.client.aquarium.AquariumRenderer;
import net.kasax.raft.content.decor.client.aquarium.AquariumScreen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;

/** Client-only init of the "decor" module: the seat renders nothing, the cannonball as its item; what swims in an aquarium. */
public final class DecorClient {
    private DecorClient() {
    }

    public static void init() {
        EntityRendererRegistry.register(DecorEntities.SEAT, NoopRenderer::new);
        EntityRendererRegistry.register(DecorEntities.CANNONBALL, ctx -> new ThrownItemRenderer<>(ctx, 1.25F, false));
        BlockEntityRenderers.register(DecorBlocks.AQUARIUM_ENTITY, AquariumRenderer::new);
        MenuScreens.register(DecorBlocks.AQUARIUM_MENU, AquariumScreen::new);
        ClientTickEvents.END_CLIENT_TICK.register(AquariumClock::tick);
    }
}
