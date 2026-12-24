import net.kasax.raft.content.decor.client.aquarium.SwimPath;
import net.kasax.raft.content.decor.client.aquarium.TankSpace;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Do the animals of an aquarium stay in the water? Builds random tanks (1 to 200 blocks, boxes and all kinds of heaps, with
 * and without decorations), lets animals of all sizes find their way through them as the game does, follows every one of
 * them for a whole round and looks where the skin of its body is, tick by tick: never outside of the tank, never in the
 * sand, never in a decoration, and it never jumps. Works out on its own what is inside and what is not.
 *
 * <pre>
 * java -cp build/classes/java/main:$(find ~/.gradle -name 'fastutil-8*.jar' | head -1) \
 *     tools/bctest/AquariumSwimCheck.java [seconds] [seed]          (exit code 1 if there is something)
 * </pre>
 */
public class AquariumSwimCheck {
    private static final double PIXEL = 1 / 16.0;
    private static final double SAND = 3.5 * PIXEL;
    /** So deep it may go into the corner of a box around a decoration. */
    private static final double SCRATCH = 0.5 * PIXEL;
    /** Length, height and width in blocks, about as their renderers draw them, and how lively they are. */
    private static final double[][] ANIMALS = {
            {0.95, 0.40, 0.20, 1.0},    // cod
            {1.35, 0.50, 0.25, 1.1},    // salmon
            {0.55, 0.55, 0.55, 0.6},    // pufferfish
            {0.55, 0.35, 0.15, 1.0},    // small tropical fish
            {0.60, 0.65, 0.15, 1.0},    // high tropical fish
            {1.30, 0.60, 0.95, 0.75},   // axolotl
            {0.45, 0.20, 0.20, 0.8},    // tadpole
            {1.00, 1.00, 0.06, 0.8},    // the picture of an item
            {3.00, 2.00, 1.50, 1.0}};   // something big of another mod

    private record Cell(int x, int y, int z) {
        Cell plus(int dx, int dy, int dz) {
            return new Cell(x + dx, y + dy, z + dz);
        }
    }

    private record Thing(double x, double z, double half, int floor, double top) {
    }

    private double nearestGlass = 9;
    private double nearestSand = 9;
    private double deepest;
    private int outside;
    private int inSand;
    private int inThings;
    private int jumps;

    public static void main(String[] args) {
        long until = System.nanoTime() + (args.length > 0 ? Integer.parseInt(args[0]) : 30) * 1_000_000_000L;
        Random random = new Random(args.length > 1 ? Long.parseLong(args[1]) : 1);
        AquariumSwimCheck check = new AquariumSwimCheck();
        int rounds = 0;
        int smaller = 0;
        double slowest = 0;
        while (System.nanoTime() < until) {
            Set<Cell> tank = tank(random);
            TankSpace space = new TankSpace();
            for (Cell c : tank) space.add(c.x, c.y, c.z);
            List<Thing> things = decorate(random, tank, space);
            List<Cell> cells = new ArrayList<>(tank);
            for (int i = 0; i < Math.min(12, 3 * cells.size()); i++) {
                Cell home = cells.get(random.nextInt(cells.size()));
                double[] animal = ANIMALS[random.nextInt(ANIMALS.length)];
                double factor = factor(tank, animal);
                SwimPath.Body body = new SwimPath.Body(animal[0] * factor / 2, animal[2] * factor / 2, animal[1] * factor / 2);
                double speed = (0.013 + 0.027 * animal[0] * factor) * animal[3];
                long start = System.nanoTime();
                SwimPath path = SwimPath.make(space, home.x, home.y, home.z, random.nextLong(), random.nextInt(3), body, speed);
                slowest = Math.max(slowest, (System.nanoTime() - start) / 1.0E6);
                rounds++;
                if (path.shrink < 0.99) smaller++;
                check.follow(tank, things, path, body);
            }
        }
        System.out.printf(Locale.ROOT, "%d rounds: outside %d, in the sand %d, in decorations %d, jumps %d; %d had to be smaller, the slowest took %.0f ms%n",
                rounds, check.outside, check.inSand, check.inThings, check.jumps, smaller, slowest);
        System.out.printf(Locale.ROOT, "nearest to the side of the tank %.2f pixels, to the sand %.2f, deepest in a decoration %.2f%n",
                check.nearestGlass * 16, check.nearestSand * 16, check.deepest * 16);
        if (check.outside + check.inSand + check.inThings + check.jumps > 0) System.exit(1);
    }

