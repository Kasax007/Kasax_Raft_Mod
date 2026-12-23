package net.kasax.raft.content.decor.client.aquarium;

import com.mojang.blaze3d.vertex.PoseStack;
import net.kasax.raft.Raft;
import net.kasax.raft.content.decor.mixin.EntityWaterAccessor;
import net.kasax.raft.content.decor.mixin.MobBucketItemAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.AxolotlRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Bucketable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.fish.TropicalFish;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * The animal of a bucket, drawn by its own renderer with everything the bucket knows about it (kind, colours, age, name).
 * It is made once, never comes into the world and never ticks: only the picture its renderer needs is kept, and what
 * moves in it is set for every frame. Made and drawn by the render thread.
 */
final class Animal {
    /** Animals whose renderer has failed. */
    private static final Set<EntityType<?>> BROKEN = new HashSet<>();
    /** Animals of which a bucket had something in it that they could not take. */
    private static final Set<EntityType<?>> ODD = new HashSet<>();
    /** Some renderers ask for the id of an animal; these are none of the world's. */
    private static int nextId = -1000;

    private final Entity entity;
    private final EntityRenderState state;
    /** The game's own animals keep their picture; animals of other mods may read anything from the entity. */
    private final boolean own;
    /** As it is drawn, in blocks: across, high and along the body, and where its middle is (feet at 0, looking to +z). */
    final float width;
    final float height;
    final float length;
    private final float middleX;
    private final float middleY;
    private final float middleZ;
    /** It is drawn with a pose of its own: if its renderer gives up half way nothing else is moved. */
    private final PoseStack inner = new PoseStack();

    private Animal(Entity entity, EntityRenderState state, Extents extents) {
        this.entity = entity;
        this.state = state;
        this.own = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft");
        this.width = extents.sizeX();
        this.height = extents.sizeY();
        this.length = extents.sizeZ();
        this.middleX = (extents.minX + extents.maxX) / 2;
        this.middleY = (extents.minY + extents.maxY) / 2;
        this.middleZ = (extents.minZ + extents.maxZ) / 2;
    }

    /** The animal in this bucket, or null when it cannot be told or drawn (the item swims itself then). */
    static @Nullable Animal of(ItemStack stack, BlockPos tank, long seed) {
        EntityType<?> type = typeOf(stack);
        Level level = Minecraft.getInstance().level;
        if (type == null || level == null || BROKEN.contains(type)) return null;
        Throwable odd;
        try {
            return make(type, level, stack, tank, seed, true);
        } catch (Throwable t) {
            odd = t;
        }
        try {
            // maybe it is only this bucket, with nonsense in it: the others of its kind have nothing to do with that
            Animal animal = make(type, level, stack, tank, seed, false);
            if (ODD.add(type)) Raft.LOGGER.warn("Cannot use what a bucket in an aquarium says about its {}", name(type), odd);
            return animal;
        } catch (Throwable t) {
            broken(type, t);
            return null;
        }
    }

    /** @param told with what the bucket says about it */
    private static @Nullable Animal make(EntityType<?> type, Level level, ItemStack stack, BlockPos tank, long seed, boolean told) {
        Entity entity = type.create(level, EntitySpawnReason.LOAD);
        if (entity == null) return null;
        entity.setId(nextId--);
        entity.snapTo(tank.getX() + 0.5, tank.getY() + 0.5, tank.getZ() + 0.5, 0, 0);
        if (told) entity.applyComponentsFromItemStack(entity instanceof TropicalFish ? coloured(stack, seed) : stack);
        if (entity instanceof Bucketable bucketable) {
            if (told) bucketable.loadFromBucketTag(stack.getOrDefault(DataComponents.BUCKET_ENTITY_DATA, CustomData.EMPTY).copyTag());
            bucketable.setFromBucket(true);
        }
        EntityRenderState state = picture(entity);
        still(state);
        return new Animal(entity, state, measure(entity, state));
    }

    private static Extents measure(Entity entity, EntityRenderState state) {
        Extents extents;
        try {
            extents = Extents.of(collector -> draw(entity, state, new PoseStack(), collector, new CameraRenderState()));
        } catch (Throwable t) {
            // it may still work in the game: some renderers want the game's own collector and nothing else
            extents = new Extents();
        }
        if (extents.isEmpty() || extents.sizeZ() < 0.01F || extents.sizeY() < 0.001F) {
            // drawn in a way that cannot be measured: take the size it has in the world
            float half = Math.max(0.1F, entity.getBbWidth() / 2);
            extents.addVertex(-half, 0, -half);
            extents.addVertex(half, Math.max(0.1F, entity.getBbHeight()), half);
        }
        return extents;
    }

