package com.example.examplemod.compat;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.objectweb.asm.Opcodes.*;

/** CBC 5.11.7 takes separate block and entity powers where CBC AT 0.1.4c supplied one. */
public final class CbcAtExplosions {
    private static final String CBC = "rbasamoyai/createbigcannons/munitions/";
    private static final String PROPERTIES = CBC + "config/components/ExplosionPropertiesComponent";
    private static final String ORIGIN = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;";
    private static final String SOURCE = "Lnet/minecraft/world/damagesource/DamageSource;";
    private static final String INTERACTION = "Lnet/minecraft/world/level/Explosion$BlockInteraction;";
    private static final String END = INTERACTION + ")V";

    private CbcAtExplosions() {}

    public static void adapt(ClassNode projectile) {
        for (MethodNode method : projectile.methods) {
            MethodInsnNode power = null;
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                if (call.owner.equals(PROPERTIES) && call.name.equals("explosivePower") && call.desc.equals("()F")) {
                    power = call;
                }
                if (!call.name.equals("<init>")) continue;
                if (call.owner.equals(CBC + "big_cannon/smoke_shell/SmokeExplosion")
                        && call.desc.equals(ORIGIN + "DDDF" + END)) {
                    // The smoke round pushes a constant power followed by BlockInteraction.KEEP.
                    if (!(call.getPrevious() instanceof FieldInsnNode field)
                            || field.getOpcode() != GETSTATIC || !field.desc.equals(INTERACTION)) continue;
                    method.instructions.insertBefore(field, new InsnNode(DUP));
                } else if (power != null && isLegacyExplosion(call)) {
                    splitPower(method, power);
                    power = null;
                } else {
                    continue;
                }
                call.desc = call.desc.replace("DDDF", "DDDFF");
                method.maxStack++;
            }
        }
    }

    private static boolean isLegacyExplosion(MethodInsnNode call) {
        return switch (call.owner) {
            case CBC + "ShellExplosion" -> call.desc.equals(ORIGIN + SOURCE + "DDDFZ" + END);
            case CBC + "autocannon/flak/FlakExplosion" -> call.desc.equals(ORIGIN + SOURCE + "DDDF" + END);
            default -> false;
        };
    }

    private static void splitPower(MethodNode method, MethodInsnNode power) {
        // Keep the original multiplier for entity damage and apply it once to block damage too.
        InsnList block = new InsnList();
        block.add(new InsnNode(DUP));
        block.add(new MethodInsnNode(INVOKEVIRTUAL, PROPERTIES, "blockDamagePower", "()F"));
        if (power.getNext() instanceof LdcInsnNode scale && scale.cst instanceof Float
                && scale.getNext().getOpcode() == FMUL) {
            block.add(new LdcInsnNode(scale.cst));
            block.add(new InsnNode(FMUL));
        }
        block.add(new InsnNode(SWAP));
        method.instructions.insertBefore(power, block);
        power.name = "entityDamagePower";
    }
}
