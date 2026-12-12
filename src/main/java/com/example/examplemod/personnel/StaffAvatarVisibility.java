package com.example.examplemod.personnel;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Preserve Figura's declared startup visibility while keeping multi-file layers selectable. */
final class StaffAvatarVisibility {
    static void read(Path file,StaffPack pack)throws IOException{
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return;
        if(Files.size(file)>StaffCatalog.MAX_FILE)throw new IOException("Слишком большой avatar.json");
        var metadata=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        if(!metadata.has("customizations"))return;
        Map<String,Boolean> flags=new HashMap<>();
        var anchorTypes=new JsonObject();
        for(var entry:metadata.getAsJsonObject("customizations").entrySet()){
            var value=entry.getValue();
            String part=pack.paths.get(entry.getKey());
            if(part!=null && value.isJsonObject() && value.getAsJsonObject().has("parentType"))
                anchorTypes.addProperty(part,StaffAttachment.anchor(value.getAsJsonObject().get("parentType").getAsString()));
            if(!value.isJsonObject() || !value.getAsJsonObject().has("visible"))continue;
            var visible=value.getAsJsonObject().get("visible");
            String id=pack.paths.get(entry.getKey());
            if(id!=null && visible.isJsonPrimitive() && visible.getAsJsonPrimitive().isBoolean())flags.put(id,visible.getAsBoolean());
        }

        for(var entry:pack.roots){
            var root=entry.getAsJsonObject();
            String name=root.get("name").getAsString(),id=root.get("uuid").getAsString();
            var children=StaffPack.array(root,"children");
            boolean hiddenLayer=!children.isEmpty();
            for(var child:children){
                if(!child.isJsonObject() || !Boolean.FALSE.equals(flags.get(child.getAsJsonObject().get("uuid").getAsString())))hiddenLayer=false;
            }
            // A file whose entire top level is hidden is a single optional layer.
            for(var child:children)if(child.isJsonObject())apply(child.getAsJsonObject(),flags,hiddenLayer);
            if(flags.containsKey(id) || hiddenLayer){
                boolean visible=flags.getOrDefault(id,!hiddenLayer);
                var options=new JsonObject();
                for(boolean enabled:new boolean[]{visible,!visible})
                    options.add(enabled?"Вкл":"Выкл",StaffPack.effect("visible",id,Boolean.toString(enabled)));
                pack.controls.add(name,options);
            }
        }
        if(!anchorTypes.isEmpty())pack.merged.add("personnel_anchor_types",anchorTypes);
        StaffFigureHierarchy.importMoves(pack,metadata.getAsJsonObject("customizations"));
    }
    private static void apply(JsonObject node,Map<String,Boolean> flags,boolean controlledByRoot){
        Boolean visible=flags.get(node.get("uuid").getAsString());
        if(visible!=null)node.addProperty("visibility",controlledByRoot || visible);
        for(var child:StaffPack.array(node,"children"))if(child.isJsonObject())apply(child.getAsJsonObject(),flags,false);
    }
}
