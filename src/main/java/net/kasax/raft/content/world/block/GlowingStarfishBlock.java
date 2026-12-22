package net.kasax.raft.content.world.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** A starfish that gives light: crafted, placed like the plain one, with a glow particle now and then. */
public class GlowingStarfishBlock extends StarfishBlock {
    public GlowingStarfishBlock(Properties properties) {
        super(properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(12) != 0) return;
        // right at the star, wherever it hangs
        AABB star = state.getShape(level, pos).bounds().inflate(0.06);
        level.addParticle(ParticleTypes.GLOW, pos.getX() + star.minX + random.nextDouble() * star.getXsize(),
                pos.getY() + star.minY + random.nextDouble() * star.getYsize(),
                pos.getZ() + star.minZ + random.nextDouble() * star.getZsize(), 0.0, 0.0, 0.0);
    }
}
