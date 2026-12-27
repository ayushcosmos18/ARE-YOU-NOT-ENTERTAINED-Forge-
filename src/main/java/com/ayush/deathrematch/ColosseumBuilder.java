package com.ayush.deathrematch;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Random;

/**
 * Generates an atmospheric, weathered Roman Colosseum suspended in The End void,
 * far away from the main island and dragon fight.
 *
 * Layout (relative to center):
 * - Pit floor: y = 0, radius = 12 (flat sandy/mossy floor for clean axes-only 1v1)
 * - Inner podium wall: radius = 13, height = y+1..y+3
 * - Gladiator chambers: West (-14..-18, y+1..y+3, -2..2) and East (+14..+18, y+1..y+3, -2..2)
 * - Iron-bar portcullis gates: x = -13 and x = +13, z = -1..1, y = 1..3
 * - Stepped amphitheater tiers: radius = 14..19, rising y+4..y+9
 * - Outer arched facade: radius = 20, broken Roman silhouette up to y+14, draped in vines/moss
 */
public final class ColosseumBuilder {
    public static final BlockPos DEFAULT_CENTER = new BlockPos(5000, 100, 5000);
    public static final int PIT_RADIUS = 12;
    public static final int OUTER_RADIUS = 20;
    public static final int ARENA_EXCLUSION_RADIUS = 24;

    private static final long SEED = 20260401L;

    private ColosseumBuilder() {}

    public static BlockPos getVictimSpawn(BlockPos center) {
        return center.offset(-16, 1, 0);
    }

    public static BlockPos getKillerSpawn(BlockPos center) {
        return center.offset(16, 1, 0);
    }

    /**
     * Opens or closes both iron-bar portcullis chamber gates.
     */
    public static void setGates(ServerLevel level, BlockPos center, boolean closed, boolean withEffects) {
        BlockState fill = closed ? Blocks.IRON_BARS.defaultBlockState() : Blocks.AIR.defaultBlockState();
        int[] sides = {-1, 1};
        for (int side : sides) {
            int gx = center.getX() + side * 13;
            for (int dy = 1; dy <= 3; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos pos = new BlockPos(gx, center.getY() + dy, center.getZ() + dz);
                    level.setBlock(pos, fill, 3);
                }
            }
            // When opening, also ensure the pit-side doorway at side * 12 is clear of obstructions
            if (!closed) {
                int ax = center.getX() + side * 12;
                for (int dy = 1; dy <= 2; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        level.setBlock(new BlockPos(ax, center.getY() + dy, center.getZ() + dz),
                                Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                level.setBlock(new BlockPos(ax, center.getY() + 3, center.getZ()),
                        Blocks.AIR.defaultBlockState(), 3);
            }
            if (withEffects) {
                double fx = gx + 0.5;
                double fy = center.getY() + 2.0;
                double fz = center.getZ() + 0.5;
                level.playSound(null, fx, fy, fz,
                        closed ? SoundEvents.IRON_DOOR_CLOSE : SoundEvents.IRON_DOOR_OPEN,
                        SoundSource.BLOCKS, 1.4f, closed ? 0.7f : 0.75f);
                level.playSound(null, fx, fy, fz,
                        SoundEvents.PISTON_EXTEND,
                        SoundSource.BLOCKS, 0.9f, 0.6f);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, fx, fy, fz, 12, 0.25, 0.8, 0.9, 0.02);
            }
        }
    }

