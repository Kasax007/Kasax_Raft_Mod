package net.kasax.raft.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldBuilder;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Scripted in-game test for Beach Craft. Reads the script file given by -Dbc.script (one command per line) and writes
 * screenshots to -Dbc.out. Commands (see tools/bctest/README.md):
 * <pre>
 * world [seed]            create a creative world with cheats (needed before server commands)
 * open &lt;name&gt;             open a kept world (build/run/bctest/saves/&lt;name&gt;) instead of creating one
 * keep &lt;name&gt;             after the script, keep the world under saves/&lt;name&gt; (to open it in a later run)
 * deadline &lt;minutes&gt;      stop the script (and save the world) once it has run that long
 * cmd &lt;command&gt;          run a server command as the server (use @p for the player)
 * pcmd &lt;command&gt;         run a command as the player, at the player's position
 * wait &lt;ticks&gt; [render]  wait game ticks (the client does not draw them unless "render" is given)
 * swait &lt;ticks&gt;           wait until the server has run that many ticks (a busy server falls behind the client)
 * swaitfor &lt;ticks&gt; &lt;command&gt;  wait (server ticks, at most that many) until a server command succeeds, e.g.
 *                         "execute if entity @e[type=raft:vessel]"; logs how long it took (or that it timed out)
 * settle [seconds]        wait until the client has loaded the level and all chunk sections around the camera are
 *                         drawn (default max 40 s)
 * shot &lt;name&gt;            screenshot to OUT/&lt;name&gt;.png (.jpg while jpg is on)
 * still &lt;name&gt; [scale]   screenshot rendered larger than the window (default 1.25), for slow zooms in the edit
 * rec &lt;name&gt; &lt;frames&gt; &lt;fps&gt; [options]   record a clip: OUT/&lt;name&gt;/f00000.jpg ... at fps frames per second of game
 *                         time (smooth: frames between ticks use the partial tick), plus sounds.jsonl/shot.json (the
 *                         sounds the game played). Following lines "@&lt;frame&gt; &lt;command&gt;" run before that frame;
 *                         a line "end" closes the block. Camera options (the player is moved on the client, so the
 *                         motion is exact on every frame): to=x,y,z,yaw,pitch (absolute, ~ keeps a value),
 *                         by=dx,dy,dz,dyaw,dpitch, orbit=cx,cz,degrees, look=&lt;entity type&gt; or look=x,y,z,
 *                         chase=distance[,height], smooth=0..1, ease=0|1, yawoff=degrees and pitch=degrees (the
 *                         tracked creature then shows beside the player instead of behind them), draw (draw every tick)
 * jpg on|off              convert screenshots to JPEG in the background (default on, keeps the disk small)
 * size &lt;w&gt; &lt;h&gt;          window size (default 1280 720)
 * hud on|off, third on|off|front, gui &lt;scale&gt;, rd &lt;chunks&gt;, sim &lt;chunks&gt;, fov &lt;degrees&gt;, gamma &lt;0..1&gt;, fly on|off
 * pose x y z yaw pitch    put the camera (player) exactly there on the client
 * face x y z              turn the player to look at a point;  lookat &lt;entity type&gt;  at the nearest such entity
 * use | attack | sneak    press the use / attack / sneak key once
 * press &lt;key&gt; / release &lt;key&gt;   hold / let go a key (use, attack, forward, back, left, right, jump, sneak, sprint)
 * key &lt;inventory|drop|swap&gt;  press that key once
 * click &lt;x&gt; &lt;y&gt;          left click at window pixel x y;  cursor &lt;x&gt; &lt;y&gt;  move the mouse there
 * sneakuse                hold sneak and press use (sneak-use an item or block)
 * pick [data]             pick block (middle mouse button), with data like with Ctrl held (creative: with what is in it)
 * esc                     close the open screen
 * chat on|off             show or hide the chat;  arrow left|right|up|down  press an arrow key
 * slot &lt;1-9&gt;              select a hotbar slot
 * count [dimension]       log the loaded entities per type (COUNT line in latest.log)
 * near [radius]          log living entities per type (health of hostiles) and items around the player (NEAR)
 * track &lt;type&gt; [radius]  log game time and id:x,y,z,yaw,pitch of each such entity near the player (TRACK)
 * hold &lt;use|attack|forward|jump|sneak&gt; &lt;ticks&gt;
 * scout &lt;structure&gt; [x z] log the nearest structure of that id (raft dimension, from the player or x z): start,
 *                         bounding box, pieces and rotation (SCOUT)
 * openbe x y z           open the screen of the container at x y z for the player (loot is rolled like opening it)
 * openloot &lt;table&gt; [radius] [peek]  go to the nearest container whose loot table contains that text and open it
 *                         (sets {ox} {oy} {oz}; with peek only the variables)
 * tpbiome &lt;biome&gt; [dimension]   go to the nearest such biome (onto its surface)
 * chests [radius]         log containers (loot table) and block entities of the mod around the player (CHEST/BE)
 * find &lt;block&gt; [radius]  log where that block is around the player (FIND)
 * faceblock &lt;block&gt; [radius]   turn to the nearest such block
 * nearblock &lt;block&gt; &lt;radius&gt; &lt;dx&gt; &lt;dy&gt; &lt;dz&gt;   stand at that offset from the nearest such block, facing it
 * where                   log the player's position, rotation and biome (WHERE); sets {px} {py} {pz}
 * audit &lt;structure&gt; [x z] [label]   compare the nearest such structure with its templates block by block and
 *                         check its people (StructAudit): AUDIT line, OUT/audit/&lt;label&gt;.txt; sets the box like scout
 *                         and nx ny nz (first person found)
 * npcview &lt;entity type&gt;   free camera spot with a clear view of the face of the nearest such person to {cx} {cz}:
 *                         sets camx camy (feet) camz camyaw campitch
 * census &lt;half&gt; [x z] [label] [drop]   every structure start in the square of that half size around x z (default 0 0),
 *                         as the game would generate them: CENSUS lines (count per km2, closest pairs), OUT/census/&lt;label&gt;.txt
 *                         (audit also logs FLOAT: columns of the structure with water or air under them; sets the
 *                         camera fcx fcy fcz fcyaw fcpitch beside the worst one)
 * footings on|off        structures generate with or without settling and footings (StructureFoundations), to compare
 * pieceview &lt;structure&gt; &lt;x&gt; &lt;z&gt; &lt;piece&gt; [height]   camera out past one piece (e.g. the forge vault), looking back
 * sideview                camera beside the last audited box showing all of it from the side: svx svy svz svyaw svpitch
 * nearbe &lt;block&gt; [table|-]   nearest such container with a loot table (with that text; "-": without one): bx by bz
 * useblock x y z          the player right-clicks that block (server side);  useas &lt;name&gt; x y z  a fake player does
 * menu                    log the player's open menu, its container class and items (MENU)
 * overview [0-3]          camera above the terrain beside the last audited box, looking at it: ovx ovy ovz ovyaw ovpitch
 * clouds on|off           show or hide the clouds
 * set &lt;name&gt; &lt;value&gt;     a script variable: {name} or {name+5} anywhere in later lines (scout sets x0 y0 z0 x1 y1 z1 and
 *                         the box center cx cy cz, find sets fx fy fz of the nearest hit, height &lt;x&gt; &lt;z&gt; sets hy)
 * freecam x y z yaw pitch | off   detached camera at that eye position (rec: cam=x,y,z,yaw,pitch with to/by/orbit/look)
 * respawn                 if the player is dead (a world saved like that): respawn and close the death screen
 * craft &lt;label&gt; | &lt;count&gt; &lt;item&gt; | &lt;slots separated by ;&gt; [| &lt;left in the grid&gt;]   craft in a real crafting menu
 *                         (items in command syntax, - is empty, "nothing" when it must not work); CHECK PASS/FAIL
 * recipes &lt;label&gt; | &lt;start of the id&gt; &lt;number&gt;,  tagis &lt;label&gt; | &lt;item tag&gt; &lt;item&gt; ...   loaded recipes, tag contents
 * fishstat &lt;label&gt; | &lt;catches&gt; &lt;treasure min&gt; &lt;max&gt; &lt;junk min&gt; &lt;max&gt;   shares in percent of that many catches
 *                         with the rod in the player's hand and their present luck
 * as &lt;name&gt; open|give|fill|click|use|break|close|clear ...   another player with a window of their own (survival, not
 *                         on the client) does that, see AquariumChecks.as;  checkas &lt;label&gt; | &lt;name&gt; &lt;text&gt;  their line
 * fuzz &lt;label&gt; | &lt;seed&gt; &lt;ticks&gt; &lt;actions per tick&gt; x y z   random actions of two players, hoppers and pipes on the
 *                         aquariums of 5x3x5 blocks there: nothing may be lost or doubled
 * tanks &lt;label&gt; | x0 y0 z0 x1 y1 z1 [server]   every aquarium in the box fits its neighbours, and the client has the same
 * scene &lt;label&gt; | x y z &lt;text&gt;   what is drawn in the aquarium there ("fish cod_bucket=animal things block end")
 * catalog &lt;fish|decoration&gt; x y z &lt;per row&gt;   aquariums with everything that goes into one
 * stock x0 y0 z0 x1 y1 z1 &lt;animals&gt; &lt;things&gt; [seed]   so many of each, drawn by lot, into every aquarium of the box
 * drawcost &lt;label&gt; | &lt;frames&gt; [most us],  framecost &lt;label&gt; | &lt;ticks&gt;,  tickcost &lt;label&gt;   what the aquariums in view, a
 *                         whole frame and a server tick cost
 * heard &lt;label&gt; | &lt;ticks&gt; &lt;most&gt;   how often the client hears of a changed aquarium in that time
 * waitchunk &lt;label&gt; | &lt;x&gt; &lt;z&gt; &lt;loaded|gone&gt; [ticks]   until the server has loaded (unloaded) that chunk
 * sounds &lt;name&gt; | off  log every sound the client starts to OUT/&lt;name&gt;/sounds.jsonl (like rec, without frames)
 * music [constant]       log the music the game would choose now (MUSIC); constant: no pauses between pieces
 * log &lt;text&gt;
 * </pre>
 */
public class BcScript implements FabricClientGameTest {
    public static final Logger LOG = LoggerFactory.getLogger("bctest");
    /** While true the client skips drawing its per-tick frames (screenshots still render): see NoRenderMixin. */
    public static volatile boolean skipFrames;
    /** While true the world stands still on server and client (HoldWorldMixin, HoldPlayerMixin): set while a recorded
     *  frame is read back, so a clip shows exactly fps frames per second of game time. */
    public static volatile boolean holdWorld;
    /** While above 0 the client draws a frame at most every throttleMs milliseconds (settle). */
    public static volatile long throttleMs;
    /** Detached camera (x, eye y, z, yaw, pitch) while not null: see FreeCamMixin. The player stays where it is. */
    public static volatile double[] freeCam;
    /** Script variables ({name} or {name+5} in a line): set by scout, find, height, where and set. */
    private int checksPassed, checksFailed;
    private final Map<String, Double> vars = new HashMap<>();

