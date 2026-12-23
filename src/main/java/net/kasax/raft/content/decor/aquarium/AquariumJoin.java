package net.kasax.raft.content.decor.aquarium;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Joins tanks that have not been told about each other: those from worlds older than 3.4.17, those in generated
 * structures, and big tanks of which a part was not loaded when something changed in the rest. When a chunk comes its
 * block palettes are asked for tanks (almost always: no); if there are some, the ones that do not fit their neighbours are
 * put right one tick later, and so are the marks for real animals and decorations. Neighbours in chunks that are not
 * loaded are left alone; they have their turn when their chunk is loaded.
 */
public final class AquariumJoin {
    private static final Map<ServerLevel, ArrayDeque<LongArrayList>> WAITING = new WeakHashMap<>();

    private AquariumJoin() {
    }

    public static void init() {
        ServerChunkEvents.FULL_CHUNK_STATUS_CHANGE.register((level, chunk, before, now) -> {
            // not only when it is read from the disk: a chunk that was too far away for a while may still be in memory
            if (before == FullChunkStatus.INACCESSIBLE) look(level, chunk);
        });
        ServerTickEvents.END_LEVEL_TICK.register(AquariumJoin::work);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            WAITING.clear();
            AquariumGroup.clear();
        });
    }

    private static boolean isTank(BlockState state) {
        return state.getBlock() instanceof AquariumBlock;
    }

    private static void look(ServerLevel level, LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        LongArrayList tanks = null;
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(AquariumJoin::isTank)) continue;
            int x0 = chunk.getPos().getMinBlockX();
            int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            int z0 = chunk.getPos().getMinBlockZ();
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (!isTank(section.getBlockState(x, y, z))) continue;
                        if (tanks == null) tanks = new LongArrayList();
                        tanks.add(BlockPos.asLong(x0 + x, y0 + y, z0 + z));
                    }
                }
            }
        }
        if (tanks != null) WAITING.computeIfAbsent(level, l -> new ArrayDeque<>()).add(tanks);
    }

    private static void work(ServerLevel level) {
        ArrayDeque<LongArrayList> waiting = WAITING.get(level);
        if (waiting == null || waiting.isEmpty()) return;
        LongArrayList arrived = new LongArrayList();
        LongArrayList tanks;
        while ((tanks = waiting.poll()) != null) {
            arrived.addAll(tanks);
            for (int i = 0; i < tanks.size(); i++) {
                BlockPos pos = BlockPos.of(tanks.getLong(i));
                fit(level, pos);
                int x = pos.getX() & 15;
                int z = pos.getZ() & 15;
                if (x > 0 && x < 15 && z > 0 && z < 15) continue;
                // the tanks beside it and across a corner in the chunks around, which were loaded before this one
                for (BlockPos beside : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
                    if (SectionPos.blockToSectionCoord(beside.getX()) != SectionPos.blockToSectionCoord(pos.getX())
                            || SectionPos.blockToSectionCoord(beside.getZ()) != SectionPos.blockToSectionCoord(pos.getZ())) {
                        fit(level, beside.immutable());
                    }
                }
            }
        }
        AquariumGroup.refreshAgain(level);
        for (long pos : arrived) AquariumGroup.refresh(level, BlockPos.of(pos), true);
    }

    private static void fit(ServerLevel level, BlockPos pos) {
        if (!AquariumGroup.isTank(level, pos)) return;
        BlockState state = level.getBlockState(pos);
        BlockState joined = AquariumShape.join(state, level, pos);
        if (joined != state) {
            // everything around is looked at here: no need for a round of neighbour updates
            level.setBlock(pos, joined, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        // asking for it makes the block entity of a tank from before 3.4.17, so that clients get it with the chunk
        level.getBlockEntity(pos);
    }
}
