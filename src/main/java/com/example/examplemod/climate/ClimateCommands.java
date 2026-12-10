package com.example.examplemod.climate;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class ClimateCommands {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var limit = Commands.literal("max_time")
                .executes(ctx -> {
                    var source = ctx.getSource();
                    int seconds = ClimateLedger.get(source.getServer().overworld()).maxSeconds();
                    source.sendSuccess(() -> Component.literal("Лимит смены биомов • " + seconds + " с"), false);
                    return seconds;
                })
                .then(Commands.argument("seconds", IntegerArgumentType.integer(1)).executes(ctx -> {
                    var source = ctx.getSource();
                    int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                    ClimateLedger.get(source.getServer().overworld()).setMaxSeconds(seconds);
                    source.sendSuccess(() -> Component.literal("Лимит смены биомов для новых планов установлен на "
                            + seconds + " с"), true);
                    return seconds;
                }));
        event.getDispatcher().register(Commands.literal("ccec").then(Commands.literal("climate")
                .requires(source -> source.getEntity() instanceof ServerPlayer player
                        && source.getServer().getPlayerList().isOp(player.getGameProfile()))
                .then(limit)));
    }
}
