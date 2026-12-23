# bctest – scripted in-game test for Beach Craft

`tools/bctest/run.sh <script.txt> <outdir>` builds the mod, starts a Minecraft client (Xvfb, no sound) with the
test mod in `src/gametest`, runs the script and writes screenshots (`<outdir>/<name>.png`), `latest.log` and
`gradle.log`. It takes the build lock, so only one test or compile runs at a time (about 1–3 minutes).

Script commands (one per line, `#` comments):

| Command | Effect |
| --- | --- |
| `world [seed]` | new creative world with cheats, time frozen at noon, clear weather |
| `reload` | close the world (it is saved) and open it again |
| `cmd <command>` | server command (e.g. `execute in raft:raftdim run tp @p 0 120 0 45 20`) |
| `pcmd <command>` | command as the player at the player (`place template raft:x ~ ~ ~`) |
| `wait <ticks>` | wait game ticks |
| `swait <ticks>` | wait until the server has run that many ticks (a busy server falls behind the client) |
| `swaitfor <ticks> <command>` | wait until a server command succeeds (e.g. `execute if entity @e[type=raft:vessel]`), at most that many server ticks |
| `settle [s]` | wait until the client has loaded the level (after a dimension change) and the chunks around the player are downloaded and drawn |
| `shot <name>` | screenshot |
| `size <w> <h>` | window size (default 1280×720) |
| `hud on/off`, `third on/off`, `gui <n>`, `rd <n>` | HUD, third person camera, GUI scale, render distance |
| `use`, `attack`, `sneak`, `hold <use/attack/forward/jump/sneak> <ticks>` | input |
| `click <x> <y>`, `rclick <x> <y>`, `cursor <x> <y>` | left / right mouse click at a window position, or just move the cursor |
| `keyc <letter or code>` | press a raw key, e.g. `keyc u` (codes: `InputConstants`, SDL scan codes) |
| `type <text>` | type text into the focused text box (e.g. the JEI search field after clicking it) |
| `sneakuse` | hold sneak and press use |
| `pick [data]` | pick block (middle mouse button); with `data` like with Ctrl held (in creative: with what is in the block) |
| `esc` | close the open screen |
| `slot <1-9>` | select a hotbar slot |
| `tab <id> [rows]` | open the creative inventory on a tab (`raft:bc_2_decor`, `raft:bc_0_raft`, ...; the ids from before 3.4 such as `raft:bc_decor` still work), scrolled down by rows, and log its items (`TAB` line) |
| `count [dim]` | log loaded entities per type (`COUNT` line in latest.log) |
| `sounds <name>` / `sounds off` | log every sound the client starts (event, file, volume, pitch, position) to `<outdir>/<name>/sounds.jsonl`, without recording frames |
| `music [constant]` | log the music the game would pick now and the audio module's state (`MUSIC` line: situational music, key place, Leviathan fight, open sea, night, playing piece); `constant` removes the pauses between pieces |
| `log <text>` | marker in the log |
| `census <half> [x z] [label]` | every structure start in the square of that half size around x z, worked out like the game does (placement, then every site check of the mod) without generating chunks: `CENSUS` lines (per km², closest pair of a kind, closest majors of different kinds), all starts in `<outdir>/census/<label>.txt` |
| `audit <structure> [x z] [label]` | compares the nearest such structure with its templates block by block (`AUDIT` line, `<outdir>/audit/<label>.txt`); the `FLOAT` part counts the footing columns (bottom of a piece) with water or air under them and sets a camera `{fcx} {fcy} {fcz} {fcyaw} {fcpitch}` beside the worst one |
| `menu` | logs the open container menu of the player (menu and container class, items): `MENU` line; for other menus than chests the slots outside the player's inventory as `menu slot:container slot=items` |
| `checkmenu <label> \| <text>` | passes when the line of the `menu` command contains the text (`AquariumMenu slots 24`) |
| `checkscreen <label> \| <class>` | passes when the client shows a screen of that class, `none`: no screen |
| `quickmove <menu slot>` | shift-clicks that slot of the player's open menu (on the server, as the game does it); the slot numbers are the menu's (`menu` logs them), the player's inventory follows the menu's own slots: `QUICKMOVE` line |
| `pipe <label> \| <in\|out> <x> <y> <z> <item> <count> <wanted>` | tries to move that many of the item into or out of the block from above through Fabric's item storage, as the pipes of other mods do it; passes when exactly `wanted` of them moved |
| `check <label> \| <command>` | runs a server command as the player: `CHECK PASS` when it succeeds, else `CHECK FAIL`; `checks` logs the totals |
| `checkresult <label> \| <number> \| <command>` | passes when the command gives exactly that result, e.g. `execute if entity @e[type=item]` the number of dropped stacks |
| `checktip <label> \| <text>` | passes when the tooltip of the item in the player's main hand contains the text; `tooltip` just logs it (`TOOLTIP` line) |
| `checkloot <label> \| <table> <rolls> <item> <none\|some>` | rolls a loot table (block tables as broken by hand, others like a chest at the player) and passes when the item never comes (`none`) or comes at least once (`some`) |
| `checklootall <label> \| <item> <rolls> [table ...]` | the same over every loot table but entity tables and the given ones (without a position, so maps do not search): passes when none gives the item |
| `craft <label> \| <count> <item> \| <slots> [\| <rest>]` | crafts in a real crafting menu like a player: up to 9 slots separated by `;`, items in command syntax (`rocks:starfish[block_state={variation:"red"}]`), `-` for an empty slot. Passes when the result is that (or `nothing`), only `rest` stays in the grid (`2xminecraft:bowl`) and no other recipe gives something else for the same grid |
| `recipes <label> \| <start of id> <number>` | how many recipes with ids starting like that are loaded |
| `tagis <label> \| <item tag> <item> ...` | passes when the item tag holds exactly these items |
| `fishstat <label> \| <catches> <treasure min> <max> <junk min> <max>` | pulls in that many fish with the rod in the player's hand (the game's own `FishingHook.retrieve`, with the player's present luck) and passes when the shares of treasure and junk (percent) are in range |
| `checktabs <label> \| <item> <present\|absent>` | whether the item is in any Beach Craft creative tab |
| `path <ticks>` | follows the player for that many ticks and remembers how it moved: `{rise}` and `{drop}` (highest and lowest point against the start), `{dist}` (way over the ground from start to end), `{speed}` (fastest tick over the ground), `{bounces}` (how often a fall turned into a rise), `{top2}` (height of the first bounce); `PATH` line |
| `expect <label> \| <number> <from> <to>` | passes when the number lies in the range; the names of the last `path` can stand for numbers (`{bounces} 1 5`) |

