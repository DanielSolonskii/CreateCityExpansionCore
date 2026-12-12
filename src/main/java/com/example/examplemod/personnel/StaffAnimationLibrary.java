package com.example.examplemod.personnel;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Extract only motion data from placeholder rigs; never publish their model, textures or scripts. */
final class StaffAnimationLibrary {
    static boolean isLibrary(Path path) {
        return path.getFileName().toString().startsWith("animations_") && Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS);
    }

    static byte[] read(Path directory) throws IOException {
        var clips=new JsonArray();
        long size=0;
        try(var files=Files.walk(directory,12)){
            for(Path file:files.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)
                    && p.toString().toLowerCase(Locale.ROOT).endsWith(".bbmodel")).sorted().toList()){
                if((size+=Files.size(file))>StaffCatalog.MAX_FILE)throw new IOException("Слишком большой пакет анимаций: "+directory);
                var model=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                Map<String,String> names=new HashMap<>(),paths=new HashMap<>();
                for(var entry:StaffPack.array(model,"groups")){
                    var group=entry.getAsJsonObject();
                    names.put(group.get("uuid").getAsString(),group.get("name").getAsString());
                }
                index(StaffPack.array(model,"outliner"),"",names,paths,0);
                String source=directory.relativize(file).toString().replace('\\','/');
                for(var entry:StaffPack.array(model,"animations")){
                    var animation=entry.getAsJsonObject();
                    if(!animation.has("animators"))continue;
                    var tracks=new JsonObject();
                    for(var animator:animation.getAsJsonObject("animators").entrySet()){
                        var track=animator.getValue().getAsJsonObject();
                        if(!track.has("keyframes") || track.getAsJsonArray("keyframes").isEmpty())continue;
                        if(track.has("type") && !track.get("type").getAsString().equals("bone"))continue;
                        String path=paths.get(animator.getKey());
                        if(path==null && track.has("name"))path=track.get("name").getAsString();
                        if(path!=null && !path.isBlank()){
                            var motion=new JsonObject();motion.add("keyframes",track.get("keyframes"));
                            tracks.add(path,motion);
                        }
                    }
                    if(tracks.isEmpty())continue;
                    var clip=new JsonObject();
                    clip.addProperty("name",animation.get("name").getAsString()+" · "+source.substring(0,source.length()-8));
                    for(String key:List.of("length","loop"))if(animation.has(key))clip.add(key,animation.get(key));
                    clip.add("animators",tracks);clips.add(clip);
                }
            }
        }
        if(clips.isEmpty())throw new IOException("Нет анимаций костей в "+directory);
        var result=new JsonObject();result.add("animations",clips);
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void index(JsonArray children,String parent,Map<String,String> names,Map<String,String> paths,int depth) throws IOException {
        if(depth>64)throw new IOException("Слишком глубокая иерархия анимации");
        for(var child:children){
            if(!child.isJsonObject())continue;
            var group=child.getAsJsonObject();String id=group.get("uuid").getAsString();
            String name=names.getOrDefault(id,group.has("name")?group.get("name").getAsString():id);
            String path=parent.isEmpty()?name:parent+"/"+name;
            paths.put(id,path);
            index(StaffPack.array(group,"children"),path,names,paths,depth+1);
        }
    }
}
