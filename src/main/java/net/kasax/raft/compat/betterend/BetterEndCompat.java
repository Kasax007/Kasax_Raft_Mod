package net.kasax.raft.compat.betterend;

import net.kasax.raft.Raft;
import net.minecraft.core.BlockPos;

import java.util.concurrent.atomic.AtomicInteger;

/** Log for the BetterEnd world generation fix (see compat.betterend.mixin.EndTreeHelperMixin). */
public final class BetterEndCompat {
    private static final int LOGGED = 3;
    private static final AtomicInteger SKIPPED = new AtomicInteger();

    private BetterEndCompat() {
    }

    /** A BetterEnd tree could not remove an unsupported fur block: logged the first few times only. */
    public static void skippedFurRemoval(BlockPos pos) {
        int n = SKIPPED.incrementAndGet();
        if (n <= LOGGED) {
            Raft.LOGGER.info("BetterEnd compatibility: a tree could not remove a loose fur block at {} {} {} (chunk {} {} is already fully generated), "
                    + "skipped it so world generation can go on{}", pos.getX(), pos.getY(), pos.getZ(), pos.getX() >> 4, pos.getZ() >> 4,
                    n == LOGGED ? " (further cases are not logged)" : "");
        }
    }

    /** How often the fix stepped in since the game started (for tests). */
    public static int skippedFurRemovals() {
        return SKIPPED.get();
    }
}
