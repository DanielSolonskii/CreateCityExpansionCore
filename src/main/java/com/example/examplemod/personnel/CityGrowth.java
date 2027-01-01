package com.example.examplemod.personnel;

import com.example.examplemod.city.*;
import com.example.examplemod.item.IndustrialMaterials;
import com.example.examplemod.machine.MachineDisplaySource;
import com.example.examplemod.machine.MachineTelemetry;
import com.example.examplemod.mine.MineControllerBlockEntity;
import com.example.examplemod.mine.MineOutputMapping;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.sound.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import java.util.*;

@EventBusSubscriber(modid=Personnel.ID)
public final class CityGrowth extends SavedData {
    private CompoundTag towns=new CompoundTag();
    private final Set<CabinetPlate> pending=new LinkedHashSet<>();
    static CityGrowth get(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(CityGrowth::new,CityGrowth::load,null),"ccec_city_growth");
    }
    static CityGrowth load(CompoundTag tag,HolderLookup.Provider provider){
        var data=new CityGrowth();
        data.towns=tag.getCompound("towns");
        for(String id:data.towns.getAllKeys()){
            var town=data.towns.getCompound(id);
            var sites=town.getCompound("sites");
            for(String key:sites.getAllKeys())data.migrateMineProduct(sites.getCompound(key));
            var order=town.getCompound("orders").getCompound("MINE");
            data.migrateMineProduct(order);
            var tiers=order.getCompound("savedTiers");
            for(String key:tiers.getAllKeys())data.migrateMineProduct(tiers.getCompound(key));
        }
        return data;
    }

    // Old orders store the product twice. Preserve quantities, submitted items and tier history.
    private void migrateMineProduct(CompoundTag record){
        if(!"MINE".equals(record.getString("kind")))return;
        String old=record.getString("product");
        var concentrate=switch(old){
            case "minecraft:raw_iron" -> IndustrialMaterials.IRON_CONCENTRATE;
            case "minecraft:raw_copper" -> IndustrialMaterials.COPPER_CONCENTRATE;
            case "minecraft:raw_gold" -> IndustrialMaterials.GOLD_CONCENTRATE;
            case "create:raw_zinc" -> IndustrialMaterials.ZINC_CONCENTRATE;
            default -> null;
        };
        if(concentrate==null)return;
        String product=concentrate.getId().toString();
        record.putString("product",product);
        var rows=record.getList("rows",Tag.TAG_COMPOUND);
        for(int i=0;i<rows.size();i++){
            var row=rows.getCompound(i);
            if(old.equals(row.getString("item")))row.putString("item",product);
        }
        setDirty();
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){
        tag.put("towns",towns.copy());return tag;
    }
    private static CompoundTag child(CompoundTag root,String key){
        if(!root.contains(key,10))root.put(key,new CompoundTag());
        return root.getCompound(key);
    }
    private CompoundTag town(UUID id){return child(towns,id.toString());}
    private CompoundTag orders(City city){
        var town=town(city.getId());
        if(town.getInt("level")!=city.getLevel()){
            town.putInt("level",city.getLevel());town.remove("orders");setDirty();
        }
        return child(town,"orders");
    }
    private static String key(ServerLevel level,BlockPos pos){return level.dimension().location()+"/"+pos.asLong();}
    public static void produced(ServerLevel level,BlockEntity machine,UUID owner,String kind,int tier,Item item,double rate){
        if(owner==null || tier<1)return;
        var data=get(level);
        var pos=machine.getBlockPos();
        var sites=child(data.town(owner),"sites");
        String id=key(level,pos);
        var site=sites.getCompound(id);
        var persistent=machine.getPersistentData();
        String product=item==null?"":BuiltInRegistries.ITEM.getKey(item).toString();
        if(site.getInt("tier")==tier && site.getString("product").equals(product)
                && site.getString("kind").equals(kind) && site.getDouble("rate")==rate
                && persistent.hasUUID("growthCity") && owner.equals(persistent.getUUID("growthCity"))
                && persistent.hasUUID("growth") && persistent.getUUID("growth").equals(site.getUUID("token"))
                && site.getBoolean("valid"))return;
        if(!persistent.hasUUID("growth"))persistent.putUUID("growth",UUID.randomUUID());
        persistent.putUUID("growthCity",owner);
        machine.setChanged();
        site.putUUID("token",persistent.getUUID("growth"));site.putUUID("owner",owner);
        site.putString("id",id);site.putString("dim",level.dimension().location().toString());
        site.putLong("pos",pos.asLong());site.putString("kind",kind);site.putInt("tier",tier);
        site.putString("product",product);site.putDouble("rate",rate);site.putBoolean("valid",true);
        site.putString("icon",BuiltInRegistries.BLOCK.getKey(machine.getBlockState().getBlock()).toString());
        sites.put(id,site);data.setDirty();
    }
    private static boolean matches(CompoundTag site,BlockEntity be){
        if(!(be instanceof MachineDisplaySource machine) || !be.getPersistentData().hasUUID("growth")
                || !be.getPersistentData().getUUID("growth").equals(site.getUUID("token")))return false;
        if(!site.hasUUID("owner") || !be.getPersistentData().hasUUID("growthCity")
                || !site.getUUID("owner").equals(be.getPersistentData().getUUID("growthCity")))return false;
        var t=machine.telemetry();
        if("MINE".equals(site.getString("kind"))){
            if(!(be instanceof MineControllerBlockEntity mine) || !mine.isCommissioned()
                    || mine.getCityId().filter(site.getUUID("owner")::equals).isEmpty())return false;
            // Instruments are transient. A just-loaded controller has no assembly reading yet.
            if(t==MachineTelemetry.EMPTY)return site.getBoolean("valid");
        }
        return t.assembled() && t.tier()>=site.getInt("tier");
    }
    @SubscribeEvent public static void unload(ChunkEvent.Unload event){
        if(!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk))return;
        for(var be:chunk.getBlockEntities().values()){
            if(!(be instanceof MachineDisplaySource) || !be.getPersistentData().hasUUID("growthCity"))continue;
            var data=get(level);
            var site=data.towns.getCompound(be.getPersistentData().getUUID("growthCity").toString())
                    .getCompound("sites").getCompound(key(level,be.getBlockPos()));
            if(!site.isEmpty())data.validity(site,matches(site,be));
        }
    }
    private void validity(CompoundTag site,boolean valid){
        if(site.getBoolean("valid")!=valid){site.putBoolean("valid",valid);setDirty();}
    }
    // Estates have their own plot registry. A recorded output alone is insufficient:
    // the city must still own the estate and have a matching mine project at this position.
    private static boolean estateMine(ServerLevel world,City city,BlockPos pos,CompoundTag site,BlockEntity loaded){
        var land=CityManager.landAt(world,pos);
        if(land.quarantined() || land.estate()==null || !land.estate().cityId().equals(city.getId())
                || !site.hasUUID("owner") || !city.getId().equals(site.getUUID("owner")) || !site.hasUUID("token"))return false;
        for(var project:city.getProjects()){
            if(project.projectType()!=CityProjectType.INDUSTRIAL_MINE || !project.controllerPos().equals(pos)
                    || !project.dimensionId().equals(world.dimension().location()))continue;
            if(loaded instanceof MineControllerBlockEntity mine
                    && mine.getProjectId().filter(project.projectId()::equals).isEmpty())continue;
            var output=MineOutputMapping.outputItem(project.resourceId());
            if(output.isPresent() && BuiltInRegistries.ITEM.getKey(output.get()).toString().equals(site.getString("product")))return true;
        }
        return false;
    }
    private boolean valid(ServerLevel base,City city,CompoundTag site){
        if(site.isEmpty())return false;
        var kind=Structure.valueOf(site.getString("kind"));
        var dim=ResourceLocation.parse(site.getString("dim"));
        var pos=BlockPos.of(site.getLong("pos"));
        if(!GrowthRules.rules.types().contains(kind) || city.getUnlockedBlueprintTier(kind)<site.getInt("tier"))return false;
        boolean core=city.ownsBlock(dim,pos.getX(),pos.getZ());
        if(!core && kind!=Structure.MINE)return false;
        var world=base.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,dim));
        if(world==null)return false;
        boolean loaded=world.hasChunkAt(pos);
        var be=loaded?world.getBlockEntity(pos):null;
        if(!core && !estateMine(world,city,pos,site,be))return false;
        if(loaded)validity(site,matches(site,be));
        return site.getBoolean("valid");
    }
    private static boolean compatible(CompoundTag site,CompoundTag order){
        return order.isEmpty() || (site.getString("kind").equals(order.getString("kind"))
                && site.getString("product").equals(order.getString("product"))
                && site.getInt("tier")>=order.getInt("tier"));
    }
    private boolean linked(ServerLevel level,City city,CompoundTag order){
        var site=town(city.getId()).getCompound("sites").getCompound(order.getString("id"));
        return order.getBoolean("active") && compatible(site,order) && valid(level,city,site);
    }
    private static ResearchCatalog.Recipe recipe(Structure type){
        for(var recipe:ResearchCatalog.recipes.values())if(recipe.structure()==type && recipe.tier()==1)return recipe;
        return null;
    }
    static int active(CompoundTag orders){
        int n=0;for(String name:orders.getAllKeys())if(orders.getCompound(name).getBoolean("active"))n++;
        return n;
    }
    boolean ready(ServerLevel level,City city){
        if(city.getLevel()>=3)return false;
        var orders=orders(city);
        int advanced=0;
        for(String name:orders.getAllKeys()){
            var order=orders.getCompound(name);
            if(!order.getBoolean("active"))continue;
            if(!linked(level,city,order) || GrowthDelivery.percent(order)<100)return false;
            var recipe=recipe(Structure.valueOf(name));
            if(order.getInt("tier")>=2 || recipe!=null && recipe.requiredCityLevel()>=2)advanced++;
        }
        return active(orders)==GrowthRules.rules.programs().get(city.getLevel()-1)
                && advanced>=GrowthRules.rules.advanced().get(city.getLevel()-1);
    }
    // A lower-tier offer is a snapshot. Keep the actual machine and its ownership token intact.
    private static CompoundTag offer(CompoundTag site,int tier){
        int built=site.getInt("tier");
        if(tier==built)return site;
        var copy=site.copy();
        copy.putInt("tier",tier);
        if(site.getString("kind").equals("MINE")){
            var mine=Structure.MINE;
            copy.putDouble("rate",site.getDouble("rate")*mine.tierFromLevel(tier).outputPercent()
                    /mine.tierFromLevel(built).outputPercent());
        }
        return copy;
    }

    // An unfilled, cancelled mine can be replaced, including orders saved before this rule.
    // Check item counts: a real delivery may still display as 0%.
    private static CompoundTag selectionOrder(CompoundTag orders,String kind){
        var order=orders.getCompound(kind);
        if(!kind.equals("MINE") || order.isEmpty() || order.getBoolean("active") || order.contains("savedTiers"))return order;
        var rows=order.getList("rows",10);
        for(int i=0;i<rows.size();i++)if(rows.getCompound(i).getInt("used")>0)return order;
        return new CompoundTag();
    }

    // One active direction per structure. Saved tiers contain only their own rows,
    // never another copy of the history. Legacy orders start with an empty history.
    private static Map<Integer,CompoundTag> tierChoices(CompoundTag site,CompoundTag current){
        var choices=new LinkedHashMap<Integer,CompoundTag>();
        int built=site.getInt("tier");
        if(current.isEmpty()){
            for(int tier=built;tier>=Math.min(1,built);tier--)choices.put(tier,current);
            return choices;
        }
        int highest=current.getInt("tier");
        choices.put(highest,current);
        if(!"MINE".equals(current.getString("kind")))return choices;
        var saved=current.getCompound("savedTiers");
        for(String key:saved.getAllKeys()){
            var old=saved.getCompound(key);
            int tier=old.getInt("tier");
            highest=Math.max(highest,tier);
            if(compatible(site,old))choices.put(tier,old);
        }
        if(built>highest && compatible(site,current) && choices.containsKey(highest)
                && GrowthDelivery.percent(choices.get(highest))==100)
            choices.put(highest+1,new CompoundTag());
        return choices;
    }

    void action(ServerPlayer player,City city,String action,String id){
        var level=player.serverLevel();
        if(!city.isAdmin(player.getUUID()) || city.getLevel()>=3 || player.isSpectator())return;
        var orders=orders(city);
        if(action.equals("finish")){
            if(!ready(level,city))return;
            city.setLevel(city.getLevel()+1);orders(city);
            CityManager.get(player.server.overworld()).markChanged();
            CityGazette.get(player.server).publish(CityGazette.Kind.LEVEL,city.getId(),player.getUUID(),city.getName(),
                    Integer.toString(city.getLevel()),Integer.toString(city.plotLimit()),System.currentTimeMillis());
            WorldSoundHelper.playAt(level,city.getPylonPos(),ModSounds.PYLON_LEVEL_UP.get(),1,1);
            for(var viewer:player.server.getPlayerList().getPlayers())if(city.hasMember(viewer.getUUID())){
                viewer.sendSystemMessage(net.minecraft.network.chat.Component.literal("Город «"+city.getName()+"» достиг уровня "+city.getLevel()+" · участков "+city.plotLimit()));
                if(viewer.containerMenu instanceof com.example.examplemod.menu.CityPylonMenu menu && menu.getPylonPos().equals(city.getPylonPos()))
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(viewer,CityProjectNetworkHandlers.createState(player.server,city,viewer));
            }
            return;
        }
        if(action.equals("cancel")){
            if(!orders.contains(id,10))return;
            var order=orders.getCompound(id);order.putBoolean("active",false);order.putBoolean("auto",false);setDirty();return;
        }
        if(!action.equals("select"))return;
        int split=id.indexOf('#');
        int requested=0;
        if(split>=0){
            try { requested=Integer.parseInt(id.substring(split+1)); }
            catch(NumberFormatException invalid){return;}
            if(requested<1)return;
            id=id.substring(0,split);
        }
        var site=town(city.getId()).getCompound("sites").getCompound(id);
        if(!valid(level,city,site))return;
        String name=site.getString("kind");
        var recipe=recipe(Structure.valueOf(name));
        var current=selectionOrder(orders,name);
        if(recipe==null || recipe.requiredCityLevel()>city.getLevel()
                || !current.getBoolean("active") && active(orders)>=GrowthRules.rules.programs().get(city.getLevel()-1))return;
        int tier=requested>0?requested:(current.isEmpty()?site:current).getInt("tier");
        var order=tierChoices(site,current).get(tier);
        if(order==null || !compatible(site,order))return;
        if(order.isEmpty()){
            site=offer(site,tier);
            var rows=GrowthDelivery.targets(level,city.getId(),site);
            if(rows.isEmpty())return;
            order=site.copy();order.put("rows",rows);order.putString("profession",recipe.profession());
            order.putString("title",recipe.displayTitle());
        }
        if(!current.isEmpty() && order!=current){
            var saved=current.getCompound("savedTiers");
            current.remove("savedTiers");
            saved.remove(Integer.toString(tier));
            current.putBoolean("active",false);
            current.putBoolean("auto",false);
            saved.put(Integer.toString(current.getInt("tier")),current);
            order.put("savedTiers",saved);
        }
        orders.put(name,order);
        order.putString("id",id);order.putBoolean("active",true);setDirty();
    }
    CompoundTag view(ServerPlayer player,City city){
        var level=player.serverLevel();
        var result=new CompoundTag();
        result.putInt("level",city.getLevel());result.putInt("limit",city.plotLimit());
        result.putInt("next",GrowthRules.plots(city.getLevel()+1));
        result.putBoolean("admin",city.isAdmin(player.getUUID()));
        result.putBoolean("owner",city.isAdmin(player.getUUID()));
        if(city.getLevel()>=3)return result;
        var orders=orders(city);
        var sites=town(city.getId()).getCompound("sites");
        result.putInt("count",active(orders));
        result.putInt("need",GrowthRules.rules.programs().get(city.getLevel()-1));
        result.putInt("advanced",GrowthRules.rules.advanced().get(city.getLevel()-1));
        result.putBoolean("ready",ready(level,city));
        var cards=new ListTag();
        for(var kind:GrowthRules.rules.types()){
            var recipe=recipe(kind);if(recipe==null)continue;
            var current=selectionOrder(orders,kind.name());
            var ids=new TreeSet<String>();
            for(String id:sites.getAllKeys())if(sites.getCompound(id).getString("kind").equals(kind.name()))ids.add(id);
            if(ids.isEmpty() || current.getBoolean("active"))ids.add(current.getString("id"));
            for(String id:ids){
                var machine=sites.getCompound(id);
                int built=machine.getInt("tier");
                boolean validMachine=valid(level,city,machine);
                for(var choice:tierChoices(machine,current).entrySet()){
                    int tier=choice.getKey();
                    var order=choice.getValue();
                    var site=order.isEmpty()?offer(machine,tier):machine;
                    boolean selected=order.getBoolean("active") && order.getString("id").equals(id);
                    var card=new CompoundTag();
                    boolean explicit=current.isEmpty()?tier!=built:kind==Structure.MINE;
                    card.putString("kind",kind.name());card.putString("id",explicit?id+"#"+tier:id);
                    card.putString("title",recipe.displayTitle());card.putString("profession",recipe.profession());
                    card.putBoolean("active",selected);card.putInt("progress",GrowthDelivery.percent(order));
                    card.putInt("tier",order.isEmpty()?tier:order.getInt("tier"));card.putLong("pos",site.getLong("pos"));
                    card.putString("icon",site.getString("icon"));
                    card.putBoolean("advanced",card.getInt("tier")>=2 || recipe.requiredCityLevel()>=2);
                    String reason=recipe.requiredCityLevel()>city.getLevel()?"Нужен уровень "+recipe.requiredCityLevel():
                            city.getUnlockedBlueprintTier(kind)<1?"Нужно исследование":site.isEmpty()?"Запустите производство":
                            !compatible(site,order)?"Нужны прежняя продукция и тир":
                            !validMachine?"Проверьте сборку и участок":
                            !current.getBoolean("active") && active(orders)>=result.getInt("need")?"Все направления выбраны":"";
                    card.putString("reason",reason);
                    if(!order.isEmpty())card.put("rows",order.getList("rows",10).copy());
                    else if(!site.isEmpty())card.put("rows",GrowthDelivery.targets(level,city.getId(),site));
                    if(selected)cards.add(0,card);else cards.add(card);
                }
            }
        }
        result.put("cards",cards);return result;
    }
    static void queue(CabinetPlate plate){
        if(plate.getLevel() instanceof ServerLevel level && !plate.isRemoved())get(level).pending.add(plate);
    }
    @SubscribeEvent public static void drain(ServerTickEvent.Post event){
        var data=get(event.getServer().overworld());
        if(data.pending.isEmpty())return;
        var it=data.pending.iterator();
        var batch=new ArrayList<CabinetPlate>();
        while(it.hasNext() && batch.size()<32){batch.add(it.next());it.remove();}
        for(var plate:batch)if(!plate.isRemoved() && plate.getLevel() instanceof ServerLevel level
                && level.hasChunkAt(plate.getBlockPos()) && level.getBlockEntity(plate.getBlockPos())==plate)
            data.cabinet(level,plate,null,-1);
    }
    // -1 queued automatic supply, 0 snapshot, 2+ manual and auto buttons per structure.
    ListTag cabinet(ServerLevel level,CabinetPlate plate,ServerPlayer player,int button){
        var list=new ListTag();
        var owner=StaffComputers.get(level).cabinetOwner(level,plate.getBlockPos());
        if(owner==null || !(level.getEntity(owner) instanceof StaffNpc npc))return list;
        var info=npc.settings();
        if(!info.hasUUID("city"))return list;
        var city=CityManager.get(level.getServer().overworld()).getCity(info.getUUID("city"));
        if(city==null || city.getLevel()>=3 || player!=null && (!city.hasMember(player.getUUID()) || player.isSpectator()))return list;
        String profession=info.getString("profession");
        var orders=orders(city);
        for(var kind:GrowthRules.rules.types()){
            var order=orders.getCompound(kind.name());
            if(!order.getBoolean("active") || !profession.equals(order.getString("profession")))continue;
            int id=2+2*kind.ordinal();
            if(button>0 && button!=id && button!=id+1)continue;
            if(button==id+1 && player!=null && city.isAdmin(player.getUUID())){
                order.putBoolean("auto",!order.getBoolean("auto"));setDirty();queue(plate);continue;
            }
            if(button<0 && !order.getBoolean("auto"))continue;
            boolean ok=linked(level,city,order);
            var project=CityResearch.get(level).active(city,profession);
            if(button==0){
                var panel=order.copy();
                panel.putInt("button",id);panel.putBoolean("admin",city.isAdmin(player.getUUID()));
                panel.putString("remainingTime",GrowthDelivery.percent(order)+"%");
                panel.putString("supplyTime",ok?"Сбор":"Пауза");
                panel.putBoolean("valid",ok);
                GrowthDelivery.supply(panel,plate,project,false);list.add(panel);
            }else if(ok && (button==id || button<0) && GrowthDelivery.supply(order,plate,project,true))setDirty();
        }
        return list;
    }
    @SubscribeEvent public static void commands(net.neoforged.neoforge.event.RegisterCommandsEvent event){
        var root=net.minecraft.commands.Commands.literal("development").requires(s->s.hasPermission(2));
        for(String op:List.of("status","reset","finish","level1","level2","level3"))
            root.then(net.minecraft.commands.Commands.literal(op).executes(ctx->{
                var player=ctx.getSource().getPlayerOrException();
                var manager=CityManager.get(player.server.overworld());
                var city=manager.getCityByMember(player.getUUID());
                if(city==null)return 0;
                var data=get(player.serverLevel());
                var orders=data.orders(city);
                if(op.equals("reset")){data.town(city.getId()).remove("orders");data.setDirty();}
                if(op.startsWith("level")){city.setLevel(Integer.parseInt(op.substring(5)));data.orders(city);manager.markChanged();}
                if(op.equals("finish")){
                    for(String name:orders.getAllKeys())if(orders.getCompound(name).getBoolean("active"))
                        for(var entry:orders.getCompound(name).getList("rows",10)){
                            var row=(CompoundTag)entry;row.putInt("used",row.getInt("need"));
                        }
                    data.setDirty();
                }
                var text=new StringBuilder(city.getName()+" · "+city.getLevel()+" · "+city.plotLimit());
                var current=data.orders(city);
                for(String name:current.getAllKeys())text.append(" · ").append(name).append(" ").append(GrowthDelivery.percent(current.getCompound(name))).append("%");
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text.toString()));return 1;
            }));
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("ccec").then(root));
    }
}
