package com.example.examplemod.city;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class MilitaryAudit {
    private MilitaryAudit() {}

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        write(event.getServer());
    }

    @SubscribeEvent public static void reload(OnDatapackSyncEvent event) {
        if (event.getPlayer()==null) write(event.getPlayerList().getServer());
    }

    // Only list routes with a production hook. Unknown serializers must remain visible for review.
    private static final Set<String> ROUTES=Set.of("minecraft:crafting","minecraft:smithing","minecraft:stonecutting",
            "minecraft:smelting","minecraft:blasting","minecraft:smoking","create:mechanical_crafting",
            "create:mixing","create:compacting","create:pressing","create:deploying","create:filling",
            "create:milling","create:crushing","create:cutting",
            "createbigcannons:cartridge_assembly_deployer","createbigcannons:big_cartridge_filling_deployer");

    private static void write(MinecraftServer server) {
        var rows=new ArrayList<String>();
        var recipes=new IdentityHashMap<Item,Set<String>>();
        var review=new TreeSet<String>();
        var overrides=new HashMap<String,String>();
        for (String line:ReputationRules.ITEMS.get()) {
            int split=line.indexOf('=');
            overrides.putIfAbsent(line.substring(0,split),line.substring(split+1));
        }
        for (var holder:server.getRecipeManager().getRecipes()) {
            try {
                var recipe=holder.value();
                var result=recipe.getResultItem(server.registryAccess());
                if (result.isEmpty()) {
                    if (MilitaryRegistry.suspect(holder.id().getPath()))
                        review.add("dynamic\t"+holder.id()+"\t-\t"+recipe.getClass().getName());
                    continue;
                }
                var type=BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
                recipes.computeIfAbsent(result.getItem(),ignored->new TreeSet<>()).add(String.valueOf(type));
            } catch (RuntimeException ex) {
                review.add("recipe_error\t"+holder.id()+"\t-\t"+ex.getClass().getName());
            }
        }
        int counted=0;
        for (var item:BuiltInRegistries.ITEM) {
            if (item==Items.AIR) continue;
            var id=BuiltInRegistries.ITEM.getKey(item);
            String key=id.toString();
            try {
                var stack=item.getDefaultInstance();
                var cause=ReputationProduction.classify(stack);
                var routes=recipes.getOrDefault(item,Set.of());
                String status;
                if (MilitaryRegistry.excluded(stack)) status="excluded";
                else if (overrides.containsKey(key)) status="config";
                else if (cause!=null) status="counted";
                else if (MilitaryRegistry.unfinished(id.getPath())) status="unfinished";
                else if (item==Items.FIREWORK_ROCKET) status="components";
                else if (MilitaryRegistry.suspect(id.getPath()) || MilitaryRegistry.suspect(item.getClass().getSimpleName())
                        || stack.getTags().anyMatch(tag->MilitaryRegistry.suspect(tag.location().getPath())))
                    status="review";
                else status="other";
                if (cause!=null) {
                    counted++;
                    for (String route:routes) if (!ROUTES.contains(route)
                            && !(route.equals("create:sequenced_assembly") && id.getNamespace().equals("createbigcannons")))
                        review.add("route\t"+key+"\t"+cause+"\t"+route);
                }
                String row=status+"\t"+key+"\t"+(cause==null?"-":cause.name().toLowerCase(Locale.ROOT))
                        +"\t"+String.join(",",routes)+"\t"+item.getClass().getName();
                if (status.equals("review")) review.add(row);
                else rows.add(row);
            } catch (RuntimeException ex) {
                review.add("item_error\t"+key+"\t-\t"+ex.getClass().getName());
            }
        }
        Collections.sort(rows);
        rows.addAll(0,review);
        rows.addFirst("status\tid\tcategory\trecipe_types_or_detail\tclass");
        var path=server.getWorldPath(LevelResource.ROOT).resolve("ccec-military-audit.tsv");
        try {
            Files.write(path,rows);
            LogUtils.getLogger().info("Military audit: {} counted, {} to review. {}",counted,review.size(),path);
        } catch (IOException ex) {
            LogUtils.getLogger().warn("Cannot write military audit {}",path,ex);
        }
    }
}