    /**
     * Builds the full weathered Colosseum centered at {@code center} inside {@code level}.
     */
    public static void build(ServerLevel level, BlockPos center) {
        Random rng = new Random(SEED);
        int cx = center.getX();
        int cy = center.getY();
        int cz = center.getZ();

        // 1. Clear air volume around the Colosseum (including under-taper)
        for (int dx = -OUTER_RADIUS - 3; dx <= OUTER_RADIUS + 3; dx++) {
            for (int dz = -OUTER_RADIUS - 3; dz <= OUTER_RADIUS + 3; dz++) {
                for (int dy = -6; dy <= 16; dy++) {
                    BlockPos pos = new BlockPos(cx + dx, cy + dy, cz + dz);
                    if (!level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }

        // 2. Main structural shell: foundation, pit floor, podium wall, tiers, outer arches
        for (int dx = -OUTER_RADIUS; dx <= OUTER_RADIUS; dx++) {
            for (int dz = -OUTER_RADIUS; dz <= OUTER_RADIUS; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > OUTER_RADIUS + 0.5) {
                    continue;
                }

                // Tapered stone/deepslate foundation underside
                int depth = (int) Math.max(0, Math.round(5.0 * (1.0 - (dist / (OUTER_RADIUS + 1.0)))));
                for (int dy = -depth - 1; dy <= -1; dy++) {
                    if (dy == -depth - 1 && dist > 15 && rng.nextFloat() < 0.35f) {
                        continue; // weathered uneven bottom edge
                    }
                    set(level, cx + dx, cy + dy, cz + dz, pickFoundation(rng, dy));
                }

                // Pit floor (y = 0) — completely flat for crisp axes-only PvP
                if (dist <= PIT_RADIUS + 0.4) {
                    set(level, cx + dx, cy, cz + dz, pickPitFloor(rng, dx, dz, dist));
                } else if (dist <= 13.5) {
                    // Inner podium wall base + height 1..3
                    set(level, cx + dx, cy, cz + dz, pickWeatheredStone(rng, 0.35f));
                    for (int dy = 1; dy <= 3; dy++) {
                        // Recessed lantern alcove on N, S, NE, NW, SE, SW
                        if (dy == 2 && isPodiumLanternSpot(dx, dz)) {
                            set(level, cx + dx, cy + dy, cz + dz, Blocks.LANTERN.defaultBlockState());
                        } else {
                            set(level, cx + dx, cy + dy, cz + dz, pickWeatheredStone(rng, dy == 1 ? 0.5f : 0.3f));
                        }
                    }
                    // Podium coping ledge
                    set(level, cx + dx, cy + 3, cz + dz, pickPodiumTop(rng));
                } else if (dist <= 19.2) {
                    // Amphitheater stepped seating tiers rising outward
                    int tier = (int) Math.floor(dist - 13.5);
                    int floorY = 3 + tier;
                    for (int dy = 0; dy <= floorY; dy++) {
                        if (dy == floorY) {
                            set(level, cx + dx, cy + dy, cz + dz, pickTierSurface(rng, tier));
                        } else {
                            set(level, cx + dx, cy + dy, cz + dz, pickWeatheredStone(rng, 0.25f));
                        }
                    }
                    // Occasional mossy tufts sitting neatly along the rim
                    if (tier >= 4 && rng.nextFloat() < 0.08f) {
                        set(level, cx + dx, cy + floorY + 1, cz + dz, Blocks.MOSS_CARPET.defaultBlockState());
                    }
                } else {
                    // Outer Colosseum arched wall (radius ~19.2..20.5)
                    double angle = Math.atan2(dz, dx);
                    double normAngle = angle < 0 ? angle + Math.PI * 2.0 : angle;

                    // 16 evenly spaced Roman bays around the circumference
                    double bayPos = (normAngle / (Math.PI * 2.0)) * 16.0;
                    double bayFrac = bayPos - Math.floor(bayPos);
                    boolean isPillar = bayFrac < 0.34 || bayFrac > 0.66;

                    // Uneven ancient ruin top height (taller on North/South sides, gently crumbled on corners)
                    int maxHeight = 13 + (int) Math.round(1.8 * Math.cos(normAngle * 2.0));
                    if (rng.nextFloat() < 0.14f) {
                        maxHeight -= rng.nextInt(3);
                    }
                    // Keep the wall directly above chambers intact & imposing
                    if (Math.abs(dz) <= 3 && Math.abs(dx) >= 18) {
                        maxHeight = Math.max(maxHeight, 13);
                    }

                    for (int dy = 0; dy <= maxHeight; dy++) {
                        boolean lowerArchOpen = !isPillar && dy >= 5 && dy <= 7;
                        boolean upperArchOpen = !isPillar && dy >= 10 && dy <= 11;
                        if (lowerArchOpen || upperArchOpen) {
                            continue;
                        }
                        if (dy == maxHeight && rng.nextFloat() < 0.25f && dy > 10) {
                            set(level, cx + dx, cy + dy, cz + dz, Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState());
                        } else {
                            float mossChance = dy <= 3 ? 0.5f : (dy >= maxHeight - 2 ? 0.35f : 0.22f);
                            set(level, cx + dx, cy + dy, cz + dz, pickWeatheredStone(rng, mossChance));
                        }
                    }

                    // Crown main pillars around the rim with warm flickering campfires for dramatic End silhouette
                    int bayIndex = (int) Math.floor(bayPos) % 16;
                    if (isPillar && bayFrac < 0.17 && (bayIndex % 2 == 0) && maxHeight >= 11) {
                        set(level, cx + dx, cy + maxHeight + 1, cz + dz,
                                Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
                    }
                }
            }
        }

        // 3. Carve & dress the two opposing Gladiator Chambers (West = Victim, East = Killer)
        buildChamber(level, cx, cy, cz, -1, rng);
        buildChamber(level, cx, cy, cz, 1, rng);

        // 4. Add subtle inner archways / mossy pillars framing the chamber gates
        buildGateFrame(level, cx, cy, cz, -1, rng);
        buildGateFrame(level, cx, cy, cz, 1, rng);

        // 5. Drape hanging vines inside the podium wall and tiers for authentic overgrown ruin feel
        drapeVines(level, cx, cy, cz, rng);

        // 6. Place invisible vanilla Light blocks above the pit so PvP stays crisp against the End sky
        int[] lightCoords = {0, -6, 6};
        for (int lx : lightCoords) {
            for (int lz : lightCoords) {
                BlockPos lp = new BlockPos(cx + lx, cy + 3, cz + lz);
                if (level.getBlockState(lp).isAir()) {
                    level.setBlock(lp, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 12), 2);
                }
            }
        }

        // 7. Ensure both portcullis gates start CLOSED
        setGates(level, center, true, false);
    }

    private static void buildChamber(ServerLevel level, int cx, int cy, int cz, int side, Random rng) {
        // Tunnel / chamber spans x = side * 13..18, z = -2..2, y = 1..3
        int minX = side < 0 ? -18 : 13;
        int maxX = side < 0 ? -13 : 18;

        // Gate doorway opening is x = side * 13 (portcullis) and x = side * 12 (arch opening).
        // Do NOT let the chamber outer wall overwrite dx = side * 12!
        for (int dx = minX - 1; dx <= maxX + 1; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = 0; dy <= 4; dy++) {
                    boolean insideRoom = (dx >= minX && dx <= maxX) && Math.abs(dz) <= 2 && dy >= 1 && dy <= 3;
                    boolean insideTunnel = (dx == side * 13) && Math.abs(dz) <= 1 && dy >= 1 && dy <= 3;

                    // Leave the pit-side doorway clear; buildGateFrame handles the decorative frame at side * 12
                    if (dx == side * 12) {
                        if (Math.abs(dz) <= 1 && dy >= 1 && dy <= 3) {
                            set(level, cx + dx, cy + dy, cz + dz, Blocks.AIR.defaultBlockState());
                        }
                        continue;
                    }

                    if (dx == side * 13) {
                        // Gate face wall
                        if (insideTunnel) {
                            set(level, cx + dx, cy + dy, cz + dz, Blocks.AIR.defaultBlockState());
                        } else if (dy == 2 && Math.abs(dz) == 2) {
                            set(level, cx + dx, cy + dy, cz + dz, Blocks.IRON_BARS.defaultBlockState());
                        } else if (dy >= 1 && dy <= 4 && Math.abs(dz) <= 3) {
                            set(level, cx + dx, cy + dy, cz + dz, pickChamberWall(rng));
                        }
                        continue;
                    }

                    if (insideRoom) {
                        set(level, cx + dx, cy + dy, cz + dz, Blocks.AIR.defaultBlockState());
                    } else if (dy == 0) {
                        // Solid dark mossy stone floor
                        set(level, cx + dx, cy + dy, cz + dz,
                                rng.nextFloat() < 0.3f ? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
                                        : (rng.nextFloat() < 0.5f ? Blocks.DEEPSLATE_BRICKS.defaultBlockState()
                                        : Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState()));
                    } else if (dy == 4 && Math.abs(dz) <= 2 && dx >= minX && dx <= maxX) {
                        // Heavy arched ceiling over the chamber
                        set(level, cx + dx, cy + dy, cz + dz, pickChamberWall(rng));
                    } else if (Math.abs(dx - (side * 15.5)) <= 3.6 && Math.abs(dz) <= 3) {
                        // Chamber outer walls (back wall at side * 19, side walls at dz = +-3)
                        set(level, cx + dx, cy + dy, cz + dz, pickChamberWall(rng));
                    }
                }
            }
        }

        // Hanging lantern inside each chamber for moody gladiator prep lighting
        set(level, cx + (side * 16), cy + 3, cz, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        // Subtle floor line pointing toward the gate
        BlockState marker = side < 0 ? Blocks.RED_TERRACOTTA.defaultBlockState() : Blocks.CYAN_TERRACOTTA.defaultBlockState();
        set(level, cx + (side * 16), cy, cz, marker);
        set(level, cx + (side * 15), cy, cz, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        set(level, cx + (side * 14), cy, cz, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
        // Decorative stone wall trim / empty weapon-rack feel in back corner
        set(level, cx + (side * 18), cy + 1, cz - 2, Blocks.STONE_BRICK_WALL.defaultBlockState());
        set(level, cx + (side * 18), cy + 1, cz + 2, Blocks.STONE_BRICK_WALL.defaultBlockState());
        set(level, cx + (side * 18), cy + 2, cz - 2, Blocks.CHAIN.defaultBlockState());
        set(level, cx + (side * 18), cy + 2, cz + 2, Blocks.CHAIN.defaultBlockState());
    }

    private static void buildGateFrame(ServerLevel level, int cx, int cy, int cz, int side, Random rng) {
        int gx = side * 12;
        Direction facingPit = side < 0 ? Direction.EAST : Direction.WEST;
        // Ensure full 3x3 arch doorway is completely clear
        for (int dy = 1; dy <= 3; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                set(level, cx + gx, cy + dy, cz + dz, Blocks.AIR.defaultBlockState());
            }
        }
        for (int dy = 1; dy <= 4; dy++) {
            set(level, cx + gx, cy + dy, cz - 2, pickWeatheredStone(rng, dy == 1 ? 0.5f : 0.25f));
            set(level, cx + gx, cy + dy, cz + 2, pickWeatheredStone(rng, dy == 1 ? 0.5f : 0.25f));
        }
        // Lintel arch above gate
        for (int dz = -1; dz <= 1; dz++) {
            set(level, cx + gx, cy + 4, cz + dz,
                    dz == 0 ? Blocks.CHISELED_STONE_BRICKS.defaultBlockState() : pickWeatheredStone(rng, 0.3f));
        }
        // Warm gate lanterns flanking the exit into the pit
        set(level, cx + gx, cy + 4, cz - 2, Blocks.LANTERN.defaultBlockState());
        set(level, cx + gx, cy + 4, cz + 2, Blocks.LANTERN.defaultBlockState());
        // Subtle worn stone steps leading out onto the sand
        set(level, cx + gx, cy, cz - 1, Blocks.MOSSY_STONE_BRICKS.defaultBlockState());
        set(level, cx + gx, cy, cz, Blocks.CRACKED_STONE_BRICKS.defaultBlockState());
        set(level, cx + gx, cy, cz + 1, Blocks.MOSSY_STONE_BRICKS.defaultBlockState());
        // Inverted stair corbels framing the top inner corners of the arch
        set(level, cx + gx, cy + 3, cz - 1, Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.SOUTH)
                .setValue(StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP));
        set(level, cx + gx, cy + 3, cz + 1, Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.NORTH)
                .setValue(StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP));
        // Subtle side banner stone accent above lintel
        set(level, cx + (side * 13), cy + 5, cz, facingPit == Direction.EAST ? Blocks.RED_TERRACOTTA.defaultBlockState() : Blocks.CYAN_TERRACOTTA.defaultBlockState());
    }

