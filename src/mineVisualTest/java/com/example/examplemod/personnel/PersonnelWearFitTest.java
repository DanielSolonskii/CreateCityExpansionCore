package com.example.examplemod.personnel;

import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.*;
import org.joml.Vector3f;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelWearFitTest {
    @GameTest(template="auger_empty")
    public static void fittingUsesLocalAnchor(GameTestHelper helper){
        String key=StaffWearFit.key(StaffAttachment.key("attached_test"),"head");
        var style=new CompoundTag();
        var fit=StaffWearFit.read(style,key);
        fit.set(0,4);fit.set(5,90);fit.set(6,200);fit.store(style,key);
        var pivot=new Vector3f(4,23,2);
        var delta=new Vector3f(4,-1,2);
        var matrix=StaffWearFit.read(style.copy(),key).transform(pivot,delta);
        var result=matrix.transformPosition(new Vector3f(1,24,0));
        helper.assertTrue(result.distance(new Vector3f(4.5f,25,2))<.0001f,"Scale and rotate around socket, then translate locally");
        var other=StaffWearFit.read(style,StaffWearFit.key(StaffAttachment.key("attached_test"),"body"));
        helper.assertTrue(other.get(0)==0 && other.get(6)==100,"Separate socket keeps authored fit");
        style.putString(key,"0,0,0,0,0,0,-3");
        helper.assertTrue(StaffWearFit.read(style,key).get(6)==10,"Nonpositive scale clamped");
        style.putString(key,"2,3,4,invalid,0,0,100");
        StaffWearFit.read(style,key).store(style,key);
        helper.assertTrue(!style.contains(key),"Malformed fit falls back to authored placement");
        helper.succeed();
    }
}
