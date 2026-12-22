package net.kasax.raft.util;

import net.kasax.raft.Raft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;

public class ModTags {
    public static class Blocks {
        public static final TagKey<Block> RAFT_MOD_BLOCK = createTag("raft_mod_block");

        private static TagKey<Block> createTag(String name) {
            return TagKey.create(Registries.BLOCK, Raft.id(name));
        }
    }

    public static class Items {
        public static final TagKey<Item> DRIFTWOOD_LOGS = createTag("driftwood_logs");
        public static final TagKey<Item> PALM_LOGS = createTag("palm_logs");
        public static final TagKey<Item> TITANIUM_ARMOR_REPAIR = createTag("repairs_titanium_armor");
        /** Items the simple grill accepts as fuel. */
        public static final TagKey<Item> GRILL_FUEL = createTag("grill_fuel");

        // Common tags (namespace c): our items together with those of other mods, so either works in a recipe.
        /** Starfish of Beach Craft, Naturalist and This Rocks. */
        public static final TagKey<Item> STARFISH = commonTag("starfish");
        public static final TagKey<Item> COOKED_RICE = commonTag("foods/cooked_rice");
        /** Whole coconuts. */
        public static final TagKey<Item> COCONUTS = commonTag("crops/coconut");

        private static TagKey<Item> createTag(String name) {
            return TagKey.create(Registries.ITEM, Raft.id(name));
        }

        private static TagKey<Item> commonTag(String name) {
            return TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", name));
        }
    }

    public static class Structures {
        /** Structures the receiver points to. */
        public static final TagKey<Structure> RECEIVER_TARGETS = TagKey.create(Registries.STRUCTURE, Raft.id("receiver_targets"));
    }
}
