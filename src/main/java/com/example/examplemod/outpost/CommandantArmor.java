package com.example.examplemod.outpost;

import com.example.examplemod.outpost.OutpostModel.OutpostJoint;

import static net.minecraft.world.level.block.Blocks.*;

/** Parade armour of the Scarlet Spires. Each piece is local to the joint carrying its weight. */
final class CommandantArmor {
    private static final int[] SIDES = {-1, 1};

    private CommandantArmor() {}

    static void equip(OutpostModel m, int level, boolean mortar, boolean ram) {
        cuirass(m.body, level);
        greatHelm(m.helm, level);
        mantle(m.cloak);
        for (int i = 0; i < SIDES.length; i++) {
            arm(m.upperArm[i], m.gauntlet[i], SIDES[i], level);
            leg(m.thigh[i], m.shin[i], m.boot[i], SIDES[i]);
        }
        kiteShield(m.shield, ram);
        bombard(m.cannon);
        if (mortar) {
            // Secondary tubes rise behind the right pauldron, clear of the turning helm.
            for (int s : SIDES) {
                double x = 2.19 + .31*s;
                m.body.beam(NETHERITE_BLOCK, .51, x, 5.29, -.94, x, 6.96, -.31);
                m.body.beam(CUT_COPPER, .57, x, 6.75, -.39, x, 6.9, -.33);
            }
        }
    }

    private static void cuirass(OutpostJoint chest, int level) {
        // The centre of the breastplate stays behind the moving reactor doors.
        chest.box(POLISHED_BLACKSTONE, 0, 4.52, -.08, 2.43, 2.38, 1.79);
        chest.box(NETHERITE_BLOCK, 0, 5.56, -.08, 3.32, .91, 1.88);
        chest.box(NETHER_WART_BLOCK, 0, 6.01, -.09, 2.59, .42, 1.96);
        chest.box(RED_WOOL, 0, 6.13, -.04, 2.12, .31, 1.92);
        chest.box(BLACK_CONCRETE, 0, 3.39, .03, 2.77, .35, 1.89);
        chest.box(CUT_COPPER, 0, 3.52, .03, 2.81, .08, 1.92);
        chest.box(NETHER_WART_BLOCK, 0, 2.79, 1.02, .87, 1.22, .15);
        chest.slant(RED_WOOL, 0, 2.28, 1.03, .62, .62, .16, 45);
        chest.slant(GOLD_BLOCK, 0, 3.32, 1.15, .41, .41, .11, 45);
        chest.slant(RED_CONCRETE, 0, 3.32, 1.23, .23, .23, .08, 45);
        for (int s : SIDES) {
            chest.slant(NETHERITE_BLOCK, 1.24*s, 4.57, .15, .58, 1.95, 1.65, -12*s);
            chest.slant(level >= 3 ? GOLD_BLOCK : CUT_COPPER, 1.24*s, 4.55, .996, .11, 1.81, .12, -12*s);
            chest.slant(NETHERITE_BLOCK, .85*s, 5.65, .76, 1.76, .52, .69, 14*s);
            chest.slant(GOLD_BLOCK, .86*s, 5.54, 1.135, 1.77, .11, .13, 14*s);
            chest.slant(RED_WOOL, 1.35*s, 5.87, 1.16, .43, .43, .13, 45);
        }
    }

