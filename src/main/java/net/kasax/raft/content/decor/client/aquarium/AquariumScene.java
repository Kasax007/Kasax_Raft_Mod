package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.kasax.raft.content.decor.aquarium.AquariumBlockEntity;
import net.kasax.raft.content.decor.aquarium.AquariumGroup;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * What is to be seen in one big tank: its animals, its decorations and some bubbles. All its blocks share one scene; it
 * is made when something in the tank changes and then only moved on once per frame. Every block draws what is in its own
 * part of the water. Used by the render thread only.
 */
final class AquariumScene {
    /** Animals and decorations are lit at least this much, as if the tank had a lamp in its lid. */
    static final int SHINE = 10;

    /** Blocks per tick. */
    private static final double BUBBLE_SPEED = 0.036;
    private static final RenderType BUBBLE = RenderTypes.entityCutout(Identifier.withDefaultNamespace("textures/particle/bubble.png"));
    private static final int NONE = -1;
    /** Three places on the sand of a block (pixels): two side by side, the third one before them, somewhere in between. */
    private static final double[][] THREE = {{4.4, 4.45}, {11.6, 4.45}, {8, 11.55}};
    /** So wide may things be there; then none of them is in another one or in the glass. */
    private static final double WIDEST = 6.7;

    /** Where bubbles rise: from {@code y} (world) as high as {@code height}. */
    private record Spout(double x, double y, double z, double height, long seed, @Nullable Decoration source) {
    }

    private final AquariumRenderer owner;
    private final LongArrayList tanks;
    private final ItemStack[] contents;
    private final Long2IntOpenHashMap cells = new Long2IntOpenHashMap();
    private final List<Swimmer> swimmers = new ArrayList<>();
    /** By block of the tank. */
    private final List<Decoration>[] decorations;
    private final List<Spout>[] spouts;
    private boolean names;
    /** Something could not be drawn: the next frame gets a new scene, in which its item is there instead. */
    private boolean failed;

    private int changes;
    private double time = Double.NaN;
    /** The animals that are on their way (a new one takes a moment). */
    private final List<Swimmer> swimming = new ArrayList<>();
    /** They by the block they are in at the moment: the first one per block, and the next one after each. */
    private final int[] first;
    private int[] next = {};
    private @Nullable Swimmer named;

    /** The scene of the tank this block belongs to, made anew if anything in it has changed; null if it is gone. */
    static @Nullable AquariumScene of(AquariumBlockEntity tank, AquariumRenderer owner) {
        Level level = tank.getLevel();
        if (tank.isRemoved()) {
            // broken or replaced, but the list of its chunk still has it until the chunk is drawn anew
            if (!(level.getBlockEntity(tank.getBlockPos()) instanceof AquariumBlockEntity now) || now.isRemoved()) return null;
            tank = now;
        }
        int changes = AquariumBlockEntity.changes(level);
        AquariumScene old = tank.scene instanceof AquariumScene scene && scene.owner == owner ? scene : null;
        if (old != null && old.changes == changes && !old.failed) return old;
        // some aquarium has changed, maybe this one
        LongArrayList tanks = AquariumGroup.sorted(level, tank.getBlockPos(), AquariumGroup.MAX_TANKS);
        if (tanks.isEmpty()) return null;
        List<AquariumBlockEntity> entities = AquariumGroup.blockEntities(level, tanks);
        if (old != null && !old.failed && old.shows(tanks, entities)) {
            old.changes = changes;
            return old;
        }
        AquariumScene scene = new AquariumScene(level, owner, tanks, entities, changes);
        for (AquariumBlockEntity entity : entities) entity.scene = scene;
        return scene;
    }

