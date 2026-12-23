package net.kasax.raft.content.decor.aquarium;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * How a tank joins the tanks around it, as block state properties. Six of them say on which sides there is a tank. The
 * four corner properties mean one of two things, so that 4096 states are enough:
 * <ul>
 * <li>tanks on both sides of the corner but none across it: two walls meet there in an L, which needs a post;</li>
 * <li>no tank on the side before the corner (north_east belongs to north, clockwise), one below this tank and one below
 * that side: the wall stands on the lid of a lower part of the tank and gets a rail at its foot.</li>
 * </ul>
 * The parts of the model are put together from these (tools/content/decor/aquarium.py).
 */
final class AquariumShape {
    /** Clockwise from north; the corner with the same number comes after the side. */
    static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    static final BooleanProperty[] SIDE = {BlockStateProperties.NORTH, BlockStateProperties.EAST,
            BlockStateProperties.SOUTH, BlockStateProperties.WEST};
    static final BooleanProperty[] CORNER = {BooleanProperty.create("north_east"), BooleanProperty.create("south_east"),
            BooleanProperty.create("south_west"), BooleanProperty.create("north_west")};
    static final BooleanProperty UP = BlockStateProperties.UP;
    static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    private AquariumShape() {
    }

    static BooleanProperty property(Direction direction) {
        return switch (direction) {
            case NORTH -> SIDE[0];
            case EAST -> SIDE[1];
            case SOUTH -> SIDE[2];
            case WEST -> SIDE[3];
            case UP -> UP;
            case DOWN -> DOWN;
        };
    }

    /**
     * The state that fits the tanks around {@code pos}. What lies in a chunk that is not loaded is not touched: that
     * side keeps what the state says now.
     */
    static BlockState join(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean[] side = new boolean[4];
        BlockState result = state;
        for (int i = 0; i < 4; i++) {
            side[i] = tank(level, at.setWithOffset(pos, SIDES[i]), state.getValue(SIDE[i]));
            result = result.setValue(SIDE[i], side[i]);
        }
        boolean down = tank(level, at.setWithOffset(pos, Direction.DOWN), state.getValue(DOWN));
        result = result.setValue(UP, tank(level, at.setWithOffset(pos, Direction.UP), state.getValue(UP))).setValue(DOWN, down);
        for (int i = 0; i < 4; i++) {
            Direction before = SIDES[i];
            Direction after = SIDES[(i + 1) & 3];
            boolean flag = false;
            if (side[i]) {
                flag = side[(i + 1) & 3] && !tank(level, at.setWithOffset(pos, before).move(after), !state.getValue(CORNER[i]));
            } else if (down) {
                flag = tank(level, at.setWithOffset(pos, before).move(Direction.DOWN), state.getValue(CORNER[i]));
            }
            result = result.setValue(CORNER[i], flag);
        }
        return result;
    }

    private static boolean tank(LevelReader level, BlockPos pos, boolean unknown) {
        return AquariumGroup.isLoaded(level, pos.getX(), pos.getZ())
                ? level.getBlockState(pos).getBlock() instanceof AquariumBlock : unknown;
    }

    static BlockState rotate(BlockState state, Rotation rotation) {
        int turns = switch (rotation) {
            case NONE -> 0;
            case CLOCKWISE_90 -> 1;
            case CLOCKWISE_180 -> 2;
            case COUNTERCLOCKWISE_90 -> 3;
        };
        if (turns == 0) return state;
        BlockState result = state;
        for (int i = 0; i < 4; i++) {
            result = result.setValue(SIDE[(i + turns) & 3], state.getValue(SIDE[i]))
                    .setValue(CORNER[(i + turns) & 3], state.getValue(CORNER[i]));
        }
        return result;
    }

    static BlockState mirror(BlockState state, Mirror mirror) {
        if (mirror == Mirror.NONE) return state;
        BlockState result = state;
        for (BooleanProperty corner : CORNER) result = result.setValue(corner, false);
        for (int i = 0; i < 4; i++) {
            int j = mirrored(i, mirror);
            boolean joined = state.getValue(SIDE[i]);
            result = result.setValue(SIDE[j], joined);
            if (!state.getValue(CORNER[i])) continue;
            if (joined) {
                // the post between the sides i and i + 1: in the mirror the second one comes first
                result = result.setValue(CORNER[mirrored((i + 1) & 3, mirror)], true);
            } else {
                result = result.setValue(CORNER[j], true);
            }
        }
        return result;
    }

    private static int mirrored(int side, Mirror mirror) {
        Direction d = mirror.mirror(SIDES[side]);
        for (int i = 0; i < 4; i++) {
            if (SIDES[i] == d) return i;
        }
        return side;
    }
}
