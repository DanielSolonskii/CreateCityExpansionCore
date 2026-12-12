package com.example.examplemod.personnel;

import com.example.examplemod.city.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.util.*;

final class ResearchComputer extends BlockEntity {
    private String selected="";
    private int page=-1;
    private BlockPos bench;
    CompoundTag screen=new CompoundTag();
    ResearchComputer(BlockPos pos,BlockState state){super(StaffBench.COMPUTER_TYPE.get(),pos,state);}

    private record Station(StaffNpc npc,City city,String job,CabinetPlate cabinet){}
    private Station station(ServerLevel level){
        var claims=StaffComputers.get(level);
        var owner=claims.computerOwner(level,worldPosition);
        if(owner==null || !(level.getEntity(owner) instanceof StaffNpc npc))return null;
        var info=npc.settings();
        if(!info.hasUUID("city"))return null;
        var city=CityManager.get(level.getServer().overworld()).getCity(info.getUUID("city"));
        if(city==null)return null;
        var pos=claims.cabinetFor(level,owner);
        var cabinet=pos!=null && level.hasChunkAt(pos) && SampleCabinet.complete(level,pos)
                && level.getBlockEntity(pos) instanceof CabinetPlate c?c:null;
        return new Station(npc,city,info.getString("profession"),cabinet);
    }
    private boolean hasBench(ServerLevel level,Station station,ResearchCatalog.Recipe recipe){
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(recipe.workstation()));
        var origin=station.npc.blockPosition();
        if(bench!=null && origin.distSqr(bench)<=64 && level.hasChunkAt(bench) && level.getBlockState(bench).is(block))return true;
        if(level.getGameTime()%20!=0 && bench!=null)return false;
        for(var pos:BlockPos.betweenClosed(origin.offset(-8,-8,-8),origin.offset(8,8,8))){
            if(origin.distSqr(pos)<=64 && level.hasChunkAt(pos) && level.getBlockState(pos).is(block)){
                bench=pos.immutable();return true;
            }
        }
        bench=origin;return false;
    }
    private Station cached;
    void work(ServerLevel level){
        if(cached==null || level.getGameTime()%10==0 || cached.npc.isRemoved() ||
                cached.cabinet==null || cached.cabinet.isRemoved() || !level.isPositionEntityTicking(cached.npc.blockPosition()))
            cached=station(level);
        var station=cached;
        if(station!=null)bind(level,station);
        if(level.getGameTime()%10==0)refresh(level,station);
    }
    private void bind(ServerLevel level,Station s){
        var data=CityResearch.get(level);
        var p=data.active(s.city,s.job);
        if(p==null || s.cabinet==null || !hasBench(level,s,p.recipe))return;
        var workplace=new CityResearch.Workplace(level.dimension().location().toString(),worldPosition,s.cabinet.getBlockPos(),bench,s.npc.getUUID());
        if(!workplace.equals(p.workplace)){
            s.cabinet.connect(level,true);p.workplace=workplace;data.setDirty();
        }
    }
    private Map<String,ResearchCatalog.Recipe> choices(ServerLevel level,Station s){
        var recipes=new TreeMap<String,ResearchCatalog.Recipe>();
        ResearchCatalog.recipes.forEach((id,r)->{if(r.profession().equals(s.job))recipes.put(id,r);});
        CityResearch.get(level).projects(s.city).forEach((id,p)->{if(p.recipe.profession().equals(s.job))recipes.put(id,p.recipe);});
        return recipes;
    }
    private void refresh(ServerLevel level,Station s){
        var view=new CompoundTag();
        var activity=StaffComputerBlock.Activity.IDLE;
        if(s!=null){
            var choices=choices(level,s);
            if(!choices.containsKey(selected))selected=choices.keySet().stream().findFirst().orElse("");
            var r=choices.get(selected);
            if(r!=null){
                var p=CityResearch.get(level).projects(s.city).get(selected);
                int limit=s.city.getUnlockedBlueprintTier(r.structure());
                var structures=choices.values().stream().map(ResearchCatalog.Recipe::structure).distinct().count();
                var tiers=choices.values().stream().filter(q->q.structure()==r.structure()).count();
                view.putString("title",r.displayTitle());view.putString("tier",r.structure().tierFromLevel(r.tier()).name());
                view.putBoolean("structures",structures>1);view.putBoolean("tiers",tiers>1);
                view.putString("desc",r.description());
                String status=limit>=r.tier()?"Открыто":limit<r.tier()-1?"Нужен тир ниже":p!=null?p.active?"Исследование":"На паузе":"К исследованию";
                var data=CityResearch.get(level);
                var active=data.active(s.city,s.job);
                net.minecraft.world.Container storage=s.cabinet;
                if(storage==null){
                    var assigned=StaffComputers.get(level).cabinetFor(level,s.npc.getUUID());
                    if(assigned!=null && !level.hasChunkAt(assigned))
                        storage=data.cabinets.get(CityResearch.key(level,assigned));
                }
                if(active!=null && active.workplace!=null && active.workplace.owner().equals(s.npc.getUUID())
                        && s.city.getUnlockedBlueprintTier(active.recipe.structure())==active.recipe.tier()-1 && storage!=null){
                    activity=StaffComputerBlock.Activity.WAITING;
                    for(int i=0;i<active.used.length;i++)if(active.availableSlot(storage,i)>=0){
                        activity=StaffComputerBlock.Activity.WORKING;
                        break;
                    }
                }
                if(p!=null && p==active){
                    if(storage==null)status="Нужен шкаф";
                    else if(activity==StaffComputerBlock.Activity.IDLE)status="Нужен стенд";
                    else if(activity==StaffComputerBlock.Activity.WAITING)status="Ждём материалы";
                }
                if(p!=null && limit<r.tier()){
                    p.writeTimes(view,storage);
                }
                boolean locked=p==null && limit<r.tier() && s.city.getLevel()<r.requiredCityLevel();
                if(locked)view.putInt("requiredCityLevel",r.requiredCityLevel());
                view.putString("status",status);
                view.putInt("percent",limit>=r.tier()?100:p==null?0:(int)(100L*p.elapsed/r.ticks()));
                view.putString("action",!locked && limit==r.tier()-1?p==null?"Начать":p.active?"Пауза":"Продолжить":"");
                if(page>=0){
                    page=Math.min(page,r.materials().size()-1);
                    var row=r.materials().get(page);
                    if(row.tag()!=null)view.putString("label",row.labelKey());
                    view.putString("item",row.item());view.putString("count",(p==null?0:p.used[page])+"/"+row.count());
                    view.putString("index",(page+1)+"/"+r.materials().size());
                }
            }
        }
        var state=getBlockState();
        if (!view.isEmpty() && activity == StaffComputerBlock.Activity.IDLE) activity = StaffComputerBlock.Activity.RESEARCH_IDLE;
        if(state.getValue(StaffComputerBlock.ACTIVITY)!=activity)
            level.setBlock(worldPosition,state.setValue(StaffComputerBlock.ACTIVITY,activity),net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        if(!view.equals(screen)){
            screen=view;level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
    }
    static int[] pixel(BlockState state,BlockPos pos,Vec3 eye,BlockHitResult hit){
        var face=state.getValue(StaffWorkBlocks.FACING);
        var normal=Vec3.atLowerCornerOf(face.getNormal());
        var ray=hit.getLocation().subtract(eye);
        double inward=-ray.dot(normal);
        if(inward<=0)return null;
        var center=Vec3.atCenterOf(pos).add(normal.scale(.5-5.12/16));
        double t=center.subtract(eye).dot(normal)/ray.dot(normal);
        if(t<=0)return null;
        var point=eye.add(ray.scale(t)).subtract(Vec3.atLowerCornerOf(pos));
        double x=switch(face){case NORTH->1-point.x;case SOUTH->point.x;case EAST->1-point.z;case WEST->point.z;default->0;};
        int u=(int)Math.floor((16*x-2.95)*104/10.1),v=(int)Math.floor((14-16*point.y)*80/7.8);
        return u>=0 && u<104 && v>=0 && v<80?new int[]{u,v}:null;
    }
    void click(ServerLevel level,net.minecraft.world.entity.player.Player player,int x,int y){
        var s=station(level);
        if(s==null || player.isSpectator() || !s.city.hasMember(player.getUUID()))return;
        refresh(level,s);
        var choices=choices(level,s);var r=choices.get(selected);
        if(r==null)return;
        if(y>=61){
            if(x<52)page=page<0?0:-1;
            else {CityResearch.get(level).toggle(s.city,selected,s.job);bind(level,s);}
        }else if(page>=0 && y>=19){
            page=Math.floorMod(page+(x<52?-1:1),r.materials().size());
        }else if(y<19){
            var structures=choices.values().stream().map(ResearchCatalog.Recipe::structure).distinct().toList();
            var next=structures.get(Math.floorMod(structures.indexOf(r.structure())+(x<52?-1:1),structures.size()));
            if(next!=r.structure()){
                selected=choices.entrySet().stream().filter(e->e.getValue().structure()==next).min(Comparator.comparingInt(e->e.getValue().tier())).orElseThrow().getKey();
                page=-1;
            }
        }else if(y<35){
            var tiers=choices.keySet().stream().filter(id->choices.get(id).structure()==r.structure()).sorted(Comparator.comparingInt(id->choices.get(id).tier())).toList();
            selected=tiers.get(Math.floorMod(tiers.indexOf(selected)+(x<52?-1:1),tiers.size()));
        }
        setChanged();refresh(level,s);
    }
    @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){super.saveAdditional(t,r);t.putString("selection",selected);t.putInt("page",page);}
    @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
        super.loadAdditional(t,r);selected=t.getString("selection");page=t.contains("page")?t.getInt("page"):-1;screen=t.getCompound("screen");
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider r){var t=new CompoundTag();t.put("screen",screen.copy());return t;}
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
}
