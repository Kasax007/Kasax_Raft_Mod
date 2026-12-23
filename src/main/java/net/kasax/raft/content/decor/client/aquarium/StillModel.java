package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The model of a block that stays as it is. Drawn the usual way the game copies all its quads each time; here that is
 * done once. Blocks with a renderer of their own (a pot, a conduit) are drawn the usual way.
 */
final class StillModel {
    private static final BlockDisplayContext CONTEXT = BlockDisplayContext.create();

    private final BlockModelRenderState model = new BlockModelRenderState();
    final Extents extents;

    StillModel(BlockModelResolver blocks, BlockState state) {
        blocks.update(model, state, CONTEXT);
        extents = model.isEmpty() ? new Extents()
                : Extents.of(collector -> model.submit(new PoseStack(), collector, 0, OverlayTexture.NO_OVERLAY, 0));
    }

    boolean isEmpty() {
        return extents.isEmpty();
    }

    void submit(PoseStack pose, SubmitNodeCollector collector, int light) {
        if (extents.calls == null) {
            model.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
            return;
        }
        for (Extents.BlockModelCall call : extents.calls) {
            pose.pushPose();
            pose.mulPose(call.pose());
            collector.submitBlockModel(pose, call.types(), call.blending(), call.parts(), call.mesh(), call.tints(),
                    LightCoordsUtil.max(light, model.blockLightCoords), OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }
    }
}
