package net.kasax.raft.content.gear.item;

import net.kasax.raft.content.gear.GearContent;
import net.kasax.raft.content.gear.SlimeBoots;
import net.kasax.raft.item.custom.TooltipItem;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Slime Slingshot (3.4.16) shoots the player: stand on the ground, aim at a block close by, pull like a bow and let
 * go. The band pushes off from that block, so the flight goes the opposite way: aim at the ground in front of you to fly
 * back and up, straight down to fly up. One point of durability per shot.
 */
public class SlimeSlingshotItem extends TooltipItem {
    /** Ticks for a full pull, as with a bow. */
    private static final float FULL_PULL = 20.0F;
    private static final float WEAKEST = 0.15F;
    private static final double REACH = 5.0;
    /** Speed of a full pull in blocks per tick, and the share of it that counts upwards. */
    private static final double SPEED = 2.8;
    private static final double LIFT = 0.6;
    /** The least lift, so that a shot off a wall leaves the ground. */
    private static final double LEAST_LIFT = 0.12;

    public SlimeSlingshotItem(Properties properties) {
        super(properties, "tooltip.raft.slime_slingshot", "tooltip.raft.slime_slingshot.1", "tooltip.raft.slime_slingshot.2");
    }

    public static float pull(int ticks) {
        float f = ticks / FULL_PULL;
        return Math.min(1.0F, (f * f + 2.0F * f) / 3.0F);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return 72000;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BOW;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    /** Runs on both sides, like a riptide trident: the client moves its own player. */
    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity user, int ticksLeft) {
        if (!(user instanceof Player player)) return false;
        float pull = pull(getUseDuration(stack, user) - ticksLeft);
        if (pull < WEAKEST) return false;
        if (!player.onGround() || player.pick(REACH, 1.0F, false).getType() != HitResult.Type.BLOCK) {
            if (!level.isClientSide()) player.sendOverlayMessage(Component.translatable("message.raft.slime_slingshot.brace"));
            return false;
        }
        Vec3 look = player.getLookAngle();
        double speed = SPEED * pull;
        player.push(-look.x * speed, Math.max(-look.y * LIFT, LEAST_LIFT) * speed, -look.z * speed);
        player.setOnGround(false);
        SlimeBoots.startFlight(player);
        if (!level.isClientSide()) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), GearContent.SLINGSHOT_FLING, SoundSource.PLAYERS, 0.9F,
                    0.8F + pull * 0.4F);
            stack.hurtAndBreak(1, player, player.getUsedItemHand());
        }
        player.getCooldowns().addCooldown(stack, 10);
        player.awardStat(Stats.ITEM_USED.get(this));
        return true;
    }
}