    private static void broken(EntityType<?> type, Throwable t) {
        if (BROKEN.add(type)) Raft.LOGGER.warn("Cannot show {} in an aquarium", name(type), t);
    }

    private static Identifier name(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type);
    }

    private static @Nullable EntityType<?> typeOf(ItemStack stack) {
        if (stack.getItem() instanceof MobBucketItem bucket) return ((MobBucketItemAccessor) bucket).raft$type();
        // an item from the tag raft:aquarium_fish that is no such bucket: "guppy_bucket" holds a guppy
        Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String name = item.getPath();
        for (String part : new String[]{"_bucket", "bucket_of_", "bucket_", "_bottle"}) {
            if (!name.contains(part)) continue;
            Identifier type = Identifier.fromNamespaceAndPath(item.getNamespace(), name.replace(part, ""));
            if (BuiltInRegistries.ENTITY_TYPE.containsKey(type)) return BuiltInRegistries.ENTITY_TYPE.getValue(type);
        }
        return null;
    }

    /** A bucket that does not say which tropical fish it holds (creative menu) gets one of the common ones, always the same. */
    private static ItemStack coloured(ItemStack stack, long seed) {
        if (stack.has(DataComponents.TROPICAL_FISH_PATTERN) || stack.has(DataComponents.TROPICAL_FISH_BASE_COLOR)) return stack;
        TropicalFish.Variant variant = TropicalFish.COMMON_VARIANTS.get(new Random(seed).nextInt(TropicalFish.COMMON_VARIANTS.size()));
        ItemStack copy = stack.copy();
        copy.set(DataComponents.TROPICAL_FISH_PATTERN, variant.pattern());
        copy.set(DataComponents.TROPICAL_FISH_BASE_COLOR, variant.baseColor());
        copy.set(DataComponents.TROPICAL_FISH_PATTERN_COLOR, variant.patternColor());
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static <E extends Entity, S extends EntityRenderState> EntityRenderer<E, S> renderer(E entity) {
        return (EntityRenderer<E, S>) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
    }

    private static EntityRenderState picture(Entity entity) {
        EntityRenderer<Entity, EntityRenderState> renderer = renderer(entity);
        EntityRenderState state = renderer.createRenderState();
        ((EntityWaterAccessor) entity).raft$setInWater(true);
        renderer.extractRenderState(entity, state, 0);
        return state;
    }

    /** Nothing but the swimming animal: no name, no shadow, no outline, looking straight on. */
    private static void still(EntityRenderState state) {
        state.nameTag = null;
        state.scoreText = null;
        state.leashStates = null;
        state.shadowPieces.clear();
        state.outlineColor = EntityRenderState.NO_OUTLINE;
        state.displayFireAnimation = false;
        if (state instanceof LivingEntityRenderState living) {
            living.isInWater = true;
            living.bodyRot = 0;
            living.yRot = 0;
            living.xRot = 0;
            living.deathTime = 0;
            living.hasRedOverlay = false;
        }
        if (state instanceof AxolotlRenderState axolotl) {
            axolotl.inWaterFactor = 1;
            axolotl.movingFactor = 1;
            axolotl.onGroundFactor = 0;
            axolotl.playingDeadFactor = 0;
            axolotl.swimAnimation.start(0);
        }
    }

    private static void draw(Entity entity, EntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
                             CameraRenderState camera) {
        renderer(entity).submit(state, pose, collector, camera);
    }

    /** Its renderer has given up: from now on the items swim themselves. */
    boolean isBroken() {
        return BROKEN.contains(entity.getType());
    }

    /** Draws it with its middle at the origin, looking to +z, as big as it is in the world. False: it could not be drawn. */
    boolean submit(float age, int light, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (isBroken()) return false;
        try {
            if (own) {
                state.ageInTicks = age;
            } else {
                int tick = Mth.floor(age);
                if (tick != entity.tickCount) {
                    entity.tickCount = tick;
                    if (entity instanceof LivingEntity living) living.walkAnimation.update(0.4F, 0.4F, 1.0F);
                }
                ((EntityWaterAccessor) entity).raft$setInWater(true);
                renderer(entity).extractRenderState(entity, state, age - tick);
                still(state);
            }
            state.lightCoords = light;
            inner.last().set(pose.last());
            inner.translate(-middleX, -middleY, -middleZ);
            draw(entity, state, inner, collector, camera);
            return true;
        } catch (Throwable t) {
            broken(entity.getType(), t);
            return false;
        }
    }

    /** How lively it swims, compared with a cod. */
    double pace() {
        EntityType<?> type = entity.getType();
        if (type == EntityTypes.PUFFERFISH) return 0.6;
        if (type == EntityTypes.AXOLOTL) return 0.75;
        if (type == EntityTypes.TADPOLE) return 0.8;
        return type == EntityTypes.SALMON ? 1.1 : 1;
    }
}
