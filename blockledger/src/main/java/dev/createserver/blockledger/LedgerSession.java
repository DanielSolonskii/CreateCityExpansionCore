package dev.createserver.blockledger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

final class LedgerSession implements AutoCloseable {
    static final int PAGE_SIZE = 7;

    final LedgerStore store;
    final LedgerEvents events = new LedgerEvents(this::record);
    private final Map<UUID, Integer> inspectors = new HashMap<>();
    private final Map<String, LedgerPreview> previews = new HashMap<>();
    private final Map<String, Query> lastSearch = new HashMap<>();
    private LedgerPreview running;
    private boolean closed;

    LedgerSession(LedgerStore store) {
        this.store = store;
    }

    private static String owner(CommandSourceStack source) {
        return source.getEntity() == null ? "source/" + source.getTextName() : source.getEntity().getStringUUID();
    }

    private static boolean authorized(CommandSourceStack source, int permission) {
        var player = source.getPlayer();
        return source.hasPermission(permission) && (player == null
                || !player.hasDisconnected() && player.hasPermissions(permission));
    }

    void record(Entry entry) {
        if (!store.append(entry) || !entry.action().changesBlock()) return;
        for (var preview : previews.values()) preview.invalidate(entry);
        if (running != null) running.invalidate(entry);
    }

    void logout(ServerPlayer player) {
        inspectors.remove(player.getUUID());
        previews.remove(player.getStringUUID());
        lastSearch.remove(player.getStringUUID());
    }

    boolean toggle(ServerPlayer player) {
        if (inspectors.remove(player.getUUID()) != null) return false;
        inspectors.put(player.getUUID(), player.tickCount - 5);
        return true;
    }

    boolean inspecting(ServerPlayer player) {
        if (!player.hasPermissions(2)) inspectors.remove(player.getUUID());
        return inspectors.containsKey(player.getUUID());
    }

    void inspect(ServerPlayer player, BlockPos pos) {
        if (player.tickCount - inspectors.get(player.getUUID()) < 4) return;
        inspectors.put(player.getUUID(), player.tickCount);
        lookup(player.createCommandSourceStack(), new Query(player.serverLevel().dimension().location().toString(),
                pos.getX(), pos.getY(), pos.getZ(), 0, 0, "", null, "", 1));
    }

    private <T> void respond(CommandSourceStack source, CompletableFuture<T> result, int permission, Consumer<T> ok) {
        result.whenCompleteAsync((value, error) -> {
            if (closed || !authorized(source, permission)) return;
            if (error != null || !store.healthy()) {
                BlockLedger.LOG.error("BlockLedger request failed", error);
                LedgerCommands.error(source, "Ошибка журнала. Проверьте /co status и лог сервера.");
                return;
            }
            try {
                ok.accept(value);
            } catch (IllegalArgumentException ex) {
                LedgerCommands.error(source, ex.getMessage());
            } catch (RuntimeException ex) {
                BlockLedger.LOG.error("BlockLedger result handling failed", ex);
                LedgerCommands.error(source, "Не удалось обработать результат. Проверьте лог сервера.");
            }
        }, source.getServer());
    }

    void lookup(CommandSourceStack source, Query query) {
        events.flush();
        lastSearch.put(owner(source), query);
        respond(source, store.lookup(query, PAGE_SIZE), 2, rows -> {
            if (lastSearch.get(owner(source)) == query) LedgerCommands.results(source, query, rows);
        });
    }

    void page(CommandSourceStack source, int page) {
        var q = lastSearch.get(owner(source));
        if (q == null) throw new IllegalArgumentException("Сначала выполните /co lookup или осмотрите блок.");
        lookup(source, new Query(q.dimension(), q.x(), q.y(), q.z(), q.radius(), q.since(),
                q.user(), q.action(), q.block(), page));
    }

    void rollback(CommandSourceStack source, Query query) {
        events.flush();
        preview(source, "", store.history(query, RollbackPlan.MAX_ROWS), query);
    }

    void restore(CommandSourceStack source, String batch) {
        events.flush();
        preview(source, batch, store.batch(source.getLevel().dimension().location().toString(),
                batch, RollbackPlan.MAX_EDITS), null);
    }

