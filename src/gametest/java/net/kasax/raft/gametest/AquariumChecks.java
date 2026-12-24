package net.kasax.raft.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.kasax.raft.content.decor.aquarium.AquariumBlock;
import net.kasax.raft.content.decor.aquarium.AquariumBlockEntity;
import net.kasax.raft.content.decor.aquarium.AquariumItems;
import net.kasax.raft.content.decor.aquarium.AquariumMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Checks of the aquarium for BcScript (commands as, checkas, fuzz, tanks, light, scene, catalog, drawcost): other players
 * with a window of their own, a storm of random actions during which nothing may be lost or doubled, and a second opinion
 * on how the blocks of a tank have to look and how bright it has to be around them.
 */
final class AquariumChecks {
    /** Other players by name. The fake players of the API are forgotten when nobody else holds on to them. */
    private static final Map<String, FakePlayer> PLAYERS = new TreeMap<>();
    private static boolean listening;

    private AquariumChecks() {
    }

    private static ServerLevel level(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst().level();
    }

    private static Block aquarium() {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("raft", "aquarium"));
    }

    private static boolean isTank(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(aquarium());
    }

    private static String name(ItemStack stack) {
        return stack.isEmpty() ? "nothing" : stack.getCount() + "x" + BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    // ------------------------------------------------------------------------------------------------- other players
    /**
     * A second (third ...) player in survival mode. Nobody plays it, so it does not tick; what the game does for the
     * window of a player in every tick (is it still allowed to be open?) is done here.
     */
    private static FakePlayer player(ServerLevel level, String name) {
        if (!listening) {
            listening = true;
            ServerTickEvents.END_SERVER_TICK.register(server -> PLAYERS.values().forEach(AquariumChecks::tick));
            ServerLifecycleEvents.SERVER_STOPPING.register(server -> PLAYERS.clear());
        }
        return PLAYERS.computeIfAbsent(name, n -> {
            UUID id = UUID.nameUUIDFromBytes(("bctest:" + n).getBytes(StandardCharsets.UTF_8));
            FakePlayer player = FakePlayer.get(level, new GameProfile(id, n));
            player.setGameMode(GameType.SURVIVAL);
            return player;
        });
    }

    /** As in ServerPlayer.tick. */
    private static void tick(ServerPlayer player) {
        player.containerMenu.broadcastChanges();
        if (!player.containerMenu.stillValid(player)) player.closeContainer();
    }

    private static void stand(ServerPlayer player, BlockPos pos) {
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
    }

    /** As in ServerPlayer.openMenu, which does nothing for a fake player. */
    private static boolean open(ServerPlayer player, BlockPos pos) {
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        if (!(player.level().getBlockEntity(pos) instanceof AquariumBlockEntity tank)) return false;
        AbstractContainerMenu menu = tank.createMenu(7, player.getInventory(), player);
        if (menu == null) return false;
        player.containerMenu = menu;
        return true;
    }

    /** As in ServerGamePacketListenerImpl.handleContainerClick. */
    private static boolean click(ServerPlayer player, int slot, int button, ContainerInput input) {
        AbstractContainerMenu menu = player.containerMenu;
        if (!menu.stillValid(player) || slot != -999 && slot != -1 && (slot < 0 || slot >= menu.slots.size())) return false;
        menu.clicked(slot, button, input, player);
        menu.broadcastChanges();
        return true;
    }

    /** The number of a slot of the open menu: "12", or "i3" for slot 3 of the player's own inventory (0 to 8: hotbar). */
    private static int slot(ServerPlayer player, String text) {
        if (!text.startsWith("i")) return Integer.parseInt(text);
        int own = Integer.parseInt(text.substring(1));
        for (Slot slot : player.containerMenu.slots) {
            if (slot.container instanceof Inventory && slot.getContainerSlot() == own) return slot.index;
        }
        throw new IllegalArgumentException("no slot " + text);
    }

    /**
     * What another player does:
     * <pre>
     * open x y z                     opens the window of the tank there (standing on it)
     * give &lt;slot&gt; &lt;item&gt; [count]     gets something into the inventory
     * fill &lt;item&gt;                    gets a stack of it into every free slot of the inventory
     * click &lt;slot&gt; [button] [input]  clicks in the open window (input: pickup, quick_move, swap, throw, pickup_all)
     * use &lt;slot&gt; x y z               right-clicks the block with what is in that slot of the hotbar
     * break x y z                    breaks the block by hand
     * close, clear                   closes the window, empties the inventory
     * </pre>
     */
    static String as(MinecraftServer server, String text) {
        ServerLevel level = level(server);
        String[] a = text.split("\\s+");
        FakePlayer player = player(level, a[0]);
        switch (a[1]) {
            case "open" -> {
                BlockPos pos = pos(a, 2);
                stand(player, pos);
                open(player, pos);
            }
            case "give" -> {
                ItemStack stack = RecipeChecks.stack(server, a[3]);
                if (a.length > 4) stack.setCount(Integer.parseInt(a[4]));
                player.getInventory().setItem(Integer.parseInt(a[2]), stack);
            }
            case "fill" -> {
                for (int i = 0; i < 36; i++) {
                    if (player.getInventory().getItem(i).isEmpty()) {
                        ItemStack stack = RecipeChecks.stack(server, a[2]);
                        stack.setCount(stack.getMaxStackSize());
                        player.getInventory().setItem(i, stack);
                    }
                }
            }
            case "click" -> {
                boolean done = click(player, slot(player, a[2]), a.length > 3 ? Integer.parseInt(a[3]) : 0,
                        a.length > 4 ? ContainerInput.valueOf(a[4].toUpperCase(Locale.ROOT)) : ContainerInput.PICKUP);
                if (!done) return describe(player) + " (the click was not allowed)";
            }
            case "use" -> {
                BlockPos pos = pos(a, 3);
                stand(player, pos);
                player.getInventory().setSelectedSlot(Integer.parseInt(a[2]));
                use(player, pos, Direction.UP);
            }
            case "break" -> {
                BlockPos pos = pos(a, 2);
                stand(player, pos);
                player.gameMode.destroyBlock(pos);
            }
            case "close" -> player.closeContainer();
            case "clear" -> player.getInventory().clearContent();
            default -> throw new IllegalArgumentException(text);
        }
        return describe(player);
    }

    private static BlockPos pos(String[] a, int from) {
        return new BlockPos(Integer.parseInt(a[from]), Integer.parseInt(a[from + 1]), Integer.parseInt(a[from + 2]));
    }

    private static void use(ServerPlayer player, BlockPos pos, Direction side) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).relative(side, 0.5), side, pos, false);
        player.gameMode.useItemOn(player, player.level(), player.getInventory().getSelectedItem(), InteractionHand.MAIN_HAND, hit);
    }

    /** "Ann: AquariumMenu slots 12 items 0:0=1xcod_bucket cursor nothing own 0=3xkelp" */
    static String describe(MinecraftServer server, String name) {
        return describe(player(level(server), name));
    }

    private static String describe(ServerPlayer player) {
        StringBuilder text = new StringBuilder(player.getName().getString()).append(": ");
        if (player.containerMenu == player.inventoryMenu) {
            text.append("no window");
        } else {
            int slots = 0;
            StringBuilder items = new StringBuilder();
            for (Slot slot : player.containerMenu.slots) {
                if (slot.container instanceof Inventory) continue;
                slots++;
                if (slot.hasItem()) items.append(' ').append(slot.index).append(':').append(slot.getContainerSlot()).append('=').append(name(slot.getItem()));
            }
            text.append(player.containerMenu.getClass().getSimpleName()).append(" slots ").append(slots).append(" items").append(items)
                    .append(" cursor ").append(name(player.containerMenu.getCarried()));
        }
        text.append(" own");
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) text.append(' ').append(i).append('=').append(name(stack));
        }
        return text.append(" end").toString();
    }

    // ------------------------------------------------------------------------------------------------- how it has to be
    /** What a tank is and holds, to compare the client with the server. */
    record Tank(BlockState state, List<ItemStack> items) {
        static Tank of(Level level, BlockPos pos) {
            List<ItemStack> items = new ArrayList<>();
            if (level.getBlockEntity(pos) instanceof AquariumBlockEntity tank) {
                for (int i = 0; i < tank.getContainerSize(); i++) items.add(tank.getItem(i).copy());
            }
            return new Tank(level.getBlockState(pos), items);
        }

        boolean matches(Tank other) {
            if (state != other.state || items.size() != other.items.size()) return false;
            for (int i = 0; i < items.size(); i++) {
                if (!same(items.get(i), other.items.get(i))) return false;
            }
            return true;
        }
    }

    /**
     * The same item, as many, with the same data. ItemStack.matches also compares what every item of its kind has from the
     * start, and with a dedicated server in the same program that is made anew for the client's registries when it joins.
     */
    static boolean same(ItemStack one, ItemStack other) {
        return one.getItem() == other.getItem() && one.getCount() == other.getCount()
                && one.getComponentsPatch().equals(other.getComponentsPatch());
    }

    private static final String[] SIDES = {"north", "east", "south", "west"};
    private static final String[] CORNERS = {"north_east", "south_east", "south_west", "north_west"};
    private static final Direction[] DIRECTIONS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private static boolean is(BlockState state, String property) {
        return state.getValue((BooleanProperty) state.getBlock().getStateDefinition().getProperty(property));
    }

    /**
     * Compares every tank in the box with the rules, worked out here a second time: the sides, posts and rails, the marks
     * for real animals and decorations in the whole big tank, and that every slot holds one thing of its kind. Returns
     * what is wrong (at most a few of them); all tanks go into {@code found}.
     */
    static List<String> wrong(MinecraftServer server, BoundingBox box, Map<BlockPos, Tank> found) {
        ServerLevel level = level(server);
        List<String> wrong = new ArrayList<>();
        Map<BlockPos, boolean[]> marks = new HashMap<>();
        for (BlockPos at : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            if (level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) == null || !isTank(level, at)) continue;
            BlockPos pos = at.immutable();
            Tank tank = Tank.of(level, pos);
            found.put(pos, tank);
            if (!marks.containsKey(pos)) mark(level, pos, marks);
            boolean[] side = new boolean[4];
            Map<String, Boolean> rules = new TreeMap<>();
            for (int i = 0; i < 4; i++) rules.put(SIDES[i], side[i] = isTank(level, pos.relative(DIRECTIONS[i])));
            boolean down = isTank(level, pos.below());
            rules.put("down", down);
            rules.put("up", isTank(level, pos.above()));
            for (int i = 0; i < 4; i++) {
                BlockPos beside = pos.relative(DIRECTIONS[i]);
                rules.put(CORNERS[i], side[i] ? side[(i + 1) % 4] && !isTank(level, beside.relative(DIRECTIONS[(i + 1) % 4]))
                        : down && isTank(level, beside.below()));
            }
            rules.put("fish", marks.get(pos)[0]);
            rules.put("decoration", marks.get(pos)[1]);
            rules.forEach((property, value) -> {
                if (is(tank.state, property) != value) wrong.add(pos.toShortString() + " " + property + " is not " + value);
            });
            if (tank.items.size() != 6) wrong.add(pos.toShortString() + " has no block entity");
            for (int i = 0; i < tank.items.size(); i++) {
                ItemStack stack = tank.items.get(i);
                if (stack.isEmpty()) continue;
                if (stack.getCount() != 1 || AquariumItems.kindOf(stack) != (i < 3 ? AquariumItems.Kind.FISH : AquariumItems.Kind.DECORATION)) {
                    wrong.add(pos.toShortString() + " slot " + i + " holds " + name(stack));
                }
            }
        }
        return wrong;
    }

    /** Works out whether there is an animal and a decoration anywhere in the big tank at {@code start}. */
    private static void mark(ServerLevel level, BlockPos start, Map<BlockPos, boolean[]> marks) {
        boolean[] mark = new boolean[2];
        Set<BlockPos> seen = new HashSet<>(Set.of(start));
        ArrayDeque<BlockPos> next = new ArrayDeque<>(seen);
        while (!next.isEmpty()) {
            BlockPos pos = next.poll();
            marks.put(pos, mark);
            List<ItemStack> items = Tank.of(level, pos).items;
            for (int i = 0; i < items.size(); i++) mark[i / 3] |= !items.get(i).isEmpty();
            for (Direction direction : Direction.values()) {
                BlockPos beside = pos.relative(direction);
                if (level.getChunkSource().getChunkNow(beside.getX() >> 4, beside.getZ() >> 4) != null && isTank(level, beside)
                        && seen.add(beside)) next.add(beside);
            }
        }
    }

    /** Where the client has something else than the server. */
    static List<String> differences(Level client, Map<BlockPos, Tank> server) {
        List<String> found = new ArrayList<>();
        server.forEach((pos, tank) -> {
            Tank here = Tank.of(client, pos);
            if (!tank.matches(here)) found.add(pos.toShortString() + " client " + here + " server " + tank);
        });
        return found;
    }

    static String some(List<String> list) {
        return list.size() <= 4 ? list.toString() : list.subList(0, 4) + " and " + (list.size() - 4) + " more";
    }

    // ------------------------------------------------------------------------------------------------- light
    /** Sends the light of all chunks around the player to the client anew; returns how many chunks that are. */
    static int relight(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        ServerLevel level = (ServerLevel) player.level();
        int[] chunks = {0};
        player.getChunkTrackingView().forEach(at -> {
            if (level.getChunkSource().getChunkNow(at.x(), at.z()) == null) return;
            player.connection.send(new ClientboundLightUpdatePacket(at, level.getLightEngine(), null, null));
            chunks[0]++;
        });
        return chunks[0];
    }

    /**
     * The light of the server in a box, compared with what the rules of the game make of the blocks there (worked out here a
     * second time) and with what the client has. The outermost layer of the box is only used as what lies around.
     */
    record Light(BoundingBox box, byte[] sky, byte[] block, List<String> wrong) {
        static Light of(MinecraftServer server, BoundingBox box) {
            ServerLevel level = level(server);
            int places = box.getXSpan() * box.getYSpan() * box.getZSpan();
            Light light = new Light(box, new byte[places], new byte[places], new ArrayList<>());
            for (BlockPos pos : light.all()) {
                light.sky[light.index(pos)] = (byte) level.getBrightness(LightLayer.SKY, pos);
                light.block[light.index(pos)] = (byte) level.getBrightness(LightLayer.BLOCK, pos);
            }
            for (BlockPos pos : BlockPos.betweenClosed(box.minX() + 1, box.minY() + 1, box.minZ() + 1, box.maxX() - 1, box.maxY() - 1, box.maxZ() - 1)) {
                BlockState state = level.getBlockState(pos);
                light.check(level, pos, state, "sky", light.sky, underTheSky(level, pos) ? 15 : 0);
                light.check(level, pos, state, "block", light.block, state.getLightEmission());
            }
            return light;
        }

        private Iterable<BlockPos> all() {
            return BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
        }

        private int index(BlockPos pos) {
            return ((pos.getY() - box.minY()) * box.getZSpan() + pos.getZ() - box.minZ()) * box.getXSpan() + pos.getX() - box.minX();
        }

        /** Every place is as bright as it shines itself, or as the brightest one beside it less what is lost on the way in. */
        private void check(ServerLevel level, BlockPos pos, BlockState state, String kind, byte[] light, int own) {
            int right = own;
            for (Direction direction : Direction.values()) {
                BlockPos beside = pos.relative(direction);
                if (!covered(level.getBlockState(beside), state, direction.getOpposite())) {
                    right = Math.max(right, light[index(beside)] - Math.max(1, state.getLightDampening()));
                }
            }
            int is = light[index(pos)];
            if (is != right) wrong.add("server " + kind + " " + pos.toShortString() + " is " + is + ", not " + right);
        }

        /** Whether nothing gets through between two blocks, on the way from the first to the second. */
        private static boolean covered(BlockState from, BlockState to, Direction way) {
            return Shapes.faceShapeOccludes(LightEngine.getOcclusionShape(from, way), LightEngine.getOcclusionShape(to, way.getOpposite()));
        }

        private static boolean underTheSky(ServerLevel level, BlockPos pos) {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(pos.getX(), level.getMaxY(), pos.getZ());
            BlockState above = Blocks.AIR.defaultBlockState();
            for (; at.getY() >= pos.getY(); at.move(Direction.DOWN)) {
                BlockState state = level.getBlockState(at);
                if (state.getLightDampening() != 0 || covered(above, state, Direction.DOWN)) return false;
                above = state;
            }
            return true;
        }

        /**
         * What is wrong, first on the server and then on the client there; one line for every chunk of the client. Places inside
         * of solid blocks are only counted (hidden): nobody looks in there.
         */
        List<String> compare(Level client, int[] hidden) {
            List<String> found = new ArrayList<>(wrong);
            Map<String, String> chunks = new TreeMap<>();
            Map<String, Integer> times = new HashMap<>();
            hidden[0] = 0;
            for (BlockPos pos : all()) {
                int sky = client.getBrightness(LightLayer.SKY, pos);
                int block = client.getBrightness(LightLayer.BLOCK, pos);
                int i = index(pos);
                if (sky == this.sky[i] && block == this.block[i]) continue;
                if (client.getBlockState(pos).isSolidRender()) {
                    hidden[0]++;
                    continue;
                }
                String chunk = (pos.getX() >> 4) + " " + (pos.getZ() >> 4);
                times.merge(chunk, 1, Integer::sum);
                chunks.putIfAbsent(chunk, pos.toShortString() + " is sky " + sky + " block " + block + ", not " + this.sky[i] + " and " + this.block[i]);
            }
            chunks.forEach((chunk, first) -> found.add("client chunk " + chunk + " in " + times.get(chunk) + " places, " + first));
            return found;
        }
    }

    // ------------------------------------------------------------------------------------------------- what is drawn
    private static Object field(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * What the client draws in the big tank at {@code pos}: "fish cod_bucket=animal snail=item things block item end", and
     * then the states of the blocks. An animal that has not found its way yet is not there; one that is outside the tank
     * is reported.
     */
    static String scene(Minecraft client, BlockPos pos) {
        if (!(client.level.getBlockEntity(pos) instanceof AquariumBlockEntity tank) || tank.scene == null) return "nothing is drawn";
        List<String> fish = new ArrayList<>();
        Object cells = field(tank.scene, "cells");
        for (Object swimmer : (List<?>) field(tank.scene, "swimming")) {
            String item = BuiltInRegistries.ITEM.getKey(((ItemStack) field(swimmer, "stack")).getItem()).getPath();
            net.kasax.raft.content.decor.client.aquarium.Shoal.Fish at = (net.kasax.raft.content.decor.client.aquarium.Shoal.Fish) swimmer;
            boolean inside = ((it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap) cells).containsKey(BlockPos.containing(at.x, at.y, at.z).asLong());
            fish.add(item + (field(swimmer, "animal") != null ? "=animal" : "=item") + (inside ? "" : " OUTSIDE"));
        }
        List<String> things = new ArrayList<>();
        List<String> looks = new ArrayList<>();
        Set<Object> seen = new HashSet<>();
        for (Object list : (Object[]) field(tank.scene, "decorations")) {
            for (Object thing : (List<?>) list) {
                if (!seen.add(thing)) continue;
                boolean item = field(thing, "item") != null;
                things.add(item ? "item" : "block");
                if (!item) looks.add(String.valueOf(field(((Object[]) field(thing, "pieces"))[0], "state")));
            }
        }
        fish.sort(null);
        things.sort(null);
        return "fish " + String.join(" ", fish) + " things " + String.join(" ", things) + " end " + String.join(" ", looks);
    }

    /**
     * What the aquariums around the camera cost the render thread: lets the game's own dispatcher work out and hand over
     * their pictures that many times, without drawing them. Tanks behind the camera count too, so a real frame costs less.
     */
    static String drawCost(Minecraft client, int frames) {
        BlockEntityRenderDispatcher dispatcher = client.getBlockEntityRenderDispatcher();
        CameraRenderState camera = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        List<AquariumBlockEntity> tanks = new ArrayList<>();
        BlockPos middle = BlockPos.containing(camera.pos);
        for (int x = (middle.getX() >> 4) - 4; x <= (middle.getX() >> 4) + 4; x++) {
            for (int z = (middle.getZ() >> 4) - 4; z <= (middle.getZ() >> 4) + 4; z++) {
                for (BlockEntity entity : client.level.getChunk(x, z).getBlockEntities().values()) {
                    if (entity instanceof AquariumBlockEntity tank) tanks.add(tank);
                }
            }
        }
        dispatcher.prepare(camera.pos);
        int drawn = 0;
        long[] took = new long[frames];
        for (int frame = 0; frame < frames; frame++) {
            long start = System.nanoTime();
            SubmitNodeStorage storage = new SubmitNodeStorage();
            PoseStack pose = new PoseStack();
            drawn = 0;
            for (AquariumBlockEntity tank : tanks) {
                BlockEntityRenderState state = dispatcher.tryExtractRenderState(tank, frame % 16 / 16F, null, false);
                if (state == null) continue;
                drawn++;
                pose.pushPose();
                pose.translate(Vec3.atLowerCornerOf(tank.getBlockPos()).subtract(camera.pos));
                dispatcher.submit(state, pose, storage, camera);
                pose.popPose();
            }
            took[frame] = System.nanoTime() - start;
        }
        Arrays.sort(took);
        return String.format(Locale.ROOT, "%d tanks, %d of them drawn: %.0f us per frame in the middle, %.0f us at most of 95 %%",
                tanks.size(), drawn, took[frames / 2] / 1000.0, took[frames * 95 / 100] / 1000.0);
    }

    // ------------------------------------------------------------------------------------------------- everything once
    /**
     * Sets up single tanks with everything that goes into an aquarium, three things in each: rows of {@code perRow} from
     * {@code at} to the east, one above the other. Returns what is where.
     */
    static List<String> catalog(MinecraftServer server, AquariumItems.Kind kind, BlockPos at, int perRow) {
        ServerLevel level = level(server);
        List<Item> items = items(kind);
        List<String> lines = new ArrayList<>();
        int first = kind == AquariumItems.Kind.FISH ? 0 : 3;
        for (int i = 0; i < items.size(); i += 3) {
            int n = i / 3;
            BlockPos pos = at.offset(n % perRow * 2, n / perRow * 2, 0);
            level.setBlock(pos, aquarium().defaultBlockState(), Block.UPDATE_ALL);
            AquariumBlockEntity tank = (AquariumBlockEntity) level.getBlockEntity(pos);
            List<String> names = new ArrayList<>();
            for (int j = i; j < Math.min(i + 3, items.size()); j++) {
                tank.setItem(first + j - i, new ItemStack(items.get(j)));
                names.add(BuiltInRegistries.ITEM.getKey(items.get(j)).toString());
            }
            lines.add("row " + (n / perRow + 1) + " tank " + (n % perRow + 1) + ": " + String.join(", ", names));
        }
        return lines;
    }

    /** Everything that goes into an aquarium, without the test items (ForeignAnimals). */
    private static List<Item> items(AquariumItems.Kind kind) {
        List<Item> items = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (AquariumItems.kindOf(new ItemStack(item)) == kind && !id.getNamespace().equals("othermod") && !id.getPath().startsWith("bctest")) items.add(item);
        }
        return items;
    }

    /** Puts so many animals and things into every aquarium of the box, drawn by lot. Returns how many aquariums there are. */
    static int stock(MinecraftServer server, BoundingBox box, int fish, int things, long seed) {
        ServerLevel level = level(server);
        Random random = new Random(seed);
        List<Item> buckets = items(AquariumItems.Kind.FISH), decorations = items(AquariumItems.Kind.DECORATION);
        int tanks = 0;
        for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            if (!(level.getBlockEntity(pos) instanceof AquariumBlockEntity tank)) continue;
            tanks++;
            for (int i = 0; i < 3; i++) {
                tank.setItem(i, i < fish ? new ItemStack(buckets.get(random.nextInt(buckets.size()))) : ItemStack.EMPTY);
                tank.setItem(3 + i, i < things ? new ItemStack(decorations.get(random.nextInt(decorations.size()))) : ItemStack.EMPTY);
            }
        }
        return tanks;
    }

    // ------------------------------------------------------------------------------------------------- a storm
    /**
     * Two players, two hoppers at each end, pipes and a builder work on the same five by three by five blocks, everything
     * at random. After every single action everything there is has to be there exactly once: in the tanks, the chests and
     * hoppers, the inventories, on the cursors or on the ground.
     */
    static final class Fuzz {
        private static final int WIDE = 5;
        private static final int HIGH = 3;

        private final ServerLevel level;
        private final Random random;
        private final BlockPos corner;
        private final List<BlockPos> cells = new ArrayList<>();
        private final BlockPos[] chests;
        private final BlockPos[] hoppers;
        private final List<FakePlayer> players = new ArrayList<>();
        private final Map<ItemVariant, Integer> all;
        private final Map<String, Integer> done = new TreeMap<>();
        private int number;
        private int ticks;
        private int most;
        String error;

        Fuzz(MinecraftServer server, long seed, BlockPos corner) {
            this.level = level(server);
            this.random = new Random(seed);
            this.corner = corner;
            for (AquariumBlockEntity tank : tanks()) level.setBlock(tank.getBlockPos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            for (BlockPos pos : BlockPos.betweenClosed(corner, corner.offset(WIDE - 1, HIGH - 1, WIDE - 1))) {
                cells.add(pos.immutable());
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            for (ItemEntity item : lying()) item.discard();
            // one chest feeds the tanks from above and one from the side, one is filled from below
            chests = new BlockPos[]{corner.offset(2, HIGH + 1, 2), corner.offset(-1, 2, 1), corner.offset(2, -2, 2)};
            hoppers = new BlockPos[]{corner.offset(2, HIGH, 2), corner.offset(-1, 1, 1), corner.offset(2, -1, 2)};
            for (int i = 0; i < 3; i++) {
                level.setBlock(chests[i], Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
                container(chests[i]).clearContent();
                level.setBlock(hoppers[i], Blocks.HOPPER.defaultBlockState()
                        .setValue(HopperBlock.FACING, i == 1 ? Direction.EAST : Direction.DOWN), Block.UPDATE_ALL);
                container(hoppers[i]).clearContent();
            }
            Item[] buckets = {Items.COD_BUCKET, Items.SALMON_BUCKET, Items.PUFFERFISH_BUCKET, Items.TROPICAL_FISH_BUCKET,
                    Items.AXOLOTL_BUCKET, Items.TADPOLE_BUCKET};
            Item[] things = {Items.TUBE_CORAL, Items.KELP, Items.SEAGRASS, item("raft:seashell"), item("raft:pearl"), item("raft:gold_coin")};
            for (int p = 0; p < 2; p++) {
                FakePlayer player = player(level, p == 0 ? "Ann" : "Ben");
                if (player.containerMenu != player.inventoryMenu) player.closeContainer();
                player.getInventory().clearContent();
                stand(player, corner.offset(2, 0, 2));
                players.add(player);
                for (int i = 0; i < 6; i++) player.getInventory().setItem(i, numbered(buckets[random.nextInt(6)]));
                for (int i = 6; i < 12; i++) player.getInventory().setItem(i, numbered(things[random.nextInt(6)]));
                player.getInventory().setItem(12, new ItemStack(Items.KELP, 40));
                player.getInventory().setItem(13, new ItemStack(Items.TUBE_CORAL, 40));
            }
            // the second one has hardly any room
            for (int i = 16; i < 36; i++) players.get(1).getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
            for (int i = 0; i < 27; i++) {
                container(chests[i % 2]).setItem(i / 2, i % 3 == 2 ? new ItemStack(things[i % 6], 3) : numbered(i % 3 == 0 ? buckets[random.nextInt(6)] : things[random.nextInt(6)]));
            }
            for (int i = 0; i < 12; i++) build(cells.get(random.nextInt(cells.size())));
            all = count();
        }

        private static Item item(String id) {
            return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
        }

        private ItemStack numbered(Item item) {
            ItemStack stack = new ItemStack(item);
            CompoundTag tag = new CompoundTag();
            tag.putInt("number", ++number);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            return stack;
        }

        private Container container(BlockPos pos) {
            return (Container) level.getBlockEntity(pos);
        }

        private List<ItemEntity> lying() {
            return level.getEntitiesOfClass(ItemEntity.class, new AABB(corner).inflate(32));
        }

        /** All of them, also those that somebody has put beside or on top of the others (an aquarium in the hand). */
        private List<AquariumBlockEntity> tanks() {
            List<AquariumBlockEntity> tanks = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(corner.offset(-3, -3, -3), corner.offset(WIDE + 2, HIGH + 2, WIDE + 2))) {
                if (isTank(level, pos) && level.getBlockEntity(pos) instanceof AquariumBlockEntity tank) tanks.add(tank);
            }
            return tanks;
        }

        /** Everything there is. The aquariums themselves come and go here, they do not count. */
        private Map<ItemVariant, Integer> count() {
            Map<ItemVariant, Integer> count = new HashMap<>();
            for (AquariumBlockEntity tank : tanks()) add(count, tank);
            for (BlockPos pos : chests) add(count, container(pos));
            for (BlockPos pos : hoppers) add(count, container(pos));
            for (FakePlayer player : players) {
                add(count, player.getInventory());
                add(count, player.containerMenu.getCarried());
            }
            for (ItemEntity item : lying()) add(count, item.getItem());
            return count;
        }

        private static void add(Map<ItemVariant, Integer> count, Container container) {
            for (int i = 0; i < container.getContainerSize(); i++) add(count, container.getItem(i));
        }

        private static void add(Map<ItemVariant, Integer> count, ItemStack stack) {
            if (!stack.isEmpty() && !stack.is(aquarium().asItem())) count.merge(ItemVariant.of(stack), stack.getCount(), Integer::sum);
        }

        private BlockPos tank() {
            List<BlockPos> tanks = cells.stream().filter(pos -> isTank(level, pos)).toList();
            return tanks.isEmpty() ? null : tanks.get(random.nextInt(tanks.size()));
        }

        private void build(BlockPos pos) {
            if (level.getBlockState(pos).isAir()) level.setBlock(pos, aquarium().defaultBlockState(), Block.UPDATE_ALL);
        }

        void tick(int actions) {
            if (error != null) return;
            ticks++;
            // nothing falls out of reach, and the blocks of the builder do not fill the inventories
            for (ItemEntity item : lying()) {
                if (item.getItem().is(aquarium().asItem())) item.discard();
                else if (item.getY() < corner.getY() - 0.5 || item.position().distanceTo(Vec3.atCenterOf(corner.offset(2, 1, 2))) > 7) {
                    item.setPos(corner.getX() + 2.5, corner.getY() + HIGH + 2.5, corner.getZ() + 2.5);
                    item.setDeltaMovement(Vec3.ZERO);
                }
            }
            for (FakePlayer player : players) {
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    if (player.getInventory().getItem(i).is(aquarium().asItem())) player.getInventory().setItem(i, ItemStack.EMPTY);
                }
            }
            check("the tick before");
            for (int i = 0; i < actions && error == null; i++) {
                String action;
                try {
                    action = act();
                } catch (Throwable t) {
                    BcScript.LOG.error("[bctest] fuzz", t);
                    error = "tick " + ticks + ": " + t;
                    return;
                }
                done.merge(action.split(" ")[0], 1, Integer::sum);
                check(action);
            }
        }

        private void check(String action) {
            if (error != null) return;
            Map<ItemVariant, Integer> now = count();
            if (!now.equals(all)) {
                List<String> changes = new ArrayList<>();
                Set<ItemVariant> kinds = new HashSet<>(all.keySet());
                kinds.addAll(now.keySet());
                for (ItemVariant kind : kinds) {
                    int was = all.getOrDefault(kind, 0), is = now.getOrDefault(kind, 0);
                    if (was != is) changes.add(kind + ": " + was + " -> " + is);
                }
                error = "tick " + ticks + " after " + action + ": " + some(changes);
                return;
            }
            int filled = 0;
            for (AquariumBlockEntity tank : tanks()) {
                for (int i = 0; i < tank.getContainerSize(); i++) {
                    ItemStack stack = tank.getItem(i);
                    if (stack.isEmpty()) continue;
                    filled++;
                    if (stack.getCount() != 1 || AquariumItems.kindOf(stack) != (i < 3 ? AquariumItems.Kind.FISH : AquariumItems.Kind.DECORATION)) {
                        error = "tick " + ticks + " after " + action + ": slot " + i + " holds " + name(stack);
                    }
                }
            }
            most = Math.max(most, filled);
            for (FakePlayer player : players) {
                // a window that may stay open shows what is in the world, not something that has been taken away
                if (!(player.containerMenu instanceof AquariumMenu menu) || !menu.stillValid(player)) continue;
                for (Slot slot : menu.slots) {
                    if (slot.container instanceof BlockEntity shown && level.getBlockEntity(shown.getBlockPos()) != shown) {
                        error = "tick " + ticks + " after " + action + ": " + player.getName().getString() + " sees a block that is gone";
                    }
                }
            }
        }

        private String act() {
            FakePlayer player = players.get(random.nextInt(2));
            AbstractContainerMenu menu = player.containerMenu;
            boolean window = menu != player.inventoryMenu;
            int what = random.nextInt(100);
            if (what < 50 && window) return clickSomewhere(player, menu);
            if (what < 58) {
                BlockPos pos = tank();
                if (pos == null) return "nothing";
                stand(player, corner.offset(2, 0, 2));
                return open(player, pos) ? "open" : "nothing";
            }
            if (what < 60) {
                if (window) player.closeContainer();
                return "close";
            }
            if (what < 70) {
                BlockPos pos = tank();
                if (pos == null) return "nothing";
                player.getInventory().setSelectedSlot(random.nextInt(9));
                use(player, pos, Direction.UP);
                return "use";
            }
            if (what < 76) {
                BlockPos pos = cells.get(random.nextInt(cells.size()));
                build(pos);
                return "build " + pos.toShortString();
            }
            if (what < 80) {
                BlockPos pos = tank();
                if (pos == null) return "nothing";
                switch (random.nextInt(4)) {
                    case 0 -> player.gameMode.destroyBlock(pos);
                    case 1 -> level.destroyBlock(pos, true);
                    case 2 -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    default -> level.setBlock(pos, Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), Block.UPDATE_ALL);
                }
                if (!level.getBlockState(pos).isAir()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                return "break " + pos.toShortString();
            }
            if (what < 88) {
                for (ItemEntity item : lying()) {
                    if (random.nextInt(3) == 0) continue;
                    item.setNoPickUpDelay();
                    if (!item.isRemoved()) item.playerTouch(players.get(random.nextInt(2)));
                }
                return "pickup";
            }
            if (what < 96) return pipe();
            if (what < 98) {
                // away for a moment: the window closes when the game looks
                player.setPos(corner.getX() + 20, corner.getY(), corner.getZ());
                boolean valid = window && menu.stillValid(player);
                if (valid) throw new IllegalStateException("the window stays open far away");
                if (window) AquariumChecks.tick(player);
                stand(player, corner.offset(2, 0, 2));
                return "away";
            }
            // from the lowest chest back to the others, so that the hoppers never run dry
            Container from = container(chests[2]), to = container(chests[random.nextInt(2)]);
            for (int i = 0; i < from.getContainerSize(); i++) {
                if (from.getItem(i).isEmpty()) continue;
                for (int j = 0; j < to.getContainerSize(); j++) {
                    if (!to.getItem(j).isEmpty()) continue;
                    to.setItem(j, from.removeItemNoUpdate(i));
                    break;
                }
            }
            return "carry";
        }

        private String clickSomewhere(FakePlayer player, AbstractContainerMenu menu) {
            int slot = random.nextInt(12) == 0 ? -999 : random.nextInt(menu.slots.size());
            // mostly where something can happen
            for (int i = 0; i < 4 && slot >= 0 && !menu.slots.get(slot).hasItem() && menu.getCarried().isEmpty(); i++) slot = random.nextInt(menu.slots.size());
            int what = random.nextInt(20);
            if (what < 8) return clicked(player, slot, random.nextInt(2), ContainerInput.PICKUP);
            if (slot < 0) return "nothing";
            if (what < 13) return clicked(player, slot, random.nextInt(2), ContainerInput.QUICK_MOVE);
            if (what < 15) return clicked(player, slot, random.nextInt(10) == 0 ? 40 : random.nextInt(9), ContainerInput.SWAP);
            if (what < 16) return clicked(player, slot, random.nextInt(2), ContainerInput.THROW);
            if (what < 17) return clicked(player, slot, 2, ContainerInput.CLONE);
            if (what < 18) return clicked(player, slot, 0, ContainerInput.PICKUP_ALL);
            // drag what is on the cursor over some slots
            int type = random.nextInt(2);
            clicked(player, -999, AbstractContainerMenu.getQuickcraftMask(0, type), ContainerInput.QUICK_CRAFT);
            for (int i = random.nextInt(6); i >= 0; i--) {
                clicked(player, random.nextInt(menu.slots.size()), AbstractContainerMenu.getQuickcraftMask(1, type), ContainerInput.QUICK_CRAFT);
            }
            clicked(player, -999, AbstractContainerMenu.getQuickcraftMask(2, type), ContainerInput.QUICK_CRAFT);
            return "drag";
        }

        private String clicked(FakePlayer player, int slot, int button, ContainerInput input) {
            boolean allowed = click(player, slot, button, input);
            return (allowed ? "" : "refused_") + input.name().toLowerCase(Locale.ROOT) + " slot " + slot + " button " + button;
        }

        /** Pipes of other mods: from one storage to another one, half of the time only to see whether it would work. */
        private String pipe() {
            BlockPos a = random.nextInt(3) == 0 ? chests[random.nextInt(3)] : tank();
            BlockPos b = random.nextInt(3) == 0 ? chests[random.nextInt(3)] : tank();
            if (a == null || b == null) return "nothing";
            Storage<ItemVariant> from = ItemStorage.SIDED.find(level, a, Direction.getRandom(level.getRandom()));
            Storage<ItemVariant> to = ItemStorage.SIDED.find(level, b, Direction.getRandom(level.getRandom()));
            boolean real = random.nextBoolean();
            try (Transaction transaction = Transaction.openOuter()) {
                StorageUtil.move(from, to, variant -> true, 1 + random.nextInt(4), transaction);
                if (real) transaction.commit();
            }
            return (real ? "pipe " : "pipe_asks ") + a.toShortString() + " to " + b.toShortString();
        }

        RecipeChecks.Result result() {
            for (FakePlayer player : players) {
                if (player.containerMenu != player.inventoryMenu) player.closeContainer();
            }
            check("closing the windows");
            // nothing goes on after this
            for (BlockPos pos : hoppers) level.setBlock(pos, level.getBlockState(pos).setValue(HopperBlock.ENABLED, false), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            int things = all.values().stream().mapToInt(Integer::intValue).sum();
            return new RecipeChecks.Result(error == null, (error == null ? "" : error + "; ") + things + " things, " + all.size()
                    + " kinds, " + ticks + " ticks, at most " + most + " in the tanks, actions " + done);
        }
    }
}
