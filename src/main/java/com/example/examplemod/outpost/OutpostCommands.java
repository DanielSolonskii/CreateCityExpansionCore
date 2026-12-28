package com.example.examplemod.outpost;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static net.minecraft.commands.Commands.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class OutpostCommands {
    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        var root = literal("outpost").executes(c -> perform(c,"info",0));
        for (String action : new String[]{"list","info","help","attack","challenge","join","leave",
                "upgrade","a","b","supply","collect","state"})
            root.then(literal(action).executes(c -> perform(c,action,0)));
        root.then(literal("unfit").then(literal("confirm").executes(c -> perform(c,"unfit",0))));
        root.then(literal("test").requires(s -> s.hasPermission(2))
                .then(argument("level",IntegerArgumentType.integer(1,5))
                        .executes(c -> perform(c,"test",IntegerArgumentType.getInteger(c,"level")))));
        root.then(literal("stop").requires(s -> s.hasPermission(2)).executes(c -> perform(c,"stop",0)));
        root.then(literal("remove").requires(s -> s.hasPermission(2))
                .then(literal("confirm").executes(c -> perform(c,"remove",0))));
        for (String mode : new String[]{"preview","build"}) {
            var install = literal(mode).requires(s -> s.hasPermission(2));
            for (String type : new String[]{"fort","mine"}) {
                install.then(literal(type).executes(c -> place(c,mode,type,false))
                        .then(literal("alt").executes(c -> place(c,mode,type,true))));
            }
            root.then(install);
        }
        event.getDispatcher().register(root);
    }

    private static int place(CommandContext<CommandSourceStack> c,String mode,String type,boolean alternate)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        if (!p.hasPermissions(2) || p.level().dimension() != Level.OVERWORLD) {
            OutpostViews.send(p,"Только оператор в обычном мире.");
            return 0;
        }
        var result = OutpostInstallation.run(p,OutpostData.get(p.serverLevel()),type.equals("mine"),alternate,mode.equals("build"));
        OutpostViews.send(p,result);
        return result.startsWith("Построено") || result.startsWith("Проверка пройдена") ? 1 : 0;
    }

    private static int perform(CommandContext<CommandSourceStack> c,String action,int level)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return use(c.getSource().getPlayerOrException(),action,level);
    }

    static int use(ServerPlayer p,String action,int level) {
        OutpostCampaign ctx = new OutpostCampaign(p.serverLevel());
        if (ctx.politics == null) {
            OutpostViews.send(p,"Реестр земель или государств недоступен. Действия приостановлены.");
            return 0;
        }
        OutpostSite site = p.serverLevel() == ctx.world ? ctx.data.at(p.blockPosition()) : null;
        if ("list".equals(action) || site == null && "info".equals(action)) {
            OutpostViews.list(p,ctx);
            return 1;
        }
        if (site == null || !p.isAlive() || com.example.examplemod.city.KnockdownService.downed(p)) {
            OutpostViews.send(p,"Войдите на арену в обычном мире. Координаты — /outpost list.");
            return 0;
        }
        ctx.reconcile(site);
        var battle = ctx.data.battles.get(site);
        switch (action) {
            case "info" -> OutpostViews.menu(p,ctx,site);
            case "help" -> {
                OutpostViews.send(p,site.spider ? "Уходите от груза. Когда зажимы сомкнутся, нажмите ПКМ по меди у тросов. На V уровне сначала нажмите медный блок у ядра."
                        : "Пока луч следит за вами, встаньте у золотого блока. После щелчка отойдите. На V уровне отражается второй выстрел.");
                OutpostViews.send(p,"Бейте открытый бирюзовый привод мечом или из лука. После победы удерживайте магнитный камень 60 секунд.");
            }
            case "join" -> OutpostViews.send(p,battle == null ? "Бой не идёт." : battle.join(ctx,p));
            case "leave" -> {
                if (battle == null) return 0;
                battle.attackers.remove(p);
                battle.defenders.remove(p);
                battle.bar.removePlayer(p);
                if (battle.practice && battle.commander.equals(p.getUUID())) ctx.finish(battle,false);
                OutpostViews.send(p,"Вы вышли из боя.");
            }
            case "stop" -> {
                if (!p.hasPermissions(2) || battle == null) return 0;
                ctx.finish(battle,false);
                OutpostViews.send(p,"Бой завершён без смены владельца.");
            }
            case "remove" -> {
                if (!p.hasPermissions(2)) return 0;
                OutpostViews.send(p,OutpostInstallation.remove(ctx.world,ctx.data,site));
            }
            default -> {
                if (p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(site.core())) > 36) {
                    OutpostViews.send(p,"Подойдите к ядру " + site.core().toShortString() + ".");
                    return 0;
                }
                String result = switch (action) {
                    case "attack","challenge","test" -> ctx.launch(p,site,action.equals("challenge"),level);
                    case "upgrade","unfit","supply","collect","state","a","b" -> OutpostLoot.apply(ctx,p,site,action);
                    default -> "Неизвестная команда";
                };
                OutpostViews.send(p,result);
            }
        }
        return 1;
    }
}