    private static void greatHelm(OutpostJoint head, int level) {
        // Basinet with a raised central comb, a narrow T-shaped opening and a pointed bevor.
        head.box(POLISHED_BLACKSTONE, 0, 1.09, -.12, 1.98, 1.81, 1.66);
        head.box(NETHERITE_BLOCK, 0, 1.87, -.1, 1.68, .47, 1.5);
        head.box(BLACK_CONCRETE, 0, 1.04, .8, 1.88, .61, .38);
        head.slant(NETHERITE_BLOCK, 0, .6, .82, .96, .96, .55, 45);
        head.box(GOLD_BLOCK, 0, 1.7, .95, .15, .87, .27);
        head.slant(GOLD_BLOCK, 0, 1.6, 1.13, .39, .39, .14, 45);
        head.slant(REDSTONE_BLOCK, 0, 1.6, 1.23, .24, .24, .09, 45);
        head.box(NETHERITE_BLOCK, 0, 1.01, 1.105, .17, .7, .25);
        head.beam(GOLD_BLOCK, .11, 0, 1.31, 1.27, 0, .28, 1.19);
        for (int s : SIDES) {
            head.slant(NETHERITE_BLOCK, .55*s, 1.71, .06, 1.1, .53, 1.72, -21*s);
            head.slant(NETHERITE_BLOCK, .53*s, 1.41, .96, 1.09, .31, .33, 13*s);
            head.slant(GOLD_BLOCK, .54*s, 1.26, 1.15, 1.07, .084, .1, 13*s);
            head.slant(REDSTONE_BLOCK, .48*s, 1.081, 1.015, .8, .165, .075, 13*s);
            head.slant(SHROOMLIGHT, .45*s, 1.075, 1.067, .66, .072, .048, 13*s);
            head.slant(NETHERITE_BLOCK, .6*s, .57, .61, .79, .84, .89, -23*s);
            head.slant(POLISHED_BLACKSTONE, .41*s, .55, 1.038, .74, .65, .19, 19*s);
            head.slant(BLACK_CONCRETE, .32*s, .54, 1.144, .068, .43, .05, -11*s);
            head.slant(BLACK_CONCRETE, .51*s, .61, 1.145, .063, .36, .05, -11*s);
            // The roots flare sideways before the horns curl up and back into ivory points.
            head.beam(CUT_COPPER, .61, .87*s, 1.34, -.08, 1.27*s, 1.5, -.11);
            head.beam(GOLD_BLOCK, .43, 1.22*s, 1.5, -.11, 1.71*s, 1.96, -.22);
            head.beam(level >= 4 ? GOLD_BLOCK : BONE_BLOCK, .29, 1.68*s, 1.91, -.22, 1.9*s, 2.54, -.4);
            head.beam(BONE_BLOCK, .14, 1.89*s, 2.5, -.4, 1.83*s, 2.96, -.61);
        }
        // A swept horsehair crest, with a bright outer edge and a longer dark fall.
        head.box(GOLD_BLOCK, 0, 2.11, -.03, .42, .24, 1.55);
        head.beam(RED_CONCRETE, .56, 0, 2.22, .46, 0, 2.79, -.23);
        head.beam(RED_WOOL, .68, 0, 2.73, -.2, 0, 2.64, -1.02);
        head.beam(RED_CONCRETE, .49, 0, 2.67, -1.01, 0, 2.02, -1.66);
        head.beam(NETHER_WART_BLOCK, .58, 0, 2.49, -.77, 0, 1.19, -1.52);
        head.beam(RED_WOOL, .31, 0, 2.05, -1.62, 0, .74, -1.92);
    }

    private static void mantle(OutpostJoint cloak) {
        cloak.box(NETHER_WART_BLOCK, 0, -1.03, -.19, 3.72, 2.47, .39);
        cloak.box(NETHER_WART_BLOCK, 0, -3.27, -.46, 3.46, 2.36, .32);
        for (int s : SIDES) {
            cloak.slant(RED_WOOL, 1.88*s, -2.04, -.23, 1.18, 4.31, .33, 11*s);
            cloak.slant(NETHER_WART_BLOCK, 1.42*s, -2.34, -.45, .64, 4.53, .28, 7*s);
            cloak.slant(GOLD_BLOCK, 2.35*s, -2.06, -.46, .087, 4.25, .085, 11*s);
        }
    }

    private static void arm(OutpostJoint upper, OutpostJoint fist, int s, int level) {
        // Overlapping lames and an upturned outer fin distinguish the shoulder from the arm.
        upper.box(POLISHED_BLACKSTONE, 0, -.81, 0, .87, 1.78, .92);
        upper.slant(NETHERITE_BLOCK, .14*s, -.38, 0, 1.6, .61, 1.68, -21*s);
        upper.slant(GOLD_BLOCK, .17*s, -.52, .02, 1.66, .12, 1.74, -21*s);
        upper.slant(NETHERITE_BLOCK, .04*s, .14, 0, 1.94, .88, 2.04, -17*s);
        upper.slant(GOLD_BLOCK, .06*s, .45, 0, 1.97, .12, 2.1, -17*s);
        upper.slant(NETHERITE_BLOCK, -.12*s, .59, -.02, 1.33, .37, 1.61, -13*s);
        upper.slant(NETHERITE_BLOCK, .85*s, .36, -.04, .36, 1.16, 1.11, -34*s);
        upper.slant(level >= 2 ? GOLD_BLOCK : CUT_COPPER, .19*s, .06, 1.06, .52, .52, .12, 45);
        upper.slant(RED_CONCRETE, .19*s, .06, 1.14, .32, .32, .09, 45);
        fist.box(POLISHED_BLACKSTONE, 0, -.62, 0, .91, 1.49, .96);
        fist.box(NETHERITE_BLOCK, 0, -.49, 0, 1.09, .98, 1.14);
        fist.box(GOLD_BLOCK, 0, -.95, 0, 1.12, .13, 1.17);
        fist.box(NETHERITE_BLOCK, 0, -1.41, .03, .96, .79, .93);
        fist.box(POLISHED_BLACKSTONE, -.42*s, -1.33, .32, .34, .54, .48);
    }

