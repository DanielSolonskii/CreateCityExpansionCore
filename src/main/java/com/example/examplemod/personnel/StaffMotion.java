package com.example.examplemod.personnel;

import com.google.gson.*;
import org.joml.Vector3f;
import java.util.*;

final class StaffMotion {
    record Handles(Vector3f leftTime,Vector3f leftValue,Vector3f rightTime,Vector3f rightValue) {}
    record Key(float time,Vector3f value,String interpolation,Handles handles) {
        Key(float time,Vector3f value,String interpolation){this(time,value,interpolation,null);}
    }
    record Track(String bone,String channel,List<Key> keys) {}
    record Clip(float length,String loop,List<Track> tracks) {}
    record Transform(Vector3f position,Vector3f rotation,Vector3f scale) {
        Transform() { this(new Vector3f(),new Vector3f(),new Vector3f(1)); }
    }
    static Map<String,Clip> read(JsonObject json) {
        Map<String,Clip> clips=new LinkedHashMap<>();
        for (var raw:StaffPack.array(json,"animations")) {
            var anim=raw.getAsJsonObject(); var tracks=new ArrayList<Track>();
            if (!anim.has("animators")) continue;
            for (var animator:anim.getAsJsonObject("animators").entrySet()) {
                Map<String,List<Key>> channels=new LinkedHashMap<>();
                for (var frame:StaffPack.array(animator.getValue().getAsJsonObject(),"keyframes")) {
                    var f=frame.getAsJsonObject();
                    String ch=StaffModel.string(f,"channel","");
                    if (!Set.of("rotation","position","scale").contains(ch)) continue;
                    var points=StaffPack.array(f,"data_points"); if (points.isEmpty()) continue;
                    var v=points.get(0).getAsJsonObject(); float fallback=ch.equals("scale")?1:0;
                    var value=new Vector3f(axis(v,"x",fallback),axis(v,"y",fallback),axis(v,"z",fallback));
                    String interpolation=StaffModel.string(f,"interpolation","linear");
                    Handles handles=interpolation.equals("bezier")?new Handles(
                            StaffModel.vec(f.get("bezier_left_time")),StaffModel.vec(f.get("bezier_left_value")),
                            StaffModel.vec(f.get("bezier_right_time")),StaffModel.vec(f.get("bezier_right_value"))):null;
                    channels.computeIfAbsent(ch,k->new ArrayList<>()).add(new Key(StaffModel.number(f,"time",0),value,interpolation,handles));
                }
                channels.forEach((ch,keys)->{keys.sort(Comparator.comparingDouble(Key::time)); tracks.add(new Track(animator.getKey(),ch,keys));});
            }
            clips.put(StaffModel.string(anim,"name",""),new Clip(StaffModel.number(anim,"length",0),StaffModel.string(anim,"loop","once"),tracks));
        }
        return clips;
    }
    private static float axis(JsonObject o,String key,float fallback) {
        try { float v=StaffModel.number(o,key,fallback); return Float.isFinite(v)?v:fallback; }
        catch (NumberFormatException ex) { return fallback; }
    }
    static final int NORMAL_SPEED=4, MAX_SPEED=16; // Quarter-speed increments
    static int speedSteps(net.minecraft.nbt.CompoundTag style) {
        String value=style.getString("$speed");
        if(value.isEmpty())return NORMAL_SPEED;
        try {return Math.clamp(Integer.parseInt(value),1,MAX_SPEED);}
        catch(NumberFormatException ignored){return NORMAL_SPEED;}
    }
    static int pauseSeconds(net.minecraft.nbt.CompoundTag style) {
        String value=style.getString("$pause");
        if(value.isEmpty())return 1;
        try {return Math.clamp(Integer.parseInt(value),1,3600);}
        catch(NumberFormatException ignored) {return 1;}
    }
    static void sample(Clip clip,float elapsed,net.minecraft.nbt.CompoundTag style,Map<String,Transform> out) {
        if (clip==null) return;
        float t=0;
        if(clip.length>0) {
            String mode=style.getString("$playback");
            if(!Set.of("once","loop","interval").contains(mode))mode=clip.loop;
            float speed=(float)speedSteps(style)/NORMAL_SPEED;
            float clipTime=elapsed*speed;
            t=switch(mode) {
                case "loop" -> clipTime%clip.length;
                case "interval" -> (elapsed%(clip.length/speed+pauseSeconds(style)))*speed;
                case "hold" -> Math.min(clipTime,clip.length);
                default -> clipTime;
            };
            if(t>clip.length)return;
        }
        for (Track track:clip.tracks) {
            var keys=track.keys; int i=0;
            while (i+1<keys.size() && keys.get(i+1).time<=t) i++;
            var a=keys.get(i); var b=keys.get(Math.min(i+1,keys.size()-1)); var val=new Vector3f(a.value);
            if (b.time>a.time && !a.interpolation.equals("step")) {
                float u=Math.clamp((t-a.time)/(b.time-a.time),0f,1f);
                if(a.handles!=null || b.handles!=null){
                    for(int axis=0;axis<3;axis++)val.setComponent(axis,bezier(a,b,axis,u));
                } else if (a.interpolation.equals("catmullrom") || b.interpolation.equals("catmullrom")) {
                    var p=keys.get(Math.max(0,i-1)).value; var q=keys.get(Math.min(i+2,keys.size()-1)).value;
                    for (int axis=0;axis<3;axis++) {
                        float x=a.value.get(axis),y=b.value.get(axis),w=p.get(axis),z=q.get(axis);
                        val.setComponent(axis,.5f*(2*x+(y-w)*u+(2*w-5*x+4*y-z)*u*u+(3*x-w-3*y+z)*u*u*u));
                    }
                } else val.lerp(b.value,u);
            }
            var transform=out.computeIfAbsent(track.bone,k->new Transform());
            switch(track.channel) {
                case "rotation" -> transform.rotation.add(val);
                case "position" -> transform.position.add(val);
                case "scale" -> transform.scale.mul(val);
            }
        }
    }
    private static float bezier(Key a,Key b,int axis,float time){
        float start=a.value.get(axis),end=b.value.get(axis);
        if(time<=0)return start;
        if(time>=1)return end;
        float duration=b.time-a.time;
        float x1=a.handles==null?1f/3:Math.clamp(a.handles.rightTime.get(axis)/duration,0f,1f);
        float x2=b.handles==null?2f/3:Math.clamp(1+b.handles.leftTime.get(axis)/duration,0f,1f);
        float y1=a.handles==null?start+(end-start)/3:start+a.handles.rightValue.get(axis);
        float y2=b.handles==null?end-(end-start)/3:end+b.handles.leftValue.get(axis);
        float lo=0,hi=1;
        for(int i=0;i<12;i++){
            float mid=(lo+hi)/2;
            if(cubic(0,x1,x2,1,mid)<time)lo=mid;else hi=mid;
        }
        return cubic(start,y1,y2,end,(lo+hi)/2);
    }
    private static float cubic(float a,float b,float c,float d,float t){
        float s=1-t;return s*s*s*a+3*s*s*t*b+3*s*t*t*c+t*t*t*d;
    }
}
