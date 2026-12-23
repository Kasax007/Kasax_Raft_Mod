package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.kasax.raft.content.world.block.ScatterBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.util.Random;
import java.util.function.Function;

/**
 * One thing on the sand of a tank. Blocks (corals, plants, a treasure chest) stand there as small models of themselves,
 * other items lie flat. Whatever it is, it is measured and made to fit its spot. Plants move with the water, kelp grows
 * up to the surface; a treasure chest and a giant clam open now and then.
 */
final class Decoration {
    private static final double PIXEL = 1 / 16.0;
    /** The sand, and everything stands a little in it. */
    static final double SAND = 3.5 * PIXEL;
    private static final double SUNK = 0.15 * PIXEL;
    /** What is very flat has to be so high above the sand, or it would flicker with it from afar. */
    private static final double FLAT = 0.35 * PIXEL;
    /** Properties of blocks of which there can be several in one place: there is a small group of them then. */
    private static final String[] COUNTS = {"pickles", "shells", "bottles", "layers"};

    /** Bubbles that come from it: none, all the time, or whenever it opens. */
    enum Bubbles { NONE, ALWAYS, OPENING }

    /** The middle of its foot on the sand, and the bottom of the block it stands in. */
    final double x;
    final double z;
    final int floor;
    final Bubbles bubbles;
    /** Opening things: ticks of a whole round and where in it this one is. */
    private final int round;
    private final int shift;
    private final float tilt;
    private float turn;

    /** One above the other; most things are one piece. */
    private StillModel[] pieces = {};
    private @Nullable StillModel opened;
    private @Nullable ItemStackRenderState item;
    private boolean lying;
    private float scale = 1;
    private float middleX;
    private float middleZ;
    private float bottom;
    /** Height of one piece in blocks. */
    private double piece;
    /** Half the width and the height of the whole thing in blocks. */
    double halfWidth;
    double height;
    /** Plants that move with the water, and how much of that. */
    private final double sway;
    /** How far their tips may move before they touch the glass. */
    private final double room;

    /**
     * @param models the models of blocks
     * @param size   how wide it may be, in pixels
     * @param room   blocks to the nearest glass
     * @param floors how many blocks of the tank there are above its sand
     */
    Decoration(ItemStack stack, Function<BlockState, StillModel> models, double x, int floor, double z, double size, double room, int floors, long seed) {
        this.x = x;
        this.floor = floor;
        this.z = z;
        Random random = new Random(seed);
        random.nextInt();
        this.turn = random.nextFloat() * 360;
        this.tilt = 3 + random.nextFloat() * 5;
        this.round = 220 + random.nextInt(160);
        this.shift = random.nextInt(round);
        size *= 0.9 + 0.1 * random.nextDouble();
        BlockState state = stack.getItem() instanceof BlockItem blockItem && !(blockItem.getBlock() instanceof ScatterBlock)
                ? inWater(blockItem.getBlock(), stack) : null;
        boolean plant = state != null && state.getSoundType() == SoundType.WET_GRASS;
        this.sway = !plant ? 0 : state.is(BlockTags.CORALS) ? 0.2 : 1;
        this.bubbles = state == null ? Bubbles.NONE : state.hasProperty(BlockStateProperties.OPEN) ? Bubbles.OPENING
                : BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals("bubble_vent") ? Bubbles.ALWAYS : Bubbles.NONE;
        if (state == null || !build(state, models, size, floors, random)) build(stack, size);
        this.room = Math.max(0, room - halfWidth);
    }

    /** Do animals swim through it instead of around it? */
    boolean isSoft() {
        return sway == 1 || height < 1.2 * PIXEL;
    }

    /** The highest block (world) it reaches. */
    int top() {
        return Mth.floor(floor + SAND + height - 0.01);
    }

