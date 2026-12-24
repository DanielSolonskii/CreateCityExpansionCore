package com.example.examplemod.city;

import com.example.examplemod.city.WarSettlement.Terms;
import com.example.examplemod.city.WarSettlement.View;
import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Kind;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Geometry independent of clients and chunk availability. */
final class WarSettlementCheck {
    private static final UUID A=UUID.randomUUID(), B=UUID.randomUUID();
    private static int checks;
    private static void expect(Object expected,Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Treaty expected "+expected+" got "+actual);
        checks++;
    }

    private static CityPlot p(int x,int z) { return new CityPlot(Level.OVERWORLD.location(),x,z); }
    private static Cell enemy(int x,int z) { return new Cell(p(x,z),B,A,Kind.STATE,false); }
    private static String check(List<Cell> map,CityPlot... plots) {
        var view=new View(UUID.randomUUID(),A,B,3,A,5000,null,null,2,2,map,1000,0);
        return view.check(new Terms(B,0,List.of(plots)));
    }

    static void run() {
        int[][] examples={{0,0},{1,0},{2,1},{10,1},{30,1},{50,2},{80,4},{100,5},{300,5}};
        for (var pair:examples) expect(pair[1],WarSettlementRules.limit(pair[0],0,5,1,5));
        expect(0,WarSettlementRules.limit(700,700,5,1,5));
        expect(2,WarSettlementRules.limit(700,698,5,1,5));
        expect(0,WarSettlementRules.limit(20,0,5,1,0));
        expect(1,WarSettlementRules.limit(2,0,100,2,10));
        var home=new Cell(p(0,0),A,A,Kind.CITY,false);
        var map=new ArrayList<>(List.of(home,enemy(1,0),enemy(2,0),enemy(3,0),enemy(8,8)));
        expect("ok",check(map,p(1,0)));
        expect("detached",check(map,p(2,0)));
        expect("ok",check(map,p(2,0),p(1,0)));
        expect("limit",check(map,p(1,0),p(2,0),p(3,0)));
        expect("detached",check(map,p(1,0),p(8,8)));
        expect("private",check(map,p(0,0)));
        expect("invalid",check(map,p(1,0),p(1,0)));
        expect("owner",check(map,p(1,1)));
        map.add(enemy(1,-1));
        expect("split",check(map,p(1,0)));
        expect("ok",check(map,p(1,0),p(1,-1)));
        map.add(enemy(2,-1));
        expect("ok",check(map,p(1,0)));
        var nether=new CityPlot(Level.NETHER.location(),1,0);
        map.add(new Cell(nether,B,A,Kind.STATE,false));
        expect("detached",check(map,nether));
        map.add(new Cell(nether.offset(-1,0),A,A,Kind.ESTATE,false));
        expect("ok",check(map,nether,p(1,0)));
        var sorted=map.stream().sorted(java.util.Comparator.comparing((Cell c)->c.plot().dimension())
                .thenComparing(Cell::plot)).toList();
        var snapshot=new View(UUID.randomUUID(),A,B,44,A,5000,null,null,1,2,sorted,0,0);
        expect(snapshot,WarSettlement.read(WarSettlement.write(snapshot)));
        map.add(new Cell(p(-1,0),B,B,Kind.STATE,true));
        expect("control",check(map,p(-1,0)));
        map.add(new Cell(p(0,-1),B,A,Kind.ESTATE,false));
        expect("private",check(map,p(0,-1)));
        var invalid=new Terms(A,-1,List.of());
        expect(false,WarSettlement.validTerms(invalid,A,B));
        expect(false,WarSettlement.validTerms(new Terms(A,Long.MAX_VALUE,List.of()),A,B));
        expect(false,WarSettlement.validTerms(new Terms(UUID.randomUUID(),0,List.of()),A,B));
        expect("limit",check(List.of(home,enemy(1,0)),p(1,0)));
        var saturated=new ArrayList<>(map);
        for (int i=0;i<StateLand.LIMIT;i++) saturated.add(new Cell(p(i,500),A,A,Kind.STATE,false));
        expect("capacity",check(saturated,p(1,0)));
        var ring=new ArrayList<>(List.of(enemy(0,0),enemy(1,0),enemy(5,5)));
        for (CityPlot gate:List.of(p(-1,0),p(0,-1),p(0,1),p(1,1)))
            ring.add(new Cell(gate,A,A,Kind.STATE,false));
        expect("split",check(ring,p(1,0))); // last open edge of an otherwise surrounded village
        var large=new ArrayList<Cell>();
        for(int z=0;z<35;z++) for(int x=0;x<20;x++) {
            large.add(new Cell(p(-x-1,z),A,A,Kind.STATE,false));
            large.add(enemy(x,z));
        }
        var full=new View(UUID.randomUUID(),A,B,44,A,5000,null,null,5,5,large,0,0).prepare();
        expect(700,full.count(A));
        expect(700,full.count(B));
        for (var c:large) if (c.owner().equals(B))
            expect("capacity",full.check(new Terms(B,0,List.of(c.plot()))));
        large.removeIf(c->c.plot().plotX()==-20);
        var room=new View(UUID.randomUUID(),A,B,44,A,5000,null,null,5,5,large,0,0).prepare();
        for (var c:large) if (c.owner().equals(B))
            expect(c.plot().plotX()==0?"ok":"detached",room.check(new Terms(B,0,List.of(c.plot()))));
        System.out.println("PASS: "+checks+" war settlement quotas, connectivity, dimensions and private land");
    }
}
