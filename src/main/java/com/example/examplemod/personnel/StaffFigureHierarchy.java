package com.example.examplemod.personnel;

import com.google.gson.*;
import java.util.*;

/** Reparent authored outliner nodes without snapping their Blockbench-space pivots to the new joint. */
final class StaffFigureHierarchy {
    private final JsonArray roots;
    private StaffFigureHierarchy(JsonArray roots){this.roots=roots;}
    private final Map<String,JsonObject> nodes=new HashMap<>();
    private final Map<String,String> parents=new HashMap<>(),files=new HashMap<>();
    private final Map<String,List<String>> detached=new LinkedHashMap<>();
    private final Map<String,Boolean> initiallyVisible=new HashMap<>();

    static void importMoves(StaffPack pack,JsonObject customizations){
        var tree=new StaffFigureHierarchy(pack.roots);
        for(var root:pack.roots){
            var node=root.getAsJsonObject();
            tree.index(node,null,node.get("name").getAsString());
        }
        for(var entry:customizations.entrySet()){
            if(!entry.getValue().isJsonObject())continue;
            var rule=entry.getValue().getAsJsonObject();
            if(!rule.has("moveTo") || !rule.get("moveTo").isJsonPrimitive())continue;
            String source=pack.paths.get(entry.getKey()),target=pack.paths.get(rule.get("moveTo").getAsString());
            if(source!=null && target!=null)tree.move(source,target);
        }
        tree.layerControls(pack);
    }
    private void index(JsonObject part,String parent,String file){
        String id=part.get("uuid").getAsString();
        nodes.put(id,part);files.put(id,file);parents.put(id,parent);
        boolean visible=!part.has("visibility") || part.get("visibility").getAsBoolean();
        initiallyVisible.put(id,visible && (parent==null || initiallyVisible.get(parent)));
        for(var child:StaffPack.array(part,"children"))if(child.isJsonObject())index(child.getAsJsonObject(),id,file);
    }
    private void move(String source,String target){
        String parent=parents.get(source);
        if(!nodes.containsKey(source) || !nodes.containsKey(target) || target.equals(parent))return;
        for(String id=target;id!=null;id=parents.get(id))if(id.equals(source))return;
        var node=nodes.get(source);
        var siblings=parent==null?roots:nodes.get(parent).getAsJsonArray("children");
        siblings.remove(node);
        nodes.get(target).getAsJsonArray("children").add(node);
        parents.put(source,target);
        detached.computeIfAbsent(files.get(source),k->new ArrayList<>()).add(source);
    }
    private void layerControls(StaffPack pack){
        var layers=new JsonObject();
        detached.forEach((file,parts)->{
            var ids=new JsonArray();parts.forEach(ids::add);layers.add(file,ids);
            String root=pack.paths.get("models."+file);
            var original=pack.controls.getAsJsonObject(file);
            boolean enabled=original.entrySet().iterator().next().getValue().getAsJsonObject().get("value").getAsBoolean();
            var options=new JsonObject();
            if(enabled && parts.stream().anyMatch(id->!initiallyVisible.get(id))){
                var defaults=new JsonArray();
                for(String id:parts)defaults.add(StaffPack.effect("visible",id,initiallyVisible.get(id).toString()));
                options.add("Как в модели",effects(defaults));
            }
            for(boolean on:new boolean[]{enabled,!enabled}){
                var actions=new JsonArray();
                actions.add(StaffPack.effect("visible",root,Boolean.toString(on)));
                for(String id:parts)actions.add(StaffPack.effect("visible",id,Boolean.toString(on)));
                options.add(on?"Вкл":"Выкл",effects(actions));
            }
            pack.controls.add(file,options);
        });
        pack.merged.add("personnel_layers",layers);
    }
    static JsonObject effects(JsonArray values){
        var result=new JsonObject();result.add("effects",values);return result;
    }
}
