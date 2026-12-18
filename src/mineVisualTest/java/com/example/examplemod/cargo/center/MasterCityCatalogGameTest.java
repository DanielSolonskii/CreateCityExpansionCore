package com.example.examplemod.cargo.center;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class MasterCityCatalogGameTest {
    @GameTest(template = "auger_empty")
    public static void catalog(GameTestHelper test) {
        var server = test.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "mastercatalog report");
        test.assertTrue(Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve("master-catalog.json")),
                "catalogue report missing");
        MasterCityCatalogCheck.verify(server);
        test.succeed();
    }
}
