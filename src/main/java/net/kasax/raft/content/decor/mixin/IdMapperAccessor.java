package net.kasax.raft.content.decor.mixin;

import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import net.minecraft.core.IdMapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** To count the block states anew on an older server, see {@link net.kasax.raft.content.decor.client.aquarium.OlderServer}. */
@Mixin(IdMapper.class)
public interface IdMapperAccessor {
    @Accessor("nextId")
    void raft$setNextId(int id);

    @Accessor("tToId")
    Reference2IntMap<?> raft$ids();

    @Accessor("idToT")
    List<?> raft$values();
}
