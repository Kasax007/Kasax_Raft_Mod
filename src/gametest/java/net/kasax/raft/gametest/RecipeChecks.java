package net.kasax.raft.gametest;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Checks of recipes, item tags, fishing and item pipes for BcScript (commands craft, recipes, tagis, fishstat, pipe). */
final class RecipeChecks {
    /** What a check found, and whether that is what the script wanted. */
    record Result(boolean ok, String text) {
    }

    private RecipeChecks() {
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    /** An item in command syntax, e.g. rocks:starfish[block_state={variation:"red"}]; "-" is an empty slot. */
    private static ItemStack stack(MinecraftServer server, String text) {
        if (text.equals("-") || text.isEmpty()) return ItemStack.EMPTY;
        try {
            return new ItemParser(server.registryAccess()).parse(new StringReader(text)).createItemStack(1);
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(text + ": " + e.getMessage());
        }
    }

    /** Moves items through Fabric's item storage of the block, from above; returns how many went, -1 without a storage. */
    static long pipe(MinecraftServer server, boolean in, BlockPos pos, String item, int count) {
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(player(server).level(), pos, Direction.UP);
        if (storage == null) return -1;
        ItemVariant what = ItemVariant.of(stack(server, item));
        try (Transaction transaction = Transaction.openOuter()) {
            long moved = in ? storage.insert(what, count, transaction) : storage.extract(what, count, transaction);
            transaction.commit();
            return moved;
        }
    }

    private static String id(ItemStack s) {
        return s.isEmpty() ? "nothing" : s.getCount() + " " + BuiltInRegistries.ITEM.getKey(s.getItem());
    }

    /**
     * Crafts like a player at a crafting table: the items go into the slots of a real crafting menu, the result is taken
     * with the mouse. Wants "count item" as the result ("nothing" when it must not work), the given left-overs in the grid,
     * and no second recipe for the same grid that gives something else.
     */
    static Result craft(MinecraftServer server, String want, List<String> grid, String rest) {
        ServerPlayer pl = player(server);
        ServerLevel level = pl.level();
        CraftingMenu menu = new CraftingMenu(99, pl.getInventory(), ContainerLevelAccess.create(level, pl.blockPosition()));
        List<ItemStack> in = new ArrayList<>();
        for (int i = 0; i < 9; i++) in.add(i < grid.size() ? stack(server, grid.get(i)) : ItemStack.EMPTY);
        for (int i = 0; i < 9; i++) menu.getInputGridSlots().get(i).set(in.get(i).copy());
        CraftingInput input = CraftingInput.of(3, 3, in);
        Set<String> results = new TreeSet<>();
        List<String> recipes = new ArrayList<>();
        for (var holder : level.recipeAccess().getRecipes()) {
            if (holder.value() instanceof CraftingRecipe r && r.matches(input, level)) {
                recipes.add(holder.id().identifier().toString());
                results.add(id(r.assemble(input)));
            }
        }
        String shown = id(menu.getResultSlot().getItem());
        String got = "nothing", left = "";
        if (!menu.getResultSlot().getItem().isEmpty()) {
            menu.clicked(CraftingMenu.RESULT_SLOT, 0, ContainerInput.PICKUP, pl);
            got = id(menu.getCarried());
            menu.setCarried(ItemStack.EMPTY);
            Map<String, Integer> m = new TreeMap<>();
            for (var slot : menu.getInputGridSlots()) {
                ItemStack s = slot.getItem();
                if (!s.isEmpty()) m.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
                slot.set(ItemStack.EMPTY);
            }
            left = String.join(" ", m.entrySet().stream().map(e -> e.getValue() + "x" + e.getKey()).toList());
        }
        boolean ok = got.equals(want) && shown.equals(want) && left.equals(rest) && results.size() <= 1;
        return new Result(ok, "got " + got + (left.isEmpty() ? "" : ", left " + left) + ", recipes " + recipes
                + (results.size() > 1 ? ", CONFLICT " + results : ""));
    }

    /** How many recipes whose id starts with the prefix are loaded. */
    static Result recipes(MinecraftServer server, String prefix, int want) {
        Map<String, Integer> types = new TreeMap<>();
        int n = 0;
        for (var holder : player(server).level().recipeAccess().getRecipes()) {
            if (!holder.id().identifier().toString().startsWith(prefix)) continue;
            n++;
            types.merge(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType())), 1, Integer::sum);
        }
        return new Result(n == want, n + " " + types);
    }

    /** The item tag holds exactly these items. */
    static Result tag(MinecraftServer server, String tag, List<String> want) {
        Set<String> got = new TreeSet<>();
        for (var h : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, Identifier.parse(tag)))) {
            got.add(h.unwrapKey().orElseThrow().identifier().toString());
        }
        return new Result(got.equals(new TreeSet<>(want)), got.toString());
    }

    private static String key(ItemStack s) {
        // the junk rod is a worn plain one, the treasure rod an enchanted one
        return BuiltInRegistries.ITEM.getKey(s.getItem()) + (s.isEnchanted() ? "+" : "");
    }

    private static Set<String> itemsOf(ServerLevel level, ServerPlayer pl, ResourceKey<LootTable> table) {
        Set<String> res = new HashSet<>();
        LootTable t = level.getServer().reloadableRegistries().getLootTable(table);
        FishingHook hook = new FishingHook(pl, level, 0, 0);
        for (int i = 0; i < 4000; i++) {
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, pl.position())
                    .withParameter(LootContextParams.TOOL, pl.getMainHandItem()).withParameter(LootContextParams.THIS_ENTITY, hook)
                    .create(LootContextParamSets.FISHING);
            for (ItemStack s : t.getRandomItems(params)) res.add(key(s));
        }
        hook.discard();
        return res;
    }

    /**
     * Reels in fish with the rod in the player's hand: real fishing hooks of the player with a fish on them, pulled in by
     * the game's own FishingHook.retrieve, so whatever counts there (the luck attribute of the player) counts here. Called
     * for a few hundred catches per tick; result() then compares the shares of treasure and junk with the wanted ranges.
     */
    static final class Fishing {
        private Set<String> treasure, junk, fish;
        private int n, nTreasure, nJunk, nFish, other, items;
        private float luckMin = Float.MAX_VALUE, luckMax = -Float.MAX_VALUE;
        String error;

        void reelIn(MinecraftServer server, int times) {
            try {
                ServerPlayer pl = player(server);
                ServerLevel level = pl.level();
                if (treasure == null) {
                    treasure = itemsOf(level, pl, BuiltInLootTables.FISHING_TREASURE);
                    junk = itemsOf(level, pl, BuiltInLootTables.FISHING_JUNK);
                    fish = itemsOf(level, pl, BuiltInLootTables.FISHING_FISH);
                    if (treasure.stream().anyMatch(junk::contains)) error = "an item is both treasure and junk";
                }
                luckMin = Math.min(luckMin, pl.getLuck());
                luckMax = Math.max(luckMax, pl.getLuck());
                Field nibble = FishingHook.class.getDeclaredField("nibble");
                nibble.setAccessible(true);
                for (int i = 0; i < times; i++) {
                    FishingHook hook = new FishingHook(pl, level, 0, 0);
                    nibble.setInt(hook, 20);
                    hook.retrieve(pl.getMainHandItem());
                    AABB around = new AABB(pl.blockPosition()).inflate(4);
                    Set<String> got = new TreeSet<>();
                    for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, around)) {
                        got.add(key(e.getItem()));
                        items++;
                        e.discard();
                    }
                    for (ExperienceOrb e : level.getEntitiesOfClass(ExperienceOrb.class, around)) e.discard();
                    // one catch = one reel-in: mods may add a bonus item to a table (our Broken Ring next to a treasure,
                    // the fish of others)
                    n++;
                    if (got.stream().anyMatch(treasure::contains)) nTreasure++;
                    else if (got.stream().anyMatch(junk::contains)) nJunk++;
                    else if (got.stream().anyMatch(fish::contains)) nFish++;
                    else other++;
                }
            } catch (ReflectiveOperationException e) {
                error = e.toString();
            }
        }

        /** range: treasure from, to, junk from, to (percent of the catches). */
        Result result(double[] range) {
            if (error != null) return new Result(false, error);
            double t = 100.0 * nTreasure / n, j = 100.0 * nJunk / n;
            boolean ok = other == 0 && luckMin == luckMax && t >= range[0] && t <= range[1] && j >= range[2] && j <= range[3];
            return new Result(ok, String.format(Locale.ROOT, "luck %.1f to %.1f, %d catches (%d items): treasure %.2f %%, junk %.2f %%, fish %.2f %%, other %d; wanted %s",
                    luckMin, luckMax, n, items, t, j, 100.0 * nFish / n, other, Arrays.toString(range)));
        }
    }
}
