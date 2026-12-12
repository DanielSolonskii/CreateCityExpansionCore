package com.example.examplemod.personnel;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.regex.*;

/** Resolve data declarations against the actual embedded textures; no Lua execution. */
final class StaffMaterialImport {
    private static final Pattern SKIN_TARGET=Pattern.compile("(models(?:\\.\\w+)+):setPrimaryTexture\\(\\s*[\"']CUSTOM[\"']\\s*,\\s*textures\\[\\s*(\\w+)\\.(\\w+)\\s*]\\s*\\)");
    private static final Pattern QUEUE=Pattern.compile("addTextureQueue\\(textures\\[[\"']([^\"']+)[\"']]\\s*,[^\n]*\n");
    private static final Pattern COLOR_INDEX=Pattern.compile("\\b(\\w+)\\.(\\w+)\\[(\\d+)]");
    private static final Pattern VECTOR=Pattern.compile("vec3\\(\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*\\)");
    private static final Pattern PART_LOOP=Pattern.compile("for\\s+_,\\s*(\\w+)\\s+in\\s+ipairs\\(\\{([^{}]{1,16384})}\\)\\s+do\\s*\\1:([^\n]+)");
    private static final Pattern MODEL_PATH=Pattern.compile("models(?:\\.\\w+)+");
    private static final Pattern TEXTURE=Pattern.compile("setPrimaryTexture\\([\"']CUSTOM[\"']\\s*,\\s*textures\\[[\"']([^\"']+)[\"']]");
    static String declarations(String source){
        return source.replaceAll("(?s)--\\[\\[.*?]]","").replaceAll("(?m)--[^\n]*","");
    }
    static void skins(String code,StaffPack pack){
        var targets=SKIN_TARGET.matcher(code);
        while(targets.find()){
            var target=pack.paths.get(targets.group(1));
            if(target==null)continue;
            var entries=Pattern.compile("(\\w+)\\s*=\\s*\\{\\s*"+Pattern.quote(targets.group(3))+"\\s*=\\s*[\"']([^\"']+)[\"']").matcher(code);
            var choices=new JsonObject();
            for(;entries.find();){
                Integer index=texture(pack,entries.group(2));
                if(index!=null)choices.add(entries.group(1),StaffPack.effect("texture",target,index.toString()));
            }
            if(choices.size()>1){
                var options=new JsonObject();options.add("Исходный",new JsonObject());
                choices.entrySet().forEach(e->options.add(e.getKey(),e.getValue()));
                String label=pack.controls.has("Скин")?"Скин · "+targets.group(1):"Скин";
                pack.controls.add(label,options);
            }
        }
    }
    static void materials(String code,StaffPack pack){
        var queue=QUEUE.matcher(code);
        while(queue.find()){
            Integer idx=texture(pack,queue.group(1));if(idx==null)continue;
            int fill=code.indexOf(":fill(",queue.end());
            if(fill<0 || fill-queue.end()>2048)continue;
            int stop=code.indexOf('\n',fill);if(stop<0)stop=code.length();
            var indices=COLOR_INDEX.matcher(code.substring(queue.end(),stop));
            List<Integer> colors=new ArrayList<>();
            while(indices.find()){
                var table=Pattern.compile("(?m)^\\s*"+Pattern.quote(indices.group(2))+"\\s*=\\s*\\{([^{}\n]{1,4096})}").matcher(code);
                if(!table.find() || indices.group(3).length()>2)continue;
                var vec=VECTOR.matcher(table.group(1));int index=Integer.parseInt(indices.group(3));
                for(int i=1;vec.find();i++)if(i==index){
                    int rgb=channel(vec.group(1))<<16|channel(vec.group(2))<<8|channel(vec.group(3));
                    if(!colors.contains(rgb))colors.add(rgb);
                    break;
                }
            }
            if(!colors.isEmpty()){
                var t=pack.textures.get(idx).getAsJsonObject();
                t.addProperty("personnel_top",colors.getFirst());t.addProperty("personnel_bottom",colors.getLast());
            }
        }
        var layers=new HashMap<String,Integer>();
        var loops=PART_LOOP.matcher(code);
        while(loops.find()){
            var match=TEXTURE.matcher(loops.group(3));if(!match.find())continue;
            Integer id=texture(pack,match.group(1));if(id==null)continue;
            var paths=MODEL_PATH.matcher(loops.group(2));while(paths.find())layers.put(paths.group(),id);
        }
        loops.reset();
        while(loops.find()){
            String call=loops.group(3).strip();
            var light=Pattern.compile("(?:setLight|light)\\(\\s*(\\w+)\\s+and\\s+15\\s+or\\s+nil\\s*\\)").matcher(call);
            boolean glow=light.matches();
            var opacity=Pattern.compile("setOpacity\\(\\w+\\.(\\w+)\\)").matcher(call);
            int alpha=255;
            if(opacity.find()){
                var value=Pattern.compile("(?m)^\\s*"+Pattern.quote(opacity.group(1))+"\\s*=\\s*\\w+\\.\\w+\\([\"'][^\"']+[\"']\\s*,\\s*([0-9.]+)\\)").matcher(code);
                if(!value.find())continue;
                alpha=channel(value.group(1));
            }else if(!glow)continue;
            boolean initialGlow=false;
            if(glow){
                var tail=code.substring(loops.end(),Math.min(code.length(),loops.end()+200));
                var assignment=Pattern.compile("\\b\\w+\\.(\\w+)\\s*=\\s*"+Pattern.quote(light.group(1))+"\\b").matcher(tail);
                initialGlow=assignment.find() && Pattern.compile("(?m)^\\s*"+Pattern.quote(assignment.group(1))+"\\s*=\\s*true\\b").matcher(code).find();
            }
            var paths=MODEL_PATH.matcher(loops.group(2));
            while(paths.find()){
                Integer id=layers.get(paths.group());
                if(id==null)continue;
                var texture=pack.textures.get(id).getAsJsonObject();
                if(glow)texture.addProperty("personnel_glow",initialGlow);
                else texture.addProperty("personnel_alpha",alpha);
            }
        }
    }
    private static int channel(String number){
        try{return Math.clamp(Math.round(Float.parseFloat(number)*255),0,255);}
        catch(NumberFormatException ignored){return 255;}
    }
    private static Integer texture(StaffPack pack,String key){
        Integer exact=pack.qualifiedTextures.get(key);
        if(exact!=null && exact>=0)return exact;
        String name=key.substring(key.lastIndexOf('.')+1);
        Integer found=null;
        for(int i=0;i<pack.textures.size();i++){
            String texture=pack.textures.get(i).getAsJsonObject().get("name").getAsString();
            if(!texture.replaceFirst("(?i)\\.png$","").equals(name))continue;
            if(found!=null)return null;
            found=i;
        }
        return found;
    }
}
