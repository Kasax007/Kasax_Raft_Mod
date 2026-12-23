package net.kasax.raft.content.gear;

import net.kasax.raft.Raft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/**
 * Slime Boots (3.4.16): no fall damage (an attribute of the boots), and a fall of about three blocks or more ends in a
 * bounce. Sneaking lands softly instead.
 *
 * <p>While bouncing, and after a shot with the Slime Slingshot, the air and the ground touched by a bounce hold a player
 * back less (attributes air_drag_modifier and friction_modifier), so the speed lasts from one bounce to the next. This
 * "slime flight" is over on the ground, in water, on a ladder, when gliding, flying or riding.
 */
public final class SlimeBoots {
    /** The share of its speed a bounce gives back; a slime block gives back all of it. */
    public static final double BOUNCE = 0.9;
    /** Slower landings do not bounce: a jump on level ground lands with about 0.5 blocks per tick. */
    public static final double SLOWEST_BOUNCE = 0.65;
    /** From this height on a landing makes a sound. */
    private static final double HEARD_FROM = 2.5;
    public static final Identifier FLIGHT = Raft.id("slime_flight");
    private static final AttributeModifier LESS_DRAG = new AttributeModifier(FLIGHT, -0.65,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    /** A bounce touches the ground for one tick: with the full friction of the block it would cost almost half the speed. */
    private static final AttributeModifier LESS_FRICTION = new AttributeModifier(FLIGHT, -0.8,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    private SlimeBoots() {
    }

    public static boolean worn(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.FEET).is(GearContent.SLIME_BOOTS);
    }

    /** Asked when an entity hits the ground (not when it sneaks): how much of its speed does the landing give back? */
    public static double bounciness(Entity entity, double ofTheBlock) {
        if (!(entity instanceof LivingEntity living) || living.getDeltaMovement().y > -SLOWEST_BOUNCE || !worn(living)) return ofTheBlock;
        startFlight(living);
        return Math.max(ofTheBlock, BOUNCE);
    }

    /** Server side, once per landing: what everybody around hears and sees. */
    public static void landed(ServerLevel level, LivingEntity entity, double fallDistance) {
        if (fallDistance < HEARD_FROM || !worn(entity)) return;
        boolean soft = entity.isSuppressingBounce();
        if (!soft) startFlight(entity);
        level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), soft ? SoundEvents.SLIME_BLOCK_STEP : GearContent.SLIME_BOUNCE,
                SoundSource.PLAYERS, 0.8F, 0.9F + level.getRandom().nextFloat() * 0.2F);
        level.sendParticles(ParticleTypes.ITEM_SLIME, entity.getX(), entity.getY() + 0.1, entity.getZ(), soft ? 6 : 14, 0.3, 0.05, 0.3, 0.1);
    }

    public static void startFlight(LivingEntity entity) {
        if (!(entity instanceof Player player)) return;
        add(player.getAttribute(Attributes.AIR_DRAG_MODIFIER), LESS_DRAG);
        add(player.getAttribute(Attributes.FRICTION_MODIFIER), LESS_FRICTION);
    }

    private static void add(AttributeInstance attribute, AttributeModifier modifier) {
        if (attribute != null && !attribute.hasModifier(FLIGHT)) attribute.addTransientModifier(modifier);
    }

    public static boolean flies(Player player) {
        AttributeInstance drag = player.getAttribute(Attributes.AIR_DRAG_MODIFIER);
        return drag != null && drag.hasModifier(FLIGHT);
    }

    public static void endFlight(Player player) {
        AttributeInstance drag = player.getAttribute(Attributes.AIR_DRAG_MODIFIER), friction = player.getAttribute(Attributes.FRICTION_MODIFIER);
        if (drag != null) drag.removeModifier(FLIGHT);
        if (friction != null) friction.removeModifier(FLIGHT);
    }

    /**
     * Ticks on the ground after which the flight is over. A bounce touches it for one tick. The server hears of the ground
     * only through the player's packets, which may come late, and what it ends would end for the player too: it waits longer.
     */
    public static int patience(Player player) {
        return !player.level().isClientSide() ? 20 : player.isSuppressingBounce() ? 0 : 2;
    }

    /** Has the slime flight nothing to carry any more? */
    public static boolean grounded(Player player) {
        return player.onGround() || player.isInLiquid() || player.isFallFlying() || player.getAbilities().flying || player.isPassenger()
                || player.onClimbable();
    }
}
