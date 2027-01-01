package com.example.examplemod.physics;

import com.example.examplemod.block.TransportRegistrationTerminalBlockEntity;
import com.example.examplemod.block.TransportTerminalBinding;
import com.example.examplemod.city.CityManager;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.propeller.BlockEntityPropeller;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.DEDICATED_SERVER)
public final class PhysicsCommands {
    private PhysicsCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        if (!ModList.get().isLoaded("sable")) return;
        event.getDispatcher().register(Commands.literal("physid")
                .executes(c -> Report.targetId(c.getSource())));
        var physics = Commands.literal("physics").requires(source -> source.hasPermission(2));
        physics.then(Commands.literal("top").executes(c -> Report.top(c.getSource(), 5))
                .then(Commands.argument("limit", IntegerArgumentType.integer(1, 20))
                        .executes(c -> Report.top(c.getSource(), IntegerArgumentType.getInteger(c, "limit")))));
        var mode = Commands.literal("mode").requires(source -> source.hasPermission(4));
        for (var option : SablePhysicsMonitor.Mode.values()) {
            mode.then(Commands.literal(option.name().toLowerCase(Locale.ROOT)).executes(c -> {
                if (!SablePhysicsMonitor.SUPPORTED && option != SablePhysicsMonitor.Mode.STOCK) {
                    c.getSource().sendFailure(Component.literal("Для этой версии Sable доступен только штатный поиск."));
                    return 0;
                }
                SablePhysicsMonitor.mode = option;
                c.getSource().sendSuccess(() -> Component.literal("Поиск столкновений Sable — " + option), true);
                return 1;
            }));
        }
        event.getDispatcher().register(Commands.literal("ccec").then(physics.then(mode)));
    }

    // Keep references to the optional mod out of the event subscriber's method signatures.
    private static final class Report {
        private static int targetId(CommandSourceStack source) throws CommandSyntaxException {
            var player = source.getPlayerOrException();
            var hit = player.pick(64.0, 1.0F, false);
            if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
                var body = Sable.HELPER.getContaining(player.serverLevel(), block.getBlockPos());
                if (body != null) {
                    String id = body.getUniqueId().toString();
                    player.sendSystemMessage(Component.literal("ID конструкции: ")
                            .append(Component.literal(id).withStyle(style -> style.withUnderlined(true)
                                    .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, id))))
                            .append(" (нажмите на ID, чтобы скопировать)"));
                    return 1;
                }
            }
            source.sendFailure(Component.literal("Наведитесь на блок физической конструкции в пределах 64 блоков."));
            return 0;
        }

        private record Row(ServerSubLevel body, double millis, int hits) {}

        private static void send(CommandSourceStack source, String line) {
            source.sendSuccess(() -> Component.literal(line), false);
        }

        static int top(CommandSourceStack source, int limit) {
            var rows = new ArrayList<Row>();
            long queries = 0, checks = 0, possible = 0, verified = 0, errors = 0;
            int tick = source.getServer().getTickCount();
            for (ServerLevel level : source.getServer().getAllLevels()) {
                var container = SubLevelContainer.getContainer(level);
                if (container == null) continue;
                if (container instanceof SableGrid.Holder holder) {
                    var grid = holder.ccec$grid();
                    queries += grid.queries;
                    checks += grid.checks;
                    possible += grid.possible;
                    verified += grid.verified;
                    errors += grid.mismatches;
                }
                for (var body : container.getAllSubLevels()) {
                    if (body instanceof SableTiming.Holder holder) {
                        var data = holder.ccec$timing();
                        rows.add(new Row(body, data.millis(tick), data.hits(tick)));
                    }
                }
            }
            rows.sort(Comparator.comparingDouble(Row::millis).reversed()
                    .thenComparing(Comparator.comparingInt(Row::hits).reversed()));
            send(source, "Sable • загружено " + rows.size() + " • " + SablePhysicsMonitor.mode
                    + " • за 100 тиков — время prePhysicsTick без общего шага Rapier и попадания в поиск");
            send(source, "Поиск с загрузки миров • запросов " + queries + " • проверок границ " + checks
                    + " из " + possible + " • сверок " + verified + " • расхождений " + errors);
            // Bound palette scans even on unusually large plots. Never request chunks from the world.
            int sectionsLeft = 128;
            for (int i = 0; i < Math.min(rows.size(), limit); i++) {
                var row = rows.get(i);
                var body = row.body();
                var pos = body.logicalPose().position();
                String name = body.getName();
                if (name == null || name.isBlank()) name = "Без названия";
                name = name.replaceAll("[\\p{Cntrl}§]", " ");
                var binding = TransportTerminalBinding.read(body.getUserDataTag(), body.getUniqueId());
                UUID cityId = binding == null ? null : binding.cityId();
                int[] blocks = {0};
                int props = 0;
                boolean partial = false;
                for (var holder : body.getPlot().getLoadedChunks()) {
                    var chunk = holder.getChunk();
                    if (chunk == null) { partial = true; continue; }
                    for (var be : chunk.getBlockEntities().values()) {
                        if (be.isRemoved()) continue;
                        if (be instanceof BlockEntityPropeller) props++;
                        if (be instanceof TransportRegistrationTerminalBlockEntity terminal && terminal.cityId() != null)
                            cityId = terminal.cityId();
                    }
                    for (var section : chunk.getSections()) {
                        if (section.hasOnlyAir()) continue;
                        if (sectionsLeft == 0) { partial = true; break; }
                        sectionsLeft--;
                        section.getStates().count((state, number) -> {
                            if (!state.isAir()) blocks[0] += number;
                        });
                    }
                }
                var city = cityId == null ? null : CityManager.get(source.getServer().overworld()).getCity(cityId);
                boolean moving = body.latestLinearVelocity.lengthSquared() > 0.0001
                        || body.latestAngularVelocity.lengthSquared() > 0.0001;
                send(source, String.format(Locale.ROOT,
                        "%d. %s #%s • %.3f мс • попаданий %s • %s • город %s • %s %.1f %.1f %.1f • блоков %s%d • винтов %d",
                        i + 1, name.substring(0, Math.min(48, name.length())), body.getUniqueId().toString().substring(0, 8),
                        row.millis(), SablePhysicsMonitor.enabled() ? Integer.toString(row.hits()) : "—",
                        moving ? "движется" : "на месте", city == null ? "неизвестен" : city.getName(),
                        body.getLevel().dimension().location(), pos.x(), pos.y(), pos.z(),
                        partial ? "≥" : "", blocks[0], props));
            }
            return rows.size();
        }
    }
}
