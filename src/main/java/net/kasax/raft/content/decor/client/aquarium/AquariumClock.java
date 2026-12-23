package net.kasax.raft.content.decor.client.aquarium;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

/**
 * The time by which everything in an aquarium moves: the game time, so that all players see the same, but without its
 * jumps. When the server corrects the clock (after a lag, every second a little) this one catches up gently.
 */
public final class AquariumClock {
    private static @Nullable ClientLevel level;
    private static long game;
    private static double before;
    private static double now;

    private AquariumClock() {
    }

    public static void tick(Minecraft client) {
        ClientLevel current = client.level;
        if (current == null) {
            level = null;
            return;
        }
        long time = current.getGameTime();
        if (current != level || Math.abs(time - now) > 200) {
            level = current;
            before = now = time;
        } else if (time != game) {
            before = now;
            now += 1 + Math.clamp((time - now - 1) * 0.1, -0.5, 0.5);
        }
        game = time;
    }

    static double now(float partialTicks) {
        return Mth.lerp((double) partialTicks, before, now);
    }
}
