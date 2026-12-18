package com.example.examplemod.projectboard;

import java.util.Locale;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

public enum BoardFacility {
    NONE(Items.BRICKS,0),
    STATION(Items.RAIL,64),
    WORKSHOP(Items.IRON_INGOT,64),
    LIGHTHOUSE(Items.GLOWSTONE,32),
    MAINLINE(new Step(Items.STONE_BRICKS,256),new Step(Items.RAIL,512),new Step(Items.POWERED_RAIL,128)),
    INDUSTRIAL_PARK(new Step(Items.IRON_INGOT,256),new Step(Items.COPPER_BLOCK,128),new Step(Items.PISTON,64)),
    OBSERVATORY(new Step(Items.GLASS,256),new Step(Items.AMETHYST_SHARD,128),new Step(Items.GLOWSTONE,64));

    public record Step(Item item,int amount){}
    private final java.util.List<Step> steps;
    public boolean large(){return !steps.isEmpty();}
    public int count(){return steps.size();}
    public Step step(int index){return steps.get(index);}

    BoardFacility(Step... goals){
        steps=java.util.List.of(goals);
        material=goals[0].item();
        amount=goals[0].amount();
    }

    public final Item material;
    public final int amount;

    BoardFacility(Item material,int amount){
        steps=java.util.List.of();
        this.material=material;
        this.amount=amount;
    }

    public String label(){return "board.ccec.facility."+name().toLowerCase(Locale.ROOT);}
    public String effectKey(){return label()+".benefit";}
    public static BoardFacility read(String name){
        for(var type:values())if(type.name().equals(name))return type;
        return NONE;
    }

}
