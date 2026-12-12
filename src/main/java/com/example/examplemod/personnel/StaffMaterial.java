package com.example.examplemod.personnel;

import java.util.Locale;
import net.minecraft.nbt.CompoundTag;

record StaffMaterial(int top,int bottom,int alpha,boolean glow) {
    static final StaffMaterial PLAIN=new StaffMaterial(0xffffff,0xffffff,255,false);

    StaffMaterial resolve(CompoundTag style,String key){
        String raw=style.getString(key);
        if(raw.length()!=15)return this;
        try{
            return new StaffMaterial(Integer.parseUnsignedInt(raw.substring(0,6),16),
                    Integer.parseUnsignedInt(raw.substring(6,12),16),Integer.parseUnsignedInt(raw.substring(12,14),16),raw.charAt(14)=='1');
        }catch(NumberFormatException ignored){return this;}
    }
    void store(CompoundTag style,String key){
        style.putString(key,String.format(Locale.ROOT,"%06x%06x%02x%d",top,bottom,alpha,glow?1:0));
    }
    int color(float v){
        if(top==bottom)return alpha<<24|top;
        float f=Math.clamp(v,0,1);
        return alpha<<24|channel(16,f)<<16|channel(8,f)<<8|channel(0,f);
    }
    private int channel(int shift,float f){
        int a=(top>>shift)&255,b=(bottom>>shift)&255;
        return Math.round(a+(b-a)*f);
    }
}
