package net.kasax.raft.content.decor.aquarium;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.kasax.raft.Raft;
import net.kasax.raft.content.decor.DecorBlocks;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The slots of a whole big tank: first all slots for animals, then all for decorations, then the player's inventory.
 * They are in the order "first slot of every tank, second slot of every tank ...", so that filling them from the front
 * spreads things over the tank. Every slot is a slot of one block. More than nine tanks are shown in pages; the slots of
 * all pages lie in the same places, the client shows those of its page. The menu closes when the tank changes.
 */
public class AquariumMenu extends AbstractContainerMenu {
    /** Tanks (and so three times as many slots of each kind) per page. */
    public static final int TANKS_PER_PAGE = 9;
    public static final int SLOTS_PER_PAGE = TANKS_PER_PAGE * AquariumBlockEntity.SLOTS_PER_KIND;
    /** Where the picture of the tank with the slots begins in the window. */
    public static final int TANK_TOP = 17;

    private static final Identifier FISH_ICON = Raft.id("container/slot/aquarium_fish");
    private static final Identifier DECORATION_ICON = Raft.id("container/slot/aquarium_decoration");

    private final int tanks;
    private final @Nullable AquariumBlockEntity clicked;
    private final @Nullable LongArrayList positions;
    private final @Nullable List<AquariumBlockEntity> shown;
    private int checked;
    private int page;

    /** Client. */
    public AquariumMenu(int containerId, Inventory inventory, Integer tanks) {
        this(containerId, inventory, tanks, null, null, null);
    }

    /** Server. */
    AquariumMenu(int containerId, Inventory inventory, AquariumBlockEntity clicked) {
        this(containerId, inventory, clicked, AquariumGroup.menuTanks(clicked.getLevel(), clicked.getBlockPos()));
    }

    private AquariumMenu(int containerId, Inventory inventory, AquariumBlockEntity clicked, LongArrayList positions) {
        this(containerId, inventory, clicked, positions, AquariumGroup.blockEntities(clicked.getLevel(), positions));
    }

    private AquariumMenu(int containerId, Inventory inventory, AquariumBlockEntity clicked, LongArrayList positions,
                         List<AquariumBlockEntity> shown) {
        this(containerId, inventory, shown.size(), clicked, positions, shown);
    }

    private AquariumMenu(int containerId, Inventory inventory, int tanks, @Nullable AquariumBlockEntity clicked,
                         @Nullable LongArrayList positions, @Nullable List<AquariumBlockEntity> shown) {
        super(DecorBlocks.AQUARIUM_MENU, containerId);
        this.tanks = Math.clamp(tanks, 1, AquariumGroup.MENU_TANKS);
        this.clicked = clicked;
        this.positions = positions;
        this.shown = shown;
        this.checked = clicked == null ? 0 : AquariumBlockEntity.changes(clicked.getLevel());
        SimpleContainer client = shown == null ? new SimpleContainer(this.tanks * AquariumBlockEntity.SLOTS) : null;
        for (AquariumItems.Kind kind : AquariumItems.Kind.values()) {
            for (int i = 0; i < slotsPerKind(); i++) {
                int tank = i % this.tanks;
                int slot = AquariumBlockEntity.firstSlot(kind) + i / this.tanks;
                int x = slotX(i);
                int y = slotY(kind, i);
                addSlot(shown == null ? new TankSlot(kind, i, client, tank * AquariumBlockEntity.SLOTS + slot, x, y)
                        : new TankSlot(kind, i, shown.get(tank), slot, x, y));
            }
        }
        addStandardInventorySlots(inventory, 8, height() - 82);
    }

    // ------------------------------------------------------------------------------------------------- layout
    public int tanks() {
        return tanks;
    }

    public int slotsPerKind() {
        return tanks * AquariumBlockEntity.SLOTS_PER_KIND;
    }

    public int pages() {
        return (tanks + TANKS_PER_PAGE - 1) / TANKS_PER_PAGE;
    }

    /** Rows of slots of each kind: as few as possible, all of the same length. */
    public int rows() {
        if (tanks <= 3) return 1;
        return tanks == 4 || tanks == 6 ? 2 : 3;
    }

    public int columns() {
        return tanks >= TANKS_PER_PAGE ? 9 : slotsPerKind() / rows();
    }

    public int height() {
        return 126 + rows() * 36;
    }

    private int slotX(int index) {
        return 8 + (9 - columns()) * 9 + index % SLOTS_PER_PAGE % columns() * 18;
    }

    private int slotY(AquariumItems.Kind kind, int index) {
        int top = kind == AquariumItems.Kind.FISH ? TANK_TOP + 5 : TANK_TOP + 8 + rows() * 18;
        return top + index % SLOTS_PER_PAGE / columns() * 18;
    }

    /** Client: the page that is shown. */
    public int page() {
        return page;
    }

    public void page(int page) {
        this.page = Math.clamp(page, 0, pages() - 1);
    }

    // ------------------------------------------------------------------------------------------------- moving items
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        int own = slotsPerKind() * 2;
        ItemStack stack = slot.getItem();
        if (index < own) {
            ItemStack result = stack.copy();
            if (!moveItemStackTo(stack, own, slots.size(), true)) return ItemStack.EMPTY;
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, result);
            else slot.setChanged();
            slot.onTake(player, stack);
            return result;
        }
        // one of a kind per click, even from a stack: the empty result says that there is nothing more to do
        AquariumItems.Kind kind = AquariumItems.kindOf(stack);
        if (kind == null) return ItemStack.EMPTY;
        int first = kind == AquariumItems.Kind.FISH ? 0 : slotsPerKind();
        for (int i = first; i < first + slotsPerKind(); i++) {
            Slot free = slots.get(i);
            if (free.hasItem()) continue;
            free.setByPlayer(stack.split(1));
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
            else slot.setChanged();
            return ItemStack.EMPTY;
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        if (clicked == null || positions == null || shown == null) return true;
        if (clicked.isRemoved() || !Container.stillValidBlockEntity(clicked, player)) return false;
        Level level = clicked.getLevel();
        // a chunk that is about to go may be saved already: what was taken out of a tank there would be in it again later
        if (!AquariumGroup.areLoaded(level, positions)) return false;
        int changes = AquariumBlockEntity.changes(level);
        if (changes != checked) {
            // some tank came, went or changed: are these still the same blocks of the same big tank?
            if (!AquariumGroup.menuTanks(level, clicked.getBlockPos()).equals(positions)) return false;
            for (AquariumBlockEntity tank : shown) {
                if (tank.isRemoved()) return false;
            }
            checked = changes;
        }
        return true;
    }

    /** A slot of one tank: one animal or one decoration. */
    public class TankSlot extends Slot {
        public final AquariumItems.Kind kind;
        private final int page;

        private TankSlot(AquariumItems.Kind kind, int index, Container container, int slot, int x, int y) {
            super(container, slot, x, y);
            this.kind = kind;
            this.page = index / SLOTS_PER_PAGE;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return AquariumItems.kindOf(stack) == kind;
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        /** A faint fish or coral in an empty slot. */
        @Override
        public Identifier getNoItemIcon() {
            return kind == AquariumItems.Kind.FISH ? FISH_ICON : DECORATION_ICON;
        }

        /** On the server every slot counts, whatever page the client looks at. */
        @Override
        public boolean isActive() {
            return clicked != null || page == AquariumMenu.this.page;
        }
    }
}
