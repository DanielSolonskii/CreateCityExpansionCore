package com.example.examplemod.personnel;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.io.*;
import java.nio.file.*;
import java.util.*;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT)
public final class PersonnelClient {
    static JsonObject jobs=new JsonObject(), defaults=new JsonObject();
    private static final Map<String,StaffModel> models=new LinkedHashMap<>(16,0.75f,true);
    private static final Map<String,byte[]> verified=new HashMap<>();
    private static JsonObject animationFiles=new JsonObject();
    static JsonObject attachmentFiles=new JsonObject();
    static int attachmentRevision;
    private static final Map<String,StaffModel> wearables=new LinkedHashMap<>(16,.75f,true);
    private static final Map<String,Map<String,StaffMotion.Clip>> libraries=new LinkedHashMap<>();
    private static final Set<String> invalid=new HashSet<>();
    private static final Queue<String> missing=new ArrayDeque<>();
    private static String current;
    private static ByteArrayOutputStream buffer;
    static void request(String op,CompoundTag tag) { PacketDistributor.sendToServer(new StaffNetwork.Message(op,tag)); }
    static void receive(StaffNetwork.Message p) {
        var data=p.data();
        switch (p.operation()) {
            case "placed" -> com.example.examplemod.client.HandheldInstruments.staffPlaced(p.data().getBoolean("off"));
            case "manifest" -> {
                JsonObject manifest=JsonParser.parseString(data.getString("manifest")).getAsJsonObject();
                if (!manifest.has("jobs")) return;
                jobs=manifest.getAsJsonObject("jobs"); defaults=manifest.getAsJsonObject("defaults");
                resetModels();
                if(manifest.has("animations"))animationFiles=manifest.getAsJsonObject("animations");
                if(manifest.has("attachments"))attachmentFiles=manifest.getAsJsonObject("attachments");
                Set<String> hashes=new LinkedHashSet<>();
                for(var value:attachmentFiles.entrySet()){
                    String hash=value.getValue().getAsString();if(hash.matches("[a-f0-9]{64}"))hashes.add(hash);
                }
                for(var library:animationFiles.entrySet()){
                    String hash=library.getValue().getAsString();
                    if(hash.matches("[a-f0-9]{64}"))hashes.add(hash);
                }
                for (String job:jobs.keySet()) for (var entry:jobs.getAsJsonObject(job).entrySet()) {
                    String hash=entry.getValue().getAsString();
                    if (hash.matches("[a-f0-9]{64}")) hashes.add(hash);
                }
                for (String hash:hashes) {
                    try {
                        Path path=cache(hash);
                        if (Files.isRegularFile(path) && Files.size(path)<=StaffCatalog.MAX_FILE) {
                            byte[] bytes=Files.readAllBytes(path);
                            if (hash.equals(StaffCatalog.digest(bytes))) { accept(hash,bytes); continue; }
                        }
                    } catch (IOException ignored) {}
                    missing.add(hash);
                }
                next();
            }
            case "chunk" -> {
                if (current==null || !current.equals(data.getString("hash")) || buffer.size()!=data.getInt("offset")) return;
                int size=data.getInt("size"); byte[] chunk=data.getByteArray("bytes");
                if (size>StaffCatalog.MAX_FILE || chunk.length!=Math.min(StaffNetwork.CHUNK,size-buffer.size()) || chunk.length==0) { next(); return; }
                buffer.writeBytes(chunk);
                if (buffer.size()<size) { fetch(); return; }
                byte[] bytes=buffer.toByteArray();
                if (current.equals(StaffCatalog.digest(bytes))) {
                    accept(current,bytes);
                    try {
                        Path path=cache(current); Files.createDirectories(path.getParent());
                        Path temp=Files.createTempFile(path.getParent(),"model-", ".tmp");
                        Files.write(temp,bytes);
                        Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) { com.mojang.logging.LogUtils.getLogger().warn("Personnel cache",e); }
                }
                next();
            }
            case "research_panel" -> {
                var pl=Minecraft.getInstance().player;
                if(pl!=null && pl.containerMenu instanceof CabinetMenu menu && menu.containerId==data.getInt("menu"))
                    menu.research=data.getCompound("research");
            }
            case "label_open" -> Minecraft.getInstance().setScreen(new com.example.examplemod.client.screen.CabinetLabelScreen(
                    data.getString("profession"),data.getString("original"),CabinetPlate.MAX_LENGTH,label->{
                        data.putString("label",label);
                        request("label_save",data);
                    }));
            case "open" -> {
                var mc=Minecraft.getInstance();
                if (mc.level==null || mc.player==null) return;
                int id=data.getInt("id");
                var npc=id<0?null:mc.level.getEntity(id);
                if (id<0 || npc instanceof StaffNpc) mc.setScreen(new PersonnelScreen((StaffNpc)npc,data.getBoolean("off"),data.getCompound("quotas")));
            }
        }
    }
    static String defaultName(String job) { return defaults.has(job)?defaults.get(job).getAsString():"builtin/"+StaffCatalog.builtin(job); }
    static StaffModel model(String job,String name) {
        var model=resolve(job,name);
        if(model.libraryCount!=libraries.size()){
            libraries.forEach(model::addLibrary);
            model.libraryCount=libraries.size();
        }
        return model;
    }
    private static void accept(String hash,byte[] bytes){
        verified.put(hash,bytes);
        if(attachmentFiles.asMap().containsValue(new JsonPrimitive(hash)))attachmentRevision++;
        Map<String,StaffMotion.Clip> clips=null;
        for(var entry:animationFiles.entrySet())if(entry.getValue().getAsString().equals(hash)){
            try {
                if(clips==null)clips=StaffMotion.read(JsonParser.parseString(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
                libraries.put(entry.getKey(),clips);
            } catch(RuntimeException e){com.mojang.logging.LogUtils.getLogger().warn("Invalid personnel animations {}",entry.getKey(),e);break;}
        }
    }
    private static StaffModel resolve(String job,String name) {
        JsonObject list=jobs.getAsJsonObject(job);
        if (name.isEmpty() || list==null || !list.has(name)) name=defaultName(job);
        StaffModel model=catalogModel(job,name);
        return model!=null?model:bundled("builtin/"+StaffCatalog.builtin(job));
    }
    static StaffModel wearable(String name){
        if(!attachmentFiles.has(name))return null;
        String hash=attachmentFiles.get(name).getAsString();
        var cached=wearables.get(hash);
        if(cached!=null || invalid.contains(hash) || !verified.containsKey(hash))return cached;
        try{
            var model=StaffModel.parse(verified.get(hash));
            if(wearables.size()>=32){
                wearables.remove(wearables.keySet().iterator().next()).close();attachmentRevision++;
            }
            wearables.put(hash,model);return model;
        }catch(Exception e){
            invalid.add(hash);com.mojang.logging.LogUtils.getLogger().warn("Invalid personnel attachment {}",name,e);return null;
        }
    }
    static StaffModel catalogModel(String job,String name) {
        JsonObject list=jobs.getAsJsonObject(job);
        if (list!=null && list.has(name)) {
            String hash=list.get(name).getAsString();
            if (!models.containsKey(hash) && verified.containsKey(hash) && !invalid.contains(hash)) decode(hash,verified.get(hash));
            if (models.containsKey(hash)) return models.get(hash);
            if (hash.equals("builtin")) return bundled(name);
        }
        return null;
    }
    private static StaffModel bundled(String name) {
        return models.computeIfAbsent(name,key -> {
            String file=key.substring("builtin/".length());
            if (!StaffCatalog.isBundled(file)) return null;
            try (var stream=PersonnelClient.class.getResourceAsStream("/assets/"+Personnel.ID+"/personnel/"+file+".bbmodel")) {
                return StaffModel.parse(stream.readAllBytes());
            } catch (Exception e) { throw new IllegalStateException("Bundled personnel model "+file,e); }
        });
    }
    private static Path cache(String hash) {
        var mc=Minecraft.getInstance();
        var remote=mc.getCurrentServer();
        String server=remote==null?"local":StaffCatalog.digest(remote.ip.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return mc.gameDirectory.toPath().resolve("ccec-personnel-cache").resolve(server).resolve(hash+".bbmodel");
    }
    private static void decode(String hash,byte[] bytes) {
        try {
            if (models.size()>=16) {
                String oldest=models.keySet().iterator().next();
                models.remove(oldest).close();
            }
            models.put(hash,StaffModel.parse(bytes));
        } catch (Exception e) {
            invalid.add(hash);
            com.mojang.logging.LogUtils.getLogger().warn("Invalid personnel model {}",hash,e);
        }
    }
    private static void next() { current=missing.poll(); buffer=new ByteArrayOutputStream(); if (current!=null) fetch(); }
    private static void fetch() { var tag=new CompoundTag(); tag.putString("hash",current); tag.putInt("offset",buffer.size()); request("get",tag); }
    private static void resetModels() {
        for (var model:models.values()) model.close();
        models.clear(); verified.clear(); invalid.clear(); missing.clear(); current=null; buffer=null;
        wearables.values().forEach(StaffModel::close);wearables.clear();attachmentFiles=new JsonObject();attachmentRevision++;
        libraries.clear();animationFiles=new JsonObject();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { resetModels(); jobs=new JsonObject(); defaults=new JsonObject(); }
}
