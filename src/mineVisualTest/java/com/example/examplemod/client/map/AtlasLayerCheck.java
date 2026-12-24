package com.example.examplemod.client.map;

import com.example.examplemod.geology.VeinFootprint;
import com.example.examplemod.network.GeologyWideScanPayload;
import com.example.examplemod.network.GeologyWideScanPayload.Contour;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Set;

/** Snapshot lifecycle and layer history checks independent of a running world. */
final class AtlasLayerCheck {
    private static void require(boolean value,String message) {
        if (!value) throw new AssertionError(message);
    }

    static void run() {
        var layers=new PoliticalLayers();
        for (int i=0;i<4;i++) {
            layers.preset(i);
            require(layers.preset()==i,"Political preset "+i);
        }
        for (int flags=0;flags<2048;flags++) {
            int packed=flags | ((25+25*(flags%4))<<16);
            layers.restore(packed);
            require(layers.mask()==packed,"Lost map preferences "+flags);
        }
        layers.preset(1);
        require(layers.diplomacy && !layers.front && layers.occupation,"Diplomacy keeps occupation visible");
        layers.preset(3);
        require(layers.borders && !layers.fill,"Border-only view");

        var overworld=ResourceLocation.withDefaultNamespace("overworld");
        var nether=ResourceLocation.withDefaultNamespace("the_nether");
        var ore=ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","iron");
        var ellipse=new Contour(-30,60,8,2,(float)(Math.PI/2),ore);
        require(GeologyWideScanOverlay.contains(ellipse,-30,65)
                && !GeologyWideScanOverlay.contains(ellipse,-25,60),"Rotated scan hit test");
        long[] bits=new long[VeinFootprint.WORD_COUNT];
        bits[0]=1;
        var sample=new Contour(0,0,20,20,0,ore,new VeinFootprint(-16,0,bits));
        require(GeologyWideScanOverlay.contains(sample,-8,8)
                && !GeologyWideScanOverlay.contains(sample,8,8),"Use server samples over a fallback ellipse");

        var origin=new BlockPos(-16,64,0);
        GeologyWideScanOverlay.accept(new GeologyWideScanPayload(overworld,origin,2,false,List.of(sample,ellipse)));
        require(GeologyWideScanOverlay.deposits(overworld).size()==2
                && GeologyWideScanOverlay.resources(overworld).equals(List.of(ore)),"Single resource with two deposits");
        require(GeologyWideScanOverlay.deposits(nether).isEmpty()
                && GeologyWideScanOverlay.origin(nether)==null,"No cross-dimension data");
        var hidden=GeologyWideScanOverlay.status(overworld,Set.of(ore));
        GeologyWideScanOverlay.accept(new GeologyWideScanPayload(overworld,origin,0,false,List.of()));
        require(GeologyWideScanOverlay.resources(overworld).isEmpty()
                && origin.equals(GeologyWideScanOverlay.origin(overworld))
                && !hidden.equals(GeologyWideScanOverlay.status(overworld,Set.of(ore))),"Empty scan replaces hidden deposits");
        GeologyWideScanOverlay.onLogout(null);
        require(GeologyWideScanOverlay.origin(overworld)==null && GeologyWideScanOverlay.deposits(overworld).isEmpty(),
                "Forget positions at logout");
    }

    public static void main(String[] args) {
        run();
        System.out.println("PASS: political layer masks, scan visibility, hit testing and logout");
    }
}
