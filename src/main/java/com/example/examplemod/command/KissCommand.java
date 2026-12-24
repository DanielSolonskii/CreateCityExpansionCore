package com.example.examplemod.command;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.community.CommunityData;
import com.example.examplemod.social.SocialBook;
import com.example.examplemod.social.SocialSavedData;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class KissCommand {
    private static final Map<ServerPlayer, Long> nextKiss = new WeakHashMap<>();

    private KissCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kiss")
                .requires(source -> source.getEntity() instanceof ServerPlayer)
                .executes(ctx -> {
                    ctx.getSource().sendFailure(Component.literal("Укажите ник игрока — /kiss <ник>"));
                    return 0;
                })
                .then(Commands.argument("nick", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                ctx.getSource().getServer().getPlayerList().getPlayers().stream()
                                        .filter(player -> player != ctx.getSource().getEntity())
                                        .map(PlayerNames::name).filter(PlayerNames::usable), builder))
                        .executes(ctx -> sendKiss(ctx.getSource().getPlayerOrException(),
                                StringArgumentType.getString(ctx, "nick")))));
    }

    private static int sendKiss(ServerPlayer sender, String nick) {
        long now = Util.getMillis();
        if (now < nextKiss.getOrDefault(sender, 0L)) {
            sender.sendSystemMessage(Component.literal("Подождите немного перед следующим поцелуем."));
            return 0;
        }
        var server = sender.serverLevel().getServer();
        var target = server.getPlayerList().getPlayers().stream()
                .filter(player -> PlayerNames.name(player).equalsIgnoreCase(nick))
                .findFirst().orElse(null);
        if (target == sender) {
            sender.sendSystemMessage(Component.literal("Выберите другого игрока."));
            return 0;
        }
        if (target == null || !SocialBook.canMessage(SocialSavedData.get(server).book
                .relation(sender.getUUID(), target.getUUID()))
                || CommunityData.get(server).muted(target.getUUID(), sender.getUUID())) {
            sender.sendSystemMessage(Component.literal("Игрок недоступен."));
            return 0;
        }

        nextKiss.put(sender, now + 3000);
        sender.sendSystemMessage(Component.literal("♥ Вы отправили воздушный поцелуй игроку " + PlayerNames.name(target))
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        target.sendSystemMessage(Component.literal("♥ Вам воздушный поцелуй от " + PlayerNames.name(sender))
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        showHearts(sender);
        showHearts(target);
        return 1;
    }

    private static void showHearts(ServerPlayer viewer) {
        var pos = viewer.getEyePosition().add(viewer.getLookAngle().scale(1.5));
        viewer.serverLevel().sendParticles(viewer, ParticleTypes.HEART, false,
                pos.x, pos.y, pos.z, 5, 0.3, 0.15, 0.3, 0);
    }
}
