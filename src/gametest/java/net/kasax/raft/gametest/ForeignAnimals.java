package net.kasax.raft.gametest;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.MapCodec;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltInBlockModelsCallback;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.client.model.animal.squid.SquidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.block.model.SpecialBlockModelWrapper;
import net.minecraft.client.renderer.entity.CodRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.SquidRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.SquidRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import net.minecraft.world.entity.animal.fish.Cod;
import net.minecraft.world.entity.animal.squid.Squid;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Test helper only: animals, buckets and decorations as another mod ("othermod") would bring them, for scripts/aquarium.txt.
 * <pre>
 * guppy_bucket    a bucket with an ordinary fish (blue, a cod with another picture)
 * jelly_bottle    a plain item, known by the tag raft:aquarium_fish only, with a jelly that is no fish
 * ghost_bucket    the renderer of this one fails at once
 * flicker_bucket  the renderer of this one fails as soon as it moves
 * snail           a plain item in the tag, without any animal
 * ember_bucket    an animal in lava: does not go into an aquarium
 * hermit_bucket   an animal in a bucket without any fluid or sound: does not go into an aquarium either
 * caster_bucket   the renderer of this one takes the collector it draws into for the game's own class
 * fussy_bucket    the animal fails when its bucket says something it does not like ({mood:"bad"})
 * minecraft:bctest_stumble_bucket   as if a renderer of the game itself failed half way, after a while
 * shrine          a block with a renderer of its own, which fails
 * idol            a block whose renderer takes the collector for the game's own class
 * lantern         a block whose renderer fails after a while
 * </pre>
 * The three blocks are in the tag raft:aquarium_decorations.
 */
public class ForeignAnimals implements ModInitializer, ClientModInitializer {
    private static EntityType<Cod> guppy;
    private static EntityType<Cod> ghost;
    private static EntityType<Cod> flicker;
    private static EntityType<Squid> jelly;
    private static EntityType<Cod> caster;
    private static EntityType<Cod> fussy;
    private static EntityType<Cod> stumble;
    private static final List<Block> BLOCKS = new ArrayList<>();

    /** Without a namespace: of the other mod. */
    private static Identifier id(String name) {
        return name.contains(":") ? Identifier.parse(name) : Identifier.fromNamespaceAndPath("othermod", name);
    }

