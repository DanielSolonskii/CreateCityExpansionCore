package com.example.examplemod.command;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.auth.CommandNames;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class ModerationCommands {
    private static final String WARNING_COUNT = "CCECWarningCount";
    private static final Pattern PART = Pattern.compile("([0-9]+)([smhdw])", Pattern.CASE_INSENSITIVE);
    private static final SimpleCommandExceptionType INVALID_DURATION = new SimpleCommandExceptionType(
            Component.literal("Укажите положительный срок, например 30s, 15m, 1h30m, 2d или 1w."));
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss 'UTC'")
            .withZone(ZoneOffset.UTC);

    private ModerationCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("warn")
                .requires(source -> source.hasPermission(Commands.LEVEL_ADMINS))
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                .executes(ModerationCommands::warn))));

        event.getDispatcher().register(Commands.literal("tempban")
                .requires(source -> source.hasPermission(Commands.LEVEL_ADMINS))
                .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("duration", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        List.of("30s", "10m", "1h", "1h30m", "1d", "1w"), builder))
                                .executes(ctx -> tempBan(ctx, "Нарушение правил сервера"))
                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                        .executes(ctx -> tempBan(ctx, reason(ctx)))))));
    }

    private static String reason(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String text = StringArgumentType.getString(ctx, "reason").strip();
        if (text.isEmpty() || text.chars().anyMatch(Character::isISOControl)) {
            throw new SimpleCommandExceptionType(Component.literal("Укажите причину в одну строку.")).create();
        }
        return text;
    }

    private static int warn(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var target = EntityArgument.getPlayer(ctx, "player");
        String reason = reason(ctx);
        var data = target.getPersistentData();
        var saved = data.getCompound(Player.PERSISTED_NBT_TAG);
        int count = saved.getInt(WARNING_COUNT) + 1;
        saved.putInt(WARNING_COUNT, count);
        data.put(Player.PERSISTED_NBT_TAG, saved);

        target.sendSystemMessage(Component.literal("Предупреждение №" + count + " от администрации. ")
                .withStyle(ChatFormatting.GOLD).append(Component.literal(reason).withStyle(ChatFormatting.WHITE)));
        ctx.getSource().sendSuccess(() -> Component.literal(
                CommandNames.suggestion(target) + " получил предупреждение №" + count + ". " + reason), true);
        return 1;
    }

    private static int tempBan(CommandContext<CommandSourceStack> ctx, String reason) throws CommandSyntaxException {
        var source = ctx.getSource();
        var target = EntityArgument.getPlayer(ctx, "player");
        int seconds = durationSeconds(StringArgumentType.getString(ctx, "duration"));
        var profile = target.getGameProfile();
        var bans = source.getServer().getPlayerList().getBans();
        if (bans.get(profile) != null) {
            source.sendFailure(Component.literal("У игрока уже есть действующий бан."));
            return 0;
        }

        Instant now = Instant.now();
        var entry = new UserBanListEntry(profile, Date.from(now), source.getTextName(),
                Date.from(now.plusSeconds(seconds)), reason);
        bans.add(entry);
        String name = CommandNames.suggestion(target);
        source.sendSuccess(() -> Component.literal(name + " заблокирован до " + DATE.format(entry.getExpires().toInstant())
                + ". " + reason), true);
        target.connection.disconnect(banMessage(entry));
        return 1;
    }

    public static Component banMessage(UserBanListEntry entry) {
        return Component.literal("Вы заблокированы до " + DATE.format(entry.getExpires().toInstant())
                + "\nПричина: " + entry.getReason());
    }

    static int durationSeconds(String input) throws CommandSyntaxException {
        var matcher = PART.matcher(input);
        int end = 0;
        int total = 0;
        try {
            while (matcher.region(end, input.length()).lookingAt()) {
                int amount = Integer.parseInt(matcher.group(1));
                int unit = switch (Character.toLowerCase(matcher.group(2).charAt(0))) {
                    case 's' -> 1;
                    case 'm' -> 60;
                    case 'h' -> 3600;
                    case 'd' -> 86400;
                    case 'w' -> 604800;
                    default -> throw INVALID_DURATION.create();
                };
                total = Math.addExact(total, Math.multiplyExact(amount, unit));
                end = matcher.end();
            }
        } catch (NumberFormatException | ArithmeticException overflow) {
            throw INVALID_DURATION.create();
        }
        if (end != input.length() || total == 0) throw INVALID_DURATION.create();
        return total;
    }
}
