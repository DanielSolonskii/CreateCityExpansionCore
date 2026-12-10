package com.example.examplemod.personnel;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/** Convert recognized Figura constructors or explicitly authored paths to stable Blockbench IDs. */
final class StaffChainDefinition {
    private static final Pattern CONSTRUCTOR=Pattern.compile("\\b(SnakeTail|Tail)\\.new\\(\\s*([\\w.]+)\\s*(?:,\\s*([\\w.]+))?");
    static void infer(String source,UnaryOperator<String> resolve,StaffPack pack){
        var list=new JsonArray();
        var seen=new HashSet<String>();
        var call=CONSTRUCTOR.matcher(source);
        while(call.find() && list.size()<32){
            boolean snake=call.group(1).equals("SnakeTail");
            String ref=call.group(snake?3:2);
            if(ref==null)continue;
            String path=resolve.apply(ref);
            if(!pack.paths.containsKey(path) || !seen.add(path))continue;
            var bones=new JsonArray();bones.add(pack.paths.get(path));
            String name=path.substring(path.lastIndexOf('.')+1),stem=name.replaceFirst("\\d+$","");
            String suffix=name.substring(stem.length());
            if(suffix.length()>5)continue;
            int next=suffix.isEmpty()?2:Integer.parseInt(suffix)+1;
            String child=path;
            while(bones.size()<64){
                child=child+"."+stem+next;
                String id=pack.paths.get(child);
                if(id==null)break;
                bones.add(id);
                next++;
            }
            var chain=new JsonObject();chain.add("bones",bones);
            if(snake){
                // Humanoid dances often animate Body, a sibling rather than an ancestor of the snake rig.
                String anchor=resolve.apply(call.group(2));
                String branch=anchor;
                while(branch.contains(".")){
                    var prefix=branch+".";
                    var torsos=pack.paths.keySet().stream().filter(p->p.startsWith(prefix) && p.endsWith(".Body")).toList();
                    if(torsos.size()==1){
                        String driver=torsos.getFirst();
                        if(!path.startsWith(driver+"."))chain.addProperty("driver",pack.paths.get(driver));
                        break;
                    }
                    if(torsos.size()>1)break;
                    branch=branch.substring(0,branch.lastIndexOf('.'));
                }
            }
            list.add(chain);
        }
        pack.merged.add("personnel_physics",list);
    }

    static void override(Path file,StaffPack pack)throws IOException{
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return;
        if(Files.size(file)>65536)throw new IOException("Слишком большой "+file);
        var source=JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("chains");
        if(source==null || source.size()>32)throw new IOException("Ожидался список chains в "+file);
        var result=new JsonArray();var used=new HashSet<String>();
        for(var item:source){
            var chain=item.getAsJsonObject().deepCopy();
            var paths=chain.getAsJsonArray("bones");
            if(paths==null || paths.isEmpty() || paths.size()>64)throw new IOException("Ожидалось 1–64 кости цепочки");
            var ids=new JsonArray();String last=null;
            for(var value:paths){
                String path=value.getAsString(),id=pack.paths.get(path);
                if(id==null || !used.add(id) || (last!=null && !last.equals(path.substring(0,Math.max(0,path.lastIndexOf('.'))))))
                    throw new IOException("Неизвестная, повторная или невложенная кость "+path);
                ids.add(id);last=path;
            }
            chain.add("bones",ids);
            if(chain.has("driver")){
                String driver=pack.paths.get(chain.get("driver").getAsString());
                if(driver==null)throw new IOException("Неизвестная ведущая кость "+chain.get("driver"));
                chain.addProperty("driver",driver);
            }
            for(String key:List.of("gravity","stiffness","maxAngle")){
                if(!chain.has(key))continue;
                float v=chain.get(key).getAsFloat();
                if(!Float.isFinite(v)||v<0||v>(key.equals("maxAngle")?85:200))throw new IOException("Недопустимое значение "+key);
            }
            result.add(chain);
        }
        pack.merged.add("personnel_physics",result);
    }
}