    private static void leg(OutpostJoint thigh, OutpostJoint shin, OutpostJoint boot, int s) {
        thigh.box(POLISHED_BLACKSTONE, 0, -.76, -.05, .96, 1.67, 1.02);
        thigh.slant(NETHERITE_BLOCK, .17*s, -.62, .14, 1.22, 1.12, 1.26, 11*s);
        thigh.slant(GOLD_BLOCK, .24*s, -1.08, .14, 1.27, .11, 1.31, 11*s);
        thigh.slant(RED_WOOL, .47*s, -.31, .82, .38, 1.03, .09, 11*s);
        shin.box(POLISHED_BLACKSTONE, 0, -.69, 0, .87, 1.57, .89);
        shin.box(NETHERITE_BLOCK, 0, -.76, .17, .99, 1.22, .91);
        shin.box(CUT_COPPER, 0, -.85, .65, .12, 1.07, .09);
        shin.slant(NETHERITE_BLOCK, 0, -.02, .62, .84, .84, .42, 45);
        shin.slant(GOLD_BLOCK, 0, -.02, .86, .4, .4, .084, 45);
        boot.box(BLACK_CONCRETE, 0, -.36, .28, 1.15, .2, 1.82);
        boot.box(NETHERITE_BLOCK, 0, -.02, .08, 1.12, .59, 1.29);
        boot.box(POLISHED_BLACKSTONE, 0, -.13, .87, 1.16, .43, .71);
        boot.box(GOLD_BLOCK, 0, -.08, .67, 1.19, .43, .1);
    }

    private static void kiteShield(OutpostJoint shield, boolean ram) {
        // The lower half is a single diamond, so the two rims meet in a true point.
        shield.box(NETHERITE_BLOCK, 0, .61, 0, 2.92, 2.64, .31);
        shield.slant(NETHERITE_BLOCK, 0, -.69, 0, 2.07, 2.07, .32, 45);
        shield.box(NETHER_WART_BLOCK, 0, .59, .18, .99, 2.76, .08);
        shield.slant(NETHER_WART_BLOCK, 0, -.81, .18, .7, .7, .09, 45);
        for (int s : SIDES) {
            shield.slant(NETHERITE_BLOCK, .72*s, 1.92, 0, 1.5, .31, .29, -10*s);
            shield.box(GOLD_BLOCK, 1.46*s, .62, .04, .13, 2.7, .38);
            shield.beam(GOLD_BLOCK, .16, 0, 2.16, .16, 1.47*s, 1.9, .16);
            shield.beam(GOLD_BLOCK, .16, 0, -2.16, .15, 1.47*s, -.69, .15);
            shield.slant(GOLD_BLOCK, 1.18*s, 1.62, .19, .22, .22, .13, 45);
            if (ram) {
                shield.beam(NETHERITE_BLOCK, .31, 1.13*s, .48, .16, 1.13*s, -.15, .75);
                shield.beam(GOLD_BLOCK, .2, 1.13*s, -.15, .75, 1.13*s, -.54, .92);
            }
        }
        shield.box(GOLD_BLOCK, 0, .03, .26, .12, 3.59, .11);
        shield.box(GOLD_BLOCK, 0, .21, .27, 2.41, .12, .12);
        for (int s : SIDES) {
            shield.slant(GOLD_BLOCK, 0, .21, .28, .13, 2.4, .1, 45*s);
        }
        shield.slant(GOLD_BLOCK, 0, .21, .34, 1.14, 1.14, .16, 45);
        shield.slant(POLISHED_BLACKSTONE, 0, .21, .44, .93, .93, .13, 45);
        shield.slant(RED_CONCRETE, 0, .21, .52, .69, .69, .12, 45);
        shield.slant(GOLD_BLOCK, 0, .21, .61, .35, .35, .1, 45);
        shield.slant(REDSTONE_BLOCK, 0, .21, .68, .22, .22, .09, 45);
    }

    private static void bombard(OutpostJoint gun) {
        // A faceted barrel, two brass hoops, and a recessed black bore under the muzzle flash.
        gun.box(POLISHED_BLACKSTONE, 0, 0, 1.13, .93, .93, 2.39);
        gun.slant(NETHERITE_BLOCK, 0, 0, 1.13, .81, .81, 2.38, 45);
        gun.box(NETHERITE_BLOCK, 0, 0, .5, 1.14, 1.14, .89);
        gun.box(CUT_COPPER, 0, 0, .91, 1.23, 1.23, .19);
        gun.box(GOLD_BLOCK, 0, 0, 1.91, 1.1, 1.1, .14);
        for (int s : SIDES) {
            gun.box(CUT_COPPER, .49*s, 0, 1.48, .09, .35, .9);
            gun.box(SHROOMLIGHT, .55*s, 0, 1.47, .05, .12, .71);
        }
        gun.slant(NETHERITE_BLOCK, 0, 0, 2.19, .97, .97, .44, 45);
        gun.box(NETHERITE_BLOCK, 0, 0, 2.19, 1.13, 1.13, .46);
        gun.box(CUT_COPPER, 0, 0, 2.43, 1.17, 1.17, .09);
        gun.box(BLACK_CONCRETE, 0, 0, 2.49, .82, .82, .04);
    }
}
