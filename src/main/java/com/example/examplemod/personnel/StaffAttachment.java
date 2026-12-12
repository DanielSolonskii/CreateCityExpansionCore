package com.example.examplemod.personnel;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Select wearable branches in the source armature before Figura moveTo changes their parents. */
final class StaffAttachment {
    static final String PREFIX="$wear:";
    static final int LIMIT=8;
    static boolean folder(Path path){return path.getFileName().toString().startsWith("attached_");}
    static String key(String name){return PREFIX+StaffPack.id("attachment",name);}
    static String materialKey(String wearKey,String slot){return "$wearMaterial:"+wearKey.substring(PREFIX.length())+slot;}
    static boolean available(String job,String name){
        int slash=name.indexOf('/');
        return slash<0 || !StaffCatalog.profession(name.substring(0,slash)) || name.startsWith(job+"/");
    }
    static String anchor(String name){
        return switch(name.toLowerCase(Locale.ROOT).replace("_","").replace(" ","")){
            case "head"->"head";case "body","torso","chest"->"body";case "lowerbody","hips","pelvis"->"hips";
            case "leftarm"->"leftarm";case "rightarm"->"rightarm";
            case "leftleg"->"leftleg";case "rightleg"->"rightleg";default->"";
        };
    }
    static void compile(Path dir,StaffPack pack)throws IOException{
        var meta=dir.resolve("avatar.json");
        var custom=new JsonObject();
        if(Files.isRegularFile(meta,LinkOption.NOFOLLOW_LINKS)){
            if(Files.size(meta)>StaffCatalog.MAX_FILE)throw new IOException("Слишком большой avatar.json");
            var json=JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
            if(json.has("customizations"))custom=json.getAsJsonObject("customizations");
        }
        var nodes=new LinkedHashMap<String,JsonObject>();
        for(var root:pack.roots)index(root.getAsJsonObject(),"models",nodes);
        var bindings=new JsonArray();
        for(var entry:custom.entrySet()){
            var config=entry.getValue().getAsJsonObject();
            if(!config.has("moveTo") || !nodes.containsKey(entry.getKey()))continue;
            String target=config.get("moveTo").getAsString();
            while(nodes.containsKey(target)){
                var joint=nodes.get(target);
                String slot=type(target,joint,custom);
                if(!slot.isEmpty()){bind(bindings,nodes.get(entry.getKey()),joint,slot,neck(nodes,target,custom));break;}
                target=target.substring(0,target.lastIndexOf('.'));
            }
        }
        if(bindings.isEmpty()){
            for(var entry:nodes.entrySet()){
                String path=entry.getKey(),slot=type(path,entry.getValue(),custom);
                if(slot.isEmpty() || path.contains("._template"))continue;
                // Torso is commonly just a container for Body and the arms.
                if(nodes.containsKey(path+".Body") && slot.equals("body"))continue;
                bind(bindings,entry.getValue(),entry.getValue(),slot,neck(nodes,path,custom));
            }
        }
        if(bindings.isEmpty())throw new IOException("Нет кости крепления Figura в "+dir.getFileName());
        pack.merged.add("personnel_attachments",bindings);
    }
    private static String type(String path,JsonObject node,JsonObject custom){
        var config=custom.getAsJsonObject(path);
        return anchor(config!=null && config.has("parentType")?config.get("parentType").getAsString():node.get("name").getAsString());
    }
    private static void index(JsonObject node,String parent,Map<String,JsonObject> nodes){
        String path=parent+"."+node.get("name").getAsString();nodes.put(path,node);
        for(var child:StaffPack.array(node,"children"))if(child.isJsonObject())index(child.getAsJsonObject(),path,nodes);
    }
    private static JsonElement neck(Map<String,JsonObject> nodes,String path,JsonObject custom){
        while(path.contains(".")){
            path=path.substring(0,path.lastIndexOf('.'));
            var node=nodes.get(path+".Head");
            if(node!=null && type(path+".Head",node,custom).equals("head"))return node.get("origin");
        }
        return null;
    }
    private static void bind(JsonArray result,JsonObject branch,JsonObject joint,String slot,JsonElement neck){
        var binding=new JsonObject();binding.add("part",branch.get("uuid"));binding.addProperty("slot",slot);
        if(joint.has("origin"))binding.add("origin",joint.get("origin"));
        if(neck!=null)binding.add("neck",neck);
        result.add(binding);
    }
}