    private static <T extends Mob> EntityType<T> animal(String name, EntityType.EntityFactory<T> factory) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id(name));
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.of(factory, MobCategory.WATER_AMBIENT).sized(0.5F, 0.4F).noLootTable().build(key));
    }

    private static EntityType<Cod> fish(String name) {
        return fish(name, Cod::new);
    }

    private static EntityType<Cod> fish(String name, EntityType.EntityFactory<Cod> factory) {
        EntityType<Cod> type = animal(name, factory);
        FabricDefaultAttributeRegistry.register(type, AbstractFish.createAttributes());
        return type;
    }

    private static void item(String name, Function<Item.Properties, Item> factory) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
        Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
    }

    private static void bucket(String name, EntityType<? extends Mob> type, Fluid fluid) {
        item(name, properties -> new MobBucketItem(type, fluid, SoundEvents.BUCKET_EMPTY_FISH, properties.stacksTo(1)));
    }

    private static void block(String name) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
        Block block = Registry.register(BuiltInRegistries.BLOCK, key, new Block(BlockBehaviour.Properties.of().setId(key)));
        BLOCKS.add(block);
        item(name, properties -> new BlockItem(block, properties));
    }

    private static final class Fussy extends Cod {
        private Fussy(EntityType<? extends Cod> type, Level level) {
            super(type, level);
        }

        @Override
        public void loadFromBucketTag(CompoundTag tag) {
            if (tag.contains("mood")) throw new IllegalStateException("This animal fails on purpose (test)");
            super.loadFromBucketTag(tag);
        }
    }

    @Override
    public void onInitialize() {
        guppy = fish("guppy");
        ghost = fish("ghost");
        flicker = fish("flicker");
        jelly = animal("jelly", Squid::new);
        FabricDefaultAttributeRegistry.register(jelly, Squid.createAttributes());
        bucket("guppy_bucket", guppy, Fluids.WATER);
        bucket("ghost_bucket", ghost, Fluids.WATER);
        bucket("flicker_bucket", flicker, Fluids.WATER);
        bucket("ember_bucket", guppy, Fluids.LAVA);
        item("hermit_bucket", properties -> new MobBucketItem(guppy, null, null, properties.stacksTo(1)));
        item("jelly_bottle", Item::new);
        item("snail", Item::new);
        caster = fish("caster");
        fussy = fish("fussy", Fussy::new);
        stumble = fish("minecraft:bctest_stumble");
        bucket("caster_bucket", caster, Fluids.WATER);
        bucket("fussy_bucket", fussy, Fluids.WATER);
        bucket("minecraft:bctest_stumble_bucket", stumble, Fluids.WATER);
        block("shrine");
        block("idol");
        block("lantern");
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(guppy, Blue::new);
        EntityRendererRegistry.register(ghost, context -> new Failing(context, 0));
        EntityRendererRegistry.register(flicker, context -> new Failing(context, 1));
        EntityRendererRegistry.register(jelly, Glowing::new);
        EntityRendererRegistry.register(caster, Casting::new);
        EntityRendererRegistry.register(fussy, CodRenderer::new);
        EntityRendererRegistry.register(stumble, Stumbling::new);
        BuiltInBlockModelsCallback.EVENT.register(builder -> {
            for (int i = 0; i < BLOCKS.size(); i++) {
                builder.put(new SpecialBlockModelWrapper.Unbaked<>(new OwnRenderer(i), Optional.empty()), BLOCKS.get(i));
            }
        });
    }

    /** Works in the game, where the collector is one of these, but nowhere else. */
    private static final class Casting extends CodRenderer {
        private Casting(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void submit(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            super.submit(state, pose, (SubmitNodeStorage) collector, camera);
        }
    }

    /** Draws a fish thirty times and then gives up in the middle of it. */
    private static final class Stumbling extends CodRenderer {
        private int drawn;

        private Stumbling(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void submit(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            if (++drawn > 30) {
                pose.pushPose();
                pose.translate(0, 5, 0);
                throw new IllegalStateException("This renderer fails on purpose (test)");
            }
            super.submit(state, pose, collector, camera);
        }
    }

    /** The renderer of a block: 0 fails at once, 1 needs the game's own collector, 2 fails after thirty times. */
    private record OwnRenderer(int kind, int[] drawn) implements NoDataSpecialModelRenderer, NoDataSpecialModelRenderer.Unbaked {
        private OwnRenderer(int kind) {
            this(kind, new int[1]);
        }

        @Override
        public void submit(PoseStack pose, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
            if (kind == 0 || kind == 2 && ++drawn[0] > 30) {
                pose.pushPose();
                pose.translate(0, 5, 0);
                throw new IllegalStateException("This renderer fails on purpose (test)");
            }
            SubmitNodeCollector into = kind == 1 ? (SubmitNodeStorage) collector : collector;
            into.submitCustomGeometry(pose, RenderTypes.entityCutout(Identifier.withDefaultNamespace("textures/block/gold_block.png")), (last, buffer) -> {
                for (int side = 0; side < 4; side++) {
                    float x0 = side == 0 || side == 3 ? 0.2F : 0.8F, z0 = side < 2 ? 0.2F : 0.8F;
                    float x1 = side < 2 ? 0.8F : 0.2F, z1 = side == 0 || side == 3 ? 0.2F : 0.8F;
                    corner(buffer, last, x0, 0, z0, 0, 1, light, overlay);
                    corner(buffer, last, x0, 1, z0, 0, 0, light, overlay);
                    corner(buffer, last, x1, 1, z1, 1, 0, light, overlay);
                    corner(buffer, last, x1, 0, z1, 1, 1, light, overlay);
                }
            });
        }

        private static void corner(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z, float u, float v, int light, int overlay) {
            buffer.addVertex(pose, x, y, z).setColor(-1).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, 0, 1, 0);
        }

        @Override
        public void getExtents(Consumer<Vector3fc> corners) {
            corners.accept(new Vector3f(0.2F, 0, 0.2F));
            corners.accept(new Vector3f(0.8F, 1, 0.8F));
        }

        @Override
        public SpecialModelRenderer<Void> bake(SpecialModelRenderer.BakingContext context) {
            return this;
        }

        @Override
        public MapCodec<? extends NoDataSpecialModelRenderer.Unbaked> type() {
            return MapCodec.unit(this);
        }
    }

    private static class Blue extends CodRenderer {
        private Blue(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public Identifier getTextureLocation(LivingEntityRenderState state) {
            return Identifier.withDefaultNamespace("textures/block/diamond_block.png");
        }
    }

    private static final class Failing extends CodRenderer {
        private final int from;

        private Failing(EntityRendererProvider.Context context, int from) {
            super(context);
            this.from = from;
        }

        @Override
        public void extractRenderState(Cod entity, LivingEntityRenderState state, float partialTicks) {
            if (entity.tickCount >= from) throw new IllegalStateException("This renderer fails on purpose (test)");
            super.extractRenderState(entity, state, partialTicks);
        }
    }

    private static final class Glowing extends SquidRenderer<Squid> {
        private Glowing(EntityRendererProvider.Context context) {
            super(context, new SquidModel(context.bakeLayer(ModelLayers.GLOW_SQUID)),
                    new SquidModel(context.bakeLayer(ModelLayers.GLOW_SQUID_BABY)));
        }

        @Override
        public Identifier getTextureLocation(SquidRenderState state) {
            return Identifier.withDefaultNamespace("textures/entity/squid/glow_squid.png");
        }
    }
}
