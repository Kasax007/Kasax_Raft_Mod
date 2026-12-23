package net.kasax.raft.content.decor.aquarium;

import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.kasax.raft.content.decor.block.DecorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The aquarium. Tanks that touch are one big tank: no frame and no glass between them, one floor of sand, one menu with
 * the slots of all of them. Fish in buckets and decorations can be put in; while there are none it looks as it always
 * did, with its painted fish and plants (the default state is the old block without properties). See {@link AquariumShape}
 * for how it joins, {@link AquariumBlockEntity} for what is in it.
 */
public class AquariumBlock extends DecorBlock implements EntityBlock {
    /** There are real animals somewhere in the big tank (no painted ones then). */
    public static final BooleanProperty FISH = BooleanProperty.create("fish");
    /** There are real decorations somewhere in the big tank (no painted plants then). */
    public static final BooleanProperty DECORATION = BooleanProperty.create("decoration");

    public AquariumBlock(Properties properties, Config config) {
        super(properties, config);
    }

    @Override
    protected BlockState defaultState(BlockState state) {
        for (BooleanProperty property : AquariumShape.SIDE) state = state.setValue(property, false);
        for (BooleanProperty property : AquariumShape.CORNER) state = state.setValue(property, false);
        return state.setValue(AquariumShape.UP, false).setValue(AquariumShape.DOWN, false)
                .setValue(FISH, false).setValue(DECORATION, false);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(AquariumShape.SIDE).add(AquariumShape.CORNER).add(AquariumShape.UP, AquariumShape.DOWN, FISH, DECORATION);
    }

    /** The look without contents, for places that draw the block but not what is in it (a raft at sea). */
    public static BlockState painted(BlockState state) {
        return state.setValue(FISH, false).setValue(DECORATION, false);
    }

    // ------------------------------------------------------------------------------------------------- joining
    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) return null;
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        state = AquariumShape.join(state, level, pos);
        for (Direction direction : Direction.values()) {
            if (!state.getValue(AquariumShape.property(direction))) continue;
            BlockState beside = level.getBlockState(pos.relative(direction));
            if (!(beside.getBlock() instanceof AquariumBlock)) continue;
            state = state.setValue(FISH, state.getValue(FISH) || beside.getValue(FISH))
                    .setValue(DECORATION, state.getValue(DECORATION) || beside.getValue(DECORATION));
        }
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction directionToNeighbour, BlockPos neighbourPos, BlockState neighbourState,
                                     RandomSource random) {
        state = super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
        // a tank across a corner tells its neighbours only, and those change then too: always look at all of them
        BlockState joined = AquariumShape.join(state, level, pos);
        if (joined != state) ticks.scheduleTick(pos, this, 1);
        return joined;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(this)) level.scheduleTick(pos, this, 1);
    }

    /** One tick after something changed: a copied tank may not fit its new place, and the big tank may be another one. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState joined = AquariumShape.join(state, level, pos);
        if (joined != state) level.setBlock(pos, joined, Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof AquariumBlockEntity tank) tank.tell();
        AquariumGroup.refresh(level, pos, false);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return AquariumShape.rotate(super.rotate(state, rotation), rotation);
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return AquariumShape.mirror(super.mirror(state, mirror), mirror);
    }

    // ------------------------------------------------------------------------------------------------- look
    /**
     * Between two joined tanks nothing is drawn, but where only one of them has a floor or a lid there, its edge stays
     * (steps and overhangs).
     */
    @Override
    protected boolean skipRendering(BlockState state, BlockState neighbour, Direction direction) {
        return neighbour.is(this) && state.getValue(AquariumShape.property(direction))
                && (state.getValue(AquariumShape.DOWN) || !neighbour.getValue(AquariumShape.DOWN))
                && (state.getValue(AquariumShape.UP) || !neighbour.getValue(AquariumShape.UP));
    }

    /** One can look through it: it hides nothing beside it, whatever a culling mod makes of its full shape. */
    @Override
    protected VoxelShape getOcclusionShape(BlockState state) {
        return Shapes.empty();
    }

    // ------------------------------------------------------------------------------------------------- use
    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                          InteractionHand hand, BlockHitResult hit) {
        // with another tank in the hand one builds on, also without sneaking
        if (stack.is(asItem())) return InteractionResult.PASS;
        AquariumItems.Kind kind = AquariumItems.kindOf(stack);
        AquariumBlockEntity tank = kind == null ? null : AquariumGroup.nextFree(level, pos, kind);
        // (into a locked one nothing can be put either: the empty hand is told about the lock)
        if (tank == null || !tank.canOpen(player)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (level instanceof ServerLevel server) {
            Item item = stack.getItem();
            ItemStack one = stack.consumeAndReturn(1, player);
            tank.insert(one, kind);
            player.awardStat(Stats.ITEM_USED.get(item));
            splash(server, tank.getBlockPos(), one, kind);
        }
        return InteractionResult.SUCCESS;
    }

    private static void splash(ServerLevel level, BlockPos tank, ItemStack stack, AquariumItems.Kind kind) {
        level.playSound(null, tank, AquariumItems.insertSound(stack, kind), SoundSource.BLOCKS, 0.8F, 1.0F);
        level.playSound(null, tank, SoundEvents.BUBBLE_POP, SoundSource.BLOCKS, 0.7F, 0.9F + level.getRandom().nextFloat() * 0.3F);
        double x = tank.getX() + 0.5;
        double z = tank.getZ() + 0.5;
        level.sendParticles(ParticleTypes.SPLASH, x, tank.getY() + 1.0, z, 8, 0.2, 0.02, 0.2, 0.0);
        level.sendParticles(ParticleTypes.BUBBLE_POP, x, tank.getY() + 0.6, z, 10, 0.2, 0.2, 0.2, 0.01);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel) player.openMenu(getMenuProvider(state, level, pos));
        return InteractionResult.SUCCESS;
    }

    @Override
    protected @Nullable MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof AquariumBlockEntity tank ? new Provider(tank) : null;
    }

    /** Opens the menu of the big tank and tells the client how many tanks it shows. */
    private static final class Provider implements ExtendedMenuProvider<Integer> {
        private final AquariumBlockEntity clicked;
        private int shown;

        private Provider(AquariumBlockEntity clicked) {
            this.clicked = clicked;
        }

        @Override
        public Component getDisplayName() {
            return clicked.getCustomName() == null && shown > 1 ? Component.translatable("container.raft.aquarium.large")
                    : clicked.getDisplayName();
        }

        @Override
        public @Nullable AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
            AbstractContainerMenu menu = clicked.createMenu(containerId, inventory, player);
            if (menu instanceof AquariumMenu aquarium) shown = aquarium.tanks();
            return menu;
        }

        @Override
        public Integer getScreenOpeningData(ServerPlayer player) {
            return shown;
        }
    }

    // ------------------------------------------------------------------------------------------------- block entity
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AquariumBlockEntity(pos, state);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        Containers.updateNeighboursAfterDestroy(state, level, pos);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
        return AquariumGroup.comparatorSignal(level, pos);
    }
}
