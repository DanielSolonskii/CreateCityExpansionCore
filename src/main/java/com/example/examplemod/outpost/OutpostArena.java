package com.example.examplemod.outpost;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.LinkedHashMap;
import java.util.Map;

import static java.lang.Math.abs;
import static net.minecraft.world.level.block.Blocks.*;

/** Plans only solid scenery. The caller validates the whole site before placing anything. */
public final class OutpostArena {
    private static final int[] SIDES = {-1, 1};
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private final BlockPos origin;
    private final boolean alternate;
    private final Block cloth;
    private final Block metal;

    private OutpostArena(BlockPos origin, boolean alternate) {
        this.origin = origin.immutable();
        this.alternate = alternate;
        cloth = alternate ? BLUE_CONCRETE : RED_CONCRETE;
        metal = alternate ? WAXED_WEATHERED_CUT_COPPER : WAXED_CUT_COPPER;
    }

    /** Relative zero is the block under the players' feet. The southern stair lands at -6. */
    public static Map<BlockPos, BlockState> plan(BlockPos origin, boolean spider, boolean alternate) {
        var arena = new OutpostArena(origin, alternate);
        if (spider) arena.cableway();
        else arena.fort();
        arena.entrance(spider);
        arena.controls(spider);
        return arena.blocks;
    }

    private void put(int x, int y, int z, Block block) {
        blocks.put(origin.offset(x, y, z), block.defaultBlockState());
    }

    private void box(int xa, int ya, int za, int xb, int yb, int zb, Block block) {
        for (int y = ya; y <= yb; y++)
            for (int z = za; z <= zb; z++)
                for (int x = Math.min(xa, xb); x <= Math.max(xa, xb); x++)
                    put(x, y, z, block);
    }

