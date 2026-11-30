package com.example.examplemod.personnel;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** A model_ directory is one catalog entry. UUIDs are local to each Blockbench project. */
final class StaffPack {
    final JsonObject merged=new JsonObject(), controls=new JsonObject();
    final JsonArray textures=new JsonArray(), elements=new JsonArray(), roots=new JsonArray(), animations=new JsonArray();
    final Map<String,String> paths=new HashMap<>();
    final Map<String,Integer> textureIds=new HashMap<>();
    final Map<String,Integer> qualifiedTextures=new HashMap<>();
    final Map<String,String> clipIds=new HashMap<>();
    static String id(String file,String uuid) {
        return UUID.nameUUIDFromBytes((file+"/"+uuid).getBytes(StandardCharsets.UTF_8)).toString();
    }
    static List<Path> entries(Path root) throws IOException {
        List<Path> result=new ArrayList<>();
        Files.walkFileTree(root,EnumSet.noneOf(FileVisitOption.class),12,new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path dir,java.nio.file.attribute.BasicFileAttributes a) {
                if (!dir.equals(root) && (dir.getFileName().toString().startsWith("model_") || StaffAttachment.folder(dir) || StaffAnimationLibrary.isLibrary(dir))) {
                    result.add(dir); return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file,java.nio.file.attribute.BasicFileAttributes a) {
                if (a.isRegularFile() && file.toString().endsWith(".bbmodel")) result.add(file);
                return FileVisitResult.CONTINUE;
            }
        });
        result.sort(Comparator.naturalOrder()); return result;
    }
    static byte[] read(Path dir) throws IOException {
        var pack=new StaffPack();
        var scripts=new StringBuilder();
        var declarations=new ArrayList<String>();
        long size=0;
        try (var files=Files.walk(dir,12)) {
            for (Path file:files.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                if (!(file.toString().endsWith(".lua") || file.toString().endsWith(".bbmodel"))) continue;
                if ((size+=Files.size(file))>StaffCatalog.MAX_FILE) throw new IOException("Слишком большой пакет "+dir);
                if (file.toString().endsWith(".lua")) {
                    String source=Files.readString(file);declarations.add(StaffMaterialImport.declarations(source));
                    scripts.append(source).append('\n'); continue;
                }
                String relative=dir.relativize(file).toString().replace('\\','/');
                byte[] bytes=StaffCatalog.packageModel(dir,file);
                size+=Math.max(0,bytes.length-Files.size(file));
                if (size>StaffCatalog.MAX_FILE) throw new IOException("Слишком много текстур в "+dir);
                pack.append(relative.substring(0,relative.length()-8).replace('/','.'),JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject());
            }
        }
        if (pack.roots.isEmpty()) throw new IOException("Нет .bbmodel в "+dir);
        if(StaffAttachment.folder(dir))StaffAttachment.compile(dir,pack);
        StaffAvatarVisibility.read(dir.resolve("avatar.json"),pack);
        StaffLuaActions.read(scripts.toString(),pack);
        for(String source:declarations)StaffMaterialImport.skins(source,pack);
        StaffMaterialImport.materials(String.join("\n",declarations),pack);
        StaffOutfitImport.read(declarations,pack);
        StaffChainDefinition.override(dir.resolve("personnel-physics.json"),pack);
        StaffVisualProgram.compile(dir.resolve("personnel.lua"),pack);
        pack.merged.add("elements",pack.elements); pack.merged.add("textures",pack.textures); pack.merged.add("outliner",pack.roots);
        pack.merged.add("animations",pack.animations); pack.merged.add("personnel_options",pack.controls);
        return pack.merged.toString().getBytes(StandardCharsets.UTF_8);
    }
    static JsonArray array(JsonObject o,String k) { return o.has(k)?o.getAsJsonArray(k):new JsonArray(); }
    static JsonObject effect(String field,String target,String value) {
        var e=new JsonObject(); e.addProperty("field",field); e.addProperty("target",target); e.addProperty("value",value); return e;
    }
    void append(String file,JsonObject model) {
        String base="models."+file, root=id(file,"/"); paths.put(base,root);
        int offset=textures.size();
        var res=model.getAsJsonObject("resolution");
        for (var t:array(model,"textures")) {
            var texture=t.getAsJsonObject();
            String name=texture.get("name").getAsString().replaceFirst("(?i)\\.png$","");
            textureIds.putIfAbsent(name,textures.size());
            texture.addProperty("personnel_material",file+"/"+name);
            if(texture.has("relative_path")){
                String relative=texture.get("relative_path").getAsString().replace('\\','/');
                try{
                    Path parent=Path.of(file.replace('.','/')).getParent();
                    Path image=(parent==null?Path.of(relative):parent.resolve(relative)).normalize();
                    String qualified=image.toString().replace('\\','.').replace('/','.').replaceFirst("(?i)\\.png$","");
                    qualifiedTextures.merge(qualified,textures.size(),(first,other)->-1);
                }catch(InvalidPathException ignored){}

            }
            if (res!=null) {
                if (!texture.has("uv_width")) texture.add("uv_width",res.get("width"));
                if (!texture.has("uv_height")) texture.add("uv_height",res.get("height"));
            }
            textures.add(texture);
        }
        for (var item:array(model,"elements")) {
            var el=item.getAsJsonObject(); el.addProperty("uuid",id(file,el.get("uuid").getAsString()));
            if (el.has("faces")) for (var face:el.getAsJsonObject("faces").entrySet()) {
                var f=face.getValue().getAsJsonObject();
                if (f.has("texture") && !f.get("texture").isJsonNull()) f.addProperty("texture",offset+f.get("texture").getAsInt());
            }
            elements.add(el);
        }
        var wrapper=new JsonObject(); wrapper.addProperty("uuid",root); wrapper.addProperty("name",file);
        Map<String,JsonObject> groups=new HashMap<>();
        for (var g:array(model,"groups")) groups.put(g.getAsJsonObject().get("uuid").getAsString(),g.getAsJsonObject());
        wrapper.add("children",children(array(model,"outliner"),file,base,groups)); roots.add(wrapper);
        boolean accessory=file.matches("(?i)(.*\\.)?(skull|trident|item|portrait)");
        var options=new JsonObject();
        for (boolean enabled:new boolean[]{!accessory,accessory}) options.add(enabled?"Вкл":"Выкл",effect("visible",root,Boolean.toString(enabled)));
        controls.add(file,options);
        for (var clip:array(model,"animations")) {
            var a=clip.getAsJsonObject(); String name=a.get("name").getAsString();
            String key=file+" / "+name; a.addProperty("name",key); clipIds.put("animations."+file+"."+name,key);
            var tracks=new JsonObject();
            if (a.has("animators")) a.getAsJsonObject("animators").entrySet().forEach(e->tracks.add(id(file,e.getKey()),e.getValue()));
            a.add("animators",tracks); animations.add(a);
        }
    }
    private JsonArray children(JsonArray source,String file,String parent,Map<String,JsonObject> groups) {
        var out=new JsonArray();
        for (var child:source) {
            if (child.isJsonPrimitive()) { out.add(id(file,child.getAsString())); continue; }
            var outline=child.getAsJsonObject(); String uuid=outline.get("uuid").getAsString();
            var group=groups.getOrDefault(uuid,outline).deepCopy();
            String path=parent+"."+group.get("name").getAsString();
            paths.put(path,id(file,uuid)); group.addProperty("uuid",id(file,uuid));
            group.add("children",children(array(outline,"children"),file,path,groups)); out.add(group);
        }
        return out;
    }
}
