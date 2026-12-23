package net.kasax.raft.content.gear.item;

import net.kasax.raft.item.custom.TooltipItem;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** The Infinite Steak (3.4.16): as filling as a steak and never used up; it needs a moment to grow back after every meal. */
public class InfiniteSteakItem extends TooltipItem {
    /** Ticks until it has grown back. */
    public static final int REGROW = 400;

    public InfiniteSteakItem(Properties properties) {
        super(properties, "tooltip.raft.infinite_steak", "tooltip.raft.infinite_steak.1");
    }

    /** The meal is a copy: hunger, sounds, statistics and advancements are those of any food, only the steak stays. */
    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        super.finishUsingItem(stack.copyWithCount(1), level, entity);
        if (entity instanceof Player player) player.getCooldowns().addCooldown(stack, REGROW);
        return stack;
    }
}
