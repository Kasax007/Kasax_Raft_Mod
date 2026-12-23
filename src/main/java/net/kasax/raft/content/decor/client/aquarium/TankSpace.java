package net.kasax.raft.content.decor.client.aquarium;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;

/**
 * The room inside a big tank: the blocks it is made of, in coordinates relative to its origin, and what stands on its
 * sand. Everything that asks "is there water?" asks here. Knows nothing of the game, so that it can be tested on its own.
 */
public final class TankSpace {
    private static final int BITS = 21;
    private static final long MASK = (1L << BITS) - 1;
    private static final int HALF = 1 << BITS - 1;

    /** Sand and a finger of water above it: what every {@code down} contains besides the animal itself. */
    static final double GROUND = 4 / 16.0;

    private final LongOpenHashSet cells = new LongOpenHashSet();
    /** By block, four numbers each: the middle (x, z), half the width, and the top above the bottom of the block. */
    private final Long2ObjectOpenHashMap<double[]> things = new Long2ObjectOpenHashMap<>();
    private double highest;
    private int lowestBlock = Integer.MAX_VALUE;
    private int highestBlock = Integer.MIN_VALUE;

    public static long key(int x, int y, int z) {
        return (x + HALF & MASK) << BITS * 2 | (y + HALF & MASK) << BITS | z + HALF & MASK;
    }

    public void add(int x, int y, int z) {
        cells.add(key(x, y, z));
        lowestBlock = Math.min(lowestBlock, y);
        highestBlock = Math.max(highestBlock, y);
    }

    /** Something on the sand of this block that is to be swum around. */
    public void put(int blockX, int blockY, int blockZ, double x, double z, double halfWidth, double top) {
        double[] here = things.getOrDefault(key(blockX, blockY, blockZ), new double[0]);
        int n = here.length;
        here = Arrays.copyOf(here, n + 4);
        here[n] = x;
        here[n + 1] = z;
        here[n + 2] = halfWidth;
        here[n + 3] = top;
        things.put(key(blockX, blockY, blockZ), here);
        highest = Math.max(highest, top);
    }

    /** The top of the highest thing anywhere in the tank. */
    double highest() {
        return highest;
    }

    /** The top of the highest thing on the sand of this block, above the bottom of the block; 0: there is nothing. */
    double top(int x, int y, int z) {
        double top = 0;
        double[] here = things.get(key(x, y, z));
        for (int i = 3; here != null && i < here.length; i += 4) top = Math.max(top, here[i]);
        return top;
    }

    public boolean has(int x, int y, int z) {
        return cells.contains(key(x, y, z));
    }

    public int size() {
        return cells.size();
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    /**
     * Is the box around a point inside the tank: {@code side} to all four sides, {@code down} below and {@code up} above
     * it? The box is less than one block wide and high, so it is enough to look at its corners. The distances to glass,
     * lid and sand are part of these measures: they count only where the tank ends, not between two of its blocks. And
     * is there nothing that stands on the sand?
     */
    public boolean holds(double x, double y, double z, double side, double down, double up) {
        if (!isWater(x, y, z, side, down, up)) return false;
        double belly = y - down + GROUND;
        int floor = floor(belly);
        if (belly - floor >= highest) return true;
        int x0 = floor(x - side);
        int x1 = floor(x + side);
        int z0 = floor(z - side);
        int z1 = floor(z + side);
        return free(x0, floor, z0, x, belly, z, side) && (x1 == x0 || free(x1, floor, z0, x, belly, z, side))
                && (z1 == z0 || free(x0, floor, z1, x, belly, z, side) && (x1 == x0 || free(x1, floor, z1, x, belly, z, side)));
    }

    /** The same, but whatever stands on the sand does not matter. */
    boolean isWater(double x, double y, double z, double side, double down, double up) {
        int x0 = floor(x - side);
        int x1 = floor(x + side);
        int y0 = floor(y - down);
        int y1 = floor(y + up);
        int z0 = floor(z - side);
        int z1 = floor(z + side);
        for (int cy = y0; ; cy = y1) {
            if (!has(x0, cy, z0)) return false;
            if (x1 != x0 && !has(x1, cy, z0)) return false;
            if (z1 != z0) {
                if (!has(x0, cy, z1)) return false;
                if (x1 != x0 && !has(x1, cy, z1)) return false;
            }
            if (cy == y1) return true;
        }
    }

    private boolean free(int cx, int cy, int cz, double x, double belly, double z, double side) {
        double[] here = things.get(key(cx, cy, cz));
        if (here == null) return true;
        for (int i = 0; i < here.length; i += 4) {
            double room = here[i + 2] + side;
            if (belly < cy + here[i + 3] && Math.abs(x - here[i]) < room && Math.abs(z - here[i + 1]) < room) return false;
        }
        return true;
    }

    /** The lowest place for something that needs {@code down} below it in this block of the tank. */
    double lowest(int x, int y, int z, double down) {
        return has(x, y - 1, z) ? y : y + down;
    }

    /** The highest place for something that needs {@code up} above it in this block of the tank. */
    double highest(int x, int y, int z, double up) {
        return has(x, y + 1, z) ? y + 1 : y + 1 - up;
    }

    /** Its lowest block. */
    int bottom() {
        return lowestBlock;
    }

    /** How many blocks high it is altogether. */
    int floors() {
        return highestBlock - lowestBlock + 1;
    }

    /** Is there nothing beside this column anywhere in the tank (a tower one block wide)? */
    boolean isTower(int x, int y, int z) {
        int height = 1;
        for (int up = y + 1; has(x, up, z); up++) height++;
        for (int down = y - 1; has(x, down, z); down--) height++;
        return height == size();
    }
}