    /** How much smaller than in the sea it is in this tank; as in Swimmer.swimIn. */
    private static double factor(Set<Cell> tank, double[] animal) {
        boolean low = tank.stream().noneMatch(c -> tank.contains(c.plus(0, 1, 0)));
        int width = width(tank);
        double wanted = (width >= 3 ? 9 : width == 2 ? 7.4 : tank.size() == 1 ? 5.6 : 6.3) * PIXEL;
        wanted *= Math.clamp(Math.pow(animal[0] / (14.5 * PIXEL), 0.65), 0.6, 1.5);
        return Math.min(wanted / animal[0], Math.min((low ? 4.2 : 6) * PIXEL / animal[1], 6.5 * PIXEL / animal[2]));
    }

    /** Follows it for one round; the body is an egg, looked at in 72 places. */
    private void follow(Set<Cell> tank, List<Thing> things, SwimPath path, SwimPath.Body body) {
        double[] at = new double[6];
        double[] next = new double[6];
        boolean wasOutside = false;
        boolean wasInSand = false;
        boolean wasInThing = false;
        for (double t = 0; t < path.duration; t++) {
            path.at(t, at);
            path.at(t + 1, next);
            if (Math.sqrt(square(next[0] - at[0]) + square(next[1] - at[1]) + square(next[2] - at[2])) > 0.14) jumps++;
            double pace = Math.sqrt(square(at[3]) + square(at[4]) + square(at[5]));
            if (pace < 1.0E-9) continue;
            double fx = at[3] / pace;
            double fy = at[4] / pace;
            double fz = at[5] / pace;
            double flat = Math.max(1.0E-9, Math.sqrt(fx * fx + fz * fz));
            double sx = fz / flat;
            double sz = -fx / flat;
            for (int i = -4; i <= 4; i++) {
                double along = i / 4.0 * body.halfLength() * path.shrink;
                double round = Math.sqrt(1 - square(i / 4.0)) * path.shrink;
                for (int j = 0; j < 8; j++) {
                    double across = Math.cos(j * Math.PI / 4) * round * body.halfWidth();
                    double up = Math.sin(j * Math.PI / 4) * round * body.halfHeight();
                    double x = at[0] + fx * along + sx * across + fy * sz * up;
                    double y = at[1] + fy * along + (fz * sx - fx * sz) * up;
                    double z = at[2] + fz * along + sz * across - fy * sx * up;
                    double glass = toTheSide(tank, x, y, z);
                    nearestGlass = Math.min(nearestGlass, glass);
                    wasOutside |= glass < 0;
                    Cell in = new Cell((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
                    if (!tank.contains(in.plus(0, -1, 0))) {
                        double sand = y - in.y - SAND;
                        nearestSand = Math.min(nearestSand, sand);
                        wasInSand |= sand < 0;
                    }
                    for (Thing thing : things) {
                        double deep = Math.min(thing.half - Math.abs(x - thing.x), thing.half - Math.abs(z - thing.z));
                        if (y > thing.floor) deep = Math.min(deep, thing.floor + thing.top - y);
                        else deep = 0;
                        deepest = Math.max(deepest, deep);
                        wasInThing |= deep > SCRATCH;
                    }
                }
            }
        }
        if (wasOutside) outside++;
        if (wasInSand) inSand++;
        if (wasInThing) inThings++;
    }

    private static double square(double v) {
        return v * v;
    }

    /** How far it is to the nearest side or the lid of the tank; negative: this is outside. */
    private static double toTheSide(Set<Cell> tank, double x, double y, double z) {
        Cell in = new Cell((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (!tank.contains(in)) return -1;
        double room = 1;
        if (!tank.contains(in.plus(-1, 0, 0))) room = Math.min(room, x - in.x);
        if (!tank.contains(in.plus(1, 0, 0))) room = Math.min(room, in.x + 1 - x);
        if (!tank.contains(in.plus(0, 0, -1))) room = Math.min(room, z - in.z);
        if (!tank.contains(in.plus(0, 0, 1))) room = Math.min(room, in.z + 1 - z);
        if (!tank.contains(in.plus(0, 1, 0))) room = Math.min(room, in.y + 1 - y);
        return room;
    }

    // ------------------------------------------------------------------------------------------------- tanks
    private static Set<Cell> tank(Random random) {
        int[] most = {1, 2, 3, 4, 8, 25, 65, 200};
        int wanted = most[random.nextInt(most.length)];
        int wide = 1 + random.nextInt(Math.min(12, wanted));
        int high = 1 + random.nextInt(Math.min(6, wanted));
        int deep = 1 + random.nextInt(Math.min(12, wanted));
        Set<Cell> tank = new LinkedHashSet<>();
        if (random.nextInt(3) == 0) {
            for (int i = 0; i < wide * high * deep && i < 200; i++) tank.add(new Cell(i % wide, i / wide / deep, i / wide % deep));
            return tank;
        }
        List<Cell> cells = new ArrayList<>(List.of(new Cell(0, 0, 0)));
        tank.add(cells.getFirst());
        for (int i = 0; i < wanted * 60 && tank.size() < wanted; i++) {
            Cell from = cells.get(random.nextInt(cells.size()));
            int step = random.nextBoolean() ? 1 : -1;
            Cell next = switch (random.nextInt(3)) {
                case 0 -> from.plus(step, 0, 0);
                case 1 -> from.plus(0, step, 0);
                default -> from.plus(0, 0, step);
            };
            if (Math.abs(next.x) <= wide && Math.abs(next.y) <= high && Math.abs(next.z) <= deep && tank.add(next)) cells.add(next);
        }
        return tank;
    }

    /** At its widest place: 1, 2 or 3 blocks. */
    private static int width(Set<Cell> tank) {
        int widest = 1;
        for (Cell c : tank) {
            if (!tank.contains(c.plus(1, 0, 0)) || !tank.contains(c.plus(0, 0, 1)) || !tank.contains(c.plus(1, 0, 1))) continue;
            widest = 2;
            if (tank.contains(c.plus(2, 0, 0)) && tank.contains(c.plus(2, 0, 1)) && tank.contains(c.plus(0, 0, 2))
                    && tank.contains(c.plus(1, 0, 2)) && tank.contains(c.plus(2, 0, 2))) return 3;
        }
        return widest;
    }

    /** Up to three things on the sand of every block, about where AquariumScene puts them; in every fourth tank none. */
    private static List<Thing> decorate(Random random, Set<Cell> tank, TankSpace space) {
        double[][] places = {{4.4, 4.45}, {11.6, 4.45}, {8, 11.55}};
        List<Thing> things = new ArrayList<>();
        int full = random.nextInt(4);
        for (Cell c : tank) {
            if (tank.contains(c.plus(0, -1, 0))) continue;
            double highest = tank.contains(c.plus(0, 1, 0)) ? 8 : 5.5;
            boolean turned = random.nextBoolean();
            for (double[] place : places) {
                if (random.nextInt(3) >= full) continue;
                double x = c.x + ((turned ? 16 - place[0] : place[0]) + (random.nextDouble() - 0.5) * 0.4) * PIXEL;
                double z = c.z + ((turned ? 16 - place[1] : place[1]) + (random.nextDouble() - 0.5) * 0.4) * PIXEL;
                double half = Math.ceil(2 + 1.35 * random.nextDouble()) * PIXEL;
                double top = Math.ceil(3.5 + highest * (0.3 + 0.7 * random.nextDouble())) * PIXEL;
                space.put(c.x, c.y, c.z, x, z, half, top);
                things.add(new Thing(x, z, half, c.y, top));
            }
        }
        return things;
    }
}
