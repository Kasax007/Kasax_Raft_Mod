package net.kasax.raft.content.decor.aquarium;

import net.kasax.raft.content.decor.DecorBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What lies in one tank: three animals (in their buckets) and three decorations, one item per slot. It does not tick;
 * clients get the contents with the chunk and again whenever they change. The big tank it belongs to is an
 * {@link AquariumGroup}.
 */
public class AquariumBlockEntity extends BaseContainerBlockEntity {
    public static final int SLOTS_PER_KIND = 3;
    public static final int SLOTS = SLOTS_PER_KIND * 2;

    /**
     * Counted up whenever a tank comes, goes or gets other contents, separately for the server and the client of a
     * game: open menus and the drawn tanks look again when the number is another one.
     */
    private static volatile int serverChanges;
    private static volatile int clientChanges;

    private NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    /** Server only: the contents as they were last sent to the clients; null when that is not known. */
    private @Nullable List<ItemStack> told;
    /** Client only: what the renderer keeps for the big tank this one belongs to. */
    public @Nullable Object scene;

    public AquariumBlockEntity(BlockPos pos, BlockState state) {
        super(DecorBlocks.AQUARIUM_ENTITY, pos, state);
    }

    public static int changes(Level level) {
        return level.isClientSide() ? clientChanges : serverChanges;
    }

    private void noteChange() {
        if (level == null) return;
        if (level.isClientSide()) {
            clientChanges++;
        } else {
            serverChanges++;
        }
    }

    // ------------------------------------------------------------------------------------------------- slots
    /** Slots 0 to 2 are for animals, 3 to 5 for decorations. */
    static AquariumItems.Kind kindOfSlot(int slot) {
        return slot < SLOTS_PER_KIND ? AquariumItems.Kind.FISH : AquariumItems.Kind.DECORATION;
    }

    static int firstSlot(AquariumItems.Kind kind) {
        return kind == AquariumItems.Kind.FISH ? 0 : SLOTS_PER_KIND;
    }

    int count(AquariumItems.Kind kind) {
        int first = firstSlot(kind);
        int count = 0;
        for (int i = first; i < first + SLOTS_PER_KIND; i++) {
            if (!items.get(i).isEmpty()) count++;
        }
        return count;
    }

    /** Puts one item into the first free slot of its kind. */
    boolean insert(ItemStack one, AquariumItems.Kind kind) {
        int first = firstSlot(kind);
        for (int i = first; i < first + SLOTS_PER_KIND; i++) {
            if (items.get(i).isEmpty()) {
                setItem(i, one);
                return true;
            }
        }
        return false;
    }

    @Override
    public int getContainerSize() {
        return SLOTS;
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    /** For hoppers and item pipes: only into a free slot (some of them would stack without asking for the limit). */
    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return AquariumItems.kindOf(stack) == kindOfSlot(slot) && items.get(slot).isEmpty();
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    public void clearContent() {
        super.clearContent();
        setChanged();
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (level != null && !level.isClientSide()) {
            serverChanges++;
            // the clients, the other blocks of the big tank and their comparators: once per tick, however much changes
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
            // (after /tick freeze, or too far from everybody for the simulation, there is no such tick for a while)
            if (level.tickRateManager().isFrozen() || !level.shouldTickBlocksAt(worldPosition)) tell();
        }
    }

    /**
     * Sends the contents to the clients if they are not the same as the last time. Hoppers and pipes often take something
     * out only to put it back, in every tick; nobody has to hear of that.
     */
    void tell() {
        if (level == null || isAsTold()) return;
        told = items.stream().map(ItemStack::copy).toList();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private boolean isAsTold() {
        if (told == null) return false;
        for (int i = 0; i < SLOTS; i++) {
            if (!ItemStack.matches(told.get(i), items.get(i))) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------- menu
    /** A lock on one of the tanks (a command can put one on) is one for the big tank, like that of half a double chest. */
    @Override
    public boolean canOpen(Player player) {
        for (AquariumBlockEntity tank : AquariumGroup.blockEntities(level, AquariumGroup.menuTanks(level, worldPosition))) {
            if (!tank.hasKeyIn(player)) return false;
        }
        return true;
    }

    private boolean hasKeyIn(Player player) {
        return super.canOpen(player);
    }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("container.raft.aquarium");
    }

    @Override
    protected AbstractContainerMenu createMenu(int containerId, Inventory inventory) {
        return new AquariumMenu(containerId, inventory, this);
    }

    // ------------------------------------------------------------------------------------------------- data
    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(input, items);
        noteChange();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ContainerHelper.saveAllItems(output, items);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // a client may get this with the chunk in the middle of a change
        if (!isAsTold()) told = null;
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        noteChange();
        if (level.isClientSide()) {
            // a tank without one gets its block entity when it is first asked for: its chunk may have been drawn without
            // it, and what swims there would not be seen
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        noteChange();
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        noteChange();
    }

    @Override
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        noteChange();
    }
}
