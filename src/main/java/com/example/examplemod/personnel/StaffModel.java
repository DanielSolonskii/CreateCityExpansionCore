package com.example.examplemod.personnel;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class StaffModel {
    record Face(int texture,Vector3f[] points,float[][] uv,Vector3f[] normals) {}
    record Part(String id,String name,Vector3f pivot,Vector3f rotation,List<Face> faces,List<Part> children) {}
    final Map<String,String> bones=new LinkedHashMap<>();
    final Map<String,String> accessories=new LinkedHashMap<>();
    final Map<String,String> displayPaths=new LinkedHashMap<>();
    final Map<String,String> parents=new HashMap<>();
    final Map<String,Part> parts=new HashMap<>();
    final Map<String,String> clipLabels=new HashMap<>();
    private final Map<String,String> bonePaths=new LinkedHashMap<>();
    private static final String MODEL_ROOT="$personnel_root";
    private Part modelRoot;
    int libraryCount;
    StaffPhysicsEditor physicsEditor;
    Map<String,StaffChainPhysics.Link> flexible=Map.of();
    record MaterialSlot(String key,String name,StaffMaterial defaults){}
    final List<MaterialSlot> materials=new ArrayList<>();
    final Set<Integer> usedMaterials=new LinkedHashSet<>();
    final Set<String> initiallyHidden=new HashSet<>();
    private final Map<String,JsonObject> elements=new HashMap<>(), groups=new HashMap<>();
    private final List<Part> roots=new ArrayList<>();
    private final List<ResourceLocation> textures=new ArrayList<>();
    // DynamicTexture owns these images for the same lifetime as the rendered geometry.
    private final List<NativeImage> textureImages=new ArrayList<>();
    private final List<float[]> resolutions=new ArrayList<>();
    private final Set<String> visited=new HashSet<>();
    private int faceCount;
    final Map<String,List<String>> layerParts=new LinkedHashMap<>();
    final Set<String> presets=new HashSet<>();
    record WearBranch(Part part,String slot,Vector3f origin,Vector3f neck){}
    final Set<String> wearableRoots=new HashSet<>();
    final List<WearBranch> wearBranches=new ArrayList<>();
    final Map<String,List<Part>> anchors=new HashMap<>();
    JsonObject controls=new JsonObject();
    Map<String,StaffMotion.Clip> clips=Map.of();
    private String head="";
    private final Vector3f min=new Vector3f(Float.POSITIVE_INFINITY), max=new Vector3f(Float.NEGATIVE_INFINITY);
    static StaffModel parse(byte[] bytes) throws IOException {
        var model=new StaffModel();
        try { model.load(JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject()); return model; }
        catch (RuntimeException | IOException e) { model.close(); throw e; }
    }
    static JsonArray array(JsonObject o,String key) { return o.has(key)?o.getAsJsonArray(key):new JsonArray(); }
    static String string(JsonObject o,String key,String fallback) { return o.has(key)?o.get(key).getAsString():fallback; }
    static float number(JsonObject o,String key,float fallback) { return o.has(key)?o.get(key).getAsFloat():fallback; }
    static Vector3f vec(JsonElement e) {
        if (e==null) return new Vector3f();
        var a=e.getAsJsonArray();
        return new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());
    }
    private void load(JsonObject json) throws IOException {
        if(json.has("personnel_layers"))json.getAsJsonObject("personnel_layers").entrySet().forEach(e->{
            var parts=new ArrayList<String>();
            for(var id:e.getValue().getAsJsonArray())parts.add(id.getAsString());
            layerParts.put(e.getKey(),List.copyOf(parts));
        });
        for(var value:array(json,"personnel_presets"))presets.add(value.getAsString());
        controls=json.has("personnel_options")?json.getAsJsonObject("personnel_options"):new JsonObject();
        clips=StaffMotion.read(json);
        JsonObject res=json.has("resolution")?json.getAsJsonObject("resolution"):new JsonObject();
        long pixels=0;
        for (JsonElement element:array(json,"textures")) {
            var t=element.getAsJsonObject();
            // Blockbench displays the painted texture; the NPC palette tints its shading layer.
            String source=string(t,"personnel_tint_source",string(t,"source",""));
            if (!source.startsWith("data:image/png;base64,")) throw new IOException("Требуется PNG-текстура модели");
            byte[] bytes=Base64.getDecoder().decode(source.substring(source.indexOf(',')+1));
            if (bytes.length<24)throw new IOException("Неполный заголовок PNG");
            if(textures.size()>=128)throw new IOException("В пакете больше 128 текстур");
            ByteBuffer header=ByteBuffer.wrap(bytes);
            int w=header.getInt(16), h=header.getInt(20);
            if (w<=0 || h<=0 || w>4096 || h>4096 || (pixels+=(long)w*h)>4194304) throw new IOException("Texture dimensions");
            String name=string(t,"personnel_material",string(t,"name","texture"+textures.size()));
            String key="$mat:"+StaffPack.id("material",name);
            var material=new StaffMaterial((int)number(t,"personnel_top",0xffffff),(int)number(t,"personnel_bottom",0xffffff),
                    (int)number(t,"personnel_alpha",255),t.has("personnel_glow") && t.get("personnel_glow").getAsBoolean());
            materials.add(new MaterialSlot(key,name,material));
            var image=NativeImage.read(new ByteArrayInputStream(bytes));
            var texture=new DynamicTexture(image);
            textureImages.add(image);
            textures.add(Minecraft.getInstance().getTextureManager().register("personnel",texture));
            resolutions.add(new float[]{Math.max(1,number(t,"uv_width",number(res,"width",w))),Math.max(1,number(t,"uv_height",number(res,"height",h)))});
        }
        for (var e:array(json,"elements")) elements.put(e.getAsJsonObject().get("uuid").getAsString(),e.getAsJsonObject());
        for (var e:array(json,"groups")) groups.put(e.getAsJsonObject().get("uuid").getAsString(),e.getAsJsonObject());
        for (var e:array(json,"outliner")) add(e,roots,0);
        modelRoot=new Part(MODEL_ROOT,"",new Vector3f(),new Vector3f(),List.of(),roots);
        for(var root:roots)indexBones(root,"");
        for(var entry:array(json,"personnel_attachments")){
            var binding=entry.getAsJsonObject();var part=parts.get(binding.get("part").getAsString());
            if(part!=null && wearableRoots.add(part.id()))wearBranches.add(new WearBranch(part,binding.get("slot").getAsString(),vec(binding.get("origin")),
                    binding.has("neck")?vec(binding.get("neck")):new Vector3f(0,24,0)));
        }
        if(!wearBranches.isEmpty()){
            usedMaterials.clear();
            wearBranches.forEach(branch->collectMaterials(branch.part()));
        }
        var types=json.getAsJsonObject("personnel_anchor_types");
        for(var bone:bones.entrySet()){
            String slot=types!=null && types.has(bone.getKey())?types.get(bone.getKey()).getAsString():StaffAttachment.anchor(bone.getValue());
            if(!slot.isEmpty())anchors.computeIfAbsent(slot,k->new ArrayList<>()).add(parts.get(bone.getKey()));
        }
        anchors.values().forEach(list->list.sort(Comparator.comparingInt(p->p.name().equalsIgnoreCase("torso")?1:0)));
        physicsEditor=new StaffPhysicsEditor(this,json);
        flexible=physicsEditor.resolve(new CompoundTag()).links();
        var defaults=new StaffScene(this,new CompoundTag(),0);
        measure(defaults,min,max);
        String custom=string(json,"personnel_head","");
        for (var b:bones.entrySet()) if (b.getKey().equals(custom) || b.getValue().equalsIgnoreCase(custom)) head=b.getKey();
    }
    private void indexBones(Part part,String parent){
        String path=parent.isEmpty()?part.name:parent+"/"+part.name;
        parts.put(part.id,part);
        if(bones.containsKey(part.id))displayPaths.put(part.id,path);
        for(var child:part.children)parents.put(child.id,part.id);
        if(bones.containsKey(part.id))bonePaths.put(part.id,normalized(path));
        for(var child:part.children)indexBones(child,path);
    }
    private void collectMaterials(Part part){
        for(var face:part.faces)usedMaterials.add(face.texture);
        part.children.forEach(this::collectMaterials);
    }
    boolean canAttach(String source,String target,Map<String,String> mounts){
        if(!bones.containsKey(source) || !bones.containsKey(target))return false;
        for(int depth=0;target!=null;depth++){
            if(depth>=96 || source.equals(target))return false;
            target=mounts.getOrDefault(target,parents.get(target));
        }
        return true;
    }
    void revealBranch(String id,Set<String> hidden){
        hidden.remove(id);
        // Blockbench can mark every descendant of a hidden group as hidden, including its cubes.
        var part=parts.get(id);
        if(part!=null && initiallyHidden.contains(id))
            for(var child:part.children)if(initiallyHidden.contains(child.id))revealBranch(child.id,hidden);
    }
    private static String normalized(String path){
        return path.toLowerCase(Locale.ROOT).replace("_","").replace("-","").replace(" ","");
    }
    private String matchBone(String path){
        String suffix=normalized(path);
        while(!suffix.isEmpty()){
            String match=null;
            for(var bone:bonePaths.entrySet()){
                if(!bone.getValue().equals(suffix) && !bone.getValue().endsWith("/"+suffix))continue;
                if(match!=null)return null;
                match=bone.getKey();
            }
            if(match!=null)return match;
            int slash=suffix.indexOf('/');
            if(slash<0)return suffix.equals("root")?MODEL_ROOT:null;
            suffix=suffix.substring(slash+1);
        }
        return null;
    }
    void addLibrary(String library,Map<String,StaffMotion.Clip> source){
        Map<String,Optional<String>> matches=new HashMap<>();
        source.forEach((name,clip)->{
            String key="shared:"+StaffPack.id(library,name);
            if(clipLabels.containsKey(key))return;
            List<StaffMotion.Track> tracks=new ArrayList<>();
            for(var track:clip.tracks()){
                var target=matches.computeIfAbsent(track.bone(),path->Optional.ofNullable(matchBone(path)));
                target.ifPresent(id->tracks.add(new StaffMotion.Track(id,track.channel(),track.keys())));
            }
            if(tracks.isEmpty())return;
            clips.put(key,new StaffMotion.Clip(clip.length(),clip.loop(),tracks));
            clipLabels.put(key,name+" · "+library);
        });
    }
    void measure(StaffScene scene,Vector3f min,Vector3f max){
        min.set(Float.POSITIVE_INFINITY);max.set(Float.NEGATIVE_INFINITY);
        for(var root:roots)if(!scene.mounts.containsKey(root.id))measure(root,new org.joml.Matrix4f(),scene,min,max);
    }
    private void measure(Part part,org.joml.Matrix4f parent,StaffScene scene,Vector3f min,Vector3f max) {
        if(scene.hidden.contains(part.id))return;
        var r=part.rotation;
        float rad=(float)Math.PI/180;
        var transform=new org.joml.Matrix4f(parent).translate(part.pivot)
                .rotateZYX(rad*r.z,rad*r.y,rad*r.x).translate(-part.pivot.x,-part.pivot.y,-part.pivot.z);
        var point=new Vector3f();
        for (var face:part.faces) for (var vertex:face.points) {
            transform.transformPosition(vertex,point);
            min.min(point); max.max(point);
        }
        for(var child:part.children)if(!scene.mounts.containsKey(child.id) && !scene.separateBranches.contains(child.id))measure(child,transform,scene,min,max);
        for(var child:scene.attached.getOrDefault(part.id,List.of())){
            var mount=new org.joml.Matrix4f(transform).translate(part.pivot.x-child.pivot.x,part.pivot.y-child.pivot.y,part.pivot.z-child.pivot.z);
            measure(child,mount,scene,min,max);
        }
        for(var worn:scene.worn.getOrDefault(part.id,List.of()))
            worn.model().measure(worn.branch(),new org.joml.Matrix4f(transform).mul(worn.transform()),worn.scene(),min,max);
    }
    void preview(PoseStack stack,float angle) {
        preview(stack,angle,min,max,null);
    }
    void preview(PoseStack stack,float angle,Vector3f min,Vector3f max,Vector3f center) {
        if (!min.isFinite() || !max.isFinite()) return;
        float diameter=(float)Math.hypot(max.x-min.x,max.z-min.z);
        float scale=16*Math.min(103/Math.max(1,diameter),114/Math.max(1,max.y-min.y));
        stack.scale(scale,-scale,scale);
        stack.mulPose(Axis.YP.rotationDegrees(angle));
        if(center!=null)stack.translate(-center.x,-center.y,-center.z);
        else stack.translate(-(min.x+max.x)/32,-(min.y+max.y)/32,-(min.z+max.z)/32);
    }
    private void add(JsonElement entry,List<Part> output,int depth) {
        if (depth>64 || visited.size()>4096) throw new IllegalArgumentException("Model hierarchy");
        String id=entry.isJsonPrimitive()?entry.getAsString():entry.getAsJsonObject().get("uuid").getAsString();
        if (!visited.add(id)) return;
        JsonObject outline=entry.isJsonObject()?entry.getAsJsonObject():null;
        JsonObject o=groups.getOrDefault(id,outline==null?elements.get(id):outline);
        if (o==null || o.has("export") && !o.get("export").getAsBoolean()) return;
        if(o.has("visibility") && !o.get("visibility").getAsBoolean())initiallyHidden.add(id);
        String name=string(o,"name",id);
        var children=new ArrayList<Part>();
        var faces=new ArrayList<Face>();
        boolean group=outline!=null || groups.containsKey(id);
        if (group) {
            bones.put(id,name);
            var accessory=o.get("personnel_accessory");
            if(accessory instanceof JsonPrimitive label && label.isString() && !label.getAsString().isBlank())
                accessories.put(id,label.getAsString().strip());
            if (head.isEmpty() && name.equalsIgnoreCase("head")) head=id;
            for (var child:array(outline==null?o:outline,"children")) add(child,children,depth+1);
        } else if (o.has("faces")) geometry(o,faces);
        else if (Set.of("locator","null_object").contains(string(o,"type",""))) bones.put(id,name);
        output.add(new Part(id,name,vec(o.get("origin")),vec(o.get("rotation")),faces,children));
    }
    private void geometry(JsonObject o,List<Face> faces) {
        boolean mesh=o.has("vertices");
        var lo=vec(o.get("from")); var hi=vec(o.get("to"));
        float pad=number(o,"inflate",0); lo.sub(pad,pad,pad); hi.add(pad,pad,pad);
        boolean smooth=mesh && string(o,"shading","flat").equals("smooth");
        Map<Vector3f,Vector3f> normals=new HashMap<>();
        for (var entry:o.getAsJsonObject("faces").entrySet()) {
            var f=entry.getValue().getAsJsonObject();
            if (!f.has("texture") || f.get("texture").isJsonNull()) continue;
            int texture=f.get("texture").getAsInt();
            if (texture<0 || texture>=textures.size()) continue;
            List<Vector3f> points=new ArrayList<>(); List<float[]> uv=new ArrayList<>();
            if (mesh) {
                for (var vertex:array(f,"vertices")) {
                    String key=vertex.getAsString();
                    points.add(vec(o.getAsJsonObject("vertices").get(key)).add(vec(o.get("origin"))));
                    var xy=f.getAsJsonObject("uv").getAsJsonArray(key);
                    uv.add(new float[]{xy.get(0).getAsFloat(),xy.get(1).getAsFloat()});
                }
                if (points.size()==4) orderQuad(points,uv);
            } else {
                int[] corners=switch(entry.getKey()) {
                    case "north" -> new int[]{3,2,0,1}; case "south" -> new int[]{6,7,5,4};
                    case "west" -> new int[]{2,6,4,0}; case "east" -> new int[]{7,3,1,5};
                    case "up" -> new int[]{2,3,7,6}; case "down" -> new int[]{4,5,1,0}; default -> new int[0]; };
                var rect=f.getAsJsonArray("uv");
                if (rect==null) continue;
                for (int i=0;i<corners.length;i++) {
                    int c=corners[i], j=Math.floorMod(i-(int)number(f,"rotation",0)/90,4);
                    points.add(new Vector3f((c&1)==0?lo.x:hi.x,(c&2)==0?lo.y:hi.y,(c&4)==0?lo.z:hi.z));
                    uv.add(new float[]{rect.get(j==1||j==2?2:0).getAsFloat(),rect.get(j>=2?3:1).getAsFloat()});
                }
            }
            if (points.size()<3) continue;
            var normal=new Vector3f(points.get(1)).sub(points.get(0)).cross(new Vector3f(points.get(2)).sub(points.get(0)));
            if (normal.lengthSquared()<1e-9f) continue;
            normal.normalize();
            if (!mesh) normal.negate();
            if (smooth) for (var point:points) normals.computeIfAbsent(point,k->new Vector3f()).add(normal);
            for (int i=1;i+1<points.size();i++) {
                if (++faceCount>40000) throw new IllegalArgumentException("Model face limit");
                int[] indices={0,i,i+1,i+1}; var verts=new Vector3f[4]; var coords=new float[4][2];
                for (int j=0;j<4;j++) { int k=indices[j]; verts[j]=points.get(k); coords[j]=uv.get(k); }
                usedMaterials.add(texture);
                faces.add(new Face(texture,verts,coords,new Vector3f[]{normal,normal,normal,normal}));
            }
        }
        if (smooth) for (var face:faces) for (int i=0;i<4;i++) {
            var sum=normals.get(face.points[i]);
            if (sum.lengthSquared()>1e-9f) face.normals[i]=new Vector3f(sum).normalize();
        }
    }
    // A Blockbench quad can list vertex IDs in storage order. Find the diagonal
    // that separates the other two vertices and keep UVs attached to their IDs.
    private static void orderQuad(List<Vector3f> points,List<float[]> uv) {
        var origin=points.getFirst();
        for (int diagonal=1;diagonal<4;diagonal++) {
            var axis=new Vector3f(points.get(diagonal)).sub(origin);
            int a=1+diagonal%3, b=1+(diagonal+1)%3;
            var sideA=new Vector3f(points.get(a)).sub(origin).cross(axis);
            var sideB=new Vector3f(points.get(b)).sub(origin).cross(axis);
            if (sideA.dot(sideB)<0) {
                Collections.swap(points,2,diagonal);
                Collections.swap(uv,2,diagonal);
                return;
            }
        }
    }
    void draw(PoseStack stack,MultiBufferSource buffers,int light,CompoundTag pose,float yaw,float pitch) {
        draw(stack,buffers,light,pose,yaw,pitch,new StaffScene(this,new CompoundTag(),0));
    }
    void draw(PoseStack stack,MultiBufferSource buffers,int light,CompoundTag pose,float yaw,float pitch,StaffScene scene) {
        stack.pushPose(); stack.scale(1/16f,1/16f,1/16f);
        if(scene.physics!=null)scene.physics.begin(this,stack.last().pose(),scene.clock);
        if(scene.motion.containsKey(MODEL_ROOT))drawPart(modelRoot,stack,buffers,light,pose,yaw,pitch,scene,"",-1,0);
        else for (var part:roots) if(!scene.mounts.containsKey(part.id))drawPart(part,stack,buffers,light,pose,yaw,pitch,scene,"",-1,0);
        if(scene.physics!=null)scene.physics.end();
        stack.popPose();
    }
    private void drawPart(Part part,PoseStack stack,MultiBufferSource buffers,int light,CompoundTag pose,float yaw,float pitch,StaffScene scene,String owner,int textureOverride,long uvOffset) {
        drawPart(part,stack,buffers,light,pose,yaw,pitch,scene,owner,textureOverride,uvOffset,false);
    }
    private void drawPart(Part part,PoseStack stack,MultiBufferSource buffers,int light,CompoundTag pose,float yaw,float pitch,StaffScene scene,String owner,int textureOverride,long uvOffset,boolean masked) {
        if(scene.hidden.contains(part.id)){
            if(!scene.accessoryPath.contains(part.id))return;
            masked=true;
        }
        boolean trace=scene.accessoryPick!=null && scene.accessoryParts.contains(part.id);
        if(masked && !trace && !scene.accessoryPath.contains(part.id))return;
        if (bones.containsKey(part.id)) owner=part.id;
        uvOffset=scene.uvOffsets.getOrDefault(part.id,uvOffset);
        textureOverride=scene.textures.getOrDefault(part.id,textureOverride);
        var movement=scene.motion.get(part.id);
        stack.pushPose();
        if (movement!=null) stack.translate(movement.position().x,movement.position().y,movement.position().z);
        var pivot=part.pivot; stack.translate(pivot.x,pivot.y,pivot.z);
        int[] shift=scene.offsets.getIntArray(part.id);
        if(shift.length==3)stack.translate(shift[0]/4f,shift[1]/4f,shift[2]/4f);
        boolean pickJoint=scene.pick!=null && (buffers==null?part.id.equals(scene.pick.selected):bones.containsKey(part.id));
        if(pickJoint && scene.pick.translating)
            scene.pick.joints.put(part.id,new org.joml.Matrix4f(stack.last().pose()));
        var rot=new Vector3f(part.rotation); int[] offset=pose.getIntArray(part.id);
        if (offset.length==3) rot.add(offset[0],offset[1],offset[2]);
        if (movement!=null) rot.add(movement.rotation());
        if (part.id.equals(head)) { rot.y+=yaw; rot.x+=pitch; }
        stack.mulPose(Axis.ZP.rotationDegrees(rot.z)); stack.mulPose(Axis.YP.rotationDegrees(rot.y)); stack.mulPose(Axis.XP.rotationDegrees(rot.x));
        if(scene.physics!=null){
            var link=scene.rig.links().get(part.id);
            if(link!=null)scene.physics.bend(scene.particlePrefix+part.id,link,stack,scene);
        }
        if(pickJoint && !scene.pick.translating){
            scene.pick.joints.put(part.id,new org.joml.Matrix4f(stack.last().pose()));
            scene.pick.rotations.put(part.id,rot);
        }
        if (movement!=null) stack.scale(movement.scale().x,movement.scale().y,movement.scale().z);
        if(part.id.equals(scene.fitTarget))scene.fitFrame=new org.joml.Matrix4f(stack.last().pose());
        if (pickJoint) {
            if(part.id.equals(scene.pick.selected))scene.pick.focus(part.id);
        }
        stack.translate(-pivot.x,-pivot.y,-pivot.z);
        var matrix=stack.last();
        if(buffers!=null && (!masked || trace))for (var face:part.faces) {
            var material=scene.materials[face.texture];
            if(material.alpha()==0)continue;
            if (scene.pick!=null) scene.pick.triangle(matrix.pose(),face.points,owner);
            int texture=textureOverride>=0 && textureOverride<textures.size()?textureOverride:face.texture;
            var location=textures.get(texture);
            var layer=material.glow()?RenderType.entityTranslucentEmissive(location):
                    material.alpha()<255?RenderType.entityTranslucent(location):RenderType.entityCutoutNoCull(location);
            var res=resolutions.get(face.texture);
            if(trace)scene.accessoryPick.wearTriangle(matrix.pose(),face,owner,null,textureImages.get(texture),res,uvOffset,
                    material.alpha()==255 && !material.glow()?26:1);
            if(masked)continue;
            var vertex=buffers.getBuffer(layer);
            if(scene.wearPick!=null)scene.wearPick.wearTriangle(matrix.pose(),face,owner,scene.wearOwner,textureImages.get(texture),res,uvOffset,
                    material.alpha()==255 && !material.glow()?26:1);
            for (int i=0;i<4;i++) {
                var p=face.points[i]; var uv=face.uv[i]; var n=face.normals[i];
                vertex.addVertex(matrix,p.x,p.y,p.z).setColor(material.color(uv[1]/res[1])).setUv((uv[0]+(int)(uvOffset>>32))/res[0],(uv[1]+(int)uvOffset)/res[1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(material.glow()?LightTexture.FULL_BRIGHT:light).setNormal(matrix,n.x,n.y,n.z);
            }
        }
        for (var child:part.children) if(!scene.mounts.containsKey(child.id) && !scene.separateBranches.contains(child.id))
            drawPart(child,stack,buffers,light,pose,yaw,pitch,scene,owner,textureOverride,uvOffset,masked);
        for(var child:scene.attached.getOrDefault(part.id,List.of())){
            stack.pushPose();
            stack.translate(pivot.x-child.pivot.x,pivot.y-child.pivot.y,pivot.z-child.pivot.z);
            drawPart(child,stack,buffers,light,pose,yaw,pitch,scene,"",-1,0,masked);
            stack.popPose();
        }
        if(!masked)for(var worn:scene.worn.getOrDefault(part.id,List.of())){
            stack.pushPose();stack.mulPose(worn.transform());
            worn.scene().physics=scene.physics;
            worn.scene().npc=scene.npc;
            worn.scene().wearPick=scene.wearPick;
            worn.scene().wearOwner=worn;
            worn.model().drawPart(worn.branch(),stack,buffers,light,worn.pose(),0,0,worn.scene(),"",-1,0);
            worn.scene().wearPick=null;
            worn.scene().wearOwner=null;
            stack.popPose();
        }
        stack.popPose();
    }
    void close() {
        for (var texture:textures) Minecraft.getInstance().getTextureManager().release(texture);
    }
}
