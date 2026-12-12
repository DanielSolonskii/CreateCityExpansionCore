package com.example.examplemod.personnel;

import java.io.IOException;
import java.nio.file.Files;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelPhysicsTest {
    @GameTest(template="auger_empty")
    public static void customPhysicsChain(GameTestHelper helper) throws IOException {
        var pack=new StaffPack();
        pack.paths.put("models.worker.Ribbon","ribbon");
        pack.paths.put("models.worker.Ribbon.Hem","hem");
        pack.paths.put("models.worker.Body","body");
        var file=Files.createTempFile("personnel-physics-", ".json");
        try {
            Files.writeString(file,"""
                    {"chains":[{"bones":["models.worker.Ribbon","models.worker.Ribbon.Hem"],
                     "driver":"models.worker.Body","gravity":0,"maxAngle":30}]}
                    """);
            StaffChainDefinition.override(file,pack);
            var chain=pack.merged.getAsJsonArray("personnel_physics").get(0).getAsJsonObject();
            helper.assertTrue(chain.getAsJsonArray("bones").toString().equals("[\"ribbon\",\"hem\"]"),"Resolve nested custom bone paths");
            helper.assertTrue(chain.get("driver").getAsString().equals("body"),"Resolve separate driving bone");
            Files.writeString(file,"""
                    {"chains":[{"bones":["models.worker.Ribbon","models.worker.Body"]}]}
                    """);
            boolean rejected=false;
            try { StaffChainDefinition.override(file,pack); }
            catch(IOException expected){ rejected=true; }
            helper.assertTrue(rejected,"Reject disconnected siblings");
            Files.writeString(file,"{\"chains\":[]}");
            StaffChainDefinition.override(file,pack);
            helper.assertTrue(pack.merged.getAsJsonArray("personnel_physics").isEmpty(),"Empty descriptor disables physics");
        } finally {
            Files.deleteIfExists(file);
        }
        helper.succeed();
    }
}
