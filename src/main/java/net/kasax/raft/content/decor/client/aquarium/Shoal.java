package net.kasax.raft.content.decor.client.aquarium;

import java.util.List;

/** Animals that meet make way for each other: one swims a little higher, the other one a little lower. */
public final class Shoal {
    /** More of them than this in one tank and nobody looks at single ones any more. */
    private static final int MANY = 200;
    /** They look so many ticks ahead. */
    private static final double AHEAD = 18;
    /** And like to have so much water between them (blocks). */
    private static final double APART = 1.6 / 16;
    /** Ticks: how quickly they do it. */
    private static final double LAZY = 5;
    /** Up and down not steeper than this. */
    private static final double STEEP = 0.5;

    /** One of them: where it is and how much room it takes. Seen from above its body is an ellipse. */
    public abstract static class Fish {
        /** The middle of its body. */
        public double x;
        public double y;
        public double z;
        /** The direction it swims in, blocks per tick. */
        protected double goX;
        protected double goY;
        protected double goZ;
        /** Half its size at the moment. */
        protected double halfLength;
        protected double halfWidth;
        protected double halfHeight;

        /** Where its nose points to, seen from above (length 1). */
        private double headX;
        private double headZ;
        /** The lowest and the highest its middle may be here. */
        private double low;
        private double high;
        /** How far above (or below) its way it swims at the moment, and how far it wants to. */
        private double aside;
        private double wanted;
        /** The tank, and where in the world its corner is. */
        private TankSpace space;
        private int cornerX;
        private int cornerY;
        private int cornerZ;

        protected final void livesIn(TankSpace space, int cornerX, int cornerY, int cornerZ) {
            this.space = space;
            this.cornerX = cornerX;
            this.cornerY = cornerY;
            this.cornerZ = cornerZ;
        }

        /** It has swum on: looks how much room there is above and below it. */
        protected final void look() {
            double flat = Math.sqrt(goX * goX + goZ * goZ);
            headX = flat < 1.0E-9 ? 0 : goX / flat;
            headZ = flat < 1.0E-9 ? 1 : goZ / flat;
            int cx = (int) Math.floor(x - cornerX);
            int cy = (int) Math.floor(y - cornerY);
            int cz = (int) Math.floor(z - cornerZ);
            low = cornerY + (space.has(cx, cy - 1, cz) ? cy - 0.5 : cy + halfHeight + TankSpace.GROUND);
            high = cornerY + (space.has(cx, cy + 1, cz) ? cy + 1.5 : cy + 1 - halfHeight - SwimPath.Body.LID);
        }

        /** How far above its way it is. */
        protected final double aside() {
            return aside;
        }

        /** Goes a part of the way to where it wants to be. It never leaves the water for that. */
        protected final void settle(double passed) {
            if (wanted == 0 && Math.abs(aside) < 1.0E-5) {
                aside = 0;
                return;
            }
            double before = aside;
            double most = STEEP * Math.sqrt(goX * goX + goZ * goZ) * passed;
            aside += Math.max(-most, Math.min(most, (wanted - aside) * (1 - Math.exp(-passed / LAZY))));
            if (!inWater(y + aside)) {
                aside /= 2;
                if (!inWater(y + aside)) aside = 0;
            }
            y += aside;
            if (passed > 0.01) goY += (aside - before) / passed;
        }

        private boolean inWater(double at) {
            // not stricter than its way is
            double side = halfWidth + SwimPath.Body.GLASS - SwimPath.HAIR * 1.1;
            double down = halfHeight + TankSpace.GROUND - SwimPath.HAIR * 1.1;
            double up = halfHeight + SwimPath.Body.LID - SwimPath.HAIR * 1.1;
            double mx = x - cornerX;
            double my = at - cornerY;
            double mz = z - cornerZ;
            if (!space.isWater(mx, my, mz, side, down, up)) return false;
            side -= halfWidth * 0.6;
            down -= halfHeight * 0.6;
            up -= halfHeight * 0.6;
            double dx = headX * halfLength;
            double dz = headZ * halfLength;
            return space.isWater(mx + dx, my, mz + dz, side, down, up) && space.isWater(mx - dx, my, mz - dz, side, down, up);
        }

        /** From its middle to its skin, towards something that is d away. */
        private double reach(double dx, double dz, double d) {
            if (d < 1.0E-6) return halfWidth;
            double along = (dx * headX + dz * headZ) / d * halfLength;
            double across = (dx * headZ - dz * headX) / d * halfWidth;
            return Math.sqrt(along * along + across * across);
        }

        private void want(double value) {
            wanted = Math.max(low - y, Math.min(high - y, value));
        }
    }

    private Shoal() {
    }

    /** Works out how far every one of them wants to be above or below its way. */
    public static void makeWay(List<? extends Fish> all) {
        int n = all.size();
        for (Fish fish : all) fish.wanted = 0;
        if (n > MANY) return;
        // twice: what one of them has no room for the other one does
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 1; i < n; i++) {
                Fish a = all.get(i);
                for (int j = 0; j < i; j++) {
                    Fish b = all.get(j);
                    double dx = b.x - a.x;
                    double dz = b.z - a.z;
                    // nothing swims faster than a tenth of a block per tick
                    double most = a.halfLength + b.halfLength + APART + 0.1 * AHEAD;
                    if (dx * dx + dz * dz >= most * most) continue;
                    double needed = a.halfHeight + b.halfHeight;
                    double gap = a.y + a.wanted - b.y - b.wanted;
                    // who is above at the moment stays above
                    double side = a.y + a.aside >= b.y + b.aside ? 1 : -1;
                    if (gap * side >= needed) continue;
                    // how near they come if both swim straight on, and when
                    double vx = b.goX - a.goX;
                    double vz = b.goZ - a.goZ;
                    double when = Math.max(0, Math.min(AHEAD, -(dx * vx + dz * vz) / (vx * vx + vz * vz + 1.0E-9)));
                    dx += vx * when;
                    dz += vz * when;
                    double d = Math.sqrt(dx * dx + dz * dz);
                    double near = Math.min(1, (a.reach(dx, dz, d) + b.reach(dx, dz, d) + APART - d) / APART);
                    if (near <= 0) continue;
                    double push = (needed * side - gap) / 2 * near * Math.min(1, 2 * (1 - when / AHEAD));
                    a.want(a.wanted + push);
                    b.want(b.wanted - push);
                }
            }
        }
    }
}
