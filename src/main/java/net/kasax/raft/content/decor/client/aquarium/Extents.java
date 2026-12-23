package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Measures how big something is when it is drawn: it lets a renderer draw into itself and remembers the outermost
 * corners. This way every animal and every decoration can be made to fit, also those of other mods. It keeps the block
 * models it was given, so that they can be drawn again (see {@link StillModel}).
 */
final class Extents implements VertexConsumer {
    /** A block model as it was given to be drawn, with its place. */
    record BlockModelCall(Matrix4f pose, Function<ChunkSectionLayer, RenderType> types, boolean blending,
                          List<BlockStateModelPart> parts, Mesh mesh, int[] tints) {
    }

    /** All that was drawn, as long as it was nothing else; null when there was something that is not kept. */
    @Nullable List<BlockModelCall> calls = new ArrayList<>();
    float minX = Float.MAX_VALUE;
    float minY = Float.MAX_VALUE;
    float minZ = Float.MAX_VALUE;
    float maxX = -Float.MAX_VALUE;
    float maxY = -Float.MAX_VALUE;
    float maxZ = -Float.MAX_VALUE;

    /** Draws something into a new measure. */
    static Extents of(Consumer<SubmitNodeCollector> drawing) {
        Extents extents = new Extents();
        drawing.accept(extents.collector());
        return extents;
    }

    boolean isEmpty() {
        return minX > maxX;
    }

    float sizeX() {
        return maxX - minX;
    }

    float sizeY() {
        return maxY - minY;
    }

    float sizeZ() {
        return maxZ - minZ;
    }

    /** A collector that measures models, block models and free geometry and forgets everything else. */
    private SubmitNodeCollector collector() {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getName().equals("submitBlockModel") && args.length == 9 && args[4] instanceof Mesh mesh) {
                // Fabric's way with the quads in a mesh; its default method would drop them
                meshModel(((PoseStack) args[0]).last(), args, mesh);
                return null;
            }
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            if (method.getName().startsWith("submit")) calls = null;
            switch (method.getName()) {
                case "order" -> {
                    return proxy;
                }
                case "submitModel" -> model((Model<?>) args[0], args[1], (PoseStack) args[2]);
                case "submitBlockModel" -> blockModel(((PoseStack) args[0]).last(), (List<?>) args[2]);
                case "submitCustomGeometry" ->
                        ((SubmitNodeCollector.CustomGeometryRenderer) args[2]).render(((PoseStack) args[0]).last(), this);
                case "toString" -> {
                    return "aquarium extents";
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                case "equals" -> {
                    return proxy == args[0];
                }
                default -> {
                }
            }
            return null;
        };
        return (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
                new Class<?>[]{SubmitNodeCollector.class}, handler);
    }

    @SuppressWarnings("unchecked")
    private <S> void model(Model<S> model, Object state, PoseStack pose) {
        model.setupAnim((S) state);
        model.root().getExtentsForGui(pose, corner -> addVertex(corner.x(), corner.y(), corner.z()));
    }

    @SuppressWarnings("unchecked")
    private void meshModel(PoseStack.Pose pose, Object[] args, Mesh mesh) {
        List<BlockStateModelPart> parts = (List<BlockStateModelPart>) args[3];
        blockModel(pose, parts);
        Vector3f corner = new Vector3f();
        mesh.forEach(quad -> {
            for (int i = 0; i < 4; i++) {
                pose.pose().transformPosition(quad.copyPos(i, corner));
                addVertex(corner.x, corner.y, corner.z);
            }
        });
        if (calls != null) {
            calls.add(new BlockModelCall(new Matrix4f(pose.pose()), (Function<ChunkSectionLayer, RenderType>) args[1],
                    (boolean) args[2], List.copyOf(parts), mesh, (int[]) args[5]));
        }
    }

    private void blockModel(PoseStack.Pose pose, List<?> parts) {
        for (Object part : parts) {
            quads(pose, ((BlockStateModelPart) part).getQuads(null));
            for (Direction direction : Direction.values()) quads(pose, ((BlockStateModelPart) part).getQuads(direction));
        }
    }

    private void quads(PoseStack.Pose pose, List<BakedQuad> quads) {
        Vector3f corner = new Vector3f();
        for (BakedQuad quad : quads) {
            for (int i = 0; i < 4; i++) {
                pose.pose().transformPosition(quad.position(i), corner);
                addVertex(corner.x, corner.y, corner.z);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- vertices
    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        minZ = Math.min(minZ, z);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        maxZ = Math.max(maxZ, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        return this;
    }

    @Override
    public VertexConsumer setColor(int color) {
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv3(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        return this;
    }
}