    private String subst(String line) {
        if (line.indexOf('{') < 0) return line;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{([a-z][a-z0-9]*)([+-][0-9.]+)?(:i)?\\}").matcher(line);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            Double v = vars.get(m.group(1));
            if (v == null) {
                LOG.warn("[bctest] no variable {}", m.group(1));
                v = 0.0;
            }
            double d = v + (m.group(2) == null ? 0 : Double.parseDouble(m.group(2)));
            // {name:i}: a whole number (block coordinates for commands such as forceload)
            m.appendReplacement(sb, m.group(3) != null ? Long.toString((long) Math.floor(d)) : String.format(Locale.ROOT, "%.2f", d));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private ClientGameTestContext ctx;
    private TestSingleplayerContext sp;
    /** The box of the last audited structure (for overview). */
    private BoundingBox lastBox;

    /** near: list the health of hostile mobs only. */
    private static boolean e0(String type) {
        return !(type.contains("scavenger") || type.contains("guardian") || type.contains("corsair") || type.contains("drowned")
                || type.contains("blaze") || type.contains("crab") && type.contains("ember") || type.contains("stray")
                || type.contains("magma") || type.contains("player"));
    }

    private static double horiz(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }
    private Path out;
    private String keep;
    private boolean jpg = true;
    private long started, deadline = Long.MAX_VALUE;
    private final ExecutorService saver = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bctest-jpg");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    @Override
    public void runTest(ClientGameTestContext ctx) {
        this.ctx = ctx;
        started = System.currentTimeMillis();
        out = Path.of(System.getProperty("bc.out", "bctest-out")).toAbsolutePath();
        List<String> lines = new ArrayList<>();
        try {
            Files.createDirectories(out);
            String script = System.getProperty("bc.script");
            if (script != null) lines.addAll(Files.readAllLines(Path.of(script)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        ctx.getInput().resizeWindow(1280, 720);
        ctx.runOnClient(mc -> {
            mc.options.guiScale().set(2);
            mc.options.renderDistance().set(8);
            mc.options.simulationDistance().set(8);
            mc.options.bobView().set(false);
            mc.options.showAutosaveIndicator().set(false);
            mc.options.chatVisibility().set(ChatVisiblity.HIDDEN);
            mc.options.tutorialStep = TutorialSteps.NONE;
            mc.options.fovEffectScale().set(0.0);
            mc.resizeGui();
        });
        try {
            for (int n = 0; n < lines.size(); n++) {
                String line = lines.get(n).strip();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("@") || line.equals("end")) continue;
                line = subst(line);
                if (System.currentTimeMillis() > deadline) {
                    LOG.warn("[bctest] deadline reached before line {}: stopping the script", n + 1);
                    break;
                }
                LOG.info("[bctest] {}: {}", n + 1, line);
                if (line.startsWith("rec ")) {
                    // the block of timed actions: "@<frame> <command>" lines, closed by "end"
                    Map<Integer, List<String>> at = new TreeMap<>();
                    int k = n + 1;
                    while (k < lines.size()) {
                        String l = lines.get(k).strip();
                        if (l.startsWith("@")) {
                            String[] p = l.substring(1).split("\\s+", 2);
                            at.computeIfAbsent(Integer.parseInt(p[0]), x -> new ArrayList<>()).add(p.length > 1 ? subst(p[1]) : "");
                            k++;
                        } else if (l.equals("end")) {
                            k++;
                            break;
                        } else {
                            break;
                        }
                    }
                    n = k - 1;
                    try {
                        rec(line.substring(4).strip(), at);
                    } catch (Exception e) {
                        LOG.warn("[bctest] rec failed: {}", e.toString(), e);
                    }
                    continue;
                }
                try {
                    exec(line);
                } catch (RuntimeException e) {
                    if (line.startsWith("world") || line.startsWith("open") || line.startsWith("server")) throw e;
                    LOG.warn("[bctest] line {} failed: {}", n + 1, e.toString());
                }
            }
        } finally {
            leave();
            saver.shutdown();
            try {
                saver.awaitTermination(5, TimeUnit.MINUTES);
            } catch (InterruptedException ignored) {
            }
        }
        LOG.info("[bctest] script done after {} s", (System.currentTimeMillis() - started) / 1000);
    }

    /** tab <id> [rows]: open the creative inventory on that tab (scrolled down by rows) and log its items. */
    private void openTab(String arg) {
        ctx.runOnClient(mc -> {
            // tab <id> [rows]: open the creative inventory on that tab (scrolled down by rows) and log its items
            String[] ta = arg.split("\\s+");
            var tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(Identifier.parse(ta[0]));
            if (tab == null && ta[0].startsWith("raft:")) {
                // ids from before 3.4 (raft:raft, raft:bc_cozy): the tab whose id ends in that name (raft:bc_3_cozy)
                String name = ta[0].substring(5).replaceFirst("^bc_", "");
                for (var key : BuiltInRegistries.CREATIVE_MODE_TAB.keySet()) {
                    if (key.getNamespace().equals("raft") && key.getPath().matches("bc_\\d_" + name)) {
                        tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(key);
                    }
                }
            }
            var screen = new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(
                    mc.player, mc.player.connection.enabledFeatures(), false);
            mc.gui.setScreen(screen);
            if (tab == null) {
                LOG.warn("[bctest] no creative tab {}", arg);
                return;
            }
            ((net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen) (Object) screen).setSelectedTab(tab);
            if (ta.length > 1) screen.mouseScrolled(0, 0, 0, -Double.parseDouble(ta[1]));
            StringBuilder ids = new StringBuilder();
            for (var stack : tab.getDisplayItems()) {
                ids.append(' ').append(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            }
            LOG.info("[bctest] TAB {} {}:{}", arg, tab.getDisplayItems().size(), ids);
        });
    }

    /** Runs a server command as the player: its result, 0 when it fails. */
    private int result(String command) {
        return need().getServer().computeOnServer(server -> {
            try {
                var pl = server.getPlayerList().getPlayers().getFirst();
                return server.getCommands().getDispatcher().execute(command,
                        pl.createCommandSourceStack().withSuppressedOutput().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER));
            } catch (Exception e) {
                LOG.info("[bctest] CHECK error {}: {}", command, e.getMessage());
                return 0;
            }
        });
    }

    /** The player's open container menu (server side): menu and container class, the items. */
    /** What is in the slots of a menu, and last on the cursor. */
    private static List<ItemStack> inMenu(AbstractContainerMenu menu) {
        List<ItemStack> items = new ArrayList<>();
        for (Slot slot : menu.slots) items.add(slot.getItem().copy());
        items.add(menu.getCarried().copy());
        return items;
    }

    private String menuText() {
        return need().getServer().computeOnServer(server -> {
            var pl = server.getPlayerList().getPlayers().getFirst();
            var m = pl.containerMenu;
            StringBuilder sb = new StringBuilder(m.getClass().getSimpleName());
            if (m instanceof net.minecraft.world.inventory.ChestMenu cm) {
                var c = cm.getContainer();
                sb.append(" container ").append(c.getClass().getName()).append(" items");
                for (int i = 0; i < c.getContainerSize(); i++) {
                    var st = c.getItem(i);
                    if (!st.isEmpty()) sb.append(' ').append(st.getCount()).append('x').append(BuiltInRegistries.ITEM.getKey(st.getItem()).getPath());
                }
            } else {
                // any other menu: its slots outside the player's inventory (menu slot index:container slot), the
                // filled ones with their items
                int own = 0;
                StringBuilder items = new StringBuilder();
                for (var slot : m.slots) {
                    if (slot.container instanceof net.minecraft.world.entity.player.Inventory) continue;
                    own++;
                    var st = slot.getItem();
                    if (!st.isEmpty()) items.append(' ').append(slot.index).append(':').append(slot.getContainerSlot()).append('=')
                            .append(st.getCount()).append('x').append(BuiltInRegistries.ITEM.getKey(st.getItem()).getPath());
                }
                sb.append(" slots ").append(own).append(" items").append(items);
            }
            return sb.toString();
        });
    }

    // ------------------------------------------------------------------ commands

    private void exec(String line) {
        String[] p = line.split("\\s+", 2);
        String cmd = p[0];
        String arg = p.length > 1 ? p[1].strip() : "";
        switch (cmd) {
            case "world" -> {
                sp = newWorld(arg).create();
                calm();
                LOG.info("[bctest] WORLD {}", sp.getWorldSave().getSaveDirectory().getFileName());
                settle(40);
            }
            case "server" -> {
                // server [seed]: closes the world; a dedicated server with a new one, in this same program, but joined over a
                // real network connection (in a single player world nothing is ever written to a packet or read from one)
                leave();
                Properties settings = new Properties();
                settings.setProperty("max-tick-time", "-1");    // it stands still while the script does something else
                settings.setProperty("gamemode", "creative");
                settings.setProperty("white-list", "false");
                try {
                    // the build file agrees to the EULA for the tests (configureTests), this run has a folder of its own
                    Files.writeString(Path.of("eula.txt"), "eula=true\n");
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
                TestDedicatedServerContext server = newWorld(arg).createServer(settings);
                sp = new Joined(server, server.connect());
                calm();
                LOG.info("[bctest] WORLD on a dedicated server, port {}", server.<Integer, RuntimeException>computeOnServer(MinecraftServer::getPort));
                settle(40);
            }
            case "open" -> {
                Path dir = ctx.computeOnClient(mc -> mc.gameDirectory.toPath().resolve("saves").resolve(arg));
                if (!Files.isDirectory(dir)) throw new IllegalStateException("no saved world " + dir);
                sp = new TestWorldSaveImpl(ctx, dir).open();
                LOG.info("[bctest] WORLD {} opened", arg);
                settle(40);
            }
            case "reload" -> {
                // closes the world (it is saved) and opens it again; a dedicated server: leaves it and joins it again
                if (need() instanceof Joined joined) {
                    joined.connection().close();
                    sp = new Joined(joined.server(), joined.server().connect());
                    LOG.info("[bctest] WORLD joined again");
                    settle(40);
                    return;
                }
                Path dir = need().getWorldSave().getSaveDirectory();
                sp.close();
                sp = null;
                sp = new TestWorldSaveImpl(ctx, dir).open();
                LOG.info("[bctest] WORLD {} reloaded", dir.getFileName());
                settle(40);
            }
            case "keep" -> keep = arg;
            case "deadline" -> deadline = started + (long) (Double.parseDouble(arg) * 60_000);
            case "cmd" -> need().getServer().runCommand(arg);
            case "pcmd" -> need().getServer().runCommand("execute as @p at @p run " + arg);
            case "swait" -> {
                // swait <ticks>: wait for that many server ticks (client ticks run on even when the server lags)
                int n = Integer.parseInt(arg.split("\\s+")[0]);
                int target = need().getServer().computeOnServer(server -> server.getTickCount()) + n;
                skipFrames = true;
                try {
                    need().getServer().waitFor(server -> server.getTickCount() >= target, Math.max(600, n * 30));
                } finally {
                    skipFrames = false;
                }
            }
            case "swaitfor" -> {
                // swaitfor <ticks> <command>: wait until the command succeeds (result > 0), at most that many server ticks
                String[] a = arg.split("\\s+", 2);
                int max = Integer.parseInt(a[0]);
                skipFrames = true;
                try {
                    int took = need().getServer().waitFor(server -> {
                        try {
                            return server.getCommands().getDispatcher().execute(a[1], server.createCommandSourceStack().withSuppressedOutput()) > 0;
                        } catch (Exception e) {
                            return false;
                        }
                    }, max);
                    LOG.info("[bctest] SWAITFOR {} ticks: {}", took, a[1]);
                } catch (AssertionError e) {
                    LOG.warn("[bctest] SWAITFOR timed out after {} ticks: {}", max, a[1]);
                } finally {
                    skipFrames = false;
                }
            }
            case "wait" -> {
                // wait <ticks> [render]: the frames in between are not drawn unless "render" is given
                String[] a = arg.split("\\s+");
                skipFrames = !(a.length > 1 && a[1].equals("render"));
                try {
                    ctx.waitTicks(Integer.parseInt(a[0]));
                } finally {
                    skipFrames = false;
                }
            }
            case "settle" -> {
                long t0 = System.currentTimeMillis();
                // (no waitForChunksRender: it draws full frames while it waits, which starves the server with shaders)
                settle(arg.isEmpty() ? 40 : Integer.parseInt(arg));
                LOG.info("[bctest] settle took {} s", (System.currentTimeMillis() - t0) / 1000);
            }
            case "shotif" -> {
                // shotif <variable> <name>: the shot only when the variable is set (npcview found a camera spot)
                String[] a = arg.split("\\s+", 2);
                if (vars.containsKey(a[0])) save(ctx.takeScreenshot(TestScreenshotOptions.of(a[1]).disableCounterPrefix().withDestinationDir(out)), 0.95f);
                else LOG.warn("[bctest] shotif: no {}, no shot {}", a[0], a[1]);
            }
            case "shot" -> save(ctx.takeScreenshot(TestScreenshotOptions.of(arg).disableCounterPrefix().withDestinationDir(out)), 0.95f);
            case "still" -> {
                String[] a = arg.split("\\s+");
                double scale = a.length > 1 ? Double.parseDouble(a[1]) : 1.25;
                int[] wh = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
                save(ctx.takeScreenshot(TestScreenshotOptions.of(a[0]).disableCounterPrefix().withDestinationDir(out)
                        .withSize((int) Math.round(wh[0] * scale), (int) Math.round(wh[1] * scale))), 0.95f);
            }
            case "jpg" -> jpg = !arg.equals("off");
            case "size" -> {
                String[] wh = arg.split("\\s+");
                ctx.getInput().resizeWindow(Integer.parseInt(wh[0]), Integer.parseInt(wh[1]));
            }
            case "hud" -> ctx.runOnClient(mc -> {
                if (mc.gui.hud.isHidden() != arg.equals("off")) mc.gui.hud.toggle();
            });
            case "third" -> ctx.runOnClient(mc -> mc.options.setCameraType(arg.equals("on") ? CameraType.THIRD_PERSON_BACK
                    : arg.equals("front") ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON));
            case "gui" -> ctx.runOnClient(mc -> {
                mc.options.guiScale().set(Integer.parseInt(arg));
                mc.resizeGui();
            });
            case "rd" -> ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(Integer.parseInt(arg));
                mc.options.broadcastOptions();      // the server only sends chunks as far away as the client asks for
            });
            case "clouds" -> ctx.runOnClient(mc -> mc.options.cloudStatus().set(arg.equals("off") ? net.minecraft.client.CloudStatus.OFF : net.minecraft.client.CloudStatus.FANCY));
            case "sim" -> ctx.runOnClient(mc -> mc.options.simulationDistance().set(Integer.parseInt(arg)));
            case "fov" -> ctx.runOnClient(mc -> mc.options.fov().set(Integer.parseInt(arg)));
            case "gamma" -> ctx.runOnClient(mc -> mc.options.gamma().set(Double.parseDouble(arg)));
            case "fly" -> ctx.runOnClient(mc -> {
                mc.player.getAbilities().flying = arg.equals("on");
                mc.player.onUpdateAbilities();
            });
            case "pose" -> {
                double[] v = nums(arg);
                if (sp instanceof Joined) {
                    // a dedicated server does not believe a player who is somewhere else all of a sudden: it has to send him there
                    sp.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                            .connection.teleport(v[0], v[1], v[2], (float) v[3], (float) v[4]));
                    ctx.waitFor(mc -> mc.player.position().distanceToSqr(v[0], v[1], v[2]) < 0.01, 200);
                }
                ctx.runOnClient(mc -> setPose(mc.player, v[0], v[1], v[2], (float) v[3], (float) v[4], true));
            }
            case "face" -> {
                double[] v = nums(arg);
                ctx.runOnClient(mc -> {
                    LocalPlayer pl = mc.player;
                    float[] r = aim(pl.getX(), pl.getEyeY(), pl.getZ(), new Vec3(v[0], v[1], v[2]));
                    setPose(pl, pl.getX(), pl.getY(), pl.getZ(), r[0], r[1], false);
                });
            }
            case "lookat" -> ctx.runOnClient(mc -> {
                LocalPlayer pl = mc.player;
                Entity e = nearest(mc, arg);
                if (e == null) {
                    LOG.warn("[bctest] no {} to look at", arg);
                    return;
                }
                float[] r = aim(pl.getX(), pl.getEyeY(), pl.getZ(), e.position().add(0, e.getBbHeight() * 0.5, 0));
                setPose(pl, pl.getX(), pl.getY(), pl.getZ(), r[0], r[1], false);
            });
            case "chat" -> ctx.runOnClient(mc -> {
                mc.options.chatVisibility().set(arg.equals("on") ? ChatVisiblity.FULL : ChatVisiblity.HIDDEN);
                // tell the server too: it does not send system messages (command feedback, mod messages) to a player
                // whose chat it believes hidden
                mc.options.broadcastOptions();
            });
            case "arrow" -> ctx.getInput().pressKey(switch (arg) {
                case "left" -> InputConstants.KEY_LEFT;
                case "up" -> InputConstants.KEY_UP;
                case "down" -> InputConstants.KEY_DOWN;
                default -> InputConstants.KEY_RIGHT;
            });
            case "use" -> ctx.getInput().pressKey(o -> o.keyUse);
            case "attack" -> ctx.getInput().pressKey(o -> o.keyAttack);
            case "sneak" -> ctx.getInput().pressKey(o -> o.keyShift);
            case "press" -> ctx.getInput().holdKey(key(arg));
            case "release" -> ctx.getInput().releaseKey(key(arg));
            case "key" -> ctx.getInput().pressKey(key(arg));
            case "click" -> {
                double[] v = nums(arg);
                ctx.getInput().setCursorPos(v[0], v[1]);
                ctx.waitTick();
                ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            }
            case "rclick" -> {
                // rclick x y: right mouse button at that window position (e.g. loading bait onto a rod)
                double[] v = nums(arg);
                ctx.getInput().setCursorPos(v[0], v[1]);
                ctx.waitTick();
                ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            }
            case "shiftclick" -> {
                // shiftclick x y: left mouse button with Shift held, as a player does it (the client works the result out first).
                // pressMouse of the test library does not say which keys are held with it
                double[] v = nums(arg);
                ctx.getInput().setCursorPos(v[0], v[1]);
                ctx.waitTick();
                ctx.runOnClient(mc -> {
                    MouseButtonInfo left = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_SHIFT);
                    mc.mouseHandler.onButton(mc.getWindow().handle(), left, InputConstants.PRESS);
                    mc.mouseHandler.onButton(mc.getWindow().handle(), left, InputConstants.RELEASE);
                });
                ctx.waitTick();
            }
            case "keyc" -> {
                // keyc <letter or key code>: press a raw key (keys of other mods, e.g. JEI's R and U). Codes are the ones of
                // InputConstants, since 26.3 SDL scan codes: A = 4 ... Z = 29
                int code = arg.length() == 1 && Character.isLetter(arg.charAt(0))
                        ? InputConstants.KEY_A + Character.toLowerCase(arg.charAt(0)) - 'a' : Integer.parseInt(arg);
                ctx.getInput().holdKeyFor(code, 2);
            }
            case "type" -> ctx.getInput().typeChars(arg);
            case "cursor" -> {
                double[] v = nums(arg);
                ctx.getInput().setCursorPos(v[0], v[1]);
            }
            case "scroll" -> ctx.getInput().scroll(Double.parseDouble(arg));
            case "sneakuse" -> {
                ctx.getInput().holdKey(o -> o.keyShift);
                ctx.waitTicks(3);
                ctx.getInput().pressKey(o -> o.keyUse);
                ctx.waitTicks(3);
                ctx.getInput().releaseKey(o -> o.keyShift);
            }
            case "pick" -> {
                if (arg.equals("data")) ctx.getInput().holdControl();
                ctx.waitTick();
                ctx.getInput().pressKey(o -> o.keyPickItem);
                ctx.waitTick();
                if (arg.equals("data")) ctx.getInput().releaseControl();
            }
            // like the key: the server is told when the window of a container closes
            case "esc" -> {
                if (ctx.computeOnClient(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)) {
                    ctx.runOnClient(mc -> mc.player.closeContainer());
                } else {
                    ctx.setScreen(() -> null);
                }
            }
            case "tab" -> {
                try {
                    openTab(arg);
                } catch (RuntimeException | AssertionError e) {
                    // the first creative screen of a session is not laid out yet: try again a tick later
                    ctx.waitTick();
                    openTab(arg);
                }
            }
            case "slot" -> {
                int i = Integer.parseInt(arg) - 1;
                ctx.getInput().pressKey(o -> o.keyHotbarSlots[i]);
            }
            case "hold" -> {
                String[] a = arg.split("\\s+");
                ctx.getInput().holdKeyFor(key(a[0]), Integer.parseInt(a[1]));
            }
            case "check" -> {
                // check <label> | <command>: run a server command as the player; logs CHECK PASS when it succeeds
                // (result > 0), CHECK FAIL otherwise. "checks" logs the totals.
                String[] a = arg.split("\\s*\\|\\s*", 2);
                int result = result(a.length > 1 ? a[1] : a[0]);
                if (result > 0) checksPassed++; else checksFailed++;
                LOG.info("[bctest] CHECK {} {} ({})", result > 0 ? "PASS" : "FAIL", a[0], result);
            }
            case "checkresult" -> {
                // checkresult <label> | <number> | <command>: CHECK PASS when the command gives exactly that result, e.g.
                // "execute if entity @e[type=item]" the number of dropped stacks (0 also when it fails)
                String[] a = arg.split("\\s*\\|\\s*", 3);
                int got = result(a[2]);
                count(got == Integer.parseInt(a[1]), a[0], got + " (wanted " + a[1] + ")");
            }
            case "checktip" -> {
                // checktip <label> | <text>: CHECK PASS when the tooltip of the item in the player's main hand contains
                // the text (as the client shows it)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String want = a.length > 1 ? a[1] : a[0];
                String tip = ctx.computeOnClient(BcScript::mainHandTooltip);
                count(tip.contains(want), a[0], tip);
            }
            case "checkloot" -> {
                // checkloot <label> | <loot table> <rolls> <item> <none|some>: rolls the table that often (a block table as
                // broken by hand, any other like a chest at the player) and passes when the item never comes (none) or
                // comes at least once (some)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = (a.length > 1 ? a[1] : a[0]).trim().split("\\s+");
                int got = need().getServer().computeOnServer(server -> lootCount(server, t[0], Integer.parseInt(t[1]), t[2]));
                count(t[3].equals("none") ? got == 0 : got > 0, a[0], t[2] + " x" + got + " in " + t[1] + " rolls of " + t[0]);
            }
            case "checklootall" -> {
                // checklootall <label> | <item> <rolls> [table ...]: rolls every loot table except entity tables and the
                // given ones that often (block tables as broken by hand, the others without a position, so maps do
                // not search for structures) and passes when none of them ever gives the item
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = (a.length > 1 ? a[1] : a[0]).trim().split("\\s+");
                java.util.Set<String> skip = java.util.Set.of(java.util.Arrays.copyOfRange(t, 2, t.length));
                String res = need().getServer().computeOnServer(server -> lootScan(server, t[0], Integer.parseInt(t[1]), skip));
                count(res.startsWith("none"), a[0], res);
            }
            case "checktabs" -> {
                // checktabs <label> | <item> <present|absent>: whether the item is in any Beach Craft creative tab
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = (a.length > 1 ? a[1] : a[0]).trim().split("\\s+");
                var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(t[0]));
                List<String> in = new ArrayList<>();
                for (var tab : net.kasax.raft.content.BcTabs.Tab.values()) {
                    if (net.kasax.raft.content.BcTabs.items(tab).contains(item)) in.add(tab.key().toString());
                }
                count(t[1].equals("absent") == in.isEmpty(), a[0], t[0] + " in tabs " + in);
            }
            case "craft" -> {
                // craft <label> | <count> <item> (or nothing) | <up to 9 slots, separated by ;> [| <what stays in the grid>]
                String[] a = arg.split("\\s*\\|\\s*", -1);
                var r = need().getServer().computeOnServer(server -> RecipeChecks.craft(server, a[1],
                        java.util.Arrays.asList(a[2].split("\\s*;\\s*")), a.length > 3 ? a[3] : ""));
                count(r.ok(), a[0], r.text());
            }
            case "recipes" -> {
                // recipes <label> | <start of the recipe id> <number>
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = a[1].split("\\s+");
                var r = need().getServer().computeOnServer(server -> RecipeChecks.recipes(server, t[0], Integer.parseInt(t[1])));
                count(r.ok(), a[0], r.text());
            }
            case "tagis" -> {
                // tagis <label> | <item tag> <item> ...: the tag holds exactly these items
                String[] a = arg.split("\\s*\\|\\s*", 2);
                List<String> t = List.of(a[1].split("\\s+"));
                var r = need().getServer().computeOnServer(server -> RecipeChecks.tag(server, t.getFirst(), t.subList(1, t.size())));
                count(r.ok(), a[0], r.text());
            }
            case "fishstat" -> {
                // fishstat <label> | <catches> <treasure from> <to> <junk from> <to> (percent)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                double[] v = nums(a[1]);
                RecipeChecks.Fishing f = new RecipeChecks.Fishing();
                for (int left = (int) v[0]; left > 0 && f.error == null; left -= 500) {
                    int part = Math.min(500, left);
                    need().getServer().runOnServer(server -> f.reelIn(server, part));
                    ctx.waitTicks(2);   // a pause, so the server does not fall behind
                }
                var r = f.result(java.util.Arrays.copyOfRange(v, 1, 5));
                count(r.ok(), a[0], r.text());
                ctx.waitTicks(20);
            }
            case "pipe" -> {
                // pipe <label> | <in|out> <x> <y> <z> <item> <count> <wanted>: tries to move that many of the item into or out
                // of the block from above through Fabric's item storage, as the pipes of other mods do it
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = a[1].split("\\s+");
                BlockPos at = new BlockPos(Integer.parseInt(t[1]), Integer.parseInt(t[2]), Integer.parseInt(t[3]));
                long moved = need().getServer().computeOnServer(server ->
                        RecipeChecks.pipe(server, t[0].equals("in"), at, t[4], Integer.parseInt(t[5])));
                count(moved == Integer.parseInt(t[6]), a[0], moved + " (wanted " + t[6] + ")");
            }
            case "tooltip" -> LOG.info("[bctest] TOOLTIP {}", ctx.computeOnClient(BcScript::mainHandTooltip));
            case "as" -> {
                // as <name> open|give|fill|click|use|break|close|clear ...: another player with a window of their own does that
                // (AquariumChecks.as); logs their window and inventory
                String now = need().getServer().computeOnServer(server -> AquariumChecks.as(server, arg));
                LOG.info("[bctest] AS {}", now);
            }
            case "checkas" -> {
                // checkas <label> | <name> <text>: CHECK PASS when the line of that player contains the text
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = a[1].split("\\s+", 2);
                String found = need().getServer().computeOnServer(server -> AquariumChecks.describe(server, t[0]));
                count(found.contains(t[1]), a[0], found);
            }
            case "fuzz" -> {
                // fuzz <label> | <seed> <ticks> <actions per tick> x y z: a storm of random actions of two players, hoppers and
                // pipes on the aquariums of 5x3x5 blocks there; CHECK PASS when nothing was lost or doubled (AquariumChecks.Fuzz)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                double[] v = nums(a[1]);
                var storm = need().getServer().computeOnServer(server ->
                        new AquariumChecks.Fuzz(server, (long) v[0], BlockPos.containing(v[3], v[4], v[5])));
                skipFrames = true;
                try {
                    for (int i = 0; i < v[1] && storm.error == null; i++) {
                        need().getServer().runOnServer(server -> storm.tick((int) v[2]));
                        ctx.waitTick();
                    }
                } finally {
                    skipFrames = false;
                }
                RecipeChecks.Result r = need().getServer().computeOnServer(server -> storm.result());
                count(r.ok(), a[0], r.text());
            }
            case "tanks" -> {
                // tanks <label> | x0 y0 z0 x1 y1 z1 [server]: CHECK PASS when every aquarium in that box looks as the rules say and
                // the client has the same blocks and contents ("server": the client is too far away to know them)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                boolean both = !a[1].endsWith(" server");
                double[] v = nums(a[1].replace(" server", ""));
                BoundingBox box = BoundingBox.fromCorners(BlockPos.containing(v[0], v[1], v[2]), BlockPos.containing(v[3], v[4], v[5]));
                Map<BlockPos, AquariumChecks.Tank> tanks = new HashMap<>();
                List<String> wrong = need().getServer().computeOnServer(server -> AquariumChecks.wrong(server, box, tanks));
                if (both) wrong.addAll(ctx.computeOnClient(mc -> AquariumChecks.differences(mc.level, tanks)));
                count(wrong.isEmpty() && !tanks.isEmpty(), a[0], tanks.size() + " tanks, wrong: " + AquariumChecks.some(wrong));
            }
            case "light" -> {
                // light <label> | x0 y0 z0 x1 y1 z1 [most ticks]: CHECK PASS when the light in that box is as the rules of the game say
                // and the client has the same, at the latest after that many ticks (100)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                double[] v = nums(a[1]);
                BoundingBox box = BoundingBox.fromCorners(BlockPos.containing(v[0], v[1], v[2]), BlockPos.containing(v[3], v[4], v[5]));
                int most = v.length > 6 ? (int) v[6] : 100, took = 0;
                List<String> wrong, before = List.of();
                int[] hidden = {0};
                while (true) {
                    AquariumChecks.Light light = need().getServer().computeOnServer(server -> AquariumChecks.Light.of(server, box));
                    wrong = ctx.computeOnClient(mc -> light.compare(mc.level, hidden));
                    if (wrong.isEmpty() || took >= most) break;
                    before = wrong;
                    exec("wait 5");
                    took += 5;
                }
                count(wrong.isEmpty(), a[0], "after " + took + " ticks, wrong: " + AquariumChecks.some(wrong)
                        + (wrong.isEmpty() && took > 0 ? " and before: " + AquariumChecks.some(before) : "")
                        + (hidden[0] > 0 ? ", unseen inside of blocks: " + hidden[0] : ""));
            }
            case "relight" -> {
                // relight: the client gets the light of all chunks around it anew. (The game gets it wrong there when a command puts
                // blocks into chunks that have only just been loaded, whole chunks can lie in the dark then.)
                int n = need().getServer().computeOnServer(AquariumChecks::relight);
                exec("wait 20");
                LOG.info("[bctest] RELIGHT {} chunks", n);
            }
            case "scene" -> {
                // scene <label> | x y z <text>: CHECK PASS when the line of what is drawn in the aquarium there contains the text
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = a[1].split("\\s+", 4);
                BlockPos at = new BlockPos(Integer.parseInt(t[0]), Integer.parseInt(t[1]), Integer.parseInt(t[2]));
                String found = ctx.computeOnClient(mc -> AquariumChecks.scene(mc, at));
                count(found.contains(t[3]) && !found.contains("OUTSIDE"), a[0], found);
            }
            case "catalog" -> {
                // catalog <fish|decoration> x y z <tanks per row>: single aquariums with everything that goes in, three things in each
                String[] a = arg.split("\\s+");
                BlockPos at = new BlockPos(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
                for (String l : need().getServer().computeOnServer(server -> AquariumChecks.catalog(server,
                        net.kasax.raft.content.decor.aquarium.AquariumItems.Kind.valueOf(a[0].toUpperCase(Locale.ROOT)), at, Integer.parseInt(a[4])))) {
                    LOG.info("[bctest] CATALOG {}", l);
                }
            }
            case "stock" -> {
                // stock x0 y0 z0 x1 y1 z1 <animals> <things> [seed]: so many of each, drawn by lot, into every aquarium of the box
                double[] v = nums(arg);
                BoundingBox box = BoundingBox.fromCorners(BlockPos.containing(v[0], v[1], v[2]), BlockPos.containing(v[3], v[4], v[5]));
                int n = need().getServer().computeOnServer(server ->
                        AquariumChecks.stock(server, box, (int) v[6], (int) v[7], v.length > 8 ? (long) v[8] : 1));
                LOG.info("[bctest] STOCK {} aquariums", n);
            }
            case "drawcost" -> {
                // drawcost <label> | <frames> [most us]: what the aquariums around the camera cost the render thread per frame, without
                // the drawing itself (DRAWCOST); with a number CHECK PASS when it is at most that many microseconds
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = a[1].split("\\s+");
                String found = ctx.computeOnClient(mc -> AquariumChecks.drawCost(mc, Integer.parseInt(t[0])));
                if (t.length > 1) {
                    double took = Double.parseDouble(found.replaceAll(".*drawn: ([0-9.]+) us.*", "$1"));
                    count(took <= Double.parseDouble(t[1]), a[0], found);
                } else {
                    LOG.info("[bctest] DRAWCOST {}: {}", a[0], found);
                }
            }
            case "framecost" -> {
                // framecost <label> | <ticks>: draws a frame in each of that many ticks and logs what one took and how much of
                // it the render thread worked (FRAMECOST)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                int n = Integer.parseInt(a[1].trim());
                var threads = java.lang.management.ManagementFactory.getThreadMXBean();
                ctx.waitTicks(3);
                long[] from = ctx.computeOnClient(mc -> new long[]{System.nanoTime(), threads.getCurrentThreadCpuTime()});
                ctx.waitTicks(n);
                long[] to = ctx.computeOnClient(mc -> new long[]{System.nanoTime(), threads.getCurrentThreadCpuTime()});
                LOG.info("[bctest] FRAMECOST {}: {} ms per tick and frame, {} ms of it work of the render thread ({} frames)", a[0],
                        f2((to[0] - from[0]) / 1e6 / n), f2((to[1] - from[1]) / 1e6 / n), n);
            }
            case "tickcost" -> {
                // tickcost <label>: what a tick of the server took on average, over the last 100 (TICKCOST)
                long[] took = need().getServer().computeOnServer(server -> server.getTickTimesNanos().clone());
                java.util.Arrays.sort(took);
                LOG.info("[bctest] TICKCOST {}: {} ms on average, {} ms in the middle, {} ms at most", arg,
                        f2(java.util.Arrays.stream(took).average().orElse(0) / 1e6), f2(took[took.length / 2] / 1e6), f2(took[took.length - 1] / 1e6));
            }
            case "heard" -> {
                // heard <label> | <ticks> <most>: how often the client heard of an aquarium with other contents (or a new or removed
                // one) in that many server ticks; CHECK PASS when not more often than that
                String[] a = arg.split("\\s*\\|\\s*", 2);
                double[] v = nums(a[1]);
                int before = ctx.computeOnClient(mc -> net.kasax.raft.content.decor.aquarium.AquariumBlockEntity.changes(mc.level));
                exec("swait " + (int) v[0]);
                int times = ctx.computeOnClient(mc -> net.kasax.raft.content.decor.aquarium.AquariumBlockEntity.changes(mc.level)) - before;
                count(times <= v[1], a[0], times + " times in " + (int) v[0] + " ticks");
            }
            case "waitchunk" -> {
                // waitchunk <label> | <chunk x> <chunk z> <loaded|gone> [ticks]: waits until the server has (not) loaded that chunk
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String[] t = a[1].split("\\s+");
                int max = t.length > 3 ? Integer.parseInt(t[3]) : 600, took = 0;
                skipFrames = true;
                try {
                    for (; took <= max; took += 5) {
                        boolean loaded = need().getServer().computeOnServer(server -> ((ServerLevel) server.getPlayerList().getPlayers().getFirst().level())
                                .getChunkSource().getChunkNow(Integer.parseInt(t[0]), Integer.parseInt(t[1])) != null);
                        if (loaded == t[2].equals("loaded")) break;
                        ctx.waitTicks(5);
                    }
                } finally {
                    skipFrames = false;
                }
                count(took <= max, a[0], "after " + took + " ticks");
            }
            case "checks" -> LOG.info("[bctest] CHECKS passed {} failed {}", checksPassed, checksFailed);
            case "log" -> LOG.info("[bctest] LOG {}", arg);
            case "sounds" -> {
                // sounds <name> | off: log every sound the client starts to OUT/<name>/sounds.jsonl (no frames)
                if (arg.equals("off")) {
                    FilmSound.stop();
                } else {
                    long g0 = ctx.computeOnClient(mc -> mc.level == null ? 0L : mc.level.getGameTime());
                    FilmSound.start(out.resolve(arg), 20.0, g0);
                }
            }
            case "music" -> {
                // music [constant]: log the music the game would choose now (and the audio module's state);
                // "constant" plays music without pauses between pieces (to see it quickly in the sound log)
                if (arg.equals("constant")) {
                    ctx.runOnClient(mc -> {
                        mc.options.musicFrequency().set(net.minecraft.client.sounds.MusicManager.MusicFrequency.CONSTANT);
                        mc.getMusicManager().setMinutesBetweenSongs(net.minecraft.client.sounds.MusicManager.MusicFrequency.CONSTANT);
                    });
                }
                String res = ctx.computeOnClient(mc -> {
                    var music = mc.getSituationalMusic();
                    return String.format(Locale.ROOT, "situational=%s place=%s fight=%s openSea=%.2f night=%s playing=%s",
                            music == null ? "none" : music.sound().unwrapKey().map(k -> k.identifier().toString()).orElse("?"),
                            net.kasax.raft.content.audio.client.MusicDirector.place(),
                            net.kasax.raft.content.audio.client.MusicDirector.inFight(),
                            net.kasax.raft.content.audio.client.AudioClient.openSea(),
                            mc.level != null && net.kasax.raft.content.audio.client.MusicDirector.isNight(mc.level),
                            mc.getMusicManager().getCurrentMusicTranslationKey());
                });
                LOG.info("[bctest] MUSIC {}", res);
            }
            case "states" -> {
                // states <dim> x0 y0 z0 x1 y1 z1: log every non-air block state in the box (STATES lines)
                String[] a = arg.split("\\s+");
                int[] c = new int[6];
                for (int i = 0; i < 6; i++) c[i] = (int) Math.floor(Double.parseDouble(a[i + 1]));
                String res = need().getServer().computeOnServer(server -> {
                    var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(a[0])));
                    if (level == null) return "no level";
                    StringBuilder sb = new StringBuilder();
                    for (BlockPos bp : BlockPos.betweenClosed(Math.min(c[0], c[3]), Math.min(c[1], c[4]), Math.min(c[2], c[5]),
                            Math.max(c[0], c[3]), Math.max(c[1], c[4]), Math.max(c[2], c[5]))) {
                        var st = level.getBlockState(bp);
                        if (!st.isAir() && !st.is(net.minecraft.world.level.block.Blocks.WATER)) {
                            sb.append("\n  ").append(bp.toShortString()).append(' ').append(st);
                        }
                    }
                    return sb.toString();
                });
                LOG.info("[bctest] STATES {}{}", arg, res);
            }
            case "fluids" -> {
                // fluids <dim> x0 y0 z0 x1 y1 z1: log every flowing (non-source) fluid in the box (FLUIDS line)
                String[] a = arg.split("\\s+");
                int[] c = new int[6];
                for (int i = 0; i < 6; i++) c[i] = (int) Math.floor(Double.parseDouble(a[i + 1]));
                String res = need().getServer().computeOnServer(server -> {
                    var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(a[0])));
                    if (level == null) return "no level";
                    StringBuilder sb = new StringBuilder();
                    int n = 0;
                    for (BlockPos bp : BlockPos.betweenClosed(Math.min(c[0], c[3]), Math.min(c[1], c[4]), Math.min(c[2], c[5]),
                            Math.max(c[0], c[3]), Math.max(c[1], c[4]), Math.max(c[2], c[5]))) {
                        var fs = level.getFluidState(bp);
                        if (!fs.isEmpty() && !fs.isSource()) {
                            n++;
                            if (n <= 40) sb.append("\n  ").append(bp.toShortString()).append(' ').append(fs).append(" in ").append(level.getBlockState(bp));
                        }
                    }
                    return n + " flowing" + sb;
                });
                LOG.info("[bctest] FLUIDS {}: {}", arg, res);
            }
            case "dumpmodels" -> {
                // dumpmodels <file>: every polygon of every raft: entity model layer in its default pose (model units,
                // after the part transforms) as JSON lines, for the z-fighting check (tools/bctest/zfight_entities.py)
                String name = arg.isEmpty() ? "models.jsonl" : arg;
                String res = ctx.computeOnClient(mc -> {
                    StringBuilder sb = new StringBuilder();
                    int layers = 0;
                    try {
                        var f = net.minecraft.client.model.geom.EntityModelSet.class.getDeclaredField("roots");
                        f.setAccessible(true);
                        @SuppressWarnings("unchecked")
                        var roots = (Map<net.minecraft.client.model.geom.ModelLayerLocation, ?>) f.get(mc.getEntityModels());
                        for (var id : roots.keySet()) {
                            if (!id.model().getNamespace().equals("raft")) continue;
                            layers++;
                            var part = mc.getEntityModels().bakeLayer(id);
                            var ps = new com.mojang.blaze3d.vertex.PoseStack();
                            String layer = id.toString();
                            part.visit(ps, (pose, path, ci, cube) -> {
                                for (var poly : cube.polygons) {
                                    sb.append("{\"layer\":\"").append(layer).append("\",\"part\":\"").append(path)
                                      .append("\",\"cube\":").append(ci).append(",\"v\":[");
                                    boolean first = true;
                                    for (var v : poly.vertices()) {
                                        var wp = pose.pose().transformPosition(v.worldX(), v.worldY(), v.worldZ(), new org.joml.Vector3f()).mul(16f);
                                        if (!first) sb.append(',');
                                        first = false;
                                        sb.append(String.format(Locale.ROOT, "[%.4f,%.4f,%.4f,%.5f,%.5f]", wp.x, wp.y, wp.z, v.u(), v.v()));
                                    }
                                    sb.append("]}\n");
                                }
                            });
                        }
                        Files.writeString(out.resolve(name), sb.toString());
                    } catch (Exception e) {
                        return "error " + e;
                    }
                    return layers + " layers";
                });
                LOG.info("[bctest] DUMPMODELS {}", res);
            }
            case "count" -> {
                // count <dimension>: entities per type loaded in that dimension (written to the log)
                String dim = arg.isEmpty() ? "raft:raftdim" : arg;
                String res = need().getServer().computeOnServer(server -> {
                    var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
                    if (level == null) return "no level " + dim;
                    Map<String, Integer> counts = new TreeMap<>();
                    for (var e : level.getAllEntities()) {
                        counts.merge(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), 1, Integer::sum);
                    }
                    return counts.toString();
                });
                LOG.info("[bctest] COUNT {} {}", dim, res);
            }
            case "aim" -> {
                // aim: what the crosshair targets now (AIM line): hit type, entity, block or raft block, distance
                String res = ctx.computeOnClient(mc -> {
                    var hr = mc.hitResult;
                    if (hr == null) return "none";
                    String s = hr.getType() + " at " + String.format(Locale.ROOT, "%.2f,%.2f,%.2f", hr.getLocation().x, hr.getLocation().y, hr.getLocation().z);
                    if (hr instanceof net.minecraft.world.phys.EntityHitResult eh) {
                        s += " entity " + BuiltInRegistries.ENTITY_TYPE.getKey(eh.getEntity().getType());
                        if (eh.getEntity() instanceof net.kasax.raft.content.vessel.VesselEntity v) {
                            s += " raftBlock " + net.kasax.raft.content.vessel.client.VesselPicker.targetOf(v);
                        }
                    } else if (hr instanceof net.minecraft.world.phys.BlockHitResult bh) {
                        s += " block " + bh.getBlockPos().toShortString() + " " + mc.level.getBlockState(bh.getBlockPos()).getBlock();
                    }
                    return s + " riding=" + (mc.player.getVehicle() != null) + " eye=" + String.format(Locale.ROOT, "%.2f,%.2f,%.2f",
                            mc.player.getEyePosition().x, mc.player.getEyePosition().y, mc.player.getEyePosition().z);
                });
                LOG.info("[bctest] AIM {}", res);
            }
            case "near" -> {
                // near [radius]: living entities per type around the player (health of each in brackets for monsters)
                // and the items lying there (NEAR line): guards of a structure, animals of an island, loot drops
                double r = arg.isEmpty() ? 48.0 : Double.parseDouble(arg.split(" ")[0]);
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    var level = (ServerLevel) pl.level();
                    Map<String, List<String>> by = new TreeMap<>();
                    Map<String, Integer> items = new TreeMap<>();
                    for (var e : level.getEntities((Entity) null, pl.getBoundingBox().inflate(r), x -> x != pl)) {
                        if (e instanceof net.minecraft.world.entity.item.ItemEntity it) {
                            items.merge(BuiltInRegistries.ITEM.getKey(it.getItem().getItem()).toString(), it.getItem().getCount(), Integer::sum);
                        } else if (e instanceof net.minecraft.world.entity.LivingEntity le) {
                            String name = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString()
                                    + (e.hasCustomName() ? "(" + e.getCustomName().getString() + ")" : "");
                            by.computeIfAbsent(name, k -> new ArrayList<>()).add(String.format(Locale.ROOT, "%.0f/%.0f",
                                    le.getHealth(), le.getMaxHealth()));
                        }
                    }
                    StringBuilder sb = new StringBuilder();
                    by.forEach((k, v) -> sb.append(k).append('=').append(v.size())
                            .append(e0(k) ? "" : v.toString()).append(' '));
                    return sb + "items=" + items;
                });
                LOG.info("[bctest] NEAR {} {}", (int) r, res);
            }
            case "track" -> {
                // track <entity type> [radius]: game time, then id:x,y,z,yaw,pitch of each such entity near the player
                // (TRACK line; put it on every frame of a rec to measure how creatures move)
                String[] a = arg.split(" ");
                double r = a.length > 1 ? Double.parseDouble(a[1]) : 96.0;
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    var level = (ServerLevel) pl.level();
                    var type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(a[0])).orElse(null);
                    if (type == null) return "no type " + a[0];
                    StringBuilder sb = new StringBuilder().append(level.getGameTime());
                    for (var e : level.getEntities(type, pl.getBoundingBox().inflate(r), x -> true)) {
                        sb.append(String.format(Locale.ROOT, " %d:%.2f,%.2f,%.2f,%.1f,%.1f", e.getId(), e.getX(), e.getY(), e.getZ(),
                                e.getYRot(), e.getXRot()));
                    }
                    return sb.toString();
                });
                LOG.info("[bctest] TRACK {} {}", a[0], res);
            }
            case "where" -> {
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    var level = (ServerLevel) pl.level();
                    return String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.1f %.1f %s", level.dimension().identifier(), pl.getX(), pl.getY(), pl.getZ(),
                            pl.getYRot(), pl.getXRot(), level.getBiome(pl.blockPosition()).getRegisteredName());
                });
                LOG.info("[bctest] WHERE {}", res);
                String[] w = res.split(" ");
                vars.put("px", Double.parseDouble(w[1]));
                vars.put("py", Double.parseDouble(w[2]));
                vars.put("pz", Double.parseDouble(w[3]));
            }
            case "openbe" -> {
                // openbe x y z: open the screen of that block (chest, barrel, crate ...) for the player, wherever they are
                double[] v = nums(arg);
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = (ServerLevel) pl.level();
                    BlockPos bp = BlockPos.containing(v[0], v[1], v[2]);
                    var provider = level.getBlockState(bp).getMenuProvider(level, bp);
                    if (provider == null) return "no menu at " + bp.toShortString() + ": " + level.getBlockState(bp);
                    pl.openMenu(provider);
                    return "opened " + level.getBlockState(bp).getBlock();
                });
                LOG.info("[bctest] OPENBE {}", res);
            }
            case "openloot" -> {
                // openloot <loot table part> [radius]: go next to the nearest container whose loot table id contains
                // that text (unopened, still holding its table) and open it
                String[] a = arg.split("\\s+");
                int r = a.length > 1 ? Integer.parseInt(a[1]) : 64;
                BlockPos bp = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = (ServerLevel) pl.level();
                    BlockPos c = pl.blockPosition(), best = null;
                    double bd = Double.MAX_VALUE;
                    int rc = (r >> 4) + 1;
                    for (int cx = (c.getX() >> 4) - rc; cx <= (c.getX() >> 4) + rc; cx++) {
                        for (int cz = (c.getZ() >> 4) - rc; cz <= (c.getZ() >> 4) + rc; cz++) {
                            LevelChunk ch = level.getChunkSource().getChunkNow(cx, cz);
                            if (ch == null) continue;
                            for (BlockEntity be : ch.getBlockEntities().values()) {
                                if (be instanceof RandomizableContainer rc2 && rc2.getLootTable() != null
                                        && rc2.getLootTable().identifier().toString().contains(a[0])) {
                                    double d = be.getBlockPos().distSqr(c);
                                    if (d < bd) {
                                        bd = d;
                                        best = be.getBlockPos();
                                    }
                                }
                            }
                        }
                    }
                    return best;
                });
                if (bp == null) {
                    LOG.warn("[bctest] openloot: no container with {} within {}", a[0], r);
                    break;
                }
                vars.put("ox", bp.getX() + 0.5);
                vars.put("oy", (double) bp.getY());
                vars.put("oz", bp.getZ() + 0.5);
                if (a.length > 2 && a[2].equals("peek")) {
                    LOG.info("[bctest] PEEK {} at {}", a[0], bp.toShortString());
                    break;
                }
                double px = bp.getX() + 0.5, py = bp.getY() + 0.5, pz = bp.getZ() + 2.5;
                float[] rot = aim(px, py + 1.62, pz, Vec3.atCenterOf(bp));
                need().getServer().runCommand(String.format(Locale.ROOT, "execute as @p at @s run tp @s %.2f %.2f %.2f %.1f %.1f", px, py, pz, rot[0], rot[1]));
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> setPose(mc.player, px, py, pz, rot[0], rot[1], true));
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = (ServerLevel) pl.level();
                    var provider = level.getBlockState(bp).getMenuProvider(level, bp);
                    if (provider == null) return "no menu at " + bp.toShortString();
                    pl.openMenu(provider);
                    return "opened " + level.getBlockState(bp).getBlock() + " at " + bp.toShortString();
                });
                LOG.info("[bctest] OPENLOOT {} {}", a[0], res);
            }
            case "tpbiome" -> {
                // tpbiome <biome> [dimension]: to the nearest such biome, onto its surface
                String[] a = arg.split("\\s+");
                String dim = a.length > 1 ? a[1] : null;
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = dim == null ? (ServerLevel) pl.level()
                            : server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
                    var key = ResourceKey.create(Registries.BIOME, Identifier.parse(a[0]));
                    var found = level.findClosestBiome3d(h -> h.is(key), pl.blockPosition(), 6400, 32, 64);
                    if (found == null) return null;
                    return level.dimension().identifier() + " " + found.getFirst().getX() + " " + found.getFirst().getZ();
                });
                if (res == null) {
                    LOG.warn("[bctest] tpbiome: no {}", a[0]);
                    break;
                }
                String[] f = res.split(" ");
                need().getServer().runCommand("execute in " + f[0] + " run tp @p " + f[1] + " 200 " + f[2]);
                ctx.waitTicks(40);
                need().getServer().runCommand("execute in " + f[0] + " positioned " + f[1] + " 0 " + f[2] + " positioned over motion_blocking_no_leaves run tp @p ~ ~ ~");
                LOG.info("[bctest] TPBIOME {} at {}", a[0], res);
            }
            case "scout" -> {
                // scout <structure> [x z]: from the player or from x z
                String[] a = arg.split("\\s+");
                BlockPos from = a.length >= 3 ? new BlockPos(Integer.parseInt(a[1]), 64, Integer.parseInt(a[2])) : null;
                String res = need().getServer().computeOnServer(server -> scout(server, a[0], from));
                LOG.info("[bctest] SCOUT {} {}", a[0], res);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "bbox (-?\\d+) (-?\\d+) (-?\\d+) \\.\\. (-?\\d+) (-?\\d+) (-?\\d+)").matcher(res);
                if (m.find()) {
                    String[] k = {"x0", "y0", "z0", "x1", "y1", "z1"};
                    for (int i = 0; i < 6; i++) vars.put(k[i], Double.parseDouble(m.group(i + 1)));
                    vars.put("cx", (vars.get("x0") + vars.get("x1") + 1) / 2);
                    vars.put("cy", (vars.get("y0") + vars.get("y1") + 1) / 2);
                    vars.put("cz", (vars.get("z0") + vars.get("z1") + 1) / 2);
                }
            }
            case "audit" -> {
                // audit <structure> [x z] [label]: compare the nearest such structure (Endless Sea, from x z or the
                // player) with its templates and check its people (StructAudit); sets the box like scout and nx ny nz
                String[] a = arg.split("\\s+");
                String label = a.length >= 4 ? a[3] : a[0].replace(':', '_');
                StructAudit.Result r = need().getServer().computeOnServer(server -> StructAudit.audit(server, a[0],
                        a.length >= 3 ? new BlockPos(Integer.parseInt(a[1]), 64, Integer.parseInt(a[2]))
                                : server.getPlayerList().getPlayers().getFirst().blockPosition(), out, label));
                LOG.info("[bctest] {}", r.summary());
                if (r.box() != null) {
                    lastBox = r.box();
                    BoundingBox b = r.box();
                    vars.put("x0", (double) b.minX());
                    vars.put("y0", (double) b.minY());
                    vars.put("z0", (double) b.minZ());
                    vars.put("x1", (double) b.maxX());
                    vars.put("y1", (double) b.maxY());
                    vars.put("z1", (double) b.maxZ());
                    vars.put("cx", (b.minX() + b.maxX() + 1) / 2.0);
                    vars.put("cy", (b.minY() + b.maxY() + 1) / 2.0);
                    vars.put("cz", (b.minZ() + b.maxZ() + 1) / 2.0);
                }
                if (r.floatCam() != null) {
                    vars.put("fcx", r.floatCam()[0]);
                    vars.put("fcy", r.floatCam()[1] - 1.62);
                    vars.put("fcz", r.floatCam()[2]);
                    vars.put("fcyaw", r.floatCam()[3]);
                    vars.put("fcpitch", r.floatCam()[4]);
                } else {
                    for (String k : new String[]{"fcx", "fcy", "fcz", "fcyaw", "fcpitch"}) vars.remove(k);
                }
                if (!r.npcs().isEmpty()) {
                    vars.put("nx", r.npcs().getFirst()[0]);
                    vars.put("ny", r.npcs().getFirst()[1]);
                    vars.put("nz", r.npcs().getFirst()[2]);
                }
            }
            case "npcview" -> {
                // npcview <entity type>: a free camera spot with a clear view of the face of the nearest such person
                // to {cx} {cz} (else the player): sets camx camy (feet) camz camyaw campitch
                String type = arg.strip();
                double fx = vars.getOrDefault("cx", Double.NaN), fz = vars.getOrDefault("cz", Double.NaN);
                double[] cam = need().getServer().computeOnServer(server -> {
                    ServerLevel level = StructAudit.sea(server);
                    var et = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(type)).orElse(null);
                    if (et == null) return null;
                    Vec3 from = Double.isNaN(fx) ? server.getPlayerList().getPlayers().getFirst().position() : new Vec3(fx, 64, fz);
                    Entity best = null;
                    for (Entity e : level.getEntities(et, e -> true)) {
                        if (best == null || horiz(e.position(), from) < horiz(best.position(), from)) best = e;
                    }
                    if (best == null) return null;
                    double[] c = StructAudit.npcCamera(level, best);
                    LOG.info("[bctest] NPCVIEW {} at {} camera {}", type, best.blockPosition().toShortString(),
                            c == null ? "NONE (no free spot with a clear view)" : String.format(Locale.ROOT, "%.2f %.2f %.2f %.1f %.1f", c[0], c[1], c[2], c[3], c[4]));
                    return c;
                });
                for (String k : new String[]{"camx", "camy", "camz", "camyaw", "campitch"}) vars.remove(k);
                if (cam != null) {
                    vars.put("camx", cam[0]);
                    vars.put("camy", cam[1] - 1.62);
                    vars.put("camz", cam[2]);
                    vars.put("camyaw", cam[3]);
                    vars.put("campitch", cam[4]);
                }
            }
            case "overview" -> {
                // overview [0-3]: a camera above the terrain, out from the last audited box along a diagonal, looking
                // at its center: sets ovx ovy (feet) ovz ovyaw ovpitch
                if (lastBox == null) {
                    LOG.warn("[bctest] overview: no audited box");
                    break;
                }
                int dir = arg.isEmpty() ? 0 : Integer.parseInt(arg);
                BoundingBox b = lastBox;
                double[] c = need().getServer().computeOnServer(server -> StructAudit.overview(StructAudit.sea(server), b, dir));
                vars.put("ovx", c[0]);
                vars.put("ovy", c[1] - 1.62);
                vars.put("ovz", c[2]);
                vars.put("ovyaw", c[3]);
                vars.put("ovpitch", c[4]);
                LOG.info("[bctest] OVERVIEW {} {}", dir, String.format(Locale.ROOT, "%.1f %.1f %.1f %.1f %.1f", c[0], c[1], c[2], c[3], c[4]));
            }
            case "nearbe" -> {
                // nearbe <block id> [loot table part|-]: the nearest such container to the player that still has a loot
                // table (with that text), or with "-" none: sets bx by bz
                String[] a = arg.split("\\s+");
                BlockPos bp = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = (ServerLevel) pl.level();
                    BlockPos c = pl.blockPosition(), best = null;
                    for (int cx = (c.getX() >> 4) - 6; cx <= (c.getX() >> 4) + 6; cx++) {
                        for (int cz = (c.getZ() >> 4) - 6; cz <= (c.getZ() >> 4) + 6; cz++) {
                            LevelChunk ch = level.getChunkSource().getChunkNow(cx, cz);
                            if (ch == null) continue;
                            for (BlockEntity be : ch.getBlockEntities().values()) {
                                if (!BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).toString().equals(a[0])) continue;
                                var lt = be instanceof RandomizableContainer rc ? rc.getLootTable() : null;
                                boolean ok = a.length < 2 ? lt != null : a[1].equals("-") ? lt == null : lt != null && lt.identifier().toString().contains(a[1]);
                                if (ok && (best == null || be.getBlockPos().distSqr(c) < best.distSqr(c))) best = be.getBlockPos();
                            }
                        }
                    }
                    return best;
                });
                if (bp == null) {
                    LOG.warn("[bctest] nearbe: no {}", arg);
                    for (String k : new String[]{"bx", "by", "bz"}) vars.remove(k);
                } else {
                    vars.put("bx", (double) bp.getX());
                    vars.put("by", (double) bp.getY());
                    vars.put("bz", (double) bp.getZ());
                    LOG.info("[bctest] NEARBE {} at {}", arg, bp.toShortString());
                }
            }
            case "useblock", "useas" -> {
                // useblock x y z: the player right-clicks that block (server side, like an empty hand)
                // useas <name> x y z: a second (fake) player with that name does it; logs its uuid
                String[] a = arg.split("\\s+");
                String fake = cmd.equals("useas") ? a[0] : null;
                double[] v = nums(String.join(" ", java.util.Arrays.copyOfRange(a, fake == null ? 0 : 1, a.length)));
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = (ServerLevel) pl.level();
                    BlockPos bp = BlockPos.containing(v[0], v[1], v[2]);
                    net.minecraft.server.level.ServerPlayer user = pl;
                    if (fake != null) {
                        java.util.UUID id = java.util.UUID.nameUUIDFromBytes(("bctest:" + fake).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        user = net.fabricmc.fabric.api.entity.FakePlayer.get(level, new com.mojang.authlib.GameProfile(id, fake));
                        user.setPos(bp.getX() + 0.5, bp.getY() + 1, bp.getZ() + 0.5);
                    }
                    var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(bp), net.minecraft.core.Direction.UP, bp, false);
                    var r = level.getBlockState(bp).useWithoutItem(level, user, hit);
                    return r + " on " + level.getBlockState(bp).getBlock() + " as " + user.getName().getString() + " " + user.getUUID();
                });
                LOG.info("[bctest] USE {}", res);
            }
            case "footings" -> net.kasax.raft.content.world.StructureFoundations.enabled = !arg.equals("off");
            case "pieceview" -> {
                // pieceview <structure> <x> <z> <piece> [height]: camera out from the structure's middle past that piece
                // (e.g. the Ashen Forge vault), looking at it, height blocks above its middle: sets svx svy svz svyaw svpitch
                String[] a = arg.split("\\s+");
                double up = a.length > 4 ? Double.parseDouble(a[4]) : 8;
                double[] c = need().getServer().computeOnServer(server -> {
                    ServerLevel level = StructAudit.sea(server);
                    StructureStart st = StructAudit.find(level, a[0], new BlockPos(Integer.parseInt(a[1]), 64, Integer.parseInt(a[2])));
                    if (st == null) return null;
                    BoundingBox all = st.getBoundingBox();
                    BoundingBox pb = st.getPieces().get(Math.min(Integer.parseInt(a[3]), st.getPieces().size() - 1)).getBoundingBox();
                    Vec3 pc = Vec3.atCenterOf(pb.getCenter());
                    Vec3 ac = Vec3.atCenterOf(all.getCenter());
                    Vec3 dir = new Vec3(pc.x - ac.x, 0, pc.z - ac.z);
                    dir = dir.lengthSqr() < 1 ? new Vec3(1, 0, 0) : dir.normalize();
                    double dist = Math.max(all.getXSpan(), all.getZSpan()) * 0.5 + 28;
                    Vec3 eye = new Vec3(pc.x + dir.x * dist, pc.y + up, pc.z + dir.z * dist);
                    float[] r = aim(eye.x, eye.y, eye.z, new Vec3(ac.x, pc.y, ac.z));
                    return new double[]{eye.x, eye.y, eye.z, r[0], r[1]};
                });
                if (c != null) {
                    vars.put("svx", c[0]);
                    vars.put("svy", c[1] - 1.62);
                    vars.put("svz", c[2]);
                    vars.put("svyaw", c[3]);
                    vars.put("svpitch", c[4]);
                    LOG.info("[bctest] PIECEVIEW {}", String.format(Locale.ROOT, "%.1f %.1f %.1f %.1f %.1f", c[0], c[1], c[2], c[3], c[4]));
                }
            }
            case "sideview" -> {
                // sideview: a camera beside the last audited box, far enough to see all of it from the side, from the
                // side with the clearest view: sets svx svy (feet) svz svyaw svpitch
                if (lastBox == null) {
                    LOG.warn("[bctest] sideview: no audited box");
                    break;
                }
                BoundingBox b = lastBox;
                double[] c = need().getServer().computeOnServer(server -> StructAudit.sideview(StructAudit.sea(server), b));
                vars.put("svx", c[0]);
                vars.put("svy", c[1] - 1.62);
                vars.put("svz", c[2]);
                vars.put("svyaw", c[3]);
                vars.put("svpitch", c[4]);
                LOG.info("[bctest] SIDEVIEW {}", String.format(Locale.ROOT, "%.1f %.1f %.1f %.1f %.1f", c[0], c[1], c[2], c[3], c[4]));
            }
            case "lootstat" -> {
                // lootstat <loot table> <n>: roll a chest table n times at the player: empty rolls, stacks and items
                // per roll, and how often each item comes (LOOTSTAT)
                String[] a = arg.split("\\s+");
                int n = a.length > 1 ? Integer.parseInt(a[1]) : 100;
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel level = (ServerLevel) pl.level();
                    var key = net.minecraft.resources.ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse(a[0]));
                    var table = server.reloadableRegistries().getLootTable(key);
                    int empty = 0, stacks = 0, items = 0;
                    Map<String, Integer> per = new TreeMap<>();
                    for (int i = 0; i < n; i++) {
                        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, pl.position())
                                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST);
                        var got = table.getRandomItems(params, level.getRandom());
                        if (got.isEmpty()) empty++;
                        for (var st : got) {
                            stacks++;
                            items += st.getCount();
                            per.merge(BuiltInRegistries.ITEM.getKey(st.getItem()).getPath(), st.getCount(), Integer::sum);
                        }
                    }
                    return String.format(Locale.ROOT, "%s n=%d empty=%d stacks/roll=%.2f items/roll=%.2f %s", a[0], n, empty,
                            stacks / (double) n, items / (double) n, per);
                });
                LOG.info("[bctest] LOOTSTAT {}", res);
            }
            case "path" -> {
                // path <ticks>: follows the player for that many client ticks and logs where the way led (PATH line). Sets {rise} and
                // {drop} (highest and lowest point against the start), {dist} (as the crow flies), {speed} (fastest tick, level, in
                // blocks per second), {bounces} (turns from falling to rising) and {top2} (height of the first bounce over its turn)
                int n = Integer.parseInt(arg);
                List<Vec3> way = new ArrayList<>();
                for (int i = 0; i <= n; i++) {
                    if (i > 0) ctx.waitTick();
                    way.add(ctx.computeOnClient(mc -> mc.player.position()));
                }
                Vec3 from = way.getFirst();
                double rise = 0, drop = 0, fastest = 0, low = 0, top2 = 0;
                int bounces = 0;
                boolean falling = false;
                for (int i = 1; i < way.size(); i++) {
                    Vec3 at = way.get(i), d = at.subtract(way.get(i - 1));
                    rise = Math.max(rise, at.y - from.y);
                    drop = Math.max(drop, from.y - at.y);
                    fastest = Math.max(fastest, d.horizontalDistance() * 20);
                    if (d.y < -0.05) falling = true;
                    if (d.y > 0.05 && falling) {
                        falling = false;
                        if (++bounces == 1) low = way.get(i - 1).y;
                    }
                    if (bounces == 1) top2 = Math.max(top2, at.y - low);
                }
                Vec3 to = way.getLast();
                vars.put("rise", rise);
                vars.put("drop", drop);
                vars.put("dist", to.subtract(from).horizontalDistance());
                vars.put("speed", fastest);
                vars.put("bounces", (double) bounces);
                vars.put("top2", top2);
                LOG.info("[bctest] PATH {} ticks from {} to {}: rise {} drop {} dist {} speed {} bounces {} first bounce {}", n, from, to,
                        f2(rise), f2(drop), f2(vars.get("dist")), f2(fastest), bounces, f2(top2));
            }
            case "expect" -> {
                // expect <label> | <number> <from> <to>: CHECK PASS when the number (usually a {variable}) lies in the range
                String[] a = arg.split("\\s*\\|\\s*", 2);
                double[] v = nums(a[1]);
                count(v[0] >= v[1] && v[0] <= v[2], a[0], f2(v[0]) + " (wanted " + f2(v[1]) + " to " + f2(v[2]) + ")");
            }
            case "menu" -> LOG.info("[bctest] MENU {}", menuText());
            case "checkmenu" -> {
                // checkmenu <label> | <text>: CHECK PASS when the line of the menu command contains the text
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String menu = menuText();
                count(menu.contains(a[1]), a[0], menu);
            }
            case "samemenu" -> {
                // samemenu <label>: CHECK PASS when the open menu of the client has the same slots with the same items (and all
                // their data) as the one of the server, also on the cursor
                List<ItemStack> there = need().getServer().computeOnServer(server ->
                        inMenu(server.getPlayerList().getPlayers().getFirst().containerMenu));
                List<ItemStack> here = ctx.computeOnClient(mc -> inMenu(mc.player.containerMenu));
                List<String> differ = new ArrayList<>();
                for (int i = 0; i < Math.min(there.size(), here.size()); i++) {
                    if (!AquariumChecks.same(there.get(i), here.get(i))) differ.add(i + ": " + there.get(i) + " / " + here.get(i));
                }
                long filled = there.stream().filter(stack -> !stack.isEmpty()).count();
                count(there.size() == here.size() && differ.isEmpty(), arg, "server " + (there.size() - 1) + " slots, client "
                        + (here.size() - 1) + ", " + filled + " items, different: " + differ);
            }
            case "checkscreen" -> {
                // checkscreen <label> | <class>: CHECK PASS when the client shows a screen of that class ("none": no screen)
                String[] a = arg.split("\\s*\\|\\s*", 2);
                String screen = ctx.computeOnClient(mc -> mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName());
                count(screen.equals(a[1]), a[0], screen);
            }
            case "quickmove" -> {
                // quickmove <menu slot>: shift-click that slot of the player's open menu, on the server as the game does
                // it (the slot numbers are the ones the menu command logs; the player's own slots follow the menu's)
                int idx = Integer.parseInt(arg.trim());
                String res = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    var m = pl.containerMenu;
                    if (idx < 0 || idx >= m.slots.size()) return "no slot " + idx + " in " + m.getClass().getSimpleName();
                    String before = m.getSlot(idx).getItem().getCount() + "x" + BuiltInRegistries.ITEM.getKey(m.getSlot(idx).getItem().getItem()).getPath();
                    m.clicked(idx, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, pl);
                    m.broadcastChanges();
                    var after = m.getSlot(idx).getItem();
                    return m.getClass().getSimpleName() + " slot " + idx + ": " + before + " -> " + after.getCount() + "x"
                            + BuiltInRegistries.ITEM.getKey(after.getItem()).getPath();
                });
                LOG.info("[bctest] QUICKMOVE {}", res);
            }
            case "census" -> {
                // census <half size> [x z] [label]: every structure start in that square (Census)
                String[] a = arg.split("\\s+");
                int half = Integer.parseInt(a[0]);
                int x = a.length >= 3 ? Integer.parseInt(a[1]) : 0, z = a.length >= 3 ? Integer.parseInt(a[2]) : 0;
                String label = a.length >= 4 ? a[3] : "census";
                boolean drop = a.length >= 5 && a[4].equals("drop");
                for (String l : need().getServer().computeOnServer(server -> Census.run(server, half, x, z, out, label, drop))) LOG.info("[bctest] {}", l);
            }
            case "chests" -> {
                int r = arg.isEmpty() ? 64 : Integer.parseInt(arg);
                for (String s : need().getServer().computeOnServer(server -> chests(server, r))) LOG.info("[bctest] {}", s);
            }
            case "faceblock", "nearblock" -> {
                // faceblock <block> [radius]: turn to the nearest such block
                // nearblock <block> <radius> <dx> <dy> <dz>: stand at that offset from the nearest such block, facing it
                String[] a = arg.split("\\s+");
                int r = a.length > 1 ? Integer.parseInt(a[1]) : 64;
                BlockPos hit = need().getServer().computeOnServer(server -> nearestBlock(server, a[0], r));
                if (hit == null) {
                    LOG.warn("[bctest] {}: no {} within {}", cmd, a[0], r);
                    break;
                }
                Vec3 c = Vec3.atCenterOf(hit);
                if (cmd.equals("nearblock")) {
                    double[] d = new double[]{Double.parseDouble(a[2]), Double.parseDouble(a[3]), Double.parseDouble(a[4])};
                    double px = c.x + d[0], py = hit.getY() + d[1], pz = c.z + d[2];
                    float[] rot = aim(px, py + 1.62, pz, c);
                    need().getServer().runCommand(String.format(Locale.ROOT, "execute as @p at @s run tp @s %.2f %.2f %.2f %.1f %.1f", px, py, pz, rot[0], rot[1]));
                    ctx.waitTicks(2);
                    ctx.runOnClient(mc -> setPose(mc.player, px, py, pz, rot[0], rot[1], true));
                } else {
                    ctx.runOnClient(mc -> {
                        LocalPlayer pl = mc.player;
                        float[] rot = aim(pl.getX(), pl.getEyeY(), pl.getZ(), c);
                        setPose(pl, pl.getX(), pl.getY(), pl.getZ(), rot[0], rot[1], false);
                    });
                }
                LOG.info("[bctest] {} {} at {}", cmd.toUpperCase(Locale.ROOT), a[0], hit.toShortString());
            }
            case "find" -> {
                String[] a = arg.split("\\s+");
                int r = a.length > 1 ? Integer.parseInt(a[1]) : 48;
                LOG.info("[bctest] FIND {} {}", a[0], need().getServer().computeOnServer(server -> find(server, a[0], r)));
                double[] f = need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    BlockPos best = null;
                    for (BlockPos h : scan(server, a[0], r)) {
                        if (best == null || h.distSqr(pl.blockPosition()) < best.distSqr(pl.blockPosition())) best = h;
                    }
                    return best == null ? null : new double[]{best.getX() + 0.5, best.getY(), best.getZ() + 0.5};
                });
                if (f != null) {
                    vars.put("fx", f[0]);
                    vars.put("fy", f[1]);
                    vars.put("fz", f[2]);
                }
            }
            case "respawn" -> {
                // a world saved with a dead player opens on the death screen: respawn and close it
                boolean dead = ctx.computeOnClient(mc -> mc.player != null && mc.player.isDeadOrDying());
                if (dead) {
                    ctx.runOnClient(mc -> mc.player.respawn());
                    ctx.waitTicks(40);
                    ctx.setScreen(() -> null);
                    LOG.info("[bctest] RESPAWNED");
                }
            }
            case "set" -> {
                String[] a = arg.split("\\s+");
                vars.put(a[0], Double.parseDouble(a[1]));
            }
            case "height" -> {
                // height <x> <z>: hy = the y above the highest solid block there (water and leaves ignored)
                double[] v = nums(arg);
                vars.put("hy", (double) need().getServer().computeOnServer(server -> {
                    var pl = server.getPlayerList().getPlayers().getFirst();
                    ServerLevel lv = (ServerLevel) pl.level();
                    lv.getChunk((int) Math.floor(v[0]) >> 4, (int) Math.floor(v[1]) >> 4);   // generate it first (else: min height)
                    return lv.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR,
                            (int) Math.floor(v[0]), (int) Math.floor(v[1]));
                }));
                LOG.info("[bctest] HEIGHT {} -> {}", arg, vars.get("hy"));
            }
            case "freecam" -> {
                // freecam x y z yaw pitch | off: a detached camera (eye position) for shots; the player stays visible
                if (arg.equals("off")) {
                    freeCam = null;
                } else {
                    freeCam = nums(arg);
                }
            }
            default -> LOG.warn("[bctest] unknown command '{}'", cmd);
        }
    }

    /** Counts a check (CHECK PASS / CHECK FAIL line with what was found). */
    private static String f2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private void count(boolean ok, String label, String found) {
        if (ok) checksPassed++; else checksFailed++;
        LOG.info("[bctest] CHECK {} {} ({})", ok ? "PASS" : "FAIL", label, found);
    }

    /** The tooltip of the item in the player's main hand, lines joined by " | ". */
    private static String mainHandTooltip(Minecraft mc) {
        var stack = mc.player.getMainHandItem();
        StringBuilder sb = new StringBuilder();
        for (var line : stack.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level), mc.player,
                net.minecraft.world.item.TooltipFlag.Default.NORMAL)) {
            if (!sb.isEmpty()) sb.append(" | ");
            sb.append(line.getString());
        }
        return sb.toString();
    }

    /** How many of the item n rolls of a loot table give (block tables: broken by hand, the block's default state). */
    private static int lootCount(net.minecraft.server.MinecraftServer server, String tableId, int n, String itemId) {
        var pl = server.getPlayerList().getPlayers().getFirst();
        ServerLevel level = (ServerLevel) pl.level();
        Identifier id = Identifier.parse(tableId);
        var table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
        var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId));
        var block = id.getPath().startsWith("blocks/")
                ? BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(id.getNamespace(), id.getPath().substring(7))) : null;
        int got = 0;
        for (int i = 0; i < n; i++) {
            var builder = new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                    .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, pl.position());
            var params = block != null
                    ? builder.withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_STATE, block.defaultBlockState())
                            .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.TOOL, net.minecraft.world.item.ItemStack.EMPTY)
                            .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.BLOCK)
                    : builder.create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST);
            for (var st : table.getRandomItems(params, level.getRandom())) {
                if (st.is(item)) got += st.getCount();
            }
        }
        return got;
    }

    /** Which loot tables give the item in n rolls (see checklootall): "none (...)" or "found in ...". */
    private static String lootScan(net.minecraft.server.MinecraftServer server, String itemId, int n, java.util.Set<String> skip) {
        var pl = server.getPlayerList().getPlayers().getFirst();
        ServerLevel level = (ServerLevel) pl.level();
        var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId));
        List<ResourceKey<net.minecraft.world.level.storage.loot.LootTable>> keys = server.reloadableRegistries().lookup()
                .lookupOrThrow(Registries.LOOT_TABLE).listElementIds().toList();
        List<String> found = new ArrayList<>();
        int tables = 0, failed = 0;
        for (var key : keys) {
            Identifier id = key.identifier();
            if (id.getPath().startsWith("entities/") || skip.contains(id.toString())) continue;
            var table = server.reloadableRegistries().getLootTable(key);
            var block = id.getPath().startsWith("blocks/")
                    ? BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), id.getPath().substring(7))).orElse(null) : null;
            tables++;
            int got = 0;
            try {
                for (int i = 0; i < n; i++) {
                    var builder = new net.minecraft.world.level.storage.loot.LootParams.Builder(level);
                    var params = block != null
                            ? builder.withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, pl.position())
                                    .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_STATE, block.defaultBlockState())
                                    .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.TOOL, net.minecraft.world.item.ItemStack.EMPTY)
                                    .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.BLOCK)
                            : builder.create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.EMPTY);
                    for (var st : table.getRandomItems(params, level.getRandom())) {
                        if (st.is(item)) got += st.getCount();
                    }
                }
            } catch (RuntimeException e) {
                failed++;
            }
            if (got > 0) found.add(id + " x" + got);
        }
        String where = tables + " tables x" + n + " rolls, " + failed + " could not be rolled without a mob";
        return found.isEmpty() ? "none (" + where + ")" : "found in " + found + " (" + where + ")";
    }

    /** A dedicated server that the client has joined, used like a world of its own. */
    private record Joined(TestDedicatedServerContext server, TestDedicatedServerConnection connection) implements TestSingleplayerContext {
        @Override
        public TestWorldSave getWorldSave() {
            throw new IllegalStateException("not on a dedicated server");
        }

        @Override
        public TestServerConnection getConnection() {
            return connection;
        }

        @Override
        public TestServerContext getServer() {
            return server;
        }

        @Override
        public void close() {
            connection.close();
            server.close();
        }
    }

    private TestWorldBuilder newWorld(String seed) {
        return ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
            s.setSeed(seed.isEmpty() ? "beachcraft" : seed);
            s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            s.setAllowCommands(true);
            s.setDifficulty(Difficulty.NORMAL);
        });
    }

    /** Always noon and fine weather. */
    private void calm() {
        sp.getServer().runCommand("gamerule advance_time false");
        sp.getServer().runCommand("gamerule advance_weather false");
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("weather clear");
    }

    /** Closes the world, if there is one (it is saved, and kept under another name after the command keep). */
    private void leave() {
        if (sp == null) return;
        Path dir = sp instanceof Joined ? null : sp.getWorldSave().getSaveDirectory();
        sp.close();
        sp = null;
        if (keep != null && dir != null) keepWorld(dir);
    }

    private TestSingleplayerContext need() {
        if (sp == null) throw new IllegalStateException("'world', 'open' or 'server' must come before server commands");
        return sp;
    }

    private static double[] nums(String arg) {
        String[] a = arg.trim().split("[\\s,]+");
        double[] v = new double[a.length];
        for (int i = 0; i < a.length; i++) v[i] = Double.parseDouble(a[i]);
        return v;
    }

    private static Function<Options, KeyMapping> key(String name) {
        return switch (name) {
            case "use" -> o -> o.keyUse;
            case "attack" -> o -> o.keyAttack;
            case "forward" -> o -> o.keyUp;
            case "back" -> o -> o.keyDown;
            case "left" -> o -> o.keyLeft;
            case "right" -> o -> o.keyRight;
            case "jump" -> o -> o.keyJump;
            case "sneak" -> o -> o.keyShift;
            case "sprint" -> o -> o.keySprint;
            case "inventory" -> o -> o.keyInventory;
            case "drop" -> o -> o.keyDrop;
            case "swap" -> o -> o.keySwapOffhand;
            default -> throw new IllegalArgumentException("unknown key " + name);
        };
    }

    /**
     * Waits (at most maxSeconds) until every chunk within the render distance (minus one) is on the client and all
     * sections are drawn, so no half-loaded terrain shows up in a shot.
     */
    private void settle(int maxSeconds) {
        long t0 = System.currentTimeMillis(), end = t0 + maxSeconds * 1000L;
        // 1) the server generates the chunks around the player first: no client frames in the way (with shaders a
        //    frame takes seconds and starves the server thread)
        skipFrames = true;
        try {
            while (System.currentTimeMillis() < end && sp != null && !serverChunksReady()) ctx.waitTicks(20);
        } finally {
            skipFrames = false;
        }
        long t1 = System.currentTimeMillis();
        // 2) the client meshes and draws them; meanwhile a frame at most every 1.5 s
        throttleMs = 1500;
        try {
            ctx.waitTicks(10);
            while (System.currentTimeMillis() < end) {
                if (ctx.computeOnClient(mc -> {
                    if (mc.level == null || mc.player == null) return true;
                    // after a dimension change the player only moves (and sends moves) once the client has loaded
                    // the level: it needs drawn frames for that, else it gives up after 30 s
                    if (mc.getConnection() != null && !mc.getConnection().hasClientLoaded()) return false;
                    int need = Math.max(2, mc.options.getEffectiveRenderDistance() - 1);
                    int cx = mc.player.chunkPosition().x(), cz = mc.player.chunkPosition().z();
                    for (int dx = -need; dx <= need; dx++) {
                        for (int dz = -need; dz <= need; dz++) {
                            if (dx * dx + dz * dz > need * need) continue;
                            if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) return false;
                        }
                    }
                    return mc.levelRenderer.hasRenderedAllSections();
                })) break;
                ctx.waitTicks(10);
            }
        } finally {
            throttleMs = 0;
        }
        ctx.waitTicks(10);
        LOG.info("[bctest] settle took {} s (server {} s)", (System.currentTimeMillis() - t0) / 1000, (t1 - t0) / 1000);
    }

    /** true when every chunk within the render distance (minus one) of the player is fully loaded on the server. */
    private boolean serverChunksReady() {
        int rd = ctx.computeOnClient(mc -> mc.options.getEffectiveRenderDistance());
        return need().getServer().computeOnServer(server -> {
            var pl = server.getPlayerList().getPlayers().getFirst();
            var level = (ServerLevel) pl.level();
            int need = Math.max(2, rd - 1);
            int cx = pl.chunkPosition().x(), cz = pl.chunkPosition().z();
            for (int dx = -need; dx <= need; dx++) {
                for (int dz = -need; dz <= need; dz++) {
                    if (dx * dx + dz * dz > need * need) continue;
                    if (!level.getChunkSource().hasChunk(cx + dx, cz + dz)) return false;
                }
            }
            return true;
        });
    }

    /** Renames the world folder of this run to saves/&lt;keep&gt; (unless it is that folder already). */
    private void keepWorld(Path dir) {
        Path target = dir.resolveSibling(keep);
        if (dir.getFileName().toString().equals(keep)) return;
        try {
            if (Files.exists(target)) {
                LOG.warn("[bctest] keep: {} exists, the world stays in {}", target.getFileName(), dir.getFileName());
                return;
            }
            Files.move(dir, target);
            LOG.info("[bctest] KEPT world as {}", keep);
        } catch (Exception e) {
            LOG.warn("[bctest] keep failed: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ frames

    /** Converts a screenshot to JPEG in the background (and deletes the PNG) while the next frame renders. */
    private void save(Path png, float quality) {
        if (!jpg || png == null) return;
        saver.submit(() -> {
            try {
                BufferedImage src = ImageIO.read(png.toFile());
                int w = src.getWidth(), h = src.getHeight();
                BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                int[] row = new int[w];
                for (int y = 0; y < h; y++) {
                    src.getRGB(0, y, w, 1, row, 0, w);
                    rgb.setRGB(0, y, w, 1, row, 0, w);
                }
                String name = png.getFileName().toString();
                Path dst = png.resolveSibling(name.substring(0, name.length() - 4) + ".jpg");
                ImageWriter wr = ImageIO.getImageWritersByFormatName("jpeg").next();
                ImageWriteParam prm = wr.getDefaultWriteParam();
                prm.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                prm.setCompressionQuality(quality);
                try (ImageOutputStream os = ImageIO.createImageOutputStream(dst.toFile())) {
                    wr.setOutput(os);
                    wr.write(null, new IIOImage(rgb, null, null), prm);
                } finally {
                    wr.dispose();
                }
                Files.delete(png);
            } catch (Exception e) {
                LOG.warn("[bctest] jpeg {} failed: {}", png.getFileName(), e.toString());
            }
        });
    }

    /**
     * rec &lt;name&gt; &lt;frames&gt; &lt;fps&gt; [options]: frame i shows game time i/fps s after the start (ticks run between the
     * frames, the partial tick of each frame keeps the motion smooth). The camera path is applied on the client right
     * before every frame, so it is exact even though a frame takes a second or more to render.
     */
    private void rec(String arg, Map<Integer, List<String>> at) throws Exception {
        String[] a = arg.split("\\s+");
        String name = a[0];
        int frames = Integer.parseInt(a[1]);
        double fps = Double.parseDouble(a[2]);
        Map<String, String> opt = new HashMap<>();
        for (int i = 3; i < a.length; i++) {
            int eq = a[i].indexOf('=');
            if (eq > 0) opt.put(a[i].substring(0, eq), a[i].substring(eq + 1));
        }
        Path dir = out.resolve(name);
        Files.createDirectories(dir);
        Cam cam = ctx.computeOnClient(mc -> Cam.of(mc, opt));
        double tpf = 20.0 / fps;
        long g0 = ctx.computeOnClient(mc -> mc.level == null ? 0L : mc.level.getGameTime());
        FilmSound.start(dir, fps, g0);
        long w0 = System.nanoTime();
        try {
            for (int i = 0; i < frames; i++) {
                double t = i * tpf;
                int whole = (int) Math.floor(t);
                // ticks the game has to run before this frame (actions like "use" run a tick themselves)
                skipFrames = !opt.containsKey("draw");
                try {
                    while (ctx.computeOnClient(mc -> mc.level == null ? 0L : mc.level.getGameTime()) - g0 < whole) ctx.waitTick();
                } finally {
                    skipFrames = false;
                }
                List<String> acts = at.get(i);
                if (acts != null) {
                    for (String c : acts) {
                        try {
                            exec(c);
                        } catch (RuntimeException e) {
                            LOG.warn("[bctest] rec {} action '{}' failed: {}", name, c, e.toString());
                        }
                    }
                }
                float delta = (float) (t - whole);
                if (cam != null) {
                    final int fi = i;
                    ctx.runOnClient(mc -> cam.apply(mc, fi, frames, delta));
                }
                // the framework renders the frame at once, then runs ticks until the GPU has copied it out (two per
                // frame): hold the world meanwhile, else every frame cost two game ticks and a 30 fps clip ran 3x fast
                holdWorld = true;
                Path shot;
                try {
                    shot = ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "f%05d", i)).withDeltaTicks(delta)
                            .disableCounterPrefix().withDestinationDir(dir));
                } finally {
                    holdWorld = false;
                }
                save(shot, 0.93f);
                if (i % 30 == 29) LOG.info("[bctest] rec {}: {}/{} frames, {} ms per frame", name, i + 1, frames, (System.nanoTime() - w0) / 1_000_000 / (i + 1));
            }
        } finally {
            FilmSound.stop();
            if (cam != null && cam.free) freeCam = null;
        }
        LOG.info("[bctest] REC {} {} frames at {} fps, {} ms per frame", name, frames, fps, (System.nanoTime() - w0) / 1_000_000 / Math.max(1, frames));
    }

    /** Puts the client player at a pose, with the "old" values equal so the frame shows exactly that pose. */
    static void setPose(LocalPlayer p, double x, double y, double z, float yaw, float pitch, boolean move) {
        if (move) {
            p.setPos(x, y, z);
            p.setDeltaMovement(Vec3.ZERO);
            p.xo = p.xOld = x;
            p.yo = p.yOld = y;
            p.zo = p.zOld = z;
        }
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
        p.yHeadRotO = yaw;
        p.setYBodyRot(yaw);
        p.yBodyRotO = yaw;
        p.yBob = p.yBobO = yaw;
        p.xBob = p.xBobO = pitch;
    }

    /** yaw, pitch to look from (x, eyeY, z) at a point. */
    static float[] aim(double x, double eyeY, double z, Vec3 t) {
        double dx = t.x - x, dy = t.y - eyeY, dz = t.z - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{yaw, pitch};
    }

    static Entity nearest(Minecraft mc, String type) {
        Entity best = null;
        double bd = Double.MAX_VALUE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == mc.player || !BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString().equals(type)) continue;
            double d = e.distanceToSqr(mc.player);
            if (d < bd) {
                bd = d;
                best = e;
            }
        }
        return best;
    }

    /** A camera path for one clip (all values are of the client player; the camera follows the player). */
    static final class Cam {
        double x0, y0, z0, x1, y1, z1;
        float yaw0, pitch0, yaw1, pitch1;
        boolean ease = true, move;
        Double ocx, ocz;
        double odeg;
        Entity lookEnt;
        Vec3 lookAt;
        double chase = -1, chaseDy, smooth = 0.2, pitchOff, yawOff;
        double cx, cy, cz;
        float cyaw, cpitch;
        boolean first = true, free;

        static Cam of(Minecraft mc, Map<String, String> opt) {
            if (!(opt.containsKey("to") || opt.containsKey("by") || opt.containsKey("orbit") || opt.containsKey("look")
                    || opt.containsKey("cam"))) return null;
            LocalPlayer p = mc.player;
            Cam c = new Cam();
            c.x0 = c.x1 = p.getX();
            c.y0 = c.y1 = p.getY();
            c.z0 = c.z1 = p.getZ();
            c.yaw0 = c.yaw1 = p.getYRot();
            c.pitch0 = c.pitch1 = p.getXRot();
            if (opt.containsKey("cam")) {
                // cam=x,y,z,yaw,pitch: a detached camera starting at that eye position; the player stays visible
                double[] v = nums(opt.get("cam"));
                c.free = true;
                c.x0 = c.x1 = v[0];
                c.y0 = c.y1 = v[1] - p.getEyeHeight();
                c.z0 = c.z1 = v[2];
                c.yaw0 = c.yaw1 = (float) v[3];
                c.pitch0 = c.pitch1 = (float) v[4];
            }
            if (opt.containsKey("to")) {
                String[] v = opt.get("to").split(",");
                if (v.length > 0 && !v[0].equals("~")) c.x1 = Double.parseDouble(v[0]);
                if (v.length > 1 && !v[1].equals("~")) c.y1 = Double.parseDouble(v[1]);
                if (v.length > 2 && !v[2].equals("~")) c.z1 = Double.parseDouble(v[2]);
                if (v.length > 3 && !v[3].equals("~")) c.yaw1 = Float.parseFloat(v[3]);
                if (v.length > 4 && !v[4].equals("~")) c.pitch1 = Float.parseFloat(v[4]);
            }
            if (opt.containsKey("by")) {
                double[] v = nums(opt.get("by"));
                if (v.length > 0) c.x1 += v[0];
                if (v.length > 1) c.y1 += v[1];
                if (v.length > 2) c.z1 += v[2];
                if (v.length > 3) c.yaw1 += (float) v[3];
                if (v.length > 4) c.pitch1 += (float) v[4];
            }
            if (opt.containsKey("orbit")) {
                double[] v = nums(opt.get("orbit"));
                c.ocx = v[0];
                c.ocz = v[1];
                c.odeg = v[2];
            }
            if (opt.containsKey("look")) {
                String l = opt.get("look");
                if (l.contains(":")) {
                    c.lookEnt = nearest(mc, l);
                    if (c.lookEnt == null) LOG.warn("[bctest] rec: no {} to look at", l);
                } else {
                    double[] v = nums(l);
                    c.lookAt = new Vec3(v[0], v[1], v[2]);
                }
            }
            if (opt.containsKey("chase")) {
                double[] v = nums(opt.get("chase"));
                c.chase = v[0];
                c.chaseDy = v.length > 1 ? v[1] : 0;
            }
            if (opt.containsKey("smooth")) c.smooth = Double.parseDouble(opt.get("smooth"));
            if (opt.containsKey("pitch")) c.pitchOff = Double.parseDouble(opt.get("pitch"));
            if (opt.containsKey("yawoff")) c.yawOff = Double.parseDouble(opt.get("yawoff"));
            if (opt.containsKey("ease")) c.ease = !opt.get("ease").equals("0");
            c.move = c.x0 != c.x1 || c.y0 != c.y1 || c.z0 != c.z1 || c.ocx != null || c.chase > 0;
            if (c.move && !c.free && !p.isSpectator() && p.getAbilities().mayfly) {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
            }
            return c;
        }

        void apply(Minecraft mc, int i, int n, float delta) {
            LocalPlayer p = mc.player;
            double f = n <= 1 ? 1 : i / (double) (n - 1);
            double e = ease ? f * f * (3 - 2 * f) : f;
            double x = x0 + (x1 - x0) * e, y = y0 + (y1 - y0) * e, z = z0 + (z1 - z0) * e;
            float yaw = (float) (yaw0 + (yaw1 - yaw0) * e), pitch = (float) (pitch0 + (pitch1 - pitch0) * e);
            if (ocx != null) {
                double ang = Math.toRadians(odeg * e), dx = x - ocx, dz = z - ocz;
                x = ocx + dx * Math.cos(ang) - dz * Math.sin(ang);
                z = ocz + dx * Math.sin(ang) + dz * Math.cos(ang);
                yaw += (float) (odeg * e);
            }
            if (lookEnt != null || lookAt != null) {
                Vec3 t = lookEnt != null ? lookEnt.getPosition(delta).add(0, lookEnt.getBbHeight() * 0.5, 0) : lookAt;
                if (chase > 0) {
                    if (first) {
                        cx = free ? x0 : p.getX();
                        cy = free ? y0 : p.getY();
                        cz = free ? z0 : p.getZ();
                    }
                    double dx = cx - t.x, dz = cz - t.z, d = Math.sqrt(dx * dx + dz * dz);
                    if (d < 1e-3) {
                        dx = 1;
                        d = 1;
                    }
                    double wx = t.x + dx / d * chase, wy = t.y + chaseDy - p.getEyeHeight(), wz = t.z + dz / d * chase;
                    double k = first ? 1 : smooth;
                    cx += (wx - cx) * k;
                    cy += (wy - cy) * k;
                    cz += (wz - cz) * k;
                    x = cx;
                    y = cy;
                    z = cz;
                }
                float[] r = aim(x, y + p.getEyeHeight(), z, t);
                if (first) {
                    cyaw = r[0];
                    cpitch = r[1];
                } else {
                    cyaw += (float) (Mth.wrapDegrees(r[0] - cyaw) * smooth);
                    cpitch += (float) ((r[1] - cpitch) * smooth);
                }
                yaw = (float) (cyaw + yawOff);
                pitch = (float) Mth.clamp(cpitch + pitchOff, -90, 90);
            }
            first = false;
            if (free) {
                freeCam = new double[]{x, y + p.getEyeHeight(), z, yaw, pitch};
            } else {
                setPose(p, x, y, z, yaw, pitch, move);
            }
        }
    }

    // ------------------------------------------------------------------ scouting (server side, results go to the log)

    private static String scout(net.minecraft.server.MinecraftServer server, String id, BlockPos from) {
        var pl = server.getPlayerList().getPlayers().getFirst();
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse("raft:raftdim")));
        if (level == null) level = (ServerLevel) pl.level();
        var reg = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        var holder = reg.get(ResourceKey.create(Registries.STRUCTURE, Identifier.parse(id))).orElse(null);
        if (holder == null) return "unknown structure";
        var found = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), from != null ? from : pl.blockPosition(), 100, false);
        if (found == null && level != pl.level()) {
            // not a structure of the raft dimension (e.g. the driftwood stumps): look in the player's dimension
            level = (ServerLevel) pl.level();
            found = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), from != null ? from : pl.blockPosition(), 100, false);
        }
        if (found == null) return "none nearby";
        BlockPos bp = found.getFirst();
        StructureStart st = level.getChunk(bp.getX() >> 4, bp.getZ() >> 4, ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (st == null || !st.isValid()) return "at " + bp.toShortString() + " (no start)";
        StringBuilder sb = new StringBuilder("at ").append(bp.toShortString()).append(" bbox ").append(box(st.getBoundingBox()));
        for (StructurePiece pc : st.getPieces()) {
            sb.append(" | ");
            if (pc instanceof PoolElementStructurePiece pe) sb.append(pe.getElement()).append(' ').append(pe.getRotation()).append(' ');
            sb.append(box(pc.getBoundingBox()));
        }
        return sb.toString();
    }

    private static String box(BoundingBox b) {
        return b.minX() + " " + b.minY() + " " + b.minZ() + " .. " + b.maxX() + " " + b.maxY() + " " + b.maxZ();
    }

    private static List<String> chests(net.minecraft.server.MinecraftServer server, int r) {
        var pl = server.getPlayerList().getPlayers().getFirst();
        ServerLevel level = (ServerLevel) pl.level();
        BlockPos c = pl.blockPosition();
        List<String> res = new ArrayList<>();
        int rc = (r >> 4) + 1;
        for (int cx = (c.getX() >> 4) - rc; cx <= (c.getX() >> 4) + rc; cx++) {
            for (int cz = (c.getZ() >> 4) - rc; cz <= (c.getZ() >> 4) + rc; cz++) {
                LevelChunk ch = level.getChunkSource().getChunkNow(cx, cz);
                if (ch == null) continue;
                for (BlockEntity be : ch.getBlockEntities().values()) {
                    BlockPos p = be.getBlockPos();
                    if (Math.abs(p.getX() - c.getX()) > r || Math.abs(p.getZ() - c.getZ()) > r) continue;
                    String block = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).toString();
                    if (be instanceof RandomizableContainer rc2) {
                        var lt = rc2.getLootTable();
                        res.add("CHEST " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block + " " + (lt == null ? "-" : lt.identifier()));
                    } else if (block.startsWith("raft:")) {
                        res.add("BE " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block + " " + be.getBlockState());
                    }
                }
            }
        }
        if (res.isEmpty()) res.add("CHEST none within " + r);
        return res;
    }

    private static BlockPos nearestBlock(net.minecraft.server.MinecraftServer server, String id, int r) {
        var pl = server.getPlayerList().getPlayers().getFirst();
        List<BlockPos> hits = scan(server, id, r);
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos h : hits) {
            double d = h.distSqr(pl.blockPosition());
            if (d < bd) {
                bd = d;
                best = h;
            }
        }
        return best;
    }

    private static List<BlockPos> scan(net.minecraft.server.MinecraftServer server, String id, int r) {
        var pl = server.getPlayerList().getPlayers().getFirst();
        ServerLevel level = (ServerLevel) pl.level();
        Block b = BuiltInRegistries.BLOCK.getValue(Identifier.parse(id));
        BlockPos c = pl.blockPosition();
        List<BlockPos> hits = new ArrayList<>();
        int rc = (r >> 4) + 1;
        for (int cx = (c.getX() >> 4) - rc; cx <= (c.getX() >> 4) + rc; cx++) {
            for (int cz = (c.getZ() >> 4) - rc; cz <= (c.getZ() >> 4) + rc; cz++) {
                LevelChunk ch = level.getChunkSource().getChunkNow(cx, cz);
                if (ch == null) continue;
                LevelChunkSection[] secs = ch.getSections();
                for (int si = 0; si < secs.length; si++) {
                    LevelChunkSection s = secs[si];
                    if (s == null || s.hasOnlyAir() || !s.maybeHas(st -> st.is(b))) continue;
                    int y0 = level.getSectionYFromSectionIndex(si) << 4;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                if (s.getBlockState(x, y, z).is(b)) hits.add(new BlockPos((cx << 4) + x, y0 + y, (cz << 4) + z));
                            }
                        }
                    }
                }
            }
        }
        return hits;
    }

    private static String find(net.minecraft.server.MinecraftServer server, String id, int r) {
        List<BlockPos> hits = scan(server, id, r);
        if (hits.isEmpty()) return "none within " + r;
        int minX = Integer.MAX_VALUE, minY = minX, minZ = minX, maxX = Integer.MIN_VALUE, maxY = maxX, maxZ = maxX;
        for (BlockPos h : hits) {
            minX = Math.min(minX, h.getX());
            minY = Math.min(minY, h.getY());
            minZ = Math.min(minZ, h.getZ());
            maxX = Math.max(maxX, h.getX());
            maxY = Math.max(maxY, h.getY());
            maxZ = Math.max(maxZ, h.getZ());
        }
        StringBuilder sb = new StringBuilder(hits.size() + " in " + minX + " " + minY + " " + minZ + " .. " + maxX + " " + maxY + " " + maxZ + ":");
        for (int i = 0; i < Math.min(24, hits.size()); i++) sb.append(' ').append(hits.get(i).toShortString().replace(" ", ""));
        return sb.toString();
    }
}
