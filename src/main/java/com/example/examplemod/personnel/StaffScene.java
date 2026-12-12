package com.example.examplemod.personnel;

import com.google.gson.*;
import net.minecraft.nbt.CompoundTag;
import org.joml.*;
import java.util.*;

final class StaffScene {
    final Map<String,StaffMotion.Transform> motion=new HashMap<>();
    final Map<String,Long> uvOffsets=new HashMap<>();
    final Map<String,Integer> textures=new HashMap<>();
    final Set<String> hidden=new HashSet<>();
    static final String MOUNT="$mount:";
    final Map<String,String> mounts=new LinkedHashMap<>();
    final Map<String,List<StaffModel.Part>> attached=new HashMap<>();
    record Worn(StaffModel model,StaffModel.Part branch,Matrix4f transform,StaffScene scene,CompoundTag pose,String fitKey,String pack,String slot){}
    static String wearPhysicsPrefix(String key){return "$wearChain:"+key.substring(StaffAttachment.PREFIX.length())+":";}
    static CompoundTag wearPhysicsStyle(CompoundTag style,String prefix){
        var local=new CompoundTag();
        for(String k:style.getAllKeys())if(k.startsWith(prefix))
            local.putString(StaffPhysicsEditor.PREFIX+k.substring(prefix.length()),style.getString(k));
        return local;
    }
    final Map<String,StaffScene> decorations=new LinkedHashMap<>();
    String particlePrefix="";
    boolean hasPhysics(){
        return !rig.links().isEmpty() || decorations.values().stream().anyMatch(s->!s.rig.links().isEmpty());
    }
    Picker accessoryPick;
    Set<String> accessoryPath=Set.of(),accessoryParts=Set.of();