    private void preview(CommandSourceStack source, String batch, CompletableFuture<List<Entry>> rows, Query query) {
        var preview = new LedgerPreview(source, batch);
        String owner = owner(source);
        previews.put(owner, preview);
        respond(source, rows, 3, entries -> {
            if (previews.get(owner) != preview) return;
            previews.remove(owner);
            var plan = query == null ? RollbackPlan.restore(entries) : RollbackPlan.rollback(entries, query);
            preview.prepare(plan);
            if (!preview.changes.isEmpty()) previews.put(owner, preview);
            LedgerCommands.preview(source, preview);
        });
    }

    String pendingToken(CommandSourceStack source) {
        var preview = previews.get(owner(source));
        return preview != null && preview.ready() && !preview.expired() ? preview.token : null;
    }

    void apply(CommandSourceStack source, String token) {
        events.flush();
        if (running != null) throw new IllegalArgumentException("Уже выполняется операция #" + running.token);
        if (!token.equals(pendingToken(source))) {
            throw new IllegalArgumentException("Неверный код или истекли 60 секунд. Запросите новый просмотр.");
        }
        var preview = previews.get(owner(source));
        if (source.getLevel() != preview.level) throw new IllegalArgumentException("Вернитесь в исходное измерение.");
        if (!store.canEdit()) throw new IllegalArgumentException("Запись недоступна или очередь заполнена. Проверьте /co status.");
        running = previews.remove(owner(source));
        LedgerCommands.info(source, "Начало операции · " + running.action.label + " #" + running.token);
        BlockLedger.LOG.info("{} started {} #{} in {} ({} positions)", source.getTextName(),
                running.action, running.token, running.dimension, running.changes.size());
    }

    void cancel(CommandSourceStack source) {
        boolean canceled = previews.remove(owner(source)) != null;
        if (running != null && owner(running.source).equals(owner(source))) {
            finish("Остановлено оператором.");
            return;
        }
        LedgerCommands.info(source, canceled ? "Предпросмотр отменён." : "Нет активной операции.");
    }

    void purge(CommandSourceStack source, long before) {
        if (running != null) throw new IllegalArgumentException("Дождитесь завершения операции.");
        events.flush();
        previews.clear();
        respond(source, store.purge(before), 4, count -> {
            BlockLedger.LOG.info("{} purged {} entries before {}", source.getTextName(), count, before);
            LedgerCommands.info(source, "Удалено записей во всех измерениях — " + count);
        });
    }

    String status() {
        return store.status() + (running == null ? "" : ". Операция #" + running.token
                + ", осталось " + running.changes.size());
    }

    void tick() {
        events.flush();
        previews.values().removeIf(LedgerPreview::expired);
        if (running == null) return;
        if (!authorized(running.source, 3) || running.source.getServer().getLevel(running.level.dimension()) != running.level) {
            finish("Остановлено. Измерение или полномочия оператора недоступны.");
            return;
        }
        try {
            running.step(this);
            if (!store.healthy()) finish("Сбой записи. Проверьте журнал и состояние мира.");
            else if (running.changes.isEmpty()) finish("Готово.");
        } catch (RuntimeException error) {
            BlockLedger.LOG.error("BlockLedger operation failed at #{}", running.token, error);
            finish("Ошибка изменения мира. Проверьте лог сервера.");
        }
    }

    private void finish(String reason) {
        LedgerPreview job = running;
        running = null;
        String summary = reason + " #" + job.token + " · изменено " + job.applied + ", пропущено "
                + job.skipped + ", осталось " + job.changes.size();
        if (closed) {
            BlockLedger.LOG.info(summary);
            return;
        }
        // Do not announce success or offer restore until all preceding writes are durable.
        store.committed().whenCompleteAsync((ignored, error) -> {
            if (error != null) {
                String warning = "Запись операции #" + job.token + " не подтверждена. Изменено блоков — "
                        + job.applied + ". Проверьте мир и журнал.";
                BlockLedger.LOG.error(warning, error);
                if (!closed) LedgerCommands.error(job.source, warning);
                return;
            }
            BlockLedger.LOG.info(summary);
            if (closed || !authorized(job.source, 3)) return;
            LedgerCommands.info(job.source, summary);
            if (job.applied > 0 && job.action == Action.ROLLBACK) {
                LedgerCommands.suggest(job.source, "/co restore " + job.token, "Посмотреть восстановление");
            }
        }, job.source.getServer());
    }

    @Override
    public void close() {
        closed = true;
        if (running != null) finish("Сервер останавливается.");
        events.flush();
        store.close();
    }
}