    // ------------------------------------------------------------------------------------------------- models
    /** How a block looks that stands on the ground of the water. Some items say themselves which look they have. */
    private static BlockState inWater(Block block, ItemStack stack) {
        BlockState state = block.defaultBlockState();
        for (String count : COUNTS) {
            if (block.getStateDefinition().getProperty(count) instanceof Property<?> property) state = with(state, property, "3");
        }
        state = stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).apply(state);
        state = with(state, BlockStateProperties.WATERLOGGED, true);
        state = with(state, BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR);
        state = with(state, BlockStateProperties.FACING, Direction.UP);
        if (block instanceof MultifaceBlock) state = with(state, MultifaceBlock.getFaceProperty(Direction.DOWN), true);
        return state;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, T value) {
        return state.hasProperty(property) && property.getPossibleValues().contains(value) ? state.setValue(property, value) : state;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(v -> state.setValue(property, v)).orElse(state);
    }

    private boolean build(BlockState state, Function<BlockState, StillModel> models, double size, int floors, Random random) {
        StillModel model = models.apply(state);
        if (model.isEmpty()) return false;
        Extents extents = model.extents;
        if (bubbles == Bubbles.OPENING) {
            BlockState open = state.setValue(BlockStateProperties.OPEN, true);
            if (state.getBlock().getStateDefinition().getProperty("pearl") instanceof Property<?> pearl) open = with(open, pearl, "true");
            StillModel whenOpen = models.apply(open);
            if (!whenOpen.isEmpty()) {
                opened = whenOpen;
                extents = whenOpen.extents;
            }
        }
        middleX = (extents.minX + extents.maxX) / 2;
        middleZ = (extents.minZ + extents.maxZ) / 2;
        bottom = extents.minY;
        double high = Math.max(extents.sizeY(), 0.01);
        double wide;
        if (sway > 0 || high < 2 * PIXEL) {
            // crossed pictures and flat things have empty corners
            wide = Math.max(extents.sizeX(), extents.sizeZ()) * 1.08;
        } else {
            // everything else is turned only a little and has to fit in its spot with all its corners
            float quarter = (float) Math.floor(turn / 90);
            turn = quarter * 90 + (turn / 90 - quarter - 0.5F) * 40;
            double sin = Math.abs(Math.sin(Math.toRadians(turn)));
            double cos = Math.abs(Math.cos(Math.toRadians(turn)));
            wide = Math.max(extents.sizeX() * cos + extents.sizeZ() * sin, extents.sizeX() * sin + extents.sizeZ() * cos);
        }
        // fish have to get past above it
        double limit = (floors == 1 ? sway == 1 ? 7.5 : 5.5 : 8) * PIXEL;
        Block stem = stem(state.getBlock());
        if (stem != null || floors > 1 && state.is(Blocks.SEAGRASS)) {
            double water = floors - SAND - 2.2 * PIXEL;
            piece = size * 0.85 * PIXEL;
            if (stem != null) {
                // kelp: as many pieces as there is room for, not all equally high
                int count = Math.clamp((int) (water * (0.72 + 0.28 * random.nextDouble()) / piece + 0.35), 1, 64);
                piece = Math.min(piece, water / count);
                pieces = new StillModel[count];
                StillModel body = models.apply(stem.defaultBlockState());
                for (int i = 0; i < count; i++) pieces[i] = i == count - 1 ? model : body;
            } else {
                BlockState tall = Blocks.TALL_SEAGRASS.defaultBlockState();
                pieces = new StillModel[]{models.apply(tall.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER)),
                        models.apply(tall.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER))};
            }
            scale = (float) piece;
            bottom = 0;
            height = piece * pieces.length;
        } else {
            scale = (float) Math.min(size * PIXEL / wide, limit / high);
            pieces = new StillModel[]{model};
            piece = high * scale;
            height = piece;
        }
        halfWidth = wide * scale / 2;
        return true;
    }

    /** The block a growing plant is made of below its tip (kelp: kelp_plant). */
    private static @Nullable Block stem(Block block) {
        if (!(block instanceof GrowingPlantHeadBlock)) return null;
        Identifier id = BuiltInRegistries.BLOCK.getKey(block).withSuffix("_plant");
        return BuiltInRegistries.BLOCK.containsKey(id) ? BuiltInRegistries.BLOCK.getValue(id) : null;
    }

    private void build(ItemStack stack, double size) {
        item = new ItemStackRenderState();
        Minecraft client = Minecraft.getInstance();
        client.getItemModelResolver().updateForTopItem(item, stack, ItemDisplayContext.GROUND, client.level, null, 0);
        AABB box = item.getModelBoundingBox();
        lying = !item.usesBlockLight();
        double wide = Math.max(0.05, lying ? Math.max(box.getXsize(), box.getYsize()) : Math.hypot(box.getXsize(), box.getZsize()));
        double high = Math.max(0.01, lying ? box.getZsize() : box.getYsize());
        scale = (float) (size * PIXEL / wide);
        if (!lying) scale = (float) Math.min(scale, 5.5 * PIXEL / high);
        height = high * scale;
        halfWidth = wide * scale / 2;
        middleX = (float) box.getCenter().x;
        middleZ = (float) (lying ? box.getCenter().y : box.getCenter().z);
        bottom = (float) (lying ? box.minZ : box.minY);
    }

    // ------------------------------------------------------------------------------------------------- moving
    /** Ticks since it last opened; it stays open for a while. */
    double sinceOpened(double now) {
        return Mth.positiveModulo(now + shift, round);
    }

    private boolean isOpen(double now) {
        return opened != null && sinceOpened(now) < 70;
    }

    /** How far a plant is moved at this height: one slow wave goes through the whole tank, the tips move most. */
    private double lean(double now, double above, boolean alongX) {
        double most = Math.min(room, 0.2 * above / (1 + 0.7 * above)) * sway;
        double wave = now * (alongX ? 0.043 : 0.031) - above * 1.5 + x * 0.9 + z * 0.6 + (alongX ? 0 : 2);
        return Mth.sin(wave) * most * (alongX ? 1 : 0.7);
    }

    // ------------------------------------------------------------------------------------------------- drawing
    /**
     * Draws what of it is in the block {@code from}, whose corner is the origin of the pose. False: its model cannot be
     * drawn (any more), its item has to take its place.
     */
    boolean submit(BlockPos from, double now, int light, PoseStack pose, SubmitNodeCollector collector) {
        if (pieces.length <= 1 && from.getY() != floor) return true;
        double y = floor - from.getY() + SAND - Math.min(SUNK, height - FLAT);
        if (item != null) {
            pose.pushPose();
            pose.translate(x - from.getX(), y, z - from.getZ());
            pose.rotateDegrees(Axis.YP, turn);
            if (lying) {
                pose.rotateDegrees(Axis.ZP, tilt);
                pose.rotateDegrees(Axis.XP, -90);
                pose.scale(scale, scale, scale);
                pose.translate(-middleX, -middleZ, -bottom);
            } else {
                pose.scale(scale, scale, scale);
                pose.translate(-middleX, -bottom, -middleZ);
            }
            item.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
            return true;
        }
        boolean drawn = true;
        for (int i = 0; i < pieces.length; i++) {
            double low = i * piece;
            if (pieces.length > 1 && Mth.floor(y + low + piece / 2) != 0) continue;
            pose.pushPose();
            if (sway > 0) {
                double x0 = lean(now, low, true);
                double z0 = lean(now, low, false);
                pose.translate(x - from.getX() + x0, y + low, z - from.getZ() + z0);
                // slanted, so that it joins the next piece
                pose.mulPose(new Matrix4f().m10((float) ((lean(now, low + piece, true) - x0) / piece))
                        .m12((float) ((lean(now, low + piece, false) - z0) / piece)));
            } else {
                pose.translate(x - from.getX(), y + low, z - from.getZ());
            }
            pose.rotateDegrees(Axis.YP, turn);
            pose.scale(scale, scale, scale);
            pose.translate(-middleX, -bottom, -middleZ);
            drawn &= (isOpen(now) ? opened : pieces[i]).submit(pose, collector, light);
            pose.popPose();
        }
        return drawn;
    }
}
