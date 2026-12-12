package com.example.examplemod.personnel;

import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.Arrays;
import java.util.stream.Collectors;

/** Local translation in eighths of a Blockbench pixel, Euler degrees and uniform scale in percent. */
final class StaffWearFit {
    private final int[] values={0,0,0,0,0,0,100};
    static String key(String wearKey,String slot){return "$fit:"+wearKey.substring(StaffAttachment.PREFIX.length())+":"+slot;}
    static int min(int axis){return axis<3?-512:axis<6?-180:10;}
    static int max(int axis){return axis<3?512:axis<6?180:400;}
    int get(int axis){return values[axis];}
    void set(int axis,int value){values[axis]=Math.clamp(value,min(axis),max(axis));}
    static StaffWearFit read(CompoundTag style,String key){
        var fit=new StaffWearFit();
        if(!style.contains(key))return fit;
        var fields=style.getString(key).split(",",-1);
        if(fields.length!=7)return fit;
        try{for(int i=0;i<7;i++)fit.set(i,Integer.parseInt(fields[i]));}
        catch(NumberFormatException ignored){return new StaffWearFit();}
        return fit;
    }
    void store(CompoundTag style,String key){
        if(Arrays.equals(values,new int[]{0,0,0,0,0,0,100}))style.remove(key);
        else style.putString(key,Arrays.stream(values).mapToObj(Integer::toString).collect(Collectors.joining(",")));
    }
    Matrix4f transform(Vector3f pivot,Vector3f delta){
        float rad=(float)Math.PI/180;
        return new Matrix4f().translation(pivot.x+values[0]/8f,pivot.y+values[1]/8f,pivot.z+values[2]/8f)
                .rotateZYX(values[5]*rad,values[4]*rad,values[3]*rad).scale(values[6]/100f)
                .translate(delta.x-pivot.x,delta.y-pivot.y,delta.z-pivot.z);
    }
}
