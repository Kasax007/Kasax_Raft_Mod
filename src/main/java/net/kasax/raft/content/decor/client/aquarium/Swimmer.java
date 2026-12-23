package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/** One animal in the water of a big tank: which one, how big, and where it swims. */
final class Swimmer extends Shoal.Fish {
    private static final double PIXEL = 1 / 16.0;
    /** Ticks to change over to another way when the tank changes. */
    private static final double CHANGE = 50;

    private record Way(SwimPath path, BlockPos origin, TankSpace space, SwimPath.Body body, float scale) {
    }

    final BlockPos tank;
    final int slot;
    final ItemStack stack;
    private final long block;
    private final @Nullable Animal animal;
    /** What cannot be shown as an animal swims as the picture of its item. */
    private final ItemStackRenderState picture = new ItemStackRenderState();
    private Vec3 middle = Vec3.ZERO;
    /** As it is drawn, in blocks, before it is made to fit: along its body, high and across. */
    private final double length;
    private final double height;
    private final double across;
    private final @Nullable Component name;

    private @Nullable CompletableFuture<@Nullable Way> coming;
    private @Nullable Way way;
    /** Of the tank it has found its way in, or is looking for one. */
    private volatile long shape;
    private double changed = Double.NEGATIVE_INFINITY;
    private double shiftX;
    private double shiftY;
    private double shiftZ;
    private float shiftScale;

    private double time = Double.NaN;
    /** Ticks since the last time. */
    private double passed;
    private float age;
    private final double[] at = new double[6];
    /** Where it looks (degrees). */
    private float yaw;
    private float pitch;
    private float scale;
    private double blockLight = -1;
    private double skyLight;

    Swimmer(BlockPos tank, int slot, ItemStack stack) {
        this.tank = tank;
        this.slot = slot;
        this.stack = stack;
        this.block = Mth.getSeed(tank);
        this.animal = Animal.of(stack, tank, block + slot);
        this.name = stack.get(DataComponents.CUSTOM_NAME);
        this.age = Math.floorMod(block, 499) + slot * 37;
        if (animal != null) {
            this.length = animal.length;
            this.height = animal.height;
            this.across = animal.width;
        } else {
            Minecraft.getInstance().getItemModelResolver().updateForTopItem(picture, stack, ItemDisplayContext.FIXED,
                    Minecraft.getInstance().level, null, 0);
            AABB box = picture.getModelBoundingBox();
            this.middle = box.getCenter();
            this.length = Math.max(PIXEL, box.getXsize());
            this.height = Math.max(PIXEL, box.getYsize());
            this.across = Math.max(PIXEL, box.getZsize());
        }
    }

    boolean isFor(BlockPos tank, int slot, ItemStack stack) {
        return this.slot == slot && this.tank.equals(tank) && ItemStack.matches(this.stack, stack)
                && (animal == null || !animal.isBroken());
    }

    /**
     * Finds a way through this tank, on another thread: until it is there the animal goes on as before (a new one shows
     * up a moment later).
     *
     * @param shape changes when the blocks of the tank or the things on its sand change
     * @param width how many blocks wide the tank is at its widest place (more than 3 count as 3)
     * @param low   is it one block high everywhere?
     */
    void swimIn(TankSpace space, BlockPos origin, long shape, int width, boolean low) {
        if (this.shape == shape && (way != null || coming != null)) return;
        this.shape = shape;
        double wanted = (width >= 3 ? 9 : width == 2 ? 7.4 : space.size() == 1 ? 5.6 : 6.3) * PIXEL;
        // big ones stay bigger than small ones, but not as much as in the sea
        wanted *= Math.clamp(Math.pow(length / (14.5 * PIXEL), 0.65), 0.6, 1.5);
        // (the picture of an item is as high as it is long)
        double highest = (animal == null ? 6.5 : low ? 4.2 : 6) * PIXEL;
        double factor = Math.min(wanted / length, Math.min(highest / height, 6.5 * PIXEL / across));
        double speed = (0.013 + 0.027 * length * factor) * (animal != null ? animal.pace() : 0.8);
        SwimPath.Body body = new SwimPath.Body(length * factor / 2, across * factor / 2, height * factor / 2);
        int cx = tank.getX() - origin.getX();
        int cy = tank.getY() - origin.getY();
        int cz = tank.getZ() - origin.getZ();
        coming = CompletableFuture.supplyAsync(() -> {
            // while many things are put into a big tank most ways are out of date before their turn comes
            if (this.shape != shape) return null;
            SwimPath path = SwimPath.make(space, cx, cy, cz, block, slot, body, speed);
            return new Way(path, origin, space, body, (float) (factor * path.shrink));
        }, Util.backgroundExecutor());
    }

