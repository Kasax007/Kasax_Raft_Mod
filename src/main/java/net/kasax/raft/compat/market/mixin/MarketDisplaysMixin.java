package net.kasax.raft.compat.market.mixin;

import net.kasax.raft.Raft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Farming for Blockheads + Not Enough Recipe Book: keeps the Market's offers.
 * Only applied when both mods are installed (MarketCompatPlugin).
 * <p>
 * NERB saves the work of building recipe book entries: unless its mode is DISCOVERED, it makes
 * {@code RecipeManager.finalizeRecipeLoading} keep no recipe displays at all. The Farming for Blockheads Market builds the
 * list it sends to the player from exactly these displays ({@code listDisplaysForRecipe}), so the Market opened empty, and
 * paying an emerald gave the first offer of the recipe list (Nether Agave).
 * <p>
 * Fix: when the display list came out empty, build the displays of the Market recipes alone. All other recipes stay
 * without displays, as NERB wants.
 */
@Mixin(RecipeManager.class)
public abstract class MarketDisplaysMixin {
    @Shadow
    @Final
    private RecipeMap recipes;
    @Shadow
    private List<RecipeManager.ServerDisplayInfo> allDisplays;
    @Shadow
    private Map<ResourceKey<Recipe<?>>, List<RecipeManager.ServerDisplayInfo>> recipeToDisplay;

    @Shadow
    private static List<RecipeManager.ServerDisplayInfo> unpackRecipeInfo(Iterable<RecipeHolder<?>> recipes, FeatureFlagSet enabledFeatures) {
        throw new AssertionError();
    }

    @Inject(method = "finalizeRecipeLoading", at = @At("TAIL"))
    private void raft$keepMarketDisplays(FeatureFlagSet enabledFeatures, CallbackInfo ci) {
        if (!allDisplays.isEmpty()) {
            return; // displays were built (NERB in DISCOVERED mode): nothing to do
        }
        List<RecipeHolder<?>> market = new ArrayList<>();
        for (RecipeHolder<?> holder : recipes.values()) {
            Identifier type = BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType());
            if (type != null && type.getNamespace().equals("farmingforblockheads")) {
                market.add(holder);
            }
        }
        if (market.isEmpty()) {
            return;
        }
        allDisplays = unpackRecipeInfo(market, enabledFeatures);
        recipeToDisplay = allDisplays.stream().collect(Collectors.groupingBy(info -> info.parent().id(), IdentityHashMap::new, Collectors.toList()));
        Raft.LOGGER.info("Farming for Blockheads compatibility: kept {} Market offers ({} recipes) that Not Enough Recipe Book leaves out",
                allDisplays.size(), market.size());
    }
}