    void previewAccessory(StaffModel model,String id,StaffWearOutline outline){
        accessoryPick=new Picker(0,0,id,false);
        accessoryPick.outline=outline;
        accessoryPath=new HashSet<>();
        for(String p=id;p!=null && accessoryPath.add(p);p=mounts.getOrDefault(p,model.parents.get(p))){}
        accessoryParts=new HashSet<>();
        var remaining=new ArrayDeque<StaffModel.Part>();
        remaining.push(model.parts.get(id));
        while(!remaining.isEmpty()){
            var part=remaining.pop();
            if(!accessoryParts.add(part.id()))continue;
            for(var child:part.children())if(!mounts.containsKey(child.id()))remaining.push(child);
            remaining.addAll(attached.getOrDefault(part.id(),List.of()));
        }
    }
    Picker wearPick;
    Worn wearOwner;
    String fitTarget;
    Matrix4f fitFrame;
    final Map<String,List<Worn>> worn=new HashMap<>();
    final Set<StaffModel> wornModels=new HashSet<>();
    Set<String> separateBranches=Set.of();
    CompoundTag offsets=new CompoundTag();
    final StaffPhysicsEditor.Rig rig;
    final StaffMaterial[] materials;
    Picker pick;
    StaffChainPhysics physics;
    StaffNpc npc;
    double clock;
    StaffScene(StaffModel model,CompoundTag style,float seconds) {
        this(model,style,seconds,seconds);
    }
    StaffScene(StaffModel model,CompoundTag style,float seconds,float clickSeconds) {
        materials=new StaffMaterial[model.materials.size()];
        for(int i=0;i<materials.length;i++){
            var slot=model.materials.get(i);
            materials[i]=slot.defaults().resolve(style,slot.key());
        }
        rig=model.physicsEditor==null?new StaffPhysicsEditor.Rig(Map.of(),Map.of()):model.physicsEditor.resolve(style);
        hidden.addAll(model.initiallyHidden);
        Set<String> played=new LinkedHashSet<>();
        List<JsonObject> overrides=new ArrayList<>();
        for (var group:model.controls.entrySet()) {
            var options=group.getValue().getAsJsonObject();
            if (options.isEmpty()) continue;
            String value=style.getString(group.getKey());
            var e=(options.has(value)?options.get(value):options.entrySet().iterator().next().getValue()).getAsJsonObject();
            if(model.layerParts.containsKey(group.getKey()) && options.has(value))overrides.add(e);
            applyChoice(model,e,played);
        }
        for(var e:overrides)applyChoice(model,e,played);
        played.add(style.getString("$pose")); played.add(style.getString("$clip"));
        for(String k:style.getAllKeys()) if(k.startsWith("@")){
            if(style.getString(k).equals("hide"))hidden.add(k.substring(1));else model.revealBranch(k.substring(1),hidden);
        }
        for(String k:style.getAllKeys())if(k.startsWith(MOUNT)){
            String source=k.substring(MOUNT.length()),target=style.getString(k);
            if(model.canAttach(source,target,mounts))mounts.put(source,target);
        }
        mounts.forEach((source,target)->{
            for(String parent=model.parents.get(source);parent!=null;parent=model.parents.get(parent))
                if(hidden.contains(parent))return;
            attached.computeIfAbsent(target,k->new ArrayList<>()).add(model.parts.get(source));
        });
        for (String clip : played) {
            var animation = model.clips.get(clip);
            if ("click".equals(style.getString("$playback")) && clip.equals(style.getString("$clip"))) {
                if (animation != null && clickSeconds >= 0 && (animation.length() > 0 || clickSeconds < .05f))
                    StaffMotion.sample(animation, clickSeconds, style, motion, "once");
            } else {
                StaffMotion.sample(animation, seconds, style, motion, style.getString("$playback"));
            }
        }
        for(String key:style.getAllKeys())if(key.startsWith(StaffAttachment.PREFIX)){
            String name=style.getString(key);
            if(!key.equals(StaffAttachment.key(name)))continue;
            var accessory=PersonnelClient.wearable(name);
            if(accessory==null)continue;
            var config=wearPhysicsStyle(style,wearPhysicsPrefix(key));
            for(int index:accessory.usedMaterials){
                var slot=accessory.materials.get(index);
                String setting=StaffAttachment.materialKey(key,slot.key());
                if(style.contains(setting))config.putString(slot.key(),style.getString(setting));
            }
            var decoration=new StaffScene(accessory,config,seconds);
            decoration.particlePrefix=wearPhysicsPrefix(key);
            decorations.put(name,decoration);
            decoration.separateBranches=accessory.wearableRoots;
            for(var branch:accessory.wearBranches){
                var target=anchor(model,branch.slot());
                if(target==null && branch.slot().equals("hips"))target=anchor(model,"body");
                String fitKey=StaffWearFit.key(key,branch.slot());
                String bone=style.getString(fitKey+":bone");
                boolean manual=model.bones.containsKey(bone) && (target==null || !target.id().equals(bone));
                if(manual)target=model.parts.get(bone);
                if(target==null)continue;
                accessory.revealBranch(branch.part().id(),decoration.hidden);
                var reference=target.pivot();
                // Humanoid torso rigs pivot at either the waist or neck. Align dressings in the neck rest frame.
                var neck=!manual && (branch.slot().equals("body") || branch.slot().equals("hips"))?anchor(model,"head"):null;
                var delta=neck==null?new Vector3f(reference).sub(branch.origin()):new Vector3f(neck.pivot()).sub(branch.neck());
                wornModels.add(accessory);
                var transform=StaffWearFit.read(style,fitKey).transform(reference,delta);
                worn.computeIfAbsent(target.id(),k->new ArrayList<>()).add(new Worn(accessory,branch.part(),transform,decoration,config,fitKey,name,branch.slot()));
            }
        }
    }
    private StaffModel.Part anchor(StaffModel model,String slot){
        for(var part:model.anchors.getOrDefault(slot,List.of())){
            String id=part.id();
            while(id!=null && !hidden.contains(id))id=model.parents.get(id);
            if(id==null)return part;
        }
        return null;
    }
    private void applyChoice(StaffModel model,JsonObject e,Set<String> played){
        if(e.has("effects"))for(var effect:e.getAsJsonArray("effects"))apply(model,effect.getAsJsonObject(),played);
        else apply(model,e,played);
    }
    private void apply(StaffModel model,JsonObject effect,Set<String> played){
        String target=StaffModel.string(effect,"target",""),value=StaffModel.string(effect,"value","");
        switch(StaffModel.string(effect,"field","")){
            case "visible","visibleBranch" -> {
                if(value.equals("false"))hidden.add(target);
                else if(effect.get("field").getAsString().equals("visibleBranch"))model.revealBranch(target,hidden);
                else hidden.remove(target);
            }
            case "uv" -> uvOffsets.put(target,(long)effect.get("u").getAsInt()<<32 | (effect.get("v").getAsInt() & 0xffffffffL));
            case "texture" -> textures.put(target,Integer.parseInt(value));
            case "animation" -> played.add(value);
        }
    }
    static final class Picker {
        final float x,y;
        final String selected;
        final boolean translating;
        String hit="";
        Worn wearHit;
        StaffWearOutline outline;
        float u,v;
        float depth=Float.NEGATIVE_INFINITY;
        Vector3f center;
        Vector3f rotationDegrees;
        final Vector3f[] axes=new Vector3f[3];
        final Vector3f[] units=new Vector3f[3];
        final Map<String,Matrix4f> joints=new HashMap<>();
        final Map<String,Vector3f> rotations=new HashMap<>();
        final Vector3f a=new Vector3f(), b=new Vector3f(), c=new Vector3f();
        Picker(float x,float y,String selected,boolean translating) {
            this.x=x;this.y=y;this.selected=selected;this.translating=translating;
        }
        void focus(String bone){
            var m=joints.get(bone);if(m==null)return;
            focus(m,rotations.get(bone));
        }
        void focus(Matrix4f m,Vector3f rotation){
            rotationDegrees=rotation;
            center=m.transformPosition(new Vector3f());
            for(int i=0;i<3;i++){
                units[i]=m.transformDirection(new Vector3f().setComponent(i,1));
                axes[i]=new Vector3f(units[i]).normalize();
            }
        }
        void triangle(Matrix4f matrix,Vector3f[] verts,String owner) {
            if (owner.isEmpty()) return;
            float z=surfaceDepth(matrix,verts);
            if(z>depth){depth=z;hit=owner;}
        }
        void wearTriangle(Matrix4f matrix,StaffModel.Face face,String bone,Worn owner,com.mojang.blaze3d.platform.NativeImage image,float[] resolution,long offset,int minAlpha){
            if(outline!=null){
                float det=project(matrix,face.points());
                if(java.lang.Math.abs(det)>=.0001f)outline.triangle(a,b,c,det,face,owner,image,resolution,offset,minAlpha);
                return;
            }
            float z=surfaceDepth(matrix,face.points());
            if(!(z>=depth) || !Float.isFinite(z))return;
            if(!visibleTexel(face,image,resolution,offset,minAlpha,u,v))return;
            depth=z;wearHit=owner;hit=owner==null?bone:"";
        }
        static boolean visibleTexel(StaffModel.Face face,com.mojang.blaze3d.platform.NativeImage image,float[] resolution,long offset,int minAlpha,float u,float v){
            float[][] uv=face.uv();
            float tx=(uv[2][0]+u*(uv[0][0]-uv[2][0])+v*(uv[1][0]-uv[2][0])+(int)(offset>>32))/resolution[0];
            float ty=(uv[2][1]+u*(uv[0][1]-uv[2][1])+v*(uv[1][1]-uv[2][1])+(int)offset)/resolution[1];
            int px=java.lang.Math.floorMod((int)java.lang.Math.floor(tx*image.getWidth()),image.getWidth());
            int py=java.lang.Math.floorMod((int)java.lang.Math.floor(ty*image.getHeight()),image.getHeight());
            return (image.getPixelRGBA(px,py)>>>24)>=minAlpha;
        }
        private float project(Matrix4f matrix,Vector3f[] verts){
            matrix.transformPosition(verts[0],a);matrix.transformPosition(verts[1],b);matrix.transformPosition(verts[2],c);
            return (b.y-c.y)*(a.x-c.x)+(c.x-b.x)*(a.y-c.y);
        }
        private float surfaceDepth(Matrix4f matrix,Vector3f[] verts){
            float det=project(matrix,verts);
            if (java.lang.Math.abs(det)<0.0001f) return Float.NaN;
            u=((b.y-c.y)*(x-c.x)+(c.x-b.x)*(y-c.y))/det;
            v=((c.y-a.y)*(x-c.x)+(a.x-c.x)*(y-c.y))/det;
            return u<0 || v<0 || u+v>1?Float.NaN:a.z*u+b.z*v+c.z*(1-u-v);
        }
    }
}
