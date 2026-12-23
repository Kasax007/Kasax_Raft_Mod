package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import net.kasax.raft.content.decor.aquarium.AquariumBlock;
import net.kasax.raft.content.decor.aquarium.AquariumBlockEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Draws the animals, decorations and bubbles of an aquarium; tank, water, sand and the painted fish are the block's own
 * model. A tank without contents costs nothing.
 */
public class AquariumRenderer implements BlockEntityRenderer<AquariumBlockEntity, AquariumRenderer.State> {
    private static final int VIEW_DISTANCE = 48;

    private final BlockModelResolver blocks;
    /** Models of blocks that stand in aquariums, worked out once. (After a resource reload there is a new renderer.) */
    private final Map<BlockState, StillModel> models = new IdentityHashMap<>();

    public AquariumRenderer(BlockEntityRendererProvider.Context context) {
        this.blocks = context.blockModelResolver();
    }

    public static class State extends BlockEntityRenderState {
        private @Nullable AquariumScene scene;
        private int cell;
    }

    StillModel model(BlockState state) {
        return models.computeIfAbsent(state, s -> new StillModel(blocks, s));
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }

    @Override
    public boolean shouldRender(AquariumBlockEntity tank, Vec3 camera) {
        BlockState state = tank.getBlockState();
        return state.getBlock() instanceof AquariumBlock && (state.getValue(AquariumBlock.FISH) || state.getValue(AquariumBlock.DECORATION))
                && BlockEntityRenderer.super.shouldRender(tank, camera);
    }

    @Override
    public void extractRenderState(AquariumBlockEntity tank, State state, float partialTicks, Vec3 camera,
                                   ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(tank, state, partialTicks, camera, breakProgress);
        state.scene = AquariumScene.of(tank, this);
        if (state.scene == null) return;
        state.scene.moveTo(AquariumClock.now(partialTicks));
        state.cell = state.scene.cell(tank.getBlockPos());
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.scene != null && state.cell >= 0) state.scene.submit(state.cell, state.blockPos, state.lightCoords, pose, collector, camera);
    }
}
