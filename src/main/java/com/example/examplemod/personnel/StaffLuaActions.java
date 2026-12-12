package com.example.examplemod.personnel;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.regex.*;

/** Read visual action-wheel declarations. Only resolved model, texture and clip IDs enter the catalog. */
final class StaffLuaActions {
    private static final Pattern ALIAS=Pattern.compile("(?m)^\\s*(?:local\\s+)?(\\w+)\\s*=\\s*(?:deepcopy\\()?((?:models|animations|[A-Z_]{3,})(?:\\.\\w+)+)");
    private static final Pattern ACTION=Pattern.compile("actionHelper\\.(multi|pose|toggle)\\s*\\(\\s*\\w+\\s*,\\s*\"([^\"]+)\"\\s*,\\s*(?:\\d+\\s*,\\s*)?([\\w.]+)\\s*(?:,\\s*\\{([^}]{0,4096})})?");
    private static final Pattern STRING=Pattern.compile("\"([^\"]+)\"");
    static void read(String source,StaffPack pack) {
        String code=source.replaceAll("(?s)--\\[\\[.*?]]","").replaceAll("(?m)--[^\\n]*","")
                .replaceAll("(?<=\\w)\\[\"([\\w.]+)\"\\]",".$1");
        Map<String,String> aliases=new HashMap<>();
        var alias=ALIAS.matcher(code);
        while (alias.find()) aliases.put(alias.group(1),alias.group(2));
        StaffChainDefinition.infer(code,ref->resolve(ref,aliases),pack);
        var action=ACTION.matcher(code);
        while (action.find()) {
            String kind=action.group(1), label=action.group(2), callback=action.group(3);
            var choices=new JsonObject();
            if (kind.equals("pose")) {
                String clip=pack.clipIds.get(resolve(callback,aliases));
                if (clip!=null) {
                    choices.add("Выкл",new JsonObject()); choices.add("Вкл",StaffPack.effect("animation","",clip));
                }
            } else {
                var function=Pattern.compile("(?ms)^\\s*(?:local\\s+)?function\\s+"+Pattern.quote(callback)+"\\s*\\(\\s*(\\w+)[^)]*\\)(.*?)^end\\b").matcher(code);
                if (!function.find()) continue;
                String body=function.group(2);
                if (!body.contains("setPrimaryTexture")) {
                    String copied=body.stripLeading().split(":",2)[0].trim();
                    if (!code.contains(copied+" = deepcopy("))
                        choices=visualStates(code,action,body,function.group(1),aliases,pack);
                }
                if (!choices.isEmpty()) {
                    pack.controls.add(label,choices);
                    continue;
                }
                if (kind.equals("toggle")) {
                    var call=Pattern.compile("([\\w.]+):setVisible\\(\\s*(not\\s+)?\\w+\\s*\\)").matcher(body);
                    if (!call.find()) continue;
                    String path=resolve(call.group(1),aliases), target=pack.paths.get(path);
                    if (target==null) continue;
                    // An action on a copied attachment controls the corresponding package component.
                    boolean attachment=false;
                    for (var file:pack.controls.keySet().toArray(String[]::new)) {
                        if (path.startsWith("models."+file+".")) {
                            String wrapper=pack.paths.get("models."+file);
                            if (wrapper!=null && code.contains(call.group(1)+" = deepcopy(")) {
                                target=wrapper; pack.controls.remove(file); attachment=true;
                            }
                        }
                    }
                    boolean inverted=!attachment && call.group(2)!=null;
                    choices.add("Выкл",StaffPack.effect("visible",target,""+inverted));
                    choices.add("Вкл",StaffPack.effect("visible",target,""+!inverted));
                } else {
                    var call=Pattern.compile("([\\w.]+):setPrimaryTexture\\(\\s*\"CUSTOM\"\\s*,\\s*(\\w+)\\[").matcher(body);
                    if (!call.find() || action.group(4)==null) continue;
                    String target=pack.paths.get(resolve(call.group(1),aliases));
                    var table=Pattern.compile("\\b"+Pattern.quote(call.group(2))+"\\s*=\\s*\\{([^}]{1,8192})}").matcher(code);
                    if (target==null || !table.find()) continue;
                    var textures=Pattern.compile("textures\\.([\\w.]+)").matcher(table.group(1));
                    var labels=STRING.matcher(action.group(4));
                    while (textures.find() && labels.find()) {
                        String path=textures.group(1); Integer idx=pack.textureIds.get(path.substring(path.lastIndexOf('.')+1));
                        if (idx!=null) choices.add(labels.group(1),StaffPack.effect("texture",target,idx.toString()));
                    }
                }
            }
            if (!choices.isEmpty()) pack.controls.add(label,choices);
        }
    }
    private static final Pattern LOCAL=Pattern.compile("local\\s+(\\w+)\\s*=\\s*(.+)");
    private static final Pattern SET=Pattern.compile("([\\w.]+):(setVisible|setPlaying)\\(\\s*([^()]+?)\\s*\\)");
    private static JsonObject visualStates(String code,Matcher action,String body,String parameter,Map<String,String> aliases,StaffPack pack){
        var result=new JsonObject();
        boolean toggle=action.group(1).equals("toggle");
        var names=new ArrayList<String>();
        if(toggle)Collections.addAll(names,"Выкл","Вкл");
        else if(action.group(4)!=null)STRING.matcher(action.group(4)).results().forEach(m->names.add(m.group(1)));
        // Some Figura toggles control a projectile and also gate a separate held-item model.
        String item=null;
        if(toggle){
            var assignment=Pattern.compile("(\\w+)\\s*=\\s*\\z").matcher(code.substring(Math.max(0,action.start()-100),action.start()));
            if(assignment.find()){
                String flag=Pattern.quote(assignment.group(1));
                var handler=Pattern.compile("(?ms)^function events\\.item_render\\([^)]*\\)(.*?)^end\\b").matcher(code);
                if(handler.find()){
                    var ret=Pattern.compile("(?s)\\bif\\s+not\\s*\\(?\\s*"+flag+"\\.state\\s*\\)?\\s+then\\b.*?\\breturn\\s+([\\w.]+)").matcher(handler.group(1));
                    if(ret.find())item=pack.paths.get(resolve(ret.group(1),aliases));
                }
            }
        }
        if(item!=null)Collections.swap(names,0,1);
        var lines=body.lines().map(String::strip).takeWhile(line->!line.matches("^(if|for|while|repeat|function)\\b.*")).toList();
        var comparison=Pattern.compile(Pattern.quote(parameter)+"\\s*==\\s*(\\d{1,5})");
        for(int i=0;i<names.size();i++){
            var effects=new com.google.gson.JsonArray();
            var locals=new HashMap<String,Boolean>();
            if(toggle)locals.put(parameter,i==1);
            for(String line:lines){
                var local=LOCAL.matcher(line);
                if(local.matches()){
                    Boolean value=condition(local.group(2),i+1,locals,comparison);
                    if(value!=null)locals.put(local.group(1),value);
                }
                var set=SET.matcher(line);
                if(!set.matches())continue;
                Boolean enabled=condition(set.group(3),i+1,locals,comparison);
                if(enabled==null)continue;
                String path=resolve(set.group(1),aliases);
                if(set.group(2).equals("setVisible") && pack.paths.containsKey(path))
                    effects.add(StaffPack.effect("visibleBranch",pack.paths.get(path),enabled.toString()));
                if(set.group(2).equals("setPlaying") && pack.clipIds.containsKey(path))
                    effects.add(enabled?StaffPack.effect("animation","",pack.clipIds.get(path)):new JsonObject());
            }
            if(item!=null)effects.add(StaffPack.effect("visible",item,Boolean.toString(i==0)));
            if(!effects.isEmpty()){
                var bundle=new JsonObject();bundle.add("effects",effects);result.add(names.get(i),bundle);
            }
        }
        return result;
    }
    private static Boolean condition(String expression,int index,Map<String,Boolean> locals,Pattern comparison){
        boolean result=false;
        for(String term:expression.strip().split("\\s+or\\s+")){
            boolean negate=term.startsWith("not ");
            if(negate)term=term.substring(4).strip();
            Boolean value=locals.get(term);
            var match=comparison.matcher(term);
            if(match.matches())value=index==Integer.parseInt(match.group(1));
            if(term.equals("true") || term.equals("false"))value=Boolean.valueOf(term);
            if(value==null)return null;
            result|=negate!=value;
        }
        return result;
    }
    private static String resolve(String ref,Map<String,String> aliases) {
        for (int depth=0; depth<8; depth++) {
            int dot=ref.indexOf('.');
            String name=dot<0?ref:ref.substring(0,dot);
            if (!aliases.containsKey(name)) break;
            ref=aliases.get(name)+(dot<0?"":ref.substring(dot));
        }
        return ref;
    }
}
