package net.kasax.raft.content.decor.client.aquarium;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * The way one animal swims: a closed, smooth loop through the water of its tank, worked out once from a seed and then
 * only looked up by the time, so that every player sees the same. The animal never leaves the water: its middle keeps so
 * much distance to everything that its nose and its tail stay inside as well, all along the loop (this is checked for
 * every point; if a loop does not pass, another one is made). Lengths are blocks, times are ticks.
 */
public final class SwimPath {
    /** How much room an animal takes: half its length, half its width and half its height. */
    public record Body(double halfLength, double halfWidth, double halfHeight) {
        /** Glass, and a finger of water before it. */
        static final double GLASS = 0.9 / 16;
        /** The lid, and a finger of water below it. */
        static final double LID = 1.5 / 16;

        /** From its middle down to the bottom of the block. */
        double down() {
            return halfHeight + TankSpace.GROUND;
        }

        /** From its middle up to the top of the block. */
        double up() {
            return halfHeight + LID;
        }

        Body smaller() {
            return new Body(halfLength * 0.8, halfWidth * 0.8, halfHeight * 0.8);
        }
    }

    /** The finished loop may come so much nearer to the glass than planned. */
    static final double HAIR = 0.4 / 16;
    private static final double STEP = 0.07;
    private static final int TRIES = 24;
    private static final double ANY = 1000;
    private static final double SHORTEST = 1.4;

    private final float[] x;
    private final float[] y;
    private final float[] z;
    /** Ticks for one round, and its length. */
    public final double duration;
    public final double length;
    /** How much smaller than asked for the animal has to be to fit (1 = as asked). */
    public final double shrink;

