package com.example.examplemod.personnel;

import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelAttachmentTest {
    @GameTest(template="auger_empty")
    public static void attachmentCatalog(GameTestHelper helper)throws Exception{
        var server=helper.getLevel().getServer();
        Path folder=Files.createTempDirectory(StaffCatalog.root(server).resolve("Инженер"),"attached_test");
        String name="Инженер/"+folder.getFileName();
        Path rig=folder.resolve("rig.bbmodel"),prop=folder.resolve("ornament.bbmodel"),metadata=folder.resolve("avatar.json");
        try{
            Files.writeString(rig,"""
                    {"elements":[],"outliner":[{"name":"Joint","uuid":"joint","origin":[2,27,-1],"children":[]}]}
                    """);
            Files.writeString(prop,"""
                    {"elements":[],"outliner":[{"name":"Ribbon","uuid":"branch","children":[]}]}
                    """);
            Files.writeString(metadata,"""
                    {"customizations":{"models.ornament.Ribbon":{"moveTo":"models.rig.Joint"},"models.rig.Joint":{"parentType":"Head"}}}
                    """);
            StaffCatalog.reload(server);
            var hash=StaffCatalog.manifest.getAsJsonObject("attachments").get(name).getAsString();
            var blob=StaffCatalog.blobs.get(hash);
            helper.assertTrue(StaffCatalog.digest(blob).equals(hash),"Synchronized accessory content hash");
            var bindings=JsonParser.parseString(new String(blob,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("personnel_attachments");
            var branch=bindings.get(0).getAsJsonObject();
            helper.assertTrue(bindings.size()==1 && branch.get("slot").getAsString().equals("head") &&
                    branch.get("part").getAsString().equals(StaffPack.id("ornament","branch")) &&
                    branch.get("origin").toString().equals("[2,27,-1]"),"Only the mounted ribbon uses the authored head pivot");
            helper.assertTrue(!StaffCatalog.allowed("Инженер",name) && !StaffAttachment.available("Ботаник",name),"Separate profession and accessory choices");
        }finally{
            Files.deleteIfExists(metadata);Files.deleteIfExists(prop);Files.deleteIfExists(rig);Files.deleteIfExists(folder);
            StaffCatalog.reload(server);
        }
        helper.assertTrue(!StaffCatalog.manifest.getAsJsonObject("attachments").has(name),"Removed accessory dropped on reload");
        helper.succeed();
    }
}
