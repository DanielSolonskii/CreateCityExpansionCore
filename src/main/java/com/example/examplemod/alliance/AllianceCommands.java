package com.example.examplemod.alliance;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import com.example.examplemod.network.AllianceStatePayload;
@EventBusSubscriber(modid="createcityexpansioncore")
public final class AllianceCommands {
    private AllianceCommands(){}
    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        var commands = event.getDispatcher();
        commands.register(open("state"));
        commands.register(open("alliance"));
        commands.register(Commands.literal("ccec").then(open("state")).then(open("alliance")));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> open(String name) {
        return Commands.literal(name).requires(source -> source.getEntity() instanceof ServerPlayer)
                .executes(context -> {
                    var out = new CompoundTag();
                    out.putBoolean("Open", true);
                    PacketDistributor.sendToPlayer(context.getSource().getPlayerOrException(), new AllianceStatePayload(out));
                    return 1;
                });
    }
}
