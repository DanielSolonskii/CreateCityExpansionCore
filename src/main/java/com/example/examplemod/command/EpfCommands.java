package com.example.examplemod.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class EpfCommands {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue LIMIT;
    static {
        var builder = new ModConfigSpec.Builder();
        LIMIT = builder.comment("Maximum damage reduction from protection enchantments in percent. Vanilla is 80.")
                .defineInRange("combat.maxEnchantmentProtection", 90, 0, 100);
        SPEC = builder.build();
    }

    public static float cap(float vanilla) {
        return SPEC.isLoaded() ? LIMIT.get() / 4.0F : vanilla;
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ccec").then(Commands.literal("epf")
                .requires(source -> source.hasPermission(4))
                .then(Commands.literal("get").executes(ctx -> {
                    int percent = LIMIT.get();
                    ctx.getSource().sendSuccess(() -> Component.literal("Предел защиты зачарований " + percent + "%"), false);
                    return percent;
                }))
                .then(Commands.literal("set").then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
                        .executes(ctx -> {
                            int percent = IntegerArgumentType.getInteger(ctx, "percent");
                            LIMIT.set(percent);
                            LIMIT.save();
                            ctx.getSource().sendSuccess(() -> Component.literal("Предел защиты зачарований изменён на " + percent + "%"), true);
                            return 1;
                        })))));
    }
}