    /** Takes over a finished way. The animal drifts over to it if there is nothing but water in between. */
    private void arrive(double now) {
        if (coming == null || !coming.isDone()) return;
        Way next = coming.isCompletedExceptionally() ? null : coming.join();
        coming = null;
        if (next == null) return;
        if (way != null && !Double.isNaN(time)) {
            next.path.at(now, at);
            shiftX = x - at[0] - next.origin.getX();
            shiftY = y - aside() - at[1] - next.origin.getY();
            shiftZ = z - at[2] - next.origin.getZ();
            shiftScale = scale - next.scale;
            changed = now;
            for (int i = 0; i <= 12 && changed == now; i++) {
                double share = 1 - ease(i / 12.0);
                next.path.at(now + CHANGE * i / 12, at);
                if (!next.space.holds(at[0] + shiftX * share, at[1] + shiftY * share, at[2] + shiftZ * share,
                        next.body.halfWidth() + SwimPath.Body.GLASS, next.body.down(), next.body.up())) {
                    changed = Double.NEGATIVE_INFINITY;
                }
            }
        }
        way = next;
        livesIn(next.space, next.origin.getX(), next.origin.getY(), next.origin.getZ());
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    /** Moves it to where its way is at this time. False: it has no way yet. */
    boolean move(double now) {
        arrive(now);
        if (way == null) return false;
        way.path.at(now, at);
        x = at[0] + way.origin.getX();
        y = at[1] + way.origin.getY();
        z = at[2] + way.origin.getZ();
        scale = way.scale;
        goX = at[3];
        goY = at[4];
        goZ = at[5];
        double t = (now - changed) / CHANGE;
        if (t >= 0 && t < 1) {
            double share = 1 - ease(t);
            x += shiftX * share;
            y += shiftY * share;
            z += shiftZ * share;
            scale += (float) (shiftScale * share);
            double slope = -6 * t * (1 - t) / CHANGE;
            goX += shiftX * slope;
            goY += shiftY * slope;
            goZ += shiftZ * slope;
        }
        double shrink = way.path.shrink;
        halfLength = way.body.halfLength() * shrink;
        halfWidth = way.body.halfWidth() * shrink;
        halfHeight = way.body.halfHeight() * shrink;
        passed = Double.isNaN(time) ? Double.NaN : Math.clamp(now - time, 0, 4);
        time = now;
        look();
        return true;
    }

    /** All have moved and made way for each other: turns it to where it swims. */
    void turn() {
        boolean fresh = Double.isNaN(passed);
        if (fresh) passed = 0;
        settle(passed);
        double flat = Math.sqrt(goX * goX + goZ * goZ);
        // a short lag takes the edge off the quickest turns
        float follow = fresh ? 1 : (float) (1 - Math.exp(-passed));
        if (flat > 1.0E-6) yaw += Mth.wrapDegrees((float) Math.toDegrees(Mth.atan2(goX, goZ)) - yaw) * follow;
        pitch += ((float) Math.toDegrees(Math.clamp(Math.atan2(goY, flat), -0.7, 0.7)) - pitch) * follow;
        // the tail beats faster the faster it swims
        age += (float) (passed * (0.35 + 22 * Math.min(0.1, Math.sqrt(flat * flat + goY * goY))));
    }

    /** The light changes softly from block to block. */
    private int light(int coords, double shine) {
        double block = Math.max(coords & 0xFF, shine);
        double sky = coords >> 16 & 0xFF;
        if (blockLight < 0) {
            blockLight = block;
            skyLight = sky;
        } else {
            blockLight += (block - blockLight) * 0.12;
            skyLight += (sky - skyLight) * 0.12;
        }
        return (int) Math.round(blockLight) | (int) Math.round(skyLight) << 16;
    }

    /**
     * @param pose at the corner of the block {@code from}
     * @return false: its animal cannot be drawn (any more), a new swimmer has to take its place
     */
    boolean submit(BlockPos from, int coords, boolean named, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        int light = light(coords, AquariumScene.SHINE * 16);
        pose.pushPose();
        pose.translate(x - from.getX(), y - from.getY(), z - from.getZ());
        if (named && name != null) {
            double top = height * scale / 2 + 0.08;
            collector.submitNameTag(pose, new Vec3(0, top - 0.5, 0), 0, name, true, light, camera);
        }
        pose.rotateDegrees(Axis.YP, yaw);
        pose.rotateDegrees(Axis.XP, -pitch);
        pose.scale(scale, scale, scale);
        boolean drawn = true;
        if (animal != null) {
            drawn = animal.submit(age, light, pose, collector, camera);
        } else {
            pose.rotateDegrees(Axis.YP, 90);
            pose.translate(-middle.x, -middle.y, -middle.z);
            picture.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
        }
        pose.popPose();
        return drawn;
    }

    boolean hasName() {
        return name != null;
    }
}
