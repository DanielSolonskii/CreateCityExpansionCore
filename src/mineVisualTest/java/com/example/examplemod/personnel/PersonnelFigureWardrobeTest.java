package com.example.examplemod.personnel;

import com.google.gson.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelFigureWardrobeTest {
    @GameTest(template="auger_empty")
    public static void importedEquipment(GameTestHelper helper){
        var pack=new StaffPack();
        pack.append("robot",JsonParser.parseString("""
                {"outliner":[{"name":"Wrist","uuid":"w","children":[]}]}
                """).getAsJsonObject());
        pack.append("tool",JsonParser.parseString("""
                {"outliner":[{"name":"Clamp","uuid":"c","origin":[3,5,1],"children":[]}]}
                """).getAsJsonObject());
        StaffFigureHierarchy.importMoves(pack,JsonParser.parseString("""
                {"models.tool.Clamp":{"moveTo":"models.robot.Wrist"},
                 "models.robot.Wrist":{"moveTo":"models.tool.Clamp"}}
                """).getAsJsonObject());
        var wrist=pack.roots.get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsJsonObject();
        var clamp=wrist.getAsJsonArray("children").get(0).getAsJsonObject();
        String clampId=pack.paths.get("models.tool.Clamp");
        helper.assertTrue(clamp.get("uuid").getAsString().equals(clampId),"Move preserves animation target ID");
        helper.assertTrue(clamp.getAsJsonArray("origin").toString().equals("[3,5,1]"),"Authored pivot preserved");
        helper.assertTrue(pack.roots.get(1).getAsJsonObject().getAsJsonArray("children").isEmpty(),"No duplicate rendering");
        var options=pack.controls.getAsJsonObject("tool");
        helper.assertTrue(options.getAsJsonObject("Выкл").getAsJsonArray("effects").get(1).getAsJsonObject().get("target").getAsString().equals(clampId),"File switch still controls moved geometry");
        StaffOutfitImport.read(List.of("""
                Uniforms = {
                    Choices = {"plain", "amber", "blue"},
                    change = function (variant)
                        if variant == "AMBER" then
                            models.robot.Wrist.Clamp:setUVPixels(0, 12)
                        elseif variant == "BLUE" then
                            models.robot.Wrist.Clamp:setVisible(false)
                        end
                    end,
                }
                """),pack);
        var preset=pack.controls.getAsJsonObject("Костюм").getAsJsonObject("amber").getAsJsonArray("effects").get(0).getAsJsonObject();
        helper.assertTrue(preset.get("target").getAsString().equals(clampId) && preset.get("v").getAsInt()==12,"Preset resolves post-move path and UV");
        helper.succeed();
    }
}