    private boolean shows(LongArrayList tanks, List<AquariumBlockEntity> entities) {
        if (!this.tanks.equals(tanks) || contents.length != entities.size() * AquariumBlockEntity.SLOTS) return false;
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = entities.get(i / AquariumBlockEntity.SLOTS).getItem(i % AquariumBlockEntity.SLOTS);
            if (!ItemStack.matches(contents[i], stack)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------- building
    @SuppressWarnings("unchecked")
    private AquariumScene(Level level, AquariumRenderer owner, LongArrayList tanks, List<AquariumBlockEntity> entities, int changes) {
        this.owner = owner;
        this.tanks = tanks;
        this.changes = changes;
        this.contents = new ItemStack[entities.size() * AquariumBlockEntity.SLOTS];
        this.decorations = new List[tanks.size()];
        this.spouts = new List[tanks.size()];
        this.first = new int[tanks.size()];
        BlockPos origin = BlockPos.of(tanks.getLong(0));
        TankSpace space = new TankSpace();
        cells.defaultReturnValue(NONE);
        for (int i = 0; i < tanks.size(); i++) {
            long pos = tanks.getLong(i);
            cells.put(pos, i);
            decorations[i] = new ArrayList<>(3);
            spouts[i] = new ArrayList<>(1);
            space.add(BlockPos.getX(pos) - origin.getX(), BlockPos.getY(pos) - origin.getY(), BlockPos.getZ(pos) - origin.getZ());
        }
        Long2ObjectOpenHashMap<Swimmer> before = new Long2ObjectOpenHashMap<>();
        Set<AquariumScene> old = new HashSet<>();
        for (AquariumBlockEntity entity : entities) {
            if (!(entity.scene instanceof AquariumScene scene) || scene.owner != owner || !old.add(scene)) continue;
            for (Swimmer swimmer : scene.swimmers) before.put(key(swimmer.tank, swimmer.slot), swimmer);
        }
        for (int i = 0; i < entities.size(); i++) {
            AquariumBlockEntity entity = entities.get(i);
            for (int slot = 0; slot < AquariumBlockEntity.SLOTS; slot++) {
                ItemStack stack = entity.getItem(slot);
                contents[i * AquariumBlockEntity.SLOTS + slot] = stack.copy();
                if (slot < AquariumBlockEntity.SLOTS_PER_KIND && !stack.isEmpty()) {
                    Swimmer same = before.get(key(entity.getBlockPos(), slot));
                    swimmers.add(same != null && same.isFor(entity.getBlockPos(), slot, stack) ? same : new Swimmer(entity.getBlockPos(), slot, stack));
                }
            }
        }
        long shape = tanks.hashCode() * 31L + origin.hashCode();
        boolean low = true;
        for (int i = 0; i < tanks.size(); i++) {
            BlockPos pos = BlockPos.of(tanks.getLong(i));
            low &= !has(pos.above());
            if (has(pos.below())) continue;
            // the lowest block of a column: here is sand
            shape = shape * 31 + decorate(level, pos, space, origin);
            spring(pos);
        }
        int width = width(space, tanks, origin);
        for (Swimmer swimmer : swimmers) {
            swimmer.swimIn(space, origin, shape, width, low);
            names |= swimmer.hasName();
        }
        next = new int[swimmers.size()];
    }

    private static long key(BlockPos tank, int slot) {
        return tank.asLong() * AquariumBlockEntity.SLOTS_PER_KIND + slot;
    }

    /** How many blocks wide the tank is at its widest place: 1, 2 or 3 (that is where big fish have room to turn). */
    private static int width(TankSpace space, LongArrayList tanks, BlockPos origin) {
        int widest = 1;
        for (int i = 0; i < tanks.size() && widest < 3; i++) {
            long pos = tanks.getLong(i);
            int x = BlockPos.getX(pos) - origin.getX();
            int y = BlockPos.getY(pos) - origin.getY();
            int z = BlockPos.getZ(pos) - origin.getZ();
            boolean two = space.has(x + 1, y, z) && space.has(x, y, z + 1) && space.has(x + 1, y, z + 1);
            if (!two) continue;
            widest = 2;
            if (space.has(x + 2, y, z) && space.has(x + 2, y, z + 1) && space.has(x, y, z + 2) && space.has(x + 1, y, z + 2)
                    && space.has(x + 2, y, z + 2)) widest = 3;
        }
        return widest;
    }

    private boolean has(BlockPos pos) {
        return cells.containsKey(pos.asLong());
    }

    /**
     * Puts what lies in the tanks of one column on the sand at its bottom. The first three things have fixed places, for
     * more of them there is a grid. Which way round it is differs from block to block, or a long tank would look like
     * wallpaper.
     *
     * @return a number that changes when something else is to be swum around
     */
    private long decorate(Level level, BlockPos floor, TankSpace space, BlockPos origin) {
        List<ItemStack> stacks = new ArrayList<>();
        List<Integer> order = new ArrayList<>();
        BlockPos.MutableBlockPos at = floor.mutable();
        int floors = 0;
        for (; has(at); at.move(Direction.UP), floors++) {
            if (!(level.getBlockEntity(at) instanceof AquariumBlockEntity tank)) continue;
            for (int i = 0; i < AquariumBlockEntity.SLOTS_PER_KIND; i++) {
                ItemStack stack = tank.getItem(AquariumBlockEntity.SLOTS_PER_KIND + i);
                if (stack.isEmpty()) continue;
                stacks.add(stack);
                order.add(floors * AquariumBlockEntity.SLOTS_PER_KIND + i);
            }
        }
        if (stacks.isEmpty()) return 0;
        int grid = stacks.size() <= 3 ? 0 : (int) Math.ceil(Math.sqrt(stacks.size()));
        int spots = grid == 0 ? 3 : grid * grid;
        double cell = 14.0 / Math.max(grid, 1);
        double size = Math.min(WIDEST, cell * 0.96);
        // a little out of line, but not further than there is room
        double jitter = grid == 0 ? 0.4 : Math.min(cell - size, 0.8);
        boolean[] taken = new boolean[spots];
        Random mirror = new Random(Mth.getSeed(floor));
        mirror.nextInt();
        boolean flipX = mirror.nextBoolean();
        boolean flipZ = mirror.nextBoolean();
        boolean swap = mirror.nextBoolean();
        double third = (mirror.nextDouble() - 0.5) * 4;
        long around = 0;
        for (int i = 0; i < stacks.size(); i++) {
            int spot = order.get(i) % spots;
            while (taken[spot]) spot = (spot + 1) % spots;
            taken[spot] = true;
            Random random = new Random(Mth.getSeed(floor) * 31 + order.get(i));
            random.nextInt();
            double px;
            double pz;
            if (grid == 0) {
                px = THREE[spot][0] + (spot == 2 ? third : 0);
                pz = THREE[spot][1];
            } else {
                int place = spread(spot, grid);
                px = 1 + cell * (place % grid + 0.5);
                pz = 1 + cell * (place / grid + 0.5);
            }
            if (flipX) px = 16 - px;
            if (flipZ) pz = 16 - pz;
            double x = floor.getX() + ((swap ? pz : px) + (random.nextDouble() - 0.5) * jitter) / 16;
            double z = floor.getZ() + ((swap ? px : pz) + (random.nextDouble() - 0.5) * jitter) / 16;
            Decoration decoration = new Decoration(stacks.get(i), owner::model, x, floor.getY(), z, size,
                    roomToGlass(floor, floors, x, z), floors, random.nextLong());
            for (int y = floor.getY(); y <= Math.min(decoration.top(), floor.getY() + floors - 1); y++) {
                decorations[cells.get(BlockPos.asLong(floor.getX(), y, floor.getZ()))].add(decoration);
            }
            if (!decoration.isSoft()) {
                // whole pixels: all players see the same way, also with slightly different models
                double half = Math.ceil(decoration.halfWidth * 16) / 16;
                double top = Math.ceil((Decoration.SAND + decoration.height) * 16) / 16;
                space.put(floor.getX() - origin.getX(), floor.getY() - origin.getY(), floor.getZ() - origin.getZ(),
                        x - origin.getX(), z - origin.getZ(), half, top);
                around = around * 31 + Double.hashCode(x + 3 * z) + Double.hashCode(half + 5 * top) + 1;
            }
            if (decoration.bubbles != Decoration.Bubbles.NONE) {
                double y = floor.getY() + Decoration.SAND + decoration.height * 0.6;
                spout(floor, new Spout(x, y, z, floor.getY() + floors - 1 / 16.0 - y, random.nextLong(), decoration));
            }
        }
        return around;
    }

    /** How far it is from a place on the sand to the nearest glass, at any height of this column. */
    private double roomToGlass(BlockPos floor, int floors, double x, double z) {
        double dx = x - floor.getX();
        double dz = z - floor.getZ();
        double room = 1;
        for (int i = 0; i < floors; i++) {
            BlockPos pos = floor.above(i);
            if (!has(pos.west())) room = Math.min(room, dx);
            if (!has(pos.east())) room = Math.min(room, 1 - dx);
            if (!has(pos.north())) room = Math.min(room, dz);
            if (!has(pos.south())) room = Math.min(room, 1 - dz);
        }
        return room - 0.7 / 16;
    }

    /** Goes through a grid so that the first few places are far from each other. */
    private static int spread(int index, int grid) {
        int count = grid * grid;
        int step = count / 2 + 1;
        while (gcd(step, count) != 1) step++;
        return index * step % count;
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    /** Now and then a few bubbles come out of the sand, not in every block. */
    private void spring(BlockPos floor) {
        Random random = new Random(Mth.getSeed(floor) + 11);
        random.nextInt();
        if (tanks.size() > 1 && random.nextInt(5) > 2) return;
        BlockPos top = floor;
        while (has(top.above())) top = top.above();
        spout(floor, new Spout(floor.getX() + 0.2 + random.nextDouble() * 0.6, floor.getY() + Decoration.SAND,
                floor.getZ() + 0.2 + random.nextDouble() * 0.6, top.getY() - floor.getY() + 1 - 1 / 16.0 - Decoration.SAND,
                random.nextLong(), null));
    }

    /** Every block of the column draws the bubbles that are in it at the moment. */
    private void spout(BlockPos floor, Spout spout) {
        for (BlockPos pos = floor; has(pos); pos = pos.above()) spouts[cell(pos)].add(spout);
    }

    // ------------------------------------------------------------------------------------------------- moving
    int cell(BlockPos pos) {
        return cells.get(pos.asLong());
    }

    /** Moves everything to this time; asked by every block of the tank, done once per frame. */
    void moveTo(double now) {
        if (now == time) return;
        time = now;
        swimming.clear();
        for (int i = 0; i < swimmers.size(); i++) {
            if (swimmers.get(i).move(now)) swimming.add(swimmers.get(i));
        }
        Shoal.makeWay(swimming);
        Arrays.fill(first, NONE);
        for (int i = 0; i < swimming.size(); i++) {
            Swimmer swimmer = swimming.get(i);
            swimmer.turn();
            int cell = cells.get(BlockPos.asLong(Mth.floor(swimmer.x), Mth.floor(swimmer.y), Mth.floor(swimmer.z)));
            if (cell == NONE) cell = cells.get(swimmer.tank.asLong());
            next[i] = first[cell];
            first[cell] = i;
        }
        named = names ? lookedAt() : null;
    }

    /** The animal with a name that the player looks at, as names of animals outside show up. */
    private @Nullable Swimmer lookedAt() {
        Minecraft client = Minecraft.getInstance();
        if (!(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK || !has(hit.getBlockPos())) return null;
        Camera camera = client.gameRenderer.mainCamera();
        Vector3fc look = camera.forwardVector();
        Swimmer best = null;
        double nearest = 0.975;
        for (Swimmer swimmer : swimming) {
            if (!swimmer.hasName()) continue;
            double dx = swimmer.x - camera.position().x;
            double dy = swimmer.y - camera.position().y;
            double dz = swimmer.z - camera.position().z;
            double cos = (dx * look.x() + dy * look.y() + dz * look.z()) / Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (cos > nearest) {
                nearest = cos;
                best = swimmer;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------- drawing
    /** Draws what is in one block of the tank. */
    void submit(int cell, BlockPos pos, int coords, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        for (int i = first[cell]; i != NONE; i = next[i]) {
            Swimmer swimmer = swimming.get(i);
            if (!swimmer.submit(pos, coords, swimmer == named, pose, collector, camera)) failed = true;
        }
        int light = LightCoordsUtil.max(coords, LightCoordsUtil.pack(SHINE, 0));
        for (Decoration decoration : decorations[cell]) {
            if (!decoration.submit(pos, time, light, pose, collector)) failed = true;
        }
        List<Spout> rising = spouts[cell];
        if (rising.isEmpty()) return;
        Vector3f right = new Vector3f(1, 0, 0).rotate(camera.orientation);
        Vector3f up = new Vector3f(0, 1, 0).rotate(camera.orientation);
        double now = time;
        collector.submitCustomGeometry(pose, BUBBLE, (last, buffer) -> {
            for (Spout spout : rising) bubbles(spout, pos, now, light, right, up, last, buffer);
        });
    }

    /** Draws the bubbles that are on their way through this block. */
    private static void bubbles(Spout spout, BlockPos from, double now, int light, Vector3f right, Vector3f up,
                                PoseStack.Pose pose, VertexConsumer buffer) {
        double youngest = Math.max(0, (from.getY() - spout.y) / BUBBLE_SPEED);
        double oldest = Math.min(spout.height, from.getY() + 1 - spout.y) / BUBBLE_SPEED;
        if (spout.source == null) {
            // a few in a row now and then
            double every = 110 + (spout.seed & 63);
            double shifted = now + (spout.seed >>> 8 & 255);
            for (long row = (long) Math.floor((shifted - oldest) / every); row * every <= shifted; row++) {
                int count = 2 + (int) Math.floorMod(row * 5 + spout.seed, 3L);
                for (int i = 0; i < count; i++) {
                    double age = shifted - row * every - i * 6;
                    if (age >= youngest && age < oldest) bubble(spout, from, age, row * 11 + i, light, right, up, pose, buffer);
                }
            }
        } else if (spout.source.bubbles == Decoration.Bubbles.ALWAYS) {
            for (long i = (long) Math.ceil((now - oldest) / 4.5); now - i * 4.5 >= youngest; i++) {
                bubble(spout, from, now - i * 4.5, i, light, right, up, pose, buffer);
            }
        } else {
            double opened = spout.source.sinceOpened(now);
            for (int i = 0; i < 14; i++) {
                double age = opened - 3 - i * 1.6;
                if (age >= youngest && age < oldest) bubble(spout, from, age, i * 7L, light, right, up, pose, buffer);
            }
        }
    }

    private static void bubble(Spout spout, BlockPos from, double age, long number, int light, Vector3f right, Vector3f up,
                               PoseStack.Pose pose, VertexConsumer buffer) {
        double part = Mth.frac(number * 0.618034 + (spout.seed & 1023) / 1024.0);
        double x = spout.x - from.getX() + Math.sin(age * 0.21 + part * 20) * 0.022 + (part - 0.5) * 0.07;
        double y = spout.y - from.getY() + age * BUBBLE_SPEED;
        double z = spout.z - from.getZ() + Math.cos(age * 0.17 + part * 31) * 0.022 + (Mth.frac(part * 7.3) - 0.5) * 0.07;
        // small ones, growing a little on their way up
        float size = (float) ((0.55 + 0.45 * Mth.frac(part * 13.7) + Math.min(age, 60) * 0.008) / 16);
        corner(x, y, z, right, up, -size, -size, 0, 1, light, pose, buffer);
        corner(x, y, z, right, up, size, -size, 1, 1, light, pose, buffer);
        corner(x, y, z, right, up, size, size, 1, 0, light, pose, buffer);
        corner(x, y, z, right, up, -size, size, 0, 0, light, pose, buffer);
    }

    private static void corner(double x, double y, double z, Vector3f right, Vector3f up, float a, float b, float u, float v,
                               int light, PoseStack.Pose pose, VertexConsumer buffer) {
        buffer.addVertex(pose, (float) x + right.x * a + up.x * b, (float) y + right.y * a + up.y * b,
                        (float) z + right.z * a + up.z * b).setColor(-1).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light).setNormal(pose, 0, 1, 0);
    }
}