    private static void drapeVines(ServerLevel level, int cx, int cy, int cz, Random rng) {
        for (int dx = -19; dx <= 19; dx++) {
            for (int dz = -19; dz <= 19; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist < 11.4 || dist > 12.6) {
                    continue;
                }
                // Don't block the chamber doorways
                if (Math.abs(dz) <= 2 && Math.abs(dx) >= 11) {
                    continue;
                }
                if (rng.nextFloat() < 0.28f) {
                    Direction vineAttach = getOutwardCardinal(dx, dz);
                    int len = 1 + rng.nextInt(3);
                    for (int i = 0; i < len; i++) {
                        BlockPos vp = new BlockPos(cx + dx, cy + 3 - i, cz + dz);
                        if (level.getBlockState(vp).isAir()) {
                            BlockState vine = Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(vineAttach), true);
                            level.setBlock(vp, vine, 2);
                        }
                    }
                }
            }
        }
    }

    private static Direction getOutwardCardinal(int dx, int dz) {
        if (Math.abs(dx) > Math.abs(dz)) {
            return dx > 0 ? Direction.EAST : Direction.WEST;
        }
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static boolean isPodiumLanternSpot(int dx, int dz) {
        // Cardinal N/S and four diagonals on the inner podium rim
        if (dx == 0 && Math.abs(dz) == 13) return true;
        return Math.abs(Math.abs(dx) - 9) <= 0 && Math.abs(Math.abs(dz) - 9) <= 0;
    }

    private static BlockState pickPitFloor(Random rng, int dx, int dz, double dist) {
        // Central weathered stone medallion ring
        if (dist <= 2.3) {
            if (dist <= 1.1) {
                return Blocks.CHISELED_SANDSTONE.defaultBlockState();
            }
            return rng.nextFloat() < 0.35f ? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
                    : Blocks.CUT_SANDSTONE.defaultBlockState();
        }
        // Subtle axis line guiding eyes from chamber to chamber
        if (dz == 0 && Math.abs(dx) <= 11 && Math.abs(dx) >= 3) {
            return rng.nextFloat() < 0.3f ? Blocks.CRACKED_STONE_BRICKS.defaultBlockState()
                    : Blocks.SMOOTH_SANDSTONE.defaultBlockState();
        }
        // Moss creeps inward around the pit perimeter
        double edgeFactor = Math.max(0.0, (dist - 8.5) / 3.5);
        if (rng.nextDouble() < edgeFactor * 0.65) {
            float m = rng.nextFloat();
            if (m < 0.45f) return Blocks.MOSSY_COBBLESTONE.defaultBlockState();
            if (m < 0.75f) return Blocks.MOSS_BLOCK.defaultBlockState();
            return Blocks.COARSE_DIRT.defaultBlockState();
        }
        // Natural weathered arena sand
        float r = rng.nextFloat();
        if (r < 0.48f) return Blocks.SAND.defaultBlockState();
        if (r < 0.72f) return Blocks.SANDSTONE.defaultBlockState();
        if (r < 0.86f) return Blocks.SMOOTH_SANDSTONE.defaultBlockState();
        if (r < 0.94f) return Blocks.COARSE_DIRT.defaultBlockState();
        return Blocks.GRAVEL.defaultBlockState();
    }

    private static BlockState pickWeatheredStone(Random rng, float mossChance) {
        if (rng.nextFloat() < mossChance) {
            return rng.nextFloat() < 0.55f ? Blocks.MOSSY_STONE_BRICKS.defaultBlockState()
                    : Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        }
        float r = rng.nextFloat();
        if (r < 0.38f) return Blocks.STONE_BRICKS.defaultBlockState();
        if (r < 0.62f) return Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
        if (r < 0.80f) return Blocks.COBBLESTONE.defaultBlockState();
        return Blocks.ANDESITE.defaultBlockState();
    }

    private static BlockState pickPodiumTop(Random rng) {
        float r = rng.nextFloat();
        if (r < 0.35f) return Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        if (r < 0.65f) return Blocks.STONE_BRICKS.defaultBlockState();
        if (r < 0.85f) return Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
        return Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
    }

    private static BlockState pickTierSurface(Random rng, int tier) {
        if (rng.nextFloat() < 0.32f) {
            return rng.nextFloat() < 0.6f ? Blocks.MOSSY_STONE_BRICKS.defaultBlockState()
                    : Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        }
        float r = rng.nextFloat();
        if (r < 0.4f) return Blocks.SMOOTH_STONE.defaultBlockState();
        if (r < 0.7f) return Blocks.STONE_BRICKS.defaultBlockState();
        return Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
    }

    private static BlockState pickChamberWall(Random rng) {
        float r = rng.nextFloat();
        if (r < 0.30f) return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        if (r < 0.50f) return Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
        if (r < 0.72f) return Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        if (r < 0.88f) return Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        return Blocks.STONE_BRICKS.defaultBlockState();
    }

    private static BlockState pickFoundation(Random rng, int dy) {
        if (dy <= -4) {
            return rng.nextFloat() < 0.5f ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        }
        return pickWeatheredStone(rng, 0.25f);
    }

    private static void set(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, 2);
    }
}
