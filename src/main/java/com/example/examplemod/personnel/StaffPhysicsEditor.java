package com.example.examplemod.personnel;

import com.google.gson.*;
import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** Model defaults plus bounded, per-NPC overrides stored in the existing style packet. */
final class StaffPhysicsEditor {
    static final String PREFIX="$chain:";
    record Chain(List<String> bones,String driver,float stiffness,float gravity,float angle){
        String root(){return bones.getFirst();}
        String tip(){return bones.getLast();}
        String encode(){return tip()+"|"+stiffness+"|"+gravity+"|"+angle;}
        Chain with(int index,float value){
            return new Chain(bones,driver,index==0?value:stiffness,index==1?value:gravity,index==2?value:angle);
        }
    }
    record Rig(Map<String,Chain> chains, Map<String,StaffChainPhysics.Link> links){}
    private final StaffModel model;
    private final Map<String,Chain> defaults=new LinkedHashMap<>();
    private final Rig base;
    private final Map<Map<String,String>,Rig> cache=new LinkedHashMap<>(8,.75f,true);
    StaffPhysicsEditor(StaffModel model,JsonObject json){
        this.model=model;
        for(var entry:StaffPack.array(json,"personnel_physics")){
            var c=entry.getAsJsonObject();
            var bones=new ArrayList<String>();
            for(var bone:c.getAsJsonArray("bones"))bones.add(bone.getAsString());
            if(bones.isEmpty())continue;
            var chain=new Chain(List.copyOf(bones),StaffModel.string(c,"driver",""),StaffModel.number(c,"stiffness",45),
                    StaffModel.number(c,"gravity",28),StaffModel.number(c,"maxAngle",45));
            defaults.put(chain.root(),chain);
        }
        base=new Rig(defaults,StaffChainPhysics.read(model,json));
    }
    boolean predefined(String root){return defaults.containsKey(root);}
    List<String> path(String root,String tip){
        var path=new ArrayList<String>();
        for(String id=tip;id!=null && path.size()<64 && model.bones.containsKey(id);id=model.parents.get(id)){
            path.add(id);
            if(id.equals(root))return List.copyOf(path.reversed());
        }
        return List.of();
    }
    static boolean available(Collection<Chain> chains,List<String> path){
        return !path.isEmpty() && chains.stream().noneMatch(c->!Collections.disjoint(c.bones(),path));
    }
    Rig resolve(CompoundTag style){
        Map<String,String> edits=null;
        for(String k:style.getAllKeys())if(k.startsWith(PREFIX)){
            if(edits==null)edits=new TreeMap<>();
            edits.put(k.substring(PREFIX.length()),style.getString(k));
        }
        if(edits==null)return base;
        var existing=cache.get(edits);
        if(existing!=null)return existing;
        var chains=new LinkedHashMap<>(defaults);
        for(var edit:edits.entrySet()){
            String[] values=edit.getValue().split("\\|",-1);
            if(values.length!=4)continue;
            String root=edit.getKey();
            var original=defaults.get(root);
            var bones=original==null?path(root,values[0]):original.bones();
            if(original==null && (chains.size()>=32 || !available(chains.values(),bones)))continue;
            try{
                float stiffness=Float.parseFloat(values[1]),gravity=Float.parseFloat(values[2]),angle=Float.parseFloat(values[3]);
                if(!(stiffness>=0 && stiffness<=200 && gravity>=0 && gravity<=200 && angle>=0 && angle<=85))continue;
                chains.put(root,new Chain(bones,original==null?"":original.driver(),stiffness,gravity,angle));
            }catch(NumberFormatException ignored){}
        }
        var array=new JsonArray();
        for(var chain:chains.values()){
            var json=new JsonObject();var ids=new JsonArray();chain.bones().forEach(ids::add);
            json.add("bones",ids);json.addProperty("driver",chain.driver());json.addProperty("stiffness",chain.stiffness());
            json.addProperty("gravity",chain.gravity());json.addProperty("maxAngle",chain.angle());array.add(json);
        }
        var data=new JsonObject();data.add("personnel_physics",array);
        var rig=new Rig(chains,StaffChainPhysics.read(model,data));
        if(cache.size()>=16)cache.remove(cache.keySet().iterator().next());
        cache.put(edits,rig);
        return rig;
    }
}
