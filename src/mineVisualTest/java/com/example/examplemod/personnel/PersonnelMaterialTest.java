package com.example.examplemod.personnel;

import com.google.gson.JsonObject;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelMaterialTest {
    @GameTest(template="auger_empty")
    public static void importRenamedMaterials(GameTestHelper helper){
        var pack=new StaffPack();
        pack.paths.put("models.art.figure.Coat","coat");
        for(String name:new String[]{"umber","azure"}){
            var texture=new JsonObject();
            texture.addProperty("name",name+".png");
            pack.qualifiedTextures.put("cloth."+name,pack.textures.size());
            pack.textures.add(texture);
        }
        String source=StaffMaterialImport.declarations("""
                local outfits = {
                    Earth = { atlas = 'cloth.umber' },
                    Sea = { atlas = 'cloth.azure' },
                    -- Hidden = { atlas = 'cloth.umber' },
                }
                models.art.figure.Coat:setPrimaryTexture("CUSTOM", textures[item.atlas])
                Dyes = {
                    Hues = {vectors.vec3(1, 0, 0), vectors.vec3(0, 0, 1)},
                }
                Generator.addTextureQueue(textures['azure'], 1, 16, function(bitmap, _, y)
                    local dye = mix(Dyes.Hues[1], Dyes.Hues[2], y)
                    bitmap:fill(0, y, 16, 1, dye)
                end)
                """);
        StaffMaterialImport.skins(source,pack);
        StaffMaterialImport.materials(source,pack);
        var skins=pack.controls.getAsJsonObject("Скин");
        helper.assertTrue(skins.size()==3 && !skins.has("Hidden"),"Import only declared and resolved choices");
        var effect=skins.getAsJsonObject("Sea");
        helper.assertTrue(effect.get("target").getAsString().equals("coat") && effect.get("value").getAsInt()==1,"Texture and target come from the pack");
        var cloth=pack.textures.get(1).getAsJsonObject();
        helper.assertTrue(cloth.get("personnel_top").getAsInt()==0xff0000 && cloth.get("personnel_bottom").getAsInt()==0x0000ff,"Independent material gradient endpoints");
        helper.succeed();
    }
}
