package com.example.examplemod.personnel;

import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelAnimationLibraryTest {
    @GameTest(template="auger_empty")
    public static void sharedMotionCatalog(GameTestHelper helper) throws Exception {
        var server=helper.getLevel().getServer();
        var root=StaffCatalog.root(server);
        Path directory=Files.createTempDirectory(root,"animations_test");
        Path file=directory.resolve("placeholder.bbmodel");
        String name=directory.getFileName().toString();
        try{
            Files.writeString(file,"""
                {"textures":[{"name":"unavailable.png"}],"outliner":[{"uuid":"source","name":"Head"}],
                 "animations":[{"name":"Nod","length":1,"animators":{"source":{"keyframes":[
                 {"channel":"rotation","time":0,"data_points":[{"x":5,"y":0,"z":0}]}]}}}]}
                """);
            StaffCatalog.reload(server);
            String hash=StaffCatalog.manifest.getAsJsonObject("animations").get(name).getAsString();
            var json=JsonParser.parseString(new String(StaffCatalog.blobs.get(hash),StandardCharsets.UTF_8)).getAsJsonObject();
            helper.assertTrue(!json.has("textures") && !json.has("outliner"),"Placeholder assets omitted");
            helper.assertTrue(json.getAsJsonArray("animations").get(0).getAsJsonObject().getAsJsonObject("animators").has("Head"),"Portable named track");
            for(String job:StaffCatalog.JOBS)helper.assertTrue(!StaffCatalog.allowed(job,name+"/placeholder.bbmodel"),"Placeholder hidden");
        }finally{
            Files.deleteIfExists(file);Files.deleteIfExists(directory);StaffCatalog.reload(server);
        }
        helper.assertTrue(!StaffCatalog.manifest.getAsJsonObject("animations").has(name),"Removed package");
        helper.succeed();
    }
}
