package com.example.examplemod.personnel;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Compile an explicit NPC visual program on the server. Never distribute Lua to players. */
final class StaffVisualProgram {
    static void compile(Path program,StaffPack pack) throws IOException {
        if (!Files.isRegularFile(program,LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.size(program)>131072) throw new IOException("personnel.lua exceeds 128 KiB");
        Path temp=Files.createTempDirectory("ccec-personnel-");
        Path compiler=temp.resolve("compiler.jar"), output=temp.resolve("settings");
        Process child=null;
        try(var in=StaffVisualProgram.class.getResourceAsStream("/personnel-runtime/compiler.bin")){
            if(in==null) throw new IOException("Missing personnel Lua compiler");
            Files.copy(in,compiler);
            String exe=System.getProperty("os.name").startsWith("Windows")?"java.exe":"java";
            var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",exe).toString(),
                    "-Xmx48m","-Xss512k","-XX:-UsePerfData","-jar",compiler.toString());
            builder.directory(temp.toFile());builder.redirectInput(program.toFile());builder.redirectOutput(output.toFile());
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().remove("JAVA_TOOL_OPTIONS");builder.environment().remove("JDK_JAVA_OPTIONS");builder.environment().remove("_JAVA_OPTIONS");
            child=builder.start();
            if(!child.waitFor(5,TimeUnit.SECONDS))throw new IOException("personnel.lua exceeded five seconds");
            if(child.exitValue()!=0 || Files.size(output)>524288)throw new IOException("Invalid visual program: "+program);
            var clips=new LinkedHashMap<String,JsonObject>();
            for(String line:Files.readAllLines(output,StandardCharsets.UTF_8)){
                String[] f=line.split("\t",-1);
                for(int i=1;i<f.length;i++) f[i]=new String(Base64.getUrlDecoder().decode(f[i]),StandardCharsets.UTF_8);
                if(f[0].equals("option") && f.length==6)option(pack,f);
                else if(f[0].equals("key") && f.length==10)keyframe(pack,clips,f);
                else throw new IOException("Invalid compiler result");
            }
            clips.values().forEach(pack.animations::add);
        } catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Interrupted Lua import",e);}
        finally {
            if(child!=null && child.isAlive()) child.destroyForcibly().onExit().join();
            Files.deleteIfExists(output); Files.deleteIfExists(compiler); Files.deleteIfExists(temp);
        }
    }
    private static void option(StaffPack pack,String[] f) throws IOException {
        String group=f[1], label=f[2], kind=f[3], target=f[4], value=f[5];
        if(group.startsWith("$") || group.isBlank() || label.isBlank())throw new IOException("Invalid option name");
        if(kind.equals("animation")) value=pack.clipIds.getOrDefault(value,value);
        else {
            target=pack.paths.get(target);
            if(target==null)throw new IOException("Unknown model part: "+f[4]);
            if(kind.equals("texture")){
                Integer id=pack.textureIds.get(value);if(id==null)throw new IOException("Unknown texture: "+value);value=id.toString();
            }else if(!kind.equals("visible") || !Set.of("true","false").contains(value))throw new IOException("Invalid visual property");
        }
        if(!pack.controls.has(group))pack.controls.add(group,new JsonObject());
        pack.controls.getAsJsonObject(group).add(label,StaffPack.effect(kind,target,value));
    }
    private static void keyframe(StaffPack pack,Map<String,JsonObject> clips,String[] f) throws IOException {
        String bone=pack.paths.get(f[4]);
        if(bone==null || !Set.of("rotation","position","scale").contains(f[5]) || !Set.of("once","hold","loop").contains(f[3]))throw new IOException("Invalid animation track");
        float length=finite(f[2]),time=finite(f[6]);
        if(time<0 || length<time || length>3600)throw new IOException("Invalid keyframe time");
        var clip=clips.computeIfAbsent(f[1],k->{var c=new JsonObject();c.addProperty("name",k);c.addProperty("length",length);c.addProperty("loop",f[3]);c.add("animators",new JsonObject());return c;});
        var tracks=clip.getAsJsonObject("animators");
        if(!tracks.has(bone)){var t=new JsonObject();t.add("keyframes",new JsonArray());tracks.add(bone,t);}
        var frame=new JsonObject();frame.addProperty("channel",f[5]);frame.addProperty("time",time);
        var v=new JsonObject();v.addProperty("x",finite(f[7]));v.addProperty("y",finite(f[8]));v.addProperty("z",finite(f[9]));
        var points=new JsonArray();points.add(v);frame.add("data_points",points);tracks.getAsJsonObject(bone).getAsJsonArray("keyframes").add(frame);
    }
    private static float finite(String s)throws IOException{float v=Float.parseFloat(s);if(!Float.isFinite(v))throw new IOException("Expected finite number");return v;}
}
