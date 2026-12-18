package com.example.examplemod.city;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CityRenameCommand {
    private CityRenameCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ccec")
                .then(Commands.literal("city").then(Commands.literal("rename")
                        .requires(source -> source.getEntity() instanceof ServerPlayer)
                        .then(Commands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                            var source = ctx.getSource();
                            var player = source.getPlayerOrException();
                            var cities = CityManager.get(source.getServer().overworld());
                            String name = StringArgumentType.getString(ctx, "name").strip();
                            String error = rename(cities, player.getUUID(), name);
                            if (error != null) {
                                source.sendFailure(Component.literal(error));
                                return 0;
                            }
                            source.sendSuccess(() -> Component.literal("Новое название города — «" + name + "»."), false);
                            return 1;
                        })))));
    }

    static String rename(CityManager cities, UUID actor, String name) {
        City city = cities.getCityByOwner(actor);
        if (city == null || !city.hasPrimaryMember(actor) || !city.getMember(actor).isOwner()) {
            return "Переименовать город может только его мэр.";
        }
        if (name.isBlank() || name.length() > 32 || name.indexOf('§') >= 0
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) {
            return "Введите название от 1 до 32 символов без управляющих кодов.";
        }
        if (city.getName().equals(name)) return "Город уже так называется.";
        // CityManager resolves the legacy operator city by name until its UUID is stored.
        if ("Моржеград".equalsIgnoreCase(name) && !city.getId().equals(cities.getOperatorCityId())) {
            return "Это название зарезервировано.";
        }
        if (cities.getCities().stream().anyMatch(other -> other != city && other.getName().equalsIgnoreCase(name))) {
            return "Город с таким названием уже существует.";
        }
        city.rename(name);
        cities.setDirty();
        return null;
    }
}