    private void step(int x, int y, int z, Block material, Direction up) {
        blocks.put(origin.offset(x, y, z),
                material.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, up));
    }

    private void cable(int xa, int xb, int y, int z) {
        BlockState link = CHAIN.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X);
        for (int x = xa; x <= xb; x++) blocks.put(origin.offset(x, y, z), link);
    }

    private void pier(int x, int z, Block shaft) {
        put(x, -6, z, DEEPSLATE_TILES);
        box(x, -5, z, x, -2, z, shaft);
        put(x, -1, z, POLISHED_DEEPSLATE);
    }

    private void entrance(boolean spider) {
        Block stone = spider ? DARK_OAK_PLANKS : POLISHED_DEEPSLATE;
        for (int z = 15; z <= 21; z++) {
            int y = 15 - z;
            for (int x = -3; x <= 3; x++) {
                if (y == -6) put(x, y, z, stone);
                else {
                    put(x, y - 1, z, stone);
                    step(x, y, z, spider ? SPRUCE_STAIRS : STONE_BRICK_STAIRS, Direction.NORTH);
                }
            }
            for (int s : SIDES) {
                box(4*s, -6, z, 4*s, y, z, stone);
                put(4*s, y + 1, z, z % 3 == 0 ? OCHRE_FROGLIGHT : spider ? metal : STONE_BRICKS);
            }
        }
    }

    private void controls(boolean spider) {
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                int r = abs(x) + abs(z);
                if (r == 3) put(x, 0, z + 9, x*z == 0 ? SEA_LANTERN : metal);
                if (r == 1) put(x, 0, z + 9, CHISELED_TUFF_BRICKS);
            }
        }
        put(0, 0, 9, LODESTONE);
        for (int s : SIDES) {
            for (int z : new int[]{0, 9}) {
                int x = 9*s;
                Block paint = !spider ? YELLOW_CONCRETE : z == 0 ? CYAN_CONCRETE : ORANGE_CONCRETE;
                for (int i = -2; i <= 2; i++) {
                    int dz = 2 - abs(i);
                    for (int t : SIDES) {
                        put(x+i, 0, z+t*dz, i == 0 || dz == 0 ? OCHRE_FROGLIGHT : paint);
                    }
                }
                put(x, 0, z, POLISHED_BLACKSTONE);
                put(x, 1, z, spider ? WAXED_COPPER_BLOCK : GOLD_BLOCK);
                if (spider) {
                    // Opposed arrows for reverse, a cart and two wheels for dispatch.
                    box(11*s, 1, z-1, 11*s, 1, z+1, DEEPSLATE_TILES);
                    if (z == 0) {
                        for (int d : SIDES) {
                            put(11*s, 2, z+d, paint);
                            put(11*s, 3, z+d, SEA_LANTERN);
                            put(11*s, 4, z+d, paint);
                            put(11*s, 3, z+2*d, paint);
                        }
                        put(11*s, 3, z, POLISHED_BLACKSTONE);
                    } else {
                        box(11*s, 2, z-1, 11*s, 2, z+1, paint);
                        for (int d : SIDES) put(11*s, 3, z+d, metal);
                        put(11*s, 3, z, OCHRE_FROGLIGHT);
                    }
                } else {
                    // Inset luminous mirror; the gold switch remains accessible on three sides.
                    for (int d = -2; d <= 2; d++) {
                        int height = 2 - abs(d);
                        box(11*s, 3-height, z+d, 11*s, 3+height, z+d, LIGHT_BLUE_STAINED_GLASS);
                        put(11*s, 3-height, z+d, SMOOTH_QUARTZ);
                        put(11*s, 3+height, z+d, SMOOTH_QUARTZ);
                    }
                    put(11*s, 3, z, SEA_LANTERN);
                    put(11*s, 1, z, CHISELED_POLISHED_BLACKSTONE);
                }
            }
        }
    }

    // The guard post. The central strip is kept clear for the charge and the firing lines.
    private void fort() {
        for (int z = -17; z <= 14; z++) {
            for (int x = -17; x <= 17; x++) {
                int r = abs(x) + abs(z+5);
                int wear = Math.floorMod(31*x + 17*z + x*z, 19);
                Block stone = wear < 2 ? ANDESITE : wear == 2 ? TUFF : alternate ? TUFF_BRICKS : STONE_BRICKS;
                if (r < 8) stone = wear < 3 ? POLISHED_TUFF : POLISHED_ANDESITE;
                if (r == 7 || r == 3) stone = DEEPSLATE_TILES;
                if (r == 6 || (abs(x) == 3 && z > 1)) stone = metal;
                if ((x%7 == 0 && (z+5)%7 == 0) || (r == 7 && (x == 0 || z == -5))) stone = SEA_LANTERN;
                put(x, 0, z, stone);
                // Open, lit vaults under the courtyard. Keep the two lowest courses clear.
                if (x%8 == 0 || z%8 == 0) put(x, -1, z, POLISHED_TUFF);
                if (x%8 == 0 && z%8 == 0) {
                    pier(x, z, TUFF_BRICKS);
                    put(x, -2, z, OCHRE_FROGLIGHT);
                    for (int d : SIDES) {
                        put(x+d, -2, z, POLISHED_TUFF);
                        put(x, -2, z+d, POLISHED_TUFF);
                    }
                }
            }
        }
        int top = alternate ? 5 : 4;
        for (int s : SIDES) {
            for (int z = -17; z <= 14; z++) {
                rampart(17*s, z, -s, 0, z+18, top);
            }
            for (int x = 0; x <= 16; x++) {
                rampart(x*s, -17, 0, 1, x, top);
                if (x >= 4) rampart(x*s, 14, 0, -1, x, top);
            }
            // Stairs climb either the north or the south end of the rampart.
            int facing = alternate ? -1 : 1;
            Direction up = alternate ? Direction.NORTH : Direction.SOUTH;
            for (int i = 1; i <= top; i++) {
                int z = alternate ? -3-i : 2+i;
                for (int x = 13; x <= 14; x++) {
                    box(x*s, 1, z, x*s, i-1, z, POLISHED_TUFF);
                    step(x*s, i, z, STONE_BRICK_STAIRS, up);
                }
            }
            int landing = alternate ? -4-top : 3+top;
            box(13*s, top, landing, 16*s, top, landing, POLISHED_ANDESITE);
            box(13*s, top, landing+facing, 16*s, top, landing+facing, POLISHED_ANDESITE);
            cannon(s, top+1, alternate ? 4 : -5);
            tower(s, -15, top);
            tower(s, 12, top);
        }
        // A clear seven-wide south gate, with a gallery linking the two walks.
        box(-3, top, 13, 3, top, 14, POLISHED_DEEPSLATE);
        for (int x = -5; x <= 5; x++) {
            int h = abs(x) >= 4 ? 1 : abs(x) == 3 ? top-1 : top;
            box(x, h, 14, x, top+1, 14, STONE_BRICKS);
            put(x, top+2, 14, abs(x) % 3 == 0 ? PEARLESCENT_FROGLIGHT : STONE_BRICK_SLAB);
        }
        for (int s : SIDES) {
            box(5*s, 1, 15, 5*s, top+4, 15, POLISHED_DEEPSLATE);
            put(5*s, top+5, 15, OCHRE_FROGLIGHT);
            put(5*s, top+6, 15, QUARTZ_SLAB);
            standard(6*s, 16, top+3);
            box(4*s, top+3, 15, 7*s, top+3, 15, metal);
        }
        keep(top);
    }

    private void rampart(int x, int z, int dx, int dz, int course, int top) {
        box(x, -2, z, x, top+1, z, alternate ? DEEPSLATE_BRICKS : STONE_BRICKS);
        if (course%2 != 0) put(x, -3, z, POLISHED_DEEPSLATE);
        if (course % 4 == 0) {
            pier(x, z, POLISHED_DEEPSLATE);
            box(x-dx, -2, z-dz, x-dx, top, z-dz, POLISHED_TUFF);
            put(x, top+1, z, OCHRE_FROGLIGHT);
        }
        if (course % 3 != 1) {
            put(x, top+2, z, CHISELED_STONE_BRICKS);
            put(x, top+3, z, QUARTZ_SLAB);
        }
        for (int i = 0; i <= 2; i++) put(x+i*dx, top, z+i*dz, POLISHED_ANDESITE);
    }

    private void tower(int side, int z, int top) {
        int x = 15*side;
        int deck = top + (z < 0 ? 7 : 5);
        for (int i = -3; i <= 3; i++) {
            for (int k = -3; k <= 3; k++) {
                int a = abs(i), b = abs(k);
                if (a+b == 6) continue;
                boolean corner = a+b >= 5;
                put(x+i, 0, z+k, POLISHED_DEEPSLATE);
                put(x+i, top, z+k, POLISHED_TUFF);
                put(x+i, deck, z+k, DEEPSLATE_TILES);
                if (a != 3 && b != 3) continue;
                if (corner) pier(x+i, z+k, TUFF_BRICKS);
                boolean door = (i == -3*side && b < 2) || (k == (z < 0 ? 3 : -3) && a < 2);
                for (int y = 1; y < deck; y++) {
                    if (door && y > top && y <= top+3) continue;
                    if (i == -3*side && b < 2 && y <= 2) continue;
                    Block material = corner ? POLISHED_DEEPSLATE : alternate ? TUFF_BRICKS : STONE_BRICKS;
                    if (y == top || y == deck-1) material = CHISELED_STONE_BRICKS;
                    if (i*k == 0 && (y == 2 || y == top+2 || y == top+3)) material = ORANGE_STAINED_GLASS;
                    put(x+i, y, z+k, material);
                }
                if (alternate) {
                    put(x+i, deck+1, z+k, TUFF_BRICKS);
                    put(x+i, deck+2, z+k, corner ? SMOOTH_QUARTZ : STONE_BRICK_SLAB);
                }
            }
        }
        put(x, 0, z, OCHRE_FROGLIGHT);
        put(x, top, z, OCHRE_FROGLIGHT);
        put(x, deck, z, OCHRE_FROGLIGHT);
        for (int d : SIDES) {
            put(x+side, 1, z+d, STRIPPED_SPRUCE_LOG);
            put(x+side, 1, z+2*d, DARK_OAK_PLANKS);
            put(x+side, 2, z+d, POLISHED_BLACKSTONE);
        }
        if (!alternate) {
            put(x+1, deck, z, OCHRE_FROGLIGHT);
            for (int r = 4; r >= 1; r--) {
                for (int i = -r; i <= r; i++) {
                    for (int s : SIDES) {
                        Block tile = abs(i) == r || r == 4 ? SMOOTH_QUARTZ : DEEPSLATE_TILES;
                        if (r == 4 && abs(i) == 3) tile = OCHRE_FROGLIGHT;
                        put(x+i, deck+5-r, z+s*r, tile);
                        put(x+s*r, deck+5-r, z+i, tile);
                        if (abs(i) < r) {
                            put(x+i, deck+5-r, z+s*(r-1), DEEPSLATE_TILES);
                            put(x+s*(r-1), deck+5-r, z+i, DEEPSLATE_TILES);
                        }
                    }
                }
            }
        }
        int pole = deck + (alternate ? 3 : 5);
        box(x, deck+1, z, x, pole+4, z, DARK_OAK_LOG);
        put(x, pole+5, z, OCHRE_FROGLIGHT);
        for (int i = 1; i <= 4; i++) {
            box(x-side*i, pole+2+i/3, z, x-side*i, pole+4, z, i == 2 ? WHITE_CONCRETE : cloth);
        }
        standard(x, z + (z > 0 ? 4 : -4), deck-1);
    }

    private void standard(int x, int z, int top) {
        for (int i = -1; i <= 1; i++) {
            put(x+i, top, z, metal);
            for (int h = 1; h <= 5-abs(i); h++) {
                put(x+i, top-h, z, abs(i)+abs(3-h) == 1 ? WHITE_CONCRETE : cloth);
            }
        }
    }

    private void keep(int top) {
        // Sealed portcullis and a large faceted coat of arms behind the boss.
        for (int i = -6; i <= 6; i++) {
            int a = abs(i);
            int h = top+6+(6-a)/2;
            box(i, top+1, -16, i, h, -16, alternate ? POLISHED_BLACKSTONE_BRICKS : DEEPSLATE_BRICKS);
            box(i, 1, -14, i, h, -14, a >= 5 ? STONE_BRICKS : POLISHED_TUFF);
            box(i, h, -17, i, h, -13, SMOOTH_QUARTZ);
            if (a <= 3) {
                box(i, 1, -13, i, top+1-a/2, -13, a%2 == 0 ? DARK_OAK_LOG : SPRUCE_PLANKS);
                put(i, 2, -13, POLISHED_BLACKSTONE);
                for (int j = -3; j <= 3; j++) {
                    if (a+abs(j) <= 3)
                        put(i, top+5+j, -13, a+abs(j) == 3 ? QUARTZ_BRICKS : i*j == 0 ? SEA_LANTERN : cloth);
                }
            }
            if (a == 5) {
                box(i, 1, -13, i, h, -13, POLISHED_DEEPSLATE);
                put(i, 3, -13, OCHRE_FROGLIGHT);
                standard(i, -12, h);
            }
        }
    }

    private void cannon(int s, int y, int z) {
        box(12*s, y-1, z-2, 16*s, y-1, z+2, DARK_OAK_PLANKS);
        box(12*s, y, z-1, 15*s, y, z+1, STRIPPED_DARK_OAK_LOG);
        for (int d : SIDES) {
            put(13*s, y, z+d, CHISELED_POLISHED_BLACKSTONE);
            put(13*s, y+1, z+d, metal);
        }
        box(9*s, y+1, z, 15*s, y+1, z, POLISHED_BLACKSTONE);
        put(10*s, y+1, z, metal);
        put(9*s, y+1, z, CHISELED_POLISHED_BLACKSTONE);
        put(15*s, y+2, z, OCHRE_FROGLIGHT);
    }

    // Three taut running lines over the fighting deck. The outer suspension chains
    // carry the catch mesh, leaving the full centre span clear below the spider.
    private void cableway() {
        for (int x = -13; x <= 13; x++) {
            int a = abs(x);
            for (int z = -11; z <= 6; z++) {
                boolean frame = a == 13 || z == -11 || z == 3 || z == 6;
                boolean light = x%6 == 0 && (z+2)%6 == 0;
                put(x, -3, z, frame ? POLISHED_DEEPSLATE : light ? SEA_LANTERN : WAXED_OXIDIZED_COPPER_GRATE);
                if (z == -11 && a > 1) put(x, -2, z, x%4 == 0 ? metal : DEEPSLATE_TILES);
            }
            for (int z = -11; z <= 14; z++) {
                boolean crossing = alternate ? a >= 3 && a <= 5 : a <= 2;
                boolean span = z >= -6 && z <= 0;
                if (a < 8 && !span && z < 6 && !(crossing && z > 0)) continue;
                Block floor = alternate ? DARK_OAK_PLANKS : SPRUCE_PLANKS;
                if (x%4 == 0) floor = STRIPPED_DARK_OAK_LOG;
                if (span && a < 8) {
                    if (z == -6 || z == 0) floor = x%2 == 0 ? POLISHED_BLACKSTONE : YELLOW_CONCRETE;
                    if (z == -4 || z == -2) floor = metal;
                    if (z == -3) floor = x%4 == 0 ? SEA_LANTERN : WAXED_COPPER_GRATE;
                } else if (z%4 == 2 && x%5 == 0) floor = OCHRE_FROGLIGHT;
                else if (z > 0 && z < 6 && crossing) floor = WAXED_COPPER_GRATE;
                put(x, 0, z, floor);
                if ((z == 14 && a >= 5) || z == -11 || (a == 13 && z >= 12)) {
                    put(x, 1, z, x%4 == 0 ? OCHRE_FROGLIGHT : DARK_OAK_LOG);
                }
            }
            if (a >= 3 && a <= 6) {
                recoveryStairs(x, -9);
            }
            if (alternate ? a <= 1 : a >= 4 && a <= 6) {
                recoveryStairs(x, 3);
            }
            if (a <= 1) {
                // Maintenance access from below the catch mesh, facing the back of the mine.
                put(x, -6, -15, POLISHED_DEEPSLATE);
                for (int i = 0; i < 3; i++) {
                    box(x, -6, -14+i, x, -6+i, -14+i, DARK_OAK_LOG);
                    step(x, -5+i, -14+i, SPRUCE_STAIRS, Direction.SOUTH);
                }
            }
        }
        for (int s : SIDES) {
            for (int x : new int[]{5, 9, 13}) {
                pier(x*s, 14, DARK_OAK_LOG);
                pier(x*s, 6, DARK_OAK_LOG);
            }
            box(5*s, -1, 14, 13*s, -1, 14, DARK_OAK_LOG);
            box(5*s, -1, 6, 13*s, -1, 6, DARK_OAK_LOG);
            put(2*s, -2, -11, OCHRE_FROGLIGHT);
            for (int z : new int[]{6, 14}) {
                for (int x = 6; x <= 12; x++) {
                    int y = -2-(x%4 == 3 ? 0 : 1);
                    box(x*s, y, z, x*s, -2, z, x == 9 ? OCHRE_FROGLIGHT : STRIPPED_DARK_OAK_LOG);
                }
            }
            winchHouse(s);
            loadingCrane(s);
        }
        for (int z : new int[]{-6, -3, 0}) cable(-16, 16, 13, z);
        suspension(-11);
        suspension(3);
        mineGate();
    }

    private void recoveryStairs(int x, int start) {
        for (int i = 0; i < 3; i++) {
            box(x, -3, start+i, x, -3+i, start+i, POLISHED_DEEPSLATE);
            step(x, -2+i, start+i, SPRUCE_STAIRS, Direction.SOUTH);
        }
    }

    private void suspension(int z) {
        for (int x = -13; x <= 13; x++) {
            int a = abs(x);
            int y = 5+a*a/20;
            int previous = 5+(a+1)*(a+1)/20;
            if (y != previous || a == 13) {
                box(x, y, z, x, previous, z, metal);
            } else {
                cable(x, x, y, z);
            }
            if (a == 7 || a == 10 || a == 12) {
                int base = a == 7 ? -2 : 1;
                put(x, base, z, POLISHED_DEEPSLATE);
                box(x, base+1, z, x, y-1, z, CHAIN);
                put(x, y, z, OCHRE_FROGLIGHT);
            }
        }
    }

    private void winchHouse(int s) {
        // The lower deck is a walk-through truss. A broad stair leads up to the drum gallery.
        for (int x = 13; x <= 19; x++) {
            for (int z = -11; z <= 11; z++) {
                put(s*x, 0, z, z%4 == 0 ? POLISHED_DEEPSLATE : SPRUCE_PLANKS);
                if (z <= 4) {
                    put(s*x, 5, z, x == 16 && z%4 == 0 ? OCHRE_FROGLIGHT : DARK_OAK_PLANKS);
                }
                if (x == 19 || z == 11 || z == -11) {
                    put(s*x, 1, z, z%5 == 0 ? OCHRE_FROGLIGHT : DEEPSLATE_BRICKS);
                }
                if (z <= 4 && (x == 13 || x == 19 || z == -11 || z == 4 && abs(x-16) >= 2)) {
                    put(s*x, 6, z, z%5 == 0 ? OCHRE_FROGLIGHT : metal);
                }
            }
        }
        for (int x : new int[]{13, 19}) {
            for (int z : new int[]{-11, -7, 3, 11}) {
                pier(x*s, z, POLISHED_DEEPSLATE);
                if (z == 11) continue;
                box(x*s, 1, z, x*s, 15, z, STRIPPED_DARK_OAK_LOG);
                for (int y : new int[]{1, 5, 9, 14}) put(x*s, y, z, metal);
            }
            box(x*s, 4, -11, x*s, 4, 4, DEEPSLATE_TILES);
            box(x*s, 14, -11, x*s, 14, 4, DEEPSLATE_TILES);
        }
        for (int i = 1; i <= 5; i++) {
            int z = 10-i;
            for (int x = 15; x <= 17; x++) {
                put(x*s, i-1, z, DARK_OAK_PLANKS);
                step(x*s, i, z, SPRUCE_STAIRS, Direction.NORTH);
            }
            for (int x : new int[]{14, 18}) {
                box(x*s, 1, z, x*s, i, z, STRIPPED_DARK_OAK_LOG);
                put(x*s, i+1, z, i%2 == 1 ? YELLOW_CONCRETE : POLISHED_BLACKSTONE);
            }
        }
        for (int i = 0; i < 9; i++) {
            put(19*s, 6+i, -6+i, metal);
            put(19*s, 14-i, -6+i, metal);
            put(19*s, 6+i, -7+i, POLISHED_DEEPSLATE);
            put(19*s, 14-i, -7+i, POLISHED_DEEPSLATE);
        }
        // Twin bearings and three drums share an axle, with a large spoked wheel at each end.
        for (int z : new int[]{-8, 2}) {
            box(16*s, 6, z, 16*s, 10, z, POLISHED_DEEPSLATE);
            pulley(16*s, z);
        }
        box(16*s, 10, -9, 16*s, 10, 3, POLISHED_BLACKSTONE);
        for (int z : new int[]{-6, -3, 0}) {
            for (int x = -2; x <= 2; x++) {
                int radius = abs(x) == 2 ? 1 : 2;
                box(16*s+x, 10-radius, z, 16*s+x, 10+radius, z,
                        x == 0 ? metal : POLISHED_DEEPSLATE);
            }
        }
        put(16*s, 10, 3, OCHRE_FROGLIGHT);
        put(16*s, 10, -9, OCHRE_FROGLIGHT);
        for (int z : new int[]{-6, -3, 0}) {
            box(10*s, 14, z, 13*s, 14, z, POLISHED_DEEPSLATE);
            put(9*s, 14, z, OCHRE_FROGLIGHT);
        }
        for (int dx = -4; dx <= 4; dx++) {
            int roof = alternate ? 15+(dx+4)/3 : 18-abs(dx);
            int x = (16+dx)*s;
            for (int z = -12; z <= 5; z++) {
                Block tile = abs(dx) == 4 || z == -12 || z == 5 ? DEEPSLATE_TILES : metal;
                if (dx == 0 && z%3 == 0) tile = OCHRE_FROGLIGHT;
                put(x, roof, z, tile);
            }
            box(x, 15, -11, x, roof-1, -11, STRIPPED_SPRUCE_LOG);
            box(x, 15, 4, x, roof-1, 4, STRIPPED_SPRUCE_LOG);
        }
        for (int z : new int[]{-11, 4}) {
            box(13*s, 14, z, 19*s, 14, z, POLISHED_DEEPSLATE);
            for (int dx = -2; dx <= 2; dx++) {
                put((16+dx)*s, 14, z, dx%2 == 0 ? YELLOW_CONCRETE : POLISHED_BLACKSTONE);
            }
        }
    }

    private void pulley(int x, int z) {
        for (int i = -3; i <= 3; i++) {
            for (int j = -3; j <= 3; j++) {
                int r = i*i+j*j;
                if (r >= 8 && r <= 13) put(x+i, 10+j, z, POLISHED_BLACKSTONE);
                else if (r < 8 && (i*j == 0 || abs(i) == abs(j))) put(x+i, 10+j, z, metal);
            }
        }
    }

    private void loadingCrane(int s) {
        int z = alternate ? -9 : 8;
        int x = 13;
        pier(x*s, z, POLISHED_DEEPSLATE);
        box(x*s, 1, z, x*s, 8, z, DARK_OAK_LOG);
        box((x-5)*s, 8, z, (x+1)*s, 8, z, metal);
        for (int i = 1; i <= 3; i++) box((x-i)*s, 4+i, z, (x-i)*s, 5+i, z, STRIPPED_DARK_OAK_LOG);
        int hook = (x-4)*s;
        box(hook, 5, z, hook, 7, z, CHAIN);
        for (int i = -1; i <= 1; i++) {
            put(hook+i, 4, z, i == 0 ? OCHRE_FROGLIGHT : DARK_OAK_PLANKS);
            put(hook+i, 5, z, i == 0 ? CHAIN : metal);
        }
        put((x+1)*s, 7, z, DEEPSLATE_TILES);
    }

    private void mineGate() {
        // The mine's sign is a wolf's face with white fangs framing the approach.
        for (int s : SIDES) {
            for (int z : new int[]{12, 14}) {
                box(5*s, 1, z, 5*s, 8, z, STRIPPED_DARK_OAK_LOG);
                for (int y : new int[]{1, 4, 7}) put(5*s, y, z, metal);
                box(4*s, 1, z, 4*s, 2, z, POLISHED_DEEPSLATE);
                put(4*s, 3, z, OCHRE_FROGLIGHT);
            }
            box(3*s, 4, 14, 3*s, 6, 14, QUARTZ_PILLAR);
            put(2*s, 6, 14, SMOOTH_QUARTZ);
            box(4*s, 9, 14, 4*s, 11, 14, DEEPSLATE_TILES);
            put(3*s, 10, 14, metal);
        }
        box(-6, 7, 13, 6, 7, 14, POLISHED_DEEPSLATE);
        box(-4, 8, 14, 4, 9, 14, DEEPSLATE_BRICKS);
        for (int s : SIDES) {
            put(2*s, 8, 15, OCHRE_FROGLIGHT);
            put(3*s, 9, 15, OCHRE_FROGLIGHT);
            put(s, 7, 15, SMOOTH_QUARTZ);
        }
        put(0, 7, 15, POLISHED_BLACKSTONE);
        put(0, 8, 15, POLISHED_BLACKSTONE);
    }
}
