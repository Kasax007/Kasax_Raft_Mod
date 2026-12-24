package net.kasax.raft.content.decor.client.aquarium;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.kasax.raft.Raft;
import net.kasax.raft.content.decor.aquarium.AquariumBlock;
import net.kasax.raft.content.decor.mixin.IdMapperAccessor;
import net.minecraft.core.IdMapper;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;

/**
 * Playing on a server that still has Beach Craft 3.4.16 or older. There the aquarium has one state, since 3.4.17 it has
 * thousands. A server sends blocks as numbers that count the states of all blocks one after the other, and Fabric puts
 * the blocks in the server's order but does not compare how many states they have: every block behind the aquarium would
 * be taken for another one. So on such a server the aquarium counts as the one state it has there, the old look. When
 * the player leaves, Fabric counts all of them again.
 */
public final class OlderServer {
    private static final Identifier AQUARIUM = Raft.id("aquarium");
    private static boolean older;

    private OlderServer() {
    }

    /**
     * Before Fabric uses the names of the server: while it does, it adds what only the player has to the same lists.
     *
     * @param names what the server knows, by registry
     */
    public static void joining(Map<Identifier, Object2IntMap<Identifier>> names) {
        // the window of the aquarium came together with its states
        older = knows(names, Registries.BLOCK) && !knows(names, Registries.MENU);
    }

    /** After Fabric has put everything in the order of the server. */
    public static void joined() {
        if (!older) return;
        IdMapper<BlockState> states = Block.BLOCK_STATE_REGISTRY;
        IdMapperAccessor mapper = (IdMapperAccessor) (Object) states;
        mapper.raft$ids().clear();
        mapper.raft$values().clear();
        mapper.raft$setNextId(0);
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block instanceof AquariumBlock) states.add(block.defaultBlockState());
            else block.getStateDefinition().getPossibleStates().forEach(states::add);
        }
        Raft.LOGGER.info("This server has an older Beach Craft: its aquariums have the old look");
    }

    private static boolean knows(Map<Identifier, Object2IntMap<Identifier>> names, ResourceKey<? extends Registry<?>> registry) {
        Object2IntMap<Identifier> entries = names.get(registry.identifier());
        return entries != null && entries.containsKey(AQUARIUM);
    }
}
