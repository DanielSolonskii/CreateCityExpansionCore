package dev.createserver.blockledger;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

final class LedgerCommands {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("co").requires(s -> s.hasPermission(2)).executes(ctx -> help(ctx.getSource()))
                .then(literal("help").executes(ctx -> help(ctx.getSource())))
                .then(literal("status").executes(ctx -> run(ctx, s -> info(ctx.getSource(), s.status()))))
                .then(literal("page").then(argument("page", IntegerArgumentType.integer(1, 10000))
                        .executes(ctx -> run(ctx, s -> s.page(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page"))))))
                .then(literal("cancel").requires(s -> s.hasPermission(3))
                        .executes(ctx -> run(ctx, s -> s.cancel(ctx.getSource()))))
                .then(literal("apply").requires(s -> s.hasPermission(3))
                        .then(argument("code", StringArgumentType.word())
                                .executes(ctx -> run(ctx, s -> s.apply(ctx.getSource(), StringArgumentType.getString(ctx, "code"))))))
                .then(literal("purge").requires(s -> s.hasPermission(4))
                        .then(argument("age", StringArgumentType.word())
                                .executes(ctx -> purge(ctx, false))
                                .then(literal("confirm").executes(ctx -> purge(ctx, true)))));
        for (String name : List.of("inspect", "i")) {
            root.then(literal(name).executes(ctx -> run(ctx, s -> {
                var player = ctx.getSource().getPlayer();
                if (player == null) throw new IllegalArgumentException("Осмотр доступен в игре.");
                info(ctx.getSource(), s.toggle(player)
                        ? "Осмотр включён. ЛКМ — этот блок, ПКМ — соседний. Выход — /co i"
                        : "Осмотр выключен.");
            })));
        }
        for (String name : List.of("lookup", "l")) root.then(search(name, false));
        for (String name : List.of("rollback", "rb")) root.then(search(name, true));
        for (String name : List.of("restore", "rs")) {
            root.then(literal(name).requires(s -> s.hasPermission(3))
                    .then(argument("id", StringArgumentType.word())
                            .executes(ctx -> run(ctx, s -> s.restore(ctx.getSource(), StringArgumentType.getString(ctx, "id"))))));
        }
        var node = dispatcher.register(root);
        dispatcher.register(literal("blockledger").requires(s -> s.hasPermission(2))
                .executes(ctx -> help(ctx.getSource())).redirect(node));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> search(String name, boolean rollback) {
        return literal(name).requires(s -> s.hasPermission(rollback ? 3 : 2))
                .executes(ctx -> search(ctx, "", rollback))
                .then(argument("filters", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> filters(ctx.getSource(), builder, rollback)).executes(ctx ->
                        search(ctx, StringArgumentType.getString(ctx, "filters"), rollback)));
    }

    private static CompletableFuture<Suggestions> filters(CommandSourceStack source, SuggestionsBuilder builder,
                                                          boolean rollback) {
        String input = builder.getRemaining().toLowerCase(Locale.ROOT);
        int word = input.lastIndexOf(' ') + 1;
        var choices = new ArrayList<>(List.of("u:", "t:10m", "t:1h", "t:1d", "r:5", "r:10", "r:25",
                "b:stone", "a:place", "a:break", "a:explosion"));
        if (!rollback) choices.addAll(List.of("a:container", "a:rollback", "a:restore", "p:2"));
        for (String player : source.getOnlinePlayerNames()) choices.add("u:" + player);
        String previous = " " + input.substring(0, word);
        choices.removeIf(choice -> previous.contains(" " + choice.substring(0, 2)));
        return SharedSuggestionProvider.suggest(choices, builder.createOffset(builder.getStart() + word));
    }

    private static int search(CommandContext<CommandSourceStack> ctx, String filters, boolean rollback) {
        var source = ctx.getSource();
        return run(ctx, session -> {
            BlockPos pos = BlockPos.containing(source.getPosition());
            Query query = LedgerFilters.parse(filters, source.getLevel().dimension().location().toString(),
                    pos.getX(), pos.getY(), pos.getZ(), System.currentTimeMillis(), rollback);
            if (rollback) session.rollback(source, query);
            else session.lookup(source, query);
        });
    }

    private static int purge(CommandContext<CommandSourceStack> ctx, boolean confirm) {
        return run(ctx, session -> {
            String age = StringArgumentType.getString(ctx, "age");
            long duration = LedgerFilters.duration(age);
            if (duration < Duration.ofDays(1).toMillis()) {
                throw new IllegalArgumentException("Минимальный срок хранения — 1d.");
            }
            if (!confirm) {
                suggest(ctx.getSource(), "/co purge " + age + " confirm",
                        "Безвозвратно удалить историю старше " + age + " во всех измерениях");
            } else session.purge(ctx.getSource(), System.currentTimeMillis() - duration);
        });
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Consumer<LedgerSession> task) {
        var source = ctx.getSource();
        var session = BlockLedger.session(source.getServer());
        if (session == null) {
            error(source, "Журнал недоступен. Проверьте запуск BlockLedger в логе сервера.");
            return 0;
        }
        try {
            task.accept(session);
            return 1;
        } catch (IllegalArgumentException ex) {
            error(source, ex.getMessage());
            return 0;
        }
    }

    private static int help(CommandSourceStack source) {
        info(source, "BlockLedger · /co i — осмотр, /co status — состояние журнала");
        suggest(source, "/co lookup t:1h r:10", "История рядом");
        info(source, "Фильтры /co l — u:имя или UUID, t:2h30m, r:10, b:stone, p:2");
        info(source, "a:break, place, explosion, container, rollback или restore");
        if (source.hasPermission(3)) {
            suggest(source, "/co rollback u:Alex t:1h r:10", "Предпросмотр отката");
            info(source, "/co restore <id> — вернуть откат. /co apply <код> — применить. /co cancel — остановить.");
        }
        if (source.hasPermission(4)) info(source, "/co purge 30d — очистка старых записей с подтверждением.");
        return 1;
    }

    static void info(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.AQUA), false);
    }

    static void error(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
    }

    static void suggest(CommandSourceStack source, String command, String title) {
        source.sendSuccess(() -> Component.literal(title + "  " + command).withStyle(style -> style
                .withColor(ChatFormatting.YELLOW).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Подставить в чат")))), false);
    }

    static void results(CommandSourceStack source, Query query, List<Entry> rows) {
        info(source, query.dimension() + " · " + query.x() + " " + query.y() + " " + query.z()
                + " · r=" + query.radius() + " · стр. " + query.page());
        if (rows.isEmpty()) info(source, "На этой странице записей нет.");
        for (Entry row : rows.subList(0, Math.min(LedgerSession.PAGE_SIZE, rows.size()))) {
            String pos = row.x() + " " + row.y() + " " + row.z();
            String summary = Entry.blockId(row.before());
            if (row.action().changesBlock()) summary += " → " + Entry.blockId(row.after());
            if (!row.detail().isEmpty()) summary += " · " + row.detail();
            if (!row.batch().isEmpty()) summary += " #" + row.batch();
            String tooltip = "Запись №" + row.id() + " " + row.uuid() + "\n" + row.before() + "\n→ " + row.after();
            var line = Component.literal(TIME.format(Instant.ofEpochMilli(row.time())) + " ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(row.actor() + " ").withStyle(ChatFormatting.GOLD))
                    .append(Component.literal(row.action().label + " · " + summary).withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" [" + pos + "]").withStyle(ChatFormatting.AQUA))
                    .withStyle(s -> s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(tooltip))));
            source.sendSuccess(() -> line, false);
        }
        if (query.page() > 1) suggest(source, "/co page " + (query.page() - 1), "Назад");
        if (rows.size() > LedgerSession.PAGE_SIZE && query.page() < 10000) {
            suggest(source, "/co page " + (query.page() + 1), "Дальше");
        }
    }

    static void preview(CommandSourceStack source, LedgerPreview preview) {
        info(source, "Предпросмотр · " + preview.action.label + " · " + preview.dimension
                + " · блоков " + preview.changes.size() + ", пропущено " + preview.skipped);
        if (preview.changes.isEmpty()) {
            info(source, "Нет подходящих изменений в загруженных чанках.");
            return;
        }
        preview.changes.stream().limit(5).forEach(change -> info(source, change.pos().toShortString() + " · "
                + BlockStateParser.serialize(change.expected()) + " → " + BlockStateParser.serialize(change.target())));
        suggest(source, "/co apply " + preview.token, "Подтвердить за 60 с");
    }
}
