package com.example.examplemod.personnel;

import com.google.gson.*;
import java.util.*;
import java.util.regex.*;

/** Compile finite visual selector branches; unrelated Lua, events and player logic remain data. */
final class StaffOutfitImport {
    private static final Pattern OWNER=Pattern.compile("(?m)^(\\w+)\\s*=\\s*\\{");
    private static final Pattern FUNCTION=Pattern.compile("(?m)^([ \\t]+)(\\w+)\\s*=\\s*function\\s*\\(([^)\\n]*)\\)");
    private static final Pattern BRANCH=Pattern.compile("(?:if|elseif)\\s+(\\w+)\\s*==\\s*[\"']([\\w-]+)[\"']\\s+then");
    private static final Pattern LIST=Pattern.compile("=\\s*\\{((?:\\s*[\"'][\\w-]+[\"']\\s*,?){2,128}\\s*)}");
    private static final Pattern LOOP=Pattern.compile("for\\s+_,\\s*(\\w+)\\s+in\\s+ipairs\\(\\{([^{}]+)}\\)\\s+do");
    private static final Pattern OP=Pattern.compile("([\\w.]+):(setVisible|setUVPixels)\\((.*)\\)");
    private static final Pattern CALL=Pattern.compile("(\\w+\\.\\w+)\\(([\\w.-]*)\\)");
    private record Function(String argument,List<String> lines){}
    private final Map<String,Function> functions=new LinkedHashMap<>();
    private final Map<String,String> paths=new HashMap<>();
    private final List<List<String>> lists=new ArrayList<>();
    static void read(List<String> sources,StaffPack pack){
        var reader=new StaffOutfitImport();
        reader.paths.putAll(pack.paths);
        Map<String,String> names=new HashMap<>();
        for(var element:pack.elements){
            var node=element.getAsJsonObject();
            var name=node.get("name");
            if(name!=null && name.isJsonPrimitive())names.put(node.get("uuid").getAsString(),name.getAsString());
        }
        for(var node:pack.roots)reader.index(node.getAsJsonObject(),"models",names);
        for(String source:sources)reader.collect(source);
        pairAnimationTracks(sources,pack);
        for(var entry:reader.functions.entrySet())reader.selector(entry.getKey(),entry.getValue(),pack);
    }
    // Some Figura actions pass a body clip and one or more same-named prop clips as a bundle.
    // Merge only distinct target tracks; the body clock then drives the entire action, including repeats.
    private static void pairAnimationTracks(List<String> sources,StaffPack pack){
        var byId=new HashMap<String,JsonObject>();
        for(var entry:pack.animations){
            var clip=entry.getAsJsonObject();byId.put(clip.get("name").getAsString(),clip);
        }
        String ref="animations\\[[\"']([\\w.]+)[\"']]\\[[\"']([\\w.-]+)[\"']]";
        var refs=Pattern.compile(ref);
        var bundle=Pattern.compile("("+ref+")\\s*,\\s*(\\{[^{}\\n]{1,4096}}|"+ref+")\\s*(?:,\\s*[0-9]+\\s*)?\\)");
        for(String source:sources){
            var call=bundle.matcher(source);
            while(call.find()){
                var master=byId.get(pack.clipIds.get("animations."+call.group(2)+"."+call.group(3)));
                if(master==null)continue;
                var tracks=master.getAsJsonObject("animators");var extras=refs.matcher(call.group(4));
                while(extras.find()){
                    if(!extras.group(2).equals(call.group(3)))continue;
                    var extra=byId.get(pack.clipIds.get("animations."+extras.group(1)+"."+extras.group(2)));
                    if(extra==null || extra==master)continue;
                    extra.getAsJsonObject("animators").entrySet().forEach(e->{if(!tracks.has(e.getKey()))tracks.add(e.getKey(),e.getValue());});
                }
            }
        }
    }
    private void index(JsonObject node,String parent,Map<String,String> names){
        String path=parent+"."+node.get("name").getAsString();
        paths.put(path,node.get("uuid").getAsString());
        for(var child:StaffPack.array(node,"children")){
            if(child.isJsonObject())index(child.getAsJsonObject(),path,names);
            else if(names.containsKey(child.getAsString()))paths.putIfAbsent(path+"."+names.get(child.getAsString()),child.getAsString());
        }
    }
    private void collect(String source){
        var owner=OWNER.matcher(source);
        if(!owner.find())return;
        var listsInFile=LIST.matcher(source);
        while(listsInFile.find()){
            var items=Pattern.compile("[\"']([\\w-]+)[\"']").matcher(listsInFile.group(1));
            List<String> labels=new ArrayList<>();while(items.find())labels.add(items.group(1));
            lists.add(labels);
        }
        var fn=FUNCTION.matcher(source);
        while(fn.find()){
            var end=Pattern.compile("(?m)^"+Pattern.quote(fn.group(1))+"end,?[ \\t]*\\r?$").matcher(source);
            if(!end.find(fn.end()))continue;
            String argument=fn.group(3).split(",",-1)[0].strip();
            functions.put(owner.group(1)+"."+fn.group(2),new Function(argument,source.substring(fn.end(),end.start()).lines().toList()));
        }
    }
    private void selector(String name,Function fn,StaffPack pack){
        Map<String,List<String>> branches=new LinkedHashMap<>();
        String indent=null;List<String> current=null;
        for(String line:fn.lines){
            String code=line.strip();
            String spaces=line.substring(0,line.length()-line.stripLeading().length());
            var branch=BRANCH.matcher(code);
            if(branch.matches() && branch.group(1).equals(fn.argument) && (indent==null || indent.equals(spaces))){
                indent=spaces;current=new ArrayList<>();branches.put(branch.group(2).toLowerCase(Locale.ROOT),current);
            }else if(indent!=null && spaces.equals(indent) && code.equals("end"))break;
            else if(current!=null)current.add(line);
        }
        if(branches.size()<2)return;
        for(var labels:lists){
            Set<String> keys=new HashSet<>();labels.forEach(k->keys.add(k.toLowerCase(Locale.ROOT)));
            if(!keys.containsAll(branches.keySet()) || keys.size()>branches.size()+1)continue;
            var options=new JsonObject();boolean any=false;
            if(branches.containsKey(labels.getFirst().toLowerCase(Locale.ROOT)))options.add("Как в модели",new JsonObject());
            for(String label:labels){
                var effects=new JsonArray();
                compile(branches.getOrDefault(label.toLowerCase(Locale.ROOT),List.of()),"", "",effects,true);
                any|=!effects.isEmpty();
                options.add(label,StaffFigureHierarchy.effects(effects));
            }
            if(any){
                String title=pack.controls.has("Костюм")?"Костюм · "+name:"Костюм";
                pack.controls.add(title,options);
                if(!pack.merged.has("personnel_presets"))pack.merged.add("personnel_presets",new JsonArray());
                pack.merged.getAsJsonArray("personnel_presets").add(title);
            }
            return;
        }
    }
    private void compile(List<String> lines,String parameter,String argument,JsonArray effects,boolean helpers){
        List<String> targets=List.of();String variable="";
        int depth=lines.stream().filter(l->!l.isBlank()).mapToInt(l->l.length()-l.stripLeading().length()).min().orElse(0);
        for(String line:lines){
            String code=line.strip();
            if(code.isEmpty())continue;
            int level=line.length()-line.stripLeading().length();
            if(level==depth){targets=List.of();variable="";}
            var loop=LOOP.matcher(code);
            if(level==depth && loop.matches()){
                targets=Arrays.stream(loop.group(2).split(",")).map(String::strip).toList();variable=loop.group(1);continue;
            }
            var op=OP.matcher(code);
            if(op.matches() && (level==depth || op.group(1).equals(variable))){
                var names=op.group(1).equals(variable)?targets:List.of(op.group(1));
                for(String path:names){
                    String id=paths.get(path);if(id==null)continue;
                    String value=op.group(3);
                    if(op.group(2).equals("setVisible")){
                        if(!parameter.isEmpty() && value.equals(parameter))value=argument;
                        // An NPC has empty equipment slots. Accept literal and negated indexed equipment flags.
                        if(value.matches("not \\w+\\.\\w+\\[\\d+](?: and not \\([\\w. ]+\\))?"))value="true";
                        if(value.equals("true") || value.equals("false"))effects.add(StaffPack.effect("visible",id,value));
                    }else{
                        var xy=value.split(",",-1);
                        if(xy.length!=2)continue;
                        Integer u=number(xy[0],parameter,argument),v=number(xy[1],parameter,argument);
                        if(u!=null && v!=null){
                            var effect=StaffPack.effect("uv",id,"");effect.addProperty("u",u);effect.addProperty("v",v);effects.add(effect);
                        }
                    }
                }
            }else if(helpers && level==depth){
                var call=CALL.matcher(code);
                if(!call.matches())continue;
                var fn=functions.get(call.group(1));
                if(fn!=null)compile(fn.lines,fn.argument,call.group(2),effects,false);
            }
        }
    }
    private static Integer number(String expression,String parameter,String argument){
        int result=1;
        for(String term:expression.split("\\*",-1)){
            String n=term.strip();
            if(!parameter.isEmpty() && n.equals(parameter))n=argument;
            if(!n.matches("-?\\d{1,5}"))return null;
            long product=(long)result*Integer.parseInt(n);
            if(Math.abs(product)>65536)return null;
            result=(int)product;
        }
        return result;
    }
}