    private SwimPath(float[] x, float[] y, float[] z, double duration, double length, double shrink) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.duration = duration;
        this.length = length;
        this.shrink = shrink;
    }

    /** Where the animal is: place and direction (length = blocks per tick) go into {@code out}, 0 to 2 and 3 to 5. */
    public void at(double time, double[] out) {
        int n = x.length;
        double at = time / duration;
        at = (at - Math.floor(at)) * n;
        int i = (int) at;
        double f = at - i;
        if (i >= n) i = 0;
        int before = i == 0 ? n - 1 : i - 1;
        int next = i + 1 == n ? 0 : i + 1;
        int after = next + 1 == n ? 0 : next + 1;
        out[0] = x[i] + (x[next] - x[i]) * f;
        out[1] = y[i] + (y[next] - y[i]) * f;
        out[2] = z[i] + (z[next] - z[i]) * f;
        double per = n / duration / 2;
        out[3] = ((x[next] - x[before]) * (1 - f) + (x[after] - x[i]) * f) * per;
        out[4] = ((y[next] - y[before]) * (1 - f) + (y[after] - y[i]) * f) * per;
        out[5] = ((z[next] - z[before]) * (1 - f) + (z[after] - z[i]) * f) * per;
    }

    // ------------------------------------------------------------------------------------------------- making one
    /**
     * @param cx,cy,cz the block of the tank the animal belongs to
     * @param block    a random number that belongs to this block
     * @param layer    0 to 2: which of the (up to) three animals of this block it is
     * @param speed    blocks per tick on a straight line
     */
    public static SwimPath make(TankSpace space, int cx, int cy, int cz, long block, int layer, Body body, double speed) {
        long seed = block * 31 + layer * 7919L;
        double shrink = 1;
        while (true) {
            SwimPath path = space.isTower(cx, cy, cz) ? tower(space, cx, cy, cz, block, layer, body, speed, shrink)
                    : loop(space, cx, cy, cz, seed, layer, body, speed, shrink);
            if (path != null) return path;
            if (shrink < 0.3) return still(cx, cy, cz, body, shrink);
            body = body.smaller();
            shrink *= 0.8;
        }
    }

    /** For what fits nowhere (it cannot happen with the sizes used): stay in the middle of the block. */
    private static SwimPath still(int cx, int cy, int cz, Body body, double shrink) {
        float[] px = new float[4];
        float[] py = new float[4];
        float[] pz = new float[4];
        for (int i = 0; i < 4; i++) {
            px[i] = (float) (cx + 0.5 + 0.001 * Math.cos(i * Math.PI / 2));
            py[i] = (float) (cy + (body.down() + 1 - body.up()) / 2);
            pz[i] = (float) (cz + 0.5 + 0.001 * Math.sin(i * Math.PI / 2));
        }
        return new SwimPath(px, py, pz, 200, 0.001, shrink);
    }

    /** One block wide: round and round, and in a high one slowly up and down again. */
    private static SwimPath tower(TankSpace space, int cx, int cy, int cz, long block, int layer, Body body, double speed, double shrink) {
        Random random = new Random(block * 31 + layer * 7919L);
        int bottom = cy;
        int top = cy;
        while (space.has(cx, bottom - 1, cz)) bottom--;
        while (space.has(cx, top + 1, cz)) top++;
        double low = bottom + Math.max(body.down(), space.top(cx, bottom, cz) + body.halfHeight + 0.3 / 16);
        double high = top + 1 - body.up();
        if (high < low) return null;
        // the nose reaches furthest out: middle to nose, seen along the circle
        double room = 0.5 - Body.GLASS;
        double radius = Math.sqrt(Math.max(0, room * room - body.halfLength * body.halfLength)) - body.halfWidth;
        radius = Math.min(radius, room - body.halfWidth - 0.02);
        if (radius < 0.09) return null;
        double span = high - low;
        double middle;
        double swing;
        int rounds;
        boolean clockwise;
        double start;
        double time;
        if (top == bottom) {
            // three layers above each other; one behind the other at the same pace, so they never meet
            Random tank = new Random(block);
            middle = low + span * (layer + 0.5) / 3;
            swing = span / 6 * (0.6 + 0.4 * random.nextDouble());
            rounds = 3;
            clockwise = tank.nextBoolean();
            start = (tank.nextDouble() + layer / 3.0) * Math.PI * 2;
            time = rounds * (92 + 24 * tank.nextDouble());
        } else {
            middle = (low + high) / 2;
            swing = span / 2 * (0.86 + 0.14 * random.nextDouble());
            rounds = Math.max(3, (int) Math.ceil(swing / (0.42 * radius)));
            clockwise = random.nextBoolean();
            start = random.nextDouble() * Math.PI * 2;
            time = 0;
        }
        double wide = 0.8 + 0.2 * random.nextDouble();
        double narrow = 0.72 + 0.28 * random.nextDouble();
        double turn = random.nextDouble() * Math.PI;
        double wave = random.nextDouble() * Math.PI * 2;
        int n = rounds * 48;
        double[][] p = new double[n][3];
        for (int i = 0; i < n; i++) {
            double round = Math.PI * 2 * i / n;
            double a = round * rounds * (clockwise ? 1 : -1) + start - turn;
            double breathe = 0.93 + 0.07 * Math.sin(round * (rounds == 3 ? 2 : 5) + wave);
            double u = Math.cos(a) * radius * wide * breathe;
            double v = Math.sin(a) * radius * narrow * breathe;
            p[i][0] = cx + 0.5 + u * Math.cos(turn) - v * Math.sin(turn);
            p[i][2] = cz + 0.5 + u * Math.sin(turn) + v * Math.cos(turn);
            p[i][1] = middle + swing * Math.sin(round + wave * 3);
        }
        return finish(space, p, body, speed, random, shrink, time);
    }

    /** Everything else: a tour of some places in the tank. Several are tried, the one with the roundest turns is taken. */
    private static SwimPath loop(TankSpace space, int cx, int cy, int cz, long seed, int layer, Body body, double speed, double shrink) {
        int[][] cells = around(space, cx, cy, cz, 300);
        SwimPath best = null;
        double calmest = Double.MAX_VALUE;
        // every animal likes another height, so that they are not all in one place
        double lowest = space.bottom() + body.down();
        double range = Math.max(0, space.bottom() + space.floors() - body.up() - lowest);
        boolean flat = space.floors() == 1;
        double level = lowest + range * (flat ? (layer + 0.5) / 3 : new Random(seed * 17 + 5).nextDouble());
        double about = flat ? 0.2 : 0.8;
        // near the glass an animal has to turn before it gets there: with more distance if it does not work out
        double[] distance = {0.6, 0.85, 1.1};
        for (int attempt = 0; attempt < TRIES; attempt++) {
            double side = Math.max(body.halfLength * distance[attempt % distance.length], body.halfWidth) + Body.GLASS;
            side = Math.min(0.46, side);
            Random random = new Random(seed * 31 + attempt);
            // if it does not work out that way it may swim at any height
            double[][] p = tour(space, cells, random, side, body, level, attempt < TRIES / 3 ? about : ANY);
            if (p == null) continue;
            SwimPath path = finish(space, p, body, speed, random, shrink, 0);
            // nor may it stay in one place
            if (path == null || path.length < SHORTEST) continue;
            double turning = path.sharpestTurn();
            if (turning < calmest) {
                calmest = turning;
                best = path;
            }
            if (calmest < 8 + attempt * 0.5) break;
        }
        return calmest < 40 || shrink < 0.5 ? best : null;
    }

    /** The blocks of the tank in steps from one of them. */
    private static int[][] around(TankSpace space, int cx, int cy, int cz, int max) {
        List<int[]> found = new ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        found.add(new int[]{cx, cy, cz});
        seen.add(TankSpace.key(cx, cy, cz));
        for (int i = 0; i < found.size() && found.size() < max; i++) {
            int[] c = found.get(i);
            for (int d = 0; d < 6; d++) {
                int[] next = beside(c, d);
                if (space.has(next[0], next[1], next[2]) && seen.add(TankSpace.key(next[0], next[1], next[2]))) found.add(next);
            }
        }
        return found.toArray(new int[0][]);
    }

    private static int[] beside(int[] c, int d) {
        int step = (d & 1) == 0 ? 1 : -1;
        return switch (d >> 1) {
            case 0 -> new int[]{c[0] + step, c[1], c[2]};
            case 1 -> new int[]{c[0], c[1], c[2] + step};
            default -> new int[]{c[0], c[1] + step, c[2]};
        };
    }

    /**
     * @param level the height it likes best
     * @param about how far it goes up and down there most of the time
     */
    private static double[][] tour(TankSpace space, int[][] cells, Random random, double side, Body body, double level, double about) {
        int stops = Math.clamp(3 + cells.length, 5, 11);
        List<double[]> way = new ArrayList<>();
        // from its own block, or the next one that is not full of decorations
        double[] first = null;
        for (int i = 0; i < cells.length && first == null; i++) first = place(space, cells[i], random, side, body, level, about);
        if (first == null) return null;
        double[] at = first;
        double dx = 0;
        double dz = 0;
        for (int stop = 1; stop <= stops; stop++) {
            double[] next = null;
            double bestScore = -Double.MAX_VALUE;
            for (int i = 0; i < (stop == stops ? 1 : 16); i++) {
                double[] to = stop == stops ? first : place(space, cells[random.nextInt(cells.length)], random, side, body, level, about);
                if (to == null) continue;
                double ex = to[0] - at[0];
                double ez = to[2] - at[2];
                double far = Math.sqrt(ex * ex + ez * ez);
                double score = random.nextDouble() * 0.7 - Math.abs(Math.min(far, 6) - 2.2) * 0.35;
                if (about < ANY) score -= Math.min(2, Math.abs(to[1] - level)) * 0.5;
                double steep = Math.abs(to[1] - at[1]) / Math.max(far, 0.05);
                if (steep > 0.35) score -= Math.min((steep - 0.35) * 2, 2.5);
                if (dx != 0 || dz != 0) score -= angle(dx, dz, ex, ez) * 0.75;
                if (!clear(space, at, to, side, body)) score -= 0.8;
                // towards the end already look at the way back to the start
                if (stop == stops - 1) score -= angle(ex, ez, first[0] - to[0], first[2] - to[2]) * 0.6;
                if (score > bestScore) {
                    bestScore = score;
                    next = to;
                }
            }
            if (next == null) return null;
            List<double[]> route = route(space, at, next, side, body);
            if (route == null) return null;
            double[] from = way.isEmpty() ? null : way.getLast();
            for (double[] to : route) {
                climb(way, at, to, from, side, random);
                from = at;
                way.add(at);
                at = to;
            }
            double[] last = way.getLast();
            dx = at[0] - last[0];
            dz = at[2] - last[2];
        }
        double[][] p = resample(way);
        if (p.length < 8) return null;
        widen(space, p, side, body);
        smooth(space, p, side, body, 14);
        p = resample(Arrays.asList(p));
        smooth(space, p, side, body, 8);
        return p;
    }

    /** A steep way (up a shaft) is swum in circles. */
    private static void climb(List<double[]> way, double[] a, double[] b, double[] before, double side, Random random) {
        double dx = b[0] - a[0];
        double dy = b[1] - a[1];
        double dz = b[2] - a[2];
        double far = Math.sqrt(dx * dx + dz * dz);
        double radius = 0.48 - side;
        if (radius < 0.08 || Math.abs(dy) < 0.25 || Math.abs(dy) < far * 0.75) return;
        // only where the whole circle has room: around the axis of a block
        double mx = Math.floor(a[0]) + 0.5;
        double mz = Math.floor(a[2]) + 0.5;
        if (Math.floor(b[0]) != Math.floor(a[0]) || Math.floor(b[2]) != Math.floor(a[2])) return;
        int rounds = Math.max(1, (int) Math.ceil(Math.abs(dy) / (Math.PI * 2 * radius * 0.42)));
        double start = Math.atan2(a[2] - mz, a[0] - mx);
        double turn = random.nextBoolean() ? 1 : -1;
        if (before != null) {
            // go on turning the way one comes in
            double cross = (a[0] - before[0]) * (a[2] - mz) - (a[2] - before[2]) * (a[0] - mx);
            if (Math.abs(cross) > 1.0E-3) turn = cross < 0 ? 1 : -1;
        }
        int n = rounds * 14;
        way.add(a);
        for (int i = 1; i < n; i++) {
            double t = (double) i / n;
            double angle = start + turn * Math.PI * 2 * rounds * t;
            way.add(new double[]{mx + Math.cos(angle) * radius, a[1] + dy * t, mz + Math.sin(angle) * radius});
        }
    }

    private static double angle(double ax, double az, double bx, double bz) {
        double a = Math.sqrt(ax * ax + az * az);
        double b = Math.sqrt(bx * bx + bz * bz);
        if (a < 1.0E-6 || b < 1.0E-6) return Math.PI / 2;
        return Math.acos(Math.clamp((ax * bx + az * bz) / a / b, -1, 1));
    }

    /** Some place in a block where the middle of the animal may be, most of the time about as high as it likes to be. */
    private static double[] place(TankSpace space, int[] cell, Random random, double side, Body body, double level, double about) {
        double low = space.lowest(cell[0], cell[1], cell[2], body.down());
        double high = space.highest(cell[0], cell[1], cell[2], body.up());
        if (high < low) return null;
        double y = about == ANY || random.nextInt(5) == 0 ? low + (high - low) * random.nextDouble()
                : Math.clamp(level + (random.nextDouble() - 0.5) * about, low, high);
        for (int i = 0; i < 6; i++) {
            double x = cell[0] + random.nextDouble();
            double z = cell[2] + random.nextDouble();
            if (space.holds(x, y, z, side, body.down(), body.up())) return new double[]{x, y, z};
        }
        double[] middle = middle(space, cell, y, body);
        return space.holds(middle[0], middle[1], middle[2], side, body.down(), body.up()) ? middle : null;
    }

    /** The middle of a block of the tank, as near to this height as possible. */
    private static double[] middle(TankSpace space, int[] cell, double y, Body body) {
        return new double[]{cell[0] + 0.5, Math.max(low(space, cell, body), Math.min(high(space, cell, body), y)), cell[2] + 0.5};
    }

    /** The lowest place in a block of the tank: above everything that stands in it. */
    private static double low(TankSpace space, int[] cell, Body body) {
        if (space.has(cell[0], cell[1] - 1, cell[2])) return cell[1];
        return cell[1] + 0.005 + Math.max(body.down(), space.top(cell[0], cell[1], cell[2]) + body.halfHeight);
    }

    private static double high(TankSpace space, int[] cell, Body body) {
        return cell[1] + 0.995 - (space.has(cell[0], cell[1] + 1, cell[2]) ? 0 : body.up());
    }

    /** The same place, but as high as needed to be above everything that stands on the sand there (or just below the lid). */
    private static double[] above(TankSpace space, double[] p, Body body) {
        int x = (int) Math.floor(p[0]);
        int y = (int) Math.floor(p[1] - body.halfHeight);
        int z = (int) Math.floor(p[2]);
        double top = space.highest();
        if (top == 0 || space.has(x, y - 1, z) || !space.has(x, y, z)) return p;
        double over = y + top + body.halfHeight + 0.005;
        if (!space.has(x, y + 1, z)) over = Math.min(over, y + 1 - 0.005 - body.up());
        return p[1] >= over ? p : new double[]{p[0], over, p[2]};
    }

    private static boolean clear(TankSpace space, double[] a, double[] b, double side, Body body) {
        double dx = b[0] - a[0];
        double dy = b[1] - a[1];
        double dz = b[2] - a[2];
        int n = Math.max(1, (int) Math.ceil(Math.sqrt(dx * dx + dy * dy + dz * dz) / 0.08));
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n;
            if (!space.holds(a[0] + dx * t, a[1] + dy * t, a[2] + dz * t, side, body.down(), body.up())) return false;
        }
        return true;
    }

    /** The places to pass from a to b (b included, a not): straight on if there is only water, else around the corners. */
    private static List<double[]> route(TankSpace space, double[] a, double[] b, double side, Body body) {
        if (clear(space, a, b, side, body)) return List.of(b);
        int[] start = {(int) Math.floor(a[0]), (int) Math.floor(a[1]), (int) Math.floor(a[2])};
        int[] goal = {(int) Math.floor(b[0]), (int) Math.floor(b[1]), (int) Math.floor(b[2])};
        List<int[]> open = new ArrayList<>();
        List<Integer> from = new ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        open.add(goal);
        from.add(-1);
        seen.add(TankSpace.key(goal[0], goal[1], goal[2]));
        int end = -1;
        for (int i = 0; i < open.size() && end < 0 && open.size() < 20000; i++) {
            int[] c = open.get(i);
            if (Arrays.equals(c, start)) end = i;
            for (int d = 0; d < 6 && end < 0; d++) {
                int[] next = beside(c, d);
                if (space.has(next[0], next[1], next[2]) && seen.add(TankSpace.key(next[0], next[1], next[2]))) {
                    open.add(next);
                    from.add(i);
                }
            }
        }
        if (end < 0) return null;
        // up from between the decorations, over them from block to block, and down again
        List<double[]> middles = new ArrayList<>();
        middles.add(above(space, a, body));
        int[] cell = open.get(end);
        middles.add(middle(space, cell, a[1], body));
        double y = middles.getLast()[1];
        for (int i = from.get(end); i >= 0; i = from.get(i)) {
            int[] next = open.get(i);
            if (next[1] == cell[1]) {
                // at a height that both blocks have
                double low = Math.max(low(space, cell, body), low(space, next, body));
                double high = Math.min(high(space, cell, body), high(space, next, body));
                if (low > high) return null;
                y = Math.clamp(y, low, high);
                middles.add(new double[]{cell[0] + 0.5, y, cell[2] + 0.5});
            }
            double[] middle = middle(space, next, y, body);
            y = middle[1];
            middles.add(middle);
            cell = next;
        }
        middles.add(middle(space, cell, b[1], body));
        middles.add(above(space, b, body));
        middles.add(b);
        // leave out what can be cut short
        List<double[]> route = new ArrayList<>();
        double[] at = a;
        int i = 0;
        while (i < middles.size()) {
            int far = i;
            for (int j = middles.size() - 1; j > i; j--) {
                if (clear(space, at, middles.get(j), side, body)) {
                    far = j;
                    break;
                }
            }
            if (far == i && !clear(space, at, middles.get(i), side, body)) return null;
            at = middles.get(far);
            route.add(at);
            i = far + 1;
        }
        return route;
    }

    /** Points of the closed way at equal distances. */
    private static double[][] resample(List<double[]> way) {
        int n = way.size();
        double total = 0;
        for (int i = 0; i < n; i++) total += distance(way.get(i), way.get((i + 1) % n));
        int count = Math.max(8, (int) Math.round(total / STEP));
        double step = total / count;
        if (step < 1.0E-4) return new double[0][];
        double[][] out = new double[count][];
        int segment = 0;
        double passed = 0;
        double length = distance(way.get(0), way.get(1 % n));
        for (int i = 0; i < count; i++) {
            double at = i * step;
            while (passed + length < at && segment < n - 1) {
                passed += length;
                segment++;
                length = distance(way.get(segment), way.get((segment + 1) % n));
            }
            double t = length < 1.0E-9 ? 0 : Math.min(1, (at - passed) / length);
            double[] a = way.get(segment);
            double[] b = way.get((segment + 1) % n);
            out[i] = new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
        }
        return out;
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        double dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Moves the way outwards a little. Where it goes there and back again both sides move apart, which makes a round turn
     * of what would be one on the spot. Outwards is to the right if the loop runs counterclockwise (seen from above).
     */
    private static void widen(TankSpace space, double[][] p, double side, Body body) {
        int n = p.length;
        double area = 0;
        for (int i = 0; i < n; i++) {
            double[] a = p[i];
            double[] b = p[i + 1 == n ? 0 : i + 1];
            area += a[0] * b[2] - b[0] * a[2];
        }
        double out = area < 0 ? 1 : -1;
        double[][] moved = new double[n][];
        for (int i = 0; i < n; i++) {
            double[] a = p[(i + n - 2) % n];
            double[] b = p[(i + 2) % n];
            double dx = b[0] - a[0];
            double dz = b[2] - a[2];
            double d = Math.sqrt(dx * dx + dz * dz);
            moved[i] = p[i];
            if (d < 1.0E-6) continue;
            for (double by = 0.2; by > 0.03; by -= 0.04) {
                double x = p[i][0] - dz / d * by * out;
                double z = p[i][2] + dx / d * by * out;
                if (space.holds(x, p[i][1], z, side, body.down(), body.up())) {
                    moved[i] = new double[]{x, p[i][1], z};
                    break;
                }
            }
        }
        System.arraycopy(moved, 0, p, 0, n);
    }

    /** Rounds the corners; a point that would leave the water stays where it is. */
    private static void smooth(TankSpace space, double[][] p, double side, Body body, int rounds) {
        int n = p.length;
        for (int round = 0; round < rounds; round++) {
            for (int i = 0; i < n; i++) {
                double[] a = p[i == 0 ? n - 1 : i - 1];
                double[] b = p[i + 1 == n ? 0 : i + 1];
                double[] c = p[i];
                double x = c[0] * 0.4 + (a[0] + b[0]) * 0.3;
                double y = c[1] * 0.4 + (a[1] + b[1]) * 0.3;
                double z = c[2] * 0.4 + (a[2] + b[2]) * 0.3;
                if (space.holds(x, y, z, side, body.down(), body.up())) p[i] = new double[]{x, y, z};
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- checking and timing
    /**
     * Checks the loop and gives it its times: slower in turns, now and then a little faster or lazier.
     *
     * @param wanted the ticks a round takes (then it is swum more evenly), or 0: as the speed has it
     */
    private static SwimPath finish(TankSpace space, double[][] p, Body body, double speed, Random random, double shrink,
                                   double wanted) {
        int n = p.length;
        if (n < 8) return null;
        // nose and tail are thinner than the middle
        double nose = body.halfWidth * 0.35 + Body.GLASS * 0.8;
        double down = body.halfHeight * 0.5 + TankSpace.GROUND;
        double up = body.halfHeight * 0.5 + Body.LID;
        double[] step = new double[n];
        double[] turn = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            double[] a = p[i == 0 ? n - 1 : i - 1];
            double[] c = p[i];
            double[] b = p[i + 1 == n ? 0 : i + 1];
            double dx = b[0] - a[0];
            double dy = b[1] - a[1];
            double dz = b[2] - a[2];
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < 1.0E-7) return null;
            double reach = body.halfLength / d;
            if (!space.holds(c[0], c[1], c[2], body.halfWidth + Body.GLASS * 0.8, body.down(), body.up())
                    || !space.holds(c[0] + dx * reach, c[1] + dy * reach, c[2] + dz * reach, nose, down, up)
                    || !space.holds(c[0] - dx * reach, c[1] - dy * reach, c[2] - dz * reach, nose, down, up)) {
                return null;
            }
            step[i] = distance(c, b);
            total += step[i];
            turn[i] = angle(c[0] - a[0], c[2] - a[2], b[0] - c[0], b[2] - c[2]) / Math.max(1.0E-6, step[i]);
        }
        int slow = 1 + random.nextInt(2);
        int fast = 3 + random.nextInt(3);
        double phase1 = random.nextDouble() * Math.PI * 2;
        double phase2 = random.nextDouble() * Math.PI * 2;
        double[] time = new double[n + 1];
        double[] way = new double[n + 1];
        for (int i = 0; i < n; i++) {
            double sharp = 0;
            for (int j = -4; j <= 4; j++) sharp += turn[(i + j + n) % n];
            double lazy = Math.clamp(1.15 - sharp / 9 * 0.075, 0.45, 1);
            double round = way[i] / total * Math.PI * 2;
            double moods = 0.28 * Math.sin(round * slow + phase1) + 0.14 * Math.sin(round * fast + phase2);
            lazy *= 1 + (wanted > 0 ? moods * 0.4 : moods);
            time[i + 1] = time[i] + step[i] / (speed * lazy);
            way[i + 1] = way[i] + step[i];
        }
        if (wanted > 0) {
            double scale = wanted / time[n];
            for (int i = 1; i <= n; i++) time[i] *= scale;
        }
        // points at equal times
        int count = Math.max(16, (int) Math.ceil(time[n] / 2));
        float[] x = new float[count];
        float[] y = new float[count];
        float[] z = new float[count];
        int i = 0;
        for (int k = 0; k < count; k++) {
            double t = time[n] * k / count;
            while (i < n - 1 && time[i + 1] < t) i++;
            double f = Math.clamp((t - time[i]) / (time[i + 1] - time[i]), 0, 1);
            double[] a = p[i];
            double[] b = p[i + 1 == n ? 0 : i + 1];
            x[k] = (float) (a[0] + (b[0] - a[0]) * f);
            y[k] = (float) (a[1] + (b[1] - a[1]) * f);
            z[k] = (float) (a[2] + (b[2] - a[2]) * f);
        }
        SwimPath path = new SwimPath(x, y, z, time[n], total, shrink);
        return path.staysInside(space, body) ? path : null;
    }

    /** Looks at the finished loop once more, just as it will be swum: middle, nose and tail in the water all the time? */
    private boolean staysInside(TankSpace space, Body body) {
        double[] at = new double[6];
        for (double t = 0; t < duration; t++) {
            at(t, at);
            double reach = body.halfLength / Math.max(1.0E-9, Math.sqrt(at[3] * at[3] + at[4] * at[4] + at[5] * at[5]));
            for (int end = -1; end <= 1; end++) {
                double thick = end == 0 ? 1 : 0.4;
                if (!space.holds(at[0] + at[3] * reach * end, at[1] + at[4] * reach * end, at[2] + at[5] * reach * end,
                        body.halfWidth * thick + Body.GLASS - HAIR, body.halfHeight * thick + TankSpace.GROUND - HAIR,
                        body.halfHeight * thick + Body.LID - HAIR)) return false;
            }
        }
        return true;
    }

    /** Degrees per tick at the quickest place. */
    double sharpestTurn() {
        double[] a = new double[6];
        double[] b = new double[6];
        double most = 0;
        double step = 2;
        at(0, a);
        for (double t = step; t < duration + step; t += step) {
            at(t, b);
            most = Math.max(most, angle(a[3], a[5], b[3], b[5]) / step);
            double[] swap = a;
            a = b;
            b = swap;
        }
        return Math.toDegrees(most);
    }
}
