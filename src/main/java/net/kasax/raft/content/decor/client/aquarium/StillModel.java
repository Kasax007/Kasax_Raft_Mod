package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import net.kasax.raft.Raft;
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

    private final BlockState state;
    private final BlockModelRenderState model = new BlockModelRenderState();
    /** A renderer of its own gets a pose of its own: if it gives up half way nothing else is moved. */
    private final PoseStack inner = new PoseStack();
    private boolean broken;
    final Extents extents;

    StillModel(BlockModelResolver blocks, BlockState state) {
        this.state = state;
        Extents measured = new Extents();
        try {
            blocks.update(model, state, CONTEXT);
            if (!model.isEmpty()) measured = Extents.of(collector -> model.submit(new PoseStack(), collector, 0, OverlayTexture.NO_OVERLAY, 0));
        } catch (Throwable t) {
            broken(t);
        }
        extents = measured;
    }

    private void broken(Throwable t) {
        broken = true;
        Raft.LOGGER.warn("Cannot show {} in an aquarium", state, t);
    }

    /** Is there nothing to be seen, or something that cannot be drawn? Its item lies there then. */
    boolean isEmpty() {
        return broken || extents.isEmpty();
    }

    /** False: it cannot be drawn (any more). */
    boolean submit(PoseStack pose, SubmitNodeCollector collector, int light) {
        if (broken) return false;
        if (extents.calls == null) {
            try {
                inner.last().set(pose.last());
                model.submit(inner, collector, light, OverlayTexture.NO_OVERLAY, 0);
            } catch (Throwable t) {
                broken(t);
            }
            return !broken;
        }
        for (Extents.BlockModelCall call : extents.calls) {
            pose.pushPose();
            pose.mulPose(call.pose());
            collector.submitBlockModel(pose, call.types(), call.blending(), call.parts(), call.mesh(), call.tints(),
                    LightCoordsUtil.max(light, model.blockLightCoords), OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }
        return true;
    }
}
