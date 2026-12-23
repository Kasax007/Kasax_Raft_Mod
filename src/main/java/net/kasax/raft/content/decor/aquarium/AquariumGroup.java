package net.kasax.raft.content.decor.aquarium;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The tanks that touch each other and so make one big tank. Nothing is stored for it: it is always read from the
 * blocks, in steps from one of them, so there is nothing that could get out of step with the world. Every slot belongs
 * to exactly one tank.
 */
public final class AquariumGroup {
    /**
     * A menu shows at most this many tanks (three slots for animals and three for decorations each). In a bigger tank
     * these are the ones with the fewest steps from the clicked block; with equal steps the lower one, then the one
     * further north, then further west.
     */
    public static final int MENU_TANKS = 64;
    /** Tanks further away than this many others do not count for the look and the comparator. */
    public static final int MAX_TANKS = 4096;

    private static final Direction[] DIRECTIONS = Direction.values();
    /** Per level: the tanks whose big tank was looked at in this tick already. Only used by the server thread. */
    private static final Map<Level, Refreshed> REFRESHED = new WeakHashMap<>();

    private static final class Refreshed {
        private final LongOpenHashSet tanks = new LongOpenHashSet();
        private long time = Long.MIN_VALUE;
    }

    private AquariumGroup() {
    }

    /** The tanks connected with {@code start} in steps from it (itself first), at most {@code max}, loaded ones only. */
    public static LongArrayList collect(LevelReader level, BlockPos start, int max) {
        LongArrayList found = new LongArrayList();
        if (!isTank(level, start)) return found;
        LongOpenHashSet seen = new LongOpenHashSet();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        long[] step = {start.asLong()};
        seen.add(step[0]);
        while (step.length > 0) {
            LongArrays.quickSort(step, AquariumGroup::compare);
            LongArrayList next = new LongArrayList();
            for (long pos : step) {
                found.add(pos);
                if (found.size() >= max) return found;
                for (Direction direction : DIRECTIONS) {
                    long beside = BlockPos.offset(pos, direction);
                    if (!seen.contains(beside) && isTank(level, at.set(beside))) {
                        seen.add(beside);
                        next.add(beside);
                    }
                }
            }
            step = next.toLongArray();
        }
        return found;
    }

    /** Lower, then further north, then further west comes first. */
    static int compare(long a, long b) {
        int c = Integer.compare(BlockPos.getY(a), BlockPos.getY(b));
        if (c == 0) c = Integer.compare(BlockPos.getZ(a), BlockPos.getZ(b));
        return c != 0 ? c : Integer.compare(BlockPos.getX(a), BlockPos.getX(b));
    }

    static boolean isTank(LevelReader level, BlockPos pos) {
        return isLoaded(level, pos.getX(), pos.getZ()) && level.getBlockState(pos).getBlock() instanceof AquariumBlock;
    }

    /**
     * Can the blocks there be looked at right now? On the server hasChunk also says yes to a chunk that is only on its
     * way, and reading a block would then stop the game until it has been loaded or even generated.
     */
    static boolean isLoaded(LevelReader level, int blockX, int blockZ) {
        int x = SectionPos.blockToSectionCoord(blockX);
        int z = SectionPos.blockToSectionCoord(blockZ);
        return level instanceof ServerLevel server ? server.getChunkSource().getChunkNow(x, z) != null : level.hasChunk(x, z);
    }

    static boolean areLoaded(LevelReader level, LongArrayList tanks) {
        for (int i = 0; i < tanks.size(); i++) {
            if (!isLoaded(level, BlockPos.getX(tanks.getLong(i)), BlockPos.getZ(tanks.getLong(i)))) return false;
        }
        return true;
    }

    /** The connected tanks sorted by their place, so that it is the same list from every block of the tank. */
    public static LongArrayList sorted(LevelReader level, BlockPos start, int max) {
        LongArrayList tanks = collect(level, start, max);
        tanks.sort(AquariumGroup::compare);
        return tanks;
    }

    /** The tanks one menu shows. */
    static LongArrayList menuTanks(Level level, BlockPos clicked) {
        return sorted(level, clicked, MENU_TANKS);
    }

    public static List<AquariumBlockEntity> blockEntities(Level level, LongArrayList tanks) {
        List<AquariumBlockEntity> list = new ArrayList<>(tanks.size());
        for (int i = 0; i < tanks.size(); i++) {
            if (level.getBlockEntity(BlockPos.of(tanks.getLong(i))) instanceof AquariumBlockEntity tank) list.add(tank);
        }
        return list;
    }

