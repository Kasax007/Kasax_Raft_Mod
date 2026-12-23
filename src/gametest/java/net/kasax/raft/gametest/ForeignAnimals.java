package net.kasax.raft.gametest;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.client.model.animal.squid.SquidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.CodRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.SquidRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.SquidRenderState;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import net.minecraft.world.entity.animal.fish.Cod;
import net.minecraft.world.entity.animal.squid.Squid;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.function.Function;

/**
 * Test helper only: animals and buckets as another mod ("othermod") would bring them, for scripts/aquarium.txt.
 * <pre>
 * guppy_bucket    a bucket with an ordinary fish (blue, a cod with another picture)
 * jelly_bottle    a plain item, known by the tag raft:aquarium_fish only, with a jelly that is no fish
 * ghost_bucket    the renderer of this one fails at once
 * flicker_bucket  the renderer of this one fails as soon as it moves
 * snail           a plain item in the tag, without any animal
 * ember_bucket    an animal in lava: does not go into an aquarium
 * hermit_bucket   an animal in a bucket without any fluid or sound: does not go into an aquarium either
 * </pre>
 */
public class ForeignAnimals implements ModInitializer, ClientModInitializer {
    private static EntityType<Cod> guppy;
    private static EntityType<Cod> ghost;
    private static EntityType<Cod> flicker;
    private static EntityType<Squid> jelly;

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("othermod", name);
    }

    private static <T extends Mob> EntityType<T> animal(String name, EntityType.EntityFactory<T> factory) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, id(name));
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key,
                EntityType.Builder.of(factory, MobCategory.WATER_AMBIENT).sized(0.5F, 0.4F).noLootTable().build(key));
    }

    private static EntityType<Cod> fish(String name) {
        EntityType<Cod> type = animal(name, Cod::new);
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
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(guppy, Blue::new);
        EntityRendererRegistry.register(ghost, context -> new Failing(context, 0));
        EntityRendererRegistry.register(flicker, context -> new Failing(context, 1));
        EntityRendererRegistry.register(jelly, Glowing::new);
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