Example:

```
world beachcraft
cmd execute in raft:raftdim run tp @p 0 130 0 -45 30
settle
cmd execute in raft:raftdim run place template raft:old_lighthouse 10 100 10
wait 20
hud off
shot lighthouse
```

`BC_LOOTR=1 tools/bctest/run.sh ...` runs the client with Lootr (optional dependency, `-PwithLootr`).

`settle` logs how long it took (`settle took N s`). Chunk generation on the test machine is slow (3–5 min for a new
area at render distance 8): use `rd 5` and reuse areas within one script. `BC_JFR=/path/x.jfr` records a profile.
Other mods: jars in `build/run/bctest/mods/` are loaded too (remove them again afterwards), e.g. for the recipes of the
`compat` module, see `tools/content/compat/tests/`. `BC_LOADER=0.20.1` runs with a newer Fabric Loader when one of them
needs it.
`BC_JEI=1` runs the client with JEI (Just Enough Items) installed, to test the recipe viewer plugin.
The test mod itself brings a few animals of a made-up mod (`othermod:guppy_bucket`, `othermod:jelly_bottle`, ..., see
`ForeignAnimals`), also some that cannot be drawn: they show what an aquarium makes of buckets it does not know.

Errors from the mod (exceptions, missing models/textures) are in `latest.log`; `run.sh` prints the important lines.
