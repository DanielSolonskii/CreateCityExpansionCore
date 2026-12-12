package com.example.examplemod.personnel;

import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelVisualActionTest {
    @GameTest(template="auger_empty")
    public static void compoundVisualChoice(GameTestHelper helper){
        var pack=new StaffPack();
        pack.paths.put("models.worker.A","first");
        pack.paths.put("models.worker.B","second");
        pack.clipIds.put("animations.worker.wrap","wrap");
        StaffLuaActions.read("""
                PARTS = models.worker
                function change(index)
                    local show = index == 1 or index == 3
                    PARTS.A:setVisible(show)
                    PARTS.B:setVisible(not show)
                    animations.worker.wrap:setPlaying(index == 3)
                end
                actionHelper.multi(page, "Variant", 3, change, {"First","Second","Wrapped"})
                """,pack);
        var choices=pack.controls.getAsJsonObject("Variant");
        helper.assertTrue(choices.size()==3,"Expected every declared variant");
        var wrapped=choices.getAsJsonObject("Wrapped").getAsJsonArray("effects");
        helper.assertTrue(wrapped.size()==3,"One variant controls two groups and a clip");
        helper.assertTrue(wrapped.get(0).getAsJsonObject().get("value").getAsBoolean(),"First group shown");
        helper.assertTrue(!wrapped.get(1).getAsJsonObject().get("value").getAsBoolean(),"Second group hidden");
        helper.assertTrue(wrapped.get(2).getAsJsonObject().get("value").getAsString().equals("wrap"),"Wrap clip");
        helper.assertTrue(!choices.getAsJsonObject("Second").getAsJsonArray("effects").get(0)
                .getAsJsonObject().get("value").getAsBoolean(),"Second variant reverses visibility");
        helper.succeed();
    }
}