    /** The tank that takes the next item of this kind: the one with the fewest, of those the nearest to the clicked one. */
    static @Nullable AquariumBlockEntity nextFree(Level level, BlockPos clicked, AquariumItems.Kind kind) {
        AquariumBlockEntity best = null;
        int fewest = AquariumBlockEntity.SLOTS_PER_KIND;
        for (AquariumBlockEntity tank : blockEntities(level, collect(level, clicked, MENU_TANKS))) {
            int count = tank.count(kind);
            if (count < fewest) {
                fewest = count;
                best = tank;
            }
        }
        return best;
    }

    /** How full the whole tank is, 0 to 15 like a chest. */
    static int comparatorSignal(Level level, BlockPos pos) {
        LongArrayList tanks = collect(level, pos, MAX_TANKS);
        int filled = 0;
        for (AquariumBlockEntity tank : blockEntities(level, tanks)) {
            filled += tank.count(AquariumItems.Kind.FISH) + tank.count(AquariumItems.Kind.DECORATION);
        }
        return tanks.isEmpty() ? 0 : Mth.lerpDiscrete(filled / (float) (tanks.size() * AquariumBlockEntity.SLOTS), 0, 15);
    }

    /**
     * Tells every block of the big tank whether there are real animals and real decorations in it (the painted ones go
     * then), and the comparators beside it how full it is. Asked by many of its blocks in the same tick it runs once.
     *
     * @param arrived the chunk has just been loaded: comparators keep the signal they were saved with until all of the
     *                tank is there
     */
    static void refresh(ServerLevel level, BlockPos pos, boolean arrived) {
        Refreshed done = REFRESHED.computeIfAbsent(level, l -> new Refreshed());
        if (done.time != level.getGameTime()) {
            done.time = level.getGameTime();
            done.tanks.clear();
        } else if (done.tanks.contains(pos.asLong())) {
            return;
        }
        LongArrayList tanks = collect(level, pos, MAX_TANKS);
        done.tanks.addAll(tanks);
        boolean fish = false;
        boolean decoration = false;
        boolean cut = false;
        boolean hadFish = false;
        boolean hadDecoration = false;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < tanks.size(); i++) {
            BlockState state = level.getBlockState(at.set(tanks.getLong(i)));
            hadFish |= state.getValue(AquariumBlock.FISH);
            hadDecoration |= state.getValue(AquariumBlock.DECORATION);
            cut |= goesOnUnloaded(level, at, state);
            if (level.getBlockEntity(at) instanceof AquariumBlockEntity tank) {
                fish |= tank.count(AquariumItems.Kind.FISH) > 0;
                decoration |= tank.count(AquariumItems.Kind.DECORATION) > 0;
            }
        }
        if (cut) {
            // a part of the tank is not loaded: what it holds is only known from before
            fish |= hadFish;
            decoration |= hadDecoration;
        }
        for (int i = 0; i < tanks.size(); i++) {
            BlockPos tank = BlockPos.of(tanks.getLong(i));
            BlockState state = level.getBlockState(tank);
            BlockState fitting = state.setValue(AquariumBlock.FISH, fish).setValue(AquariumBlock.DECORATION, decoration);
            if (fitting != state) level.setBlock(tank, fitting, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            if (!arrived || !cut && isLoadedAround(level, tank)) level.updateNeighbourForOutputSignal(tank, state.getBlock());
        }
    }

    /** Looking for comparators two blocks away does not make the game wait for a chunk that is only on its way. */
    private static boolean isLoadedAround(ServerLevel level, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (!isLoaded(level, pos.getX() + 2 * direction.getStepX(), pos.getZ() + 2 * direction.getStepZ())) return false;
        }
        return true;
    }

    /** Forget what was looked at in this tick (tanks have just been joined). */
    static void refreshAgain(ServerLevel level) {
        Refreshed done = REFRESHED.get(level);
        if (done != null) done.tanks.clear();
    }

    static void clear() {
        REFRESHED.clear();
    }

    private static boolean goesOnUnloaded(ServerLevel level, BlockPos pos, BlockState state) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (state.getValue(AquariumShape.property(direction))
                    && !isLoaded(level, pos.getX() + direction.getStepX(), pos.getZ() + direction.getStepZ())) return true;
        }
        return false;
    }
}
