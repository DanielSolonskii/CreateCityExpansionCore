package com.example.examplemod.livestock;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** One species per enclosure. Time advances only while supplied and productive. */
public final class BreedingStock {
    private final int founders, capacity, growthTicks;
    private ResourceLocation species;
    private int population, growth;
    private boolean paused;

    public BreedingStock(int founders,int capacity,int growthTicks) {
        if (founders<1 || capacity<=founders || growthTicks<=0) throw new IllegalArgumentException();
        this.founders=founders;
        this.capacity=capacity;
        this.growthTicks=growthTicks;
    }
    public int size(){ return population; }
    public int capacity(){ return capacity; }
    public ResourceLocation species(){ return species; }
    public boolean ready(){ return population>=founders; }
    public boolean paused(){ return paused; }
    public void toggle(){ paused=!paused; }

    public boolean admit(ResourceLocation type) {
        if (type==null || ready() || species!=null && !species.equals(type)) return false;
        species=type;
        population++;
        return true;
    }
    public void advance(int ticks) {
        if (paused || !ready() || ticks<=0 || population==capacity) return;
        growth=(int)Math.min(growthTicks,(long)growth+ticks);
        population=founders+(int)((long)growth*(capacity-founders)/growthTicks);
    }
    public void clear() {
        species=null;
        population=growth=0;
        paused=false;
    }
    public CompoundTag save() {
        var t=new CompoundTag();
        if(species!=null)t.putString("Species",species.toString());
        t.putInt("Count",population);
        t.putInt("Growth",growth);
        t.putBoolean("Paused",paused);
        return t;
    }
    public void load(CompoundTag t) {
        clear();
        if (t.contains("Species")) species=ResourceLocation.tryParse(t.getString("Species"));
        if (species!=null) population=Math.clamp(t.getInt("Count"),0,capacity);
        if (population==0) species=null;
        if (ready()) growth=Math.clamp(t.getInt("Growth"),0,growthTicks);
        paused=t.getBoolean("Paused");
    }
}
