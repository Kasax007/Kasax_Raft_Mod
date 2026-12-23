package net.kasax.raft.content.decor.aquarium;

import net.kasax.raft.Raft;
import net.kasax.raft.content.decor.mixin.BucketItemAccessor;
import net.kasax.raft.content.decor.mixin.MobBucketItemAccessor;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.level.material.Fluid;
import org.jspecify.annotations.Nullable;

/** What goes into an aquarium: animals in buckets, and what belongs under water. */
public final class AquariumItems {
    /** Buckets (or other items) with an animal that lives in water; every water bucket with a mob counts without it. */
    public static final TagKey<Item> FISH = TagKey.create(Registries.ITEM, Raft.id("aquarium_fish"));
    /** Corals, plants, shells, treasure ... that can stand on the sand of an aquarium. */
    public static final TagKey<Item> DECORATIONS = TagKey.create(Registries.ITEM, Raft.id("aquarium_decorations"));

    public enum Kind { FISH, DECORATION }

    private AquariumItems() {
    }

    /** The kind of slot an item goes into, or null when it has no place in an aquarium. */
    public static @Nullable Kind kindOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.is(FISH) || holdsWaterAnimal(stack.getItem())) return Kind.FISH;
        return stack.is(DECORATIONS) ? Kind.DECORATION : null;
    }

    private static boolean holdsWaterAnimal(Item item) {
        if (!(item instanceof MobBucketItem)) return false;
        // buckets of other mods may hold an animal and nothing else
        Fluid content = ((BucketItemAccessor) item).raft$content();
        return content != null && content.is(FluidTags.WATER);
    }

    static SoundEvent insertSound(ItemStack stack, Kind kind) {
        if (kind == Kind.FISH) {
            SoundEvent own = stack.getItem() instanceof MobBucketItem bucket ? ((MobBucketItemAccessor) bucket).raft$emptySound() : null;
            return own != null ? own : SoundEvents.BUCKET_EMPTY_FISH;
        }
        return stack.getItem() instanceof BlockItem item ? item.getBlock().defaultBlockState().getSoundType().getPlaceSound()
                : SoundEvents.SAND_PLACE;
    }
}
