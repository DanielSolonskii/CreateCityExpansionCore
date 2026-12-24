package com.example.examplemod.city;

import com.example.examplemod.network.WarSignal;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class WarReconCheck {
    private static int assertions;
    private static void test(boolean b,String why){if(!b)throw new AssertionError(why);assertions++;}
    static void run(){
        var point=new CityPlot(Level.NETHER.location(),-2,-2);
        var center=new BlockPos(point.centerX(),70,point.centerZ());
        test(WarIntel.marker(point,center.east(8).north(10)).equals(center),"entry point X/Z hidden");
        var gate=center.east(29);
        test(WarIntel.marker(point,gate).equals(gate),"besieged gate remains reachable");
        for(int i=0;i<9;i++){
            var p=center.offset((i%3-1)*17,0,(i/3-1)*17);
            test(WarRecon.sector(point,p)==i,"negative sector "+i);
        }
        test(WarRecon.sector(point,center.south(53))==16 && WarRecon.sector(point,center.west(110))==-1,"bound field");
        var origin=new Vec3(0,0,0);var east=new Vec3(1,0,0);
        test(WarRecon.visible(origin,east,east.scale(14),false,false,false),"nearby contact");
        test(!WarRecon.visible(origin,east,east.scale(15),false,false,false),"passive limit");
        test(!WarRecon.visible(origin,east,east.scale(-3),false,false,false),"no rear vision");
        test(!WarRecon.visible(origin,east,east.scale(9),false,true,false),"sneak");
        test(WarRecon.visible(origin,east,east.scale(96),true,true,false),"scoped");
        test(!WarRecon.visible(origin,east,east.scale(96),true,false,true),"invisibility");
        test(!WarRecon.visible(origin,east,new Vec3(80,0,10),true,false,false),"off axis");
        test(!WarRecon.visible(origin,east,east.scale(97),true,false,false),"flat range");
        var far=new Vec3(118,-9,0);
        test(WarRecon.visible(origin,far.normalize(),far,true,false,false),"lookout");
        test(!WarRecon.visible(origin,far.normalize(),far.scale(1.2),true,false,false),"lookout limit");
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var report=new WarRecon();var first=Vec3.atCenterOf(center);
        long now=1_800_000_000_000L;
        var seen=new LinkedHashMap<UUID,Vec3>();
        for(int n=1;n<=10;n++){
            seen.put(new UUID(0,n),first);
            report.sample(a,point,seen,now);
            test(report.report(a,now).band()==(n==1?1:n<=3?2:3),"band "+n);
        }
        test(report.report(b,now).empty(),"other side cannot read");
        seen.replaceAll((id,p)->p.add(2,0,0));
        report.sample(a,point,seen,now+=500);
        var result=report.report(a,now);
        test(result.heading()==2 && result.sector()==4 && result.band()==3,"east movement");
        report.sample(a,point,Map.of(),now+500);
        test(report.report(a,now+7999).age()==7 && report.report(a,now+8000).age()==8,"freshness");
        test(report.report(a,now+34000).equals(result.older(34)) && result.older(35).empty()
                && report.report(a,now+35000).empty(),"expiry and client clock");
        report.sample(a,point,seen,now+=36_000);
        test(report.report(a,now).heading()==-1,"no movement forecast across gaps");
        report.clear();
        test(report.report(a,now).empty(),"no carry across fronts");
        var signal=new WarSignal(UUID.randomUUID(),WarView.Phase.ATTACK,true,"A","B",point,center,"",5,1,69,
                0,"fight",0,0,"",new WarIntel(2,3,7,5,11,8,7,33));
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            var clash=new WarSignal(signal.war(),WarView.Phase.ATTACK,true,"A","B",point,center,"",1,1,167,
                    12,"combat",-1,0,"",WarIntel.NONE,new WarStatus("last",0,true,0,12,true,0,148,false,false));
            WarSignal.CODEC.encode(buf,clash);
            test(clash.equals(WarSignal.CODEC.decode(buf)) && !buf.isReadable() && clash.disputed() && !clash.urgent()
                    && !clash.running() && clash.status().counted(),"held time, ultimatum and last combatant survive dispute");
            var release=new WarSignal(signal.war(),WarView.Phase.ATTACK,true,"A","B",point,center,"",1,0,167,
                    0,"last",-1,0,"",WarIntel.NONE);
            test(release.samePoint(clash) && release.urgent() && release.running(),"last seconds restart only with capture");
            for(String stop:java.util.List.of("link","return")){
                var pause=new WarSignal(signal.war(),WarView.Phase.ATTACK,true,"A","B",point,center,"",1,0,167,
                        17,stop,-1,0,"",WarIntel.NONE);
                test(!pause.running() && !pause.urgent(),stop+" freezes warning");
            }
            var home=new WarDominance.Side(a,36,point,java.util.Set.of(point),0,0,0,false);
            var capital=point.offset(1,0);
            var town=point.offset(2,0);
            var away=new WarDominance.Side(b,36,capital,java.util.Set.of(capital,town),6,28,2,true);
            var power=new WarDominance(home,away,a,17);
            var stays=WarTactics.after(power,new WarView.Cell(point.offset(3,0),b,a,WarView.Kind.CITY,true),b);
            var stops=WarTactics.after(power,new WarView.Cell(town,b,a,WarView.Kind.CITY,true),b);
            test(stays.lead(a)==22 && stays.blockade(a) && stays.qualifies(a) && !stops.qualifies(a)
                    && stops.lead(a)==22 && power.lead(a)==28 && power.second().lost()==6,"preview both routes, never mutate");
            test(WarTactics.after(power,new WarView.Cell(town,b,a,WarView.Kind.CITY,false),b)==null &&
                    WarTactics.after(power,new WarView.Cell(town,b,a,WarView.Kind.CITY,true),UUID.randomUUID())==null,
                    "no inaccessible objective preview");
            var award=new com.example.examplemod.network.CampaignNetwork.Bulletin(signal.war(),WarEpilogue.Tone.VICTORY,
                    "A","B",2,false,WarChronicle.Medal.SUPPLY.bit|WarChronicle.Medal.ENGINEER.bit);
            com.example.examplemod.network.CampaignNetwork.Bulletin.CODEC.encode(buf,award);
            test(award.equals(com.example.examplemod.network.CampaignNetwork.Bulletin.CODEC.decode(buf))
                    && !buf.isReadable(),"recipient distinctions round trip");
            WarSignal.CODEC.encode(buf,signal);
            test(signal.equals(WarSignal.CODEC.decode(buf))&&!buf.isReadable(),"anonymous observation wire");
            signal.intel().write(buf);
            test(buf.readableBytes()==8,"compact field data");
            var faded=signal.intel().older(4);
            test(faded.wall()==-1 && faded.cannon()==11 && faded.age()==9,"independent clocks");
        }finally{buf.release();}
        System.out.println("PASS: "+assertions+" reconnaissance, movement, angles, expiry and wire checks");
    }

    private static class Soldier extends ServerPlayer {
        Soldier(ServerLevel w,String name){
            super(w.getServer(),w,new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());
        }
        void focus(){
            setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SPYGLASS));
            startUsingItem(InteractionHand.MAIN_HAND);
            useItemRemaining-=22;
        }
    }
    static void server(GameTestHelper h){
        var world=h.getLevel();
        var site=CityPlot.at(world.dimension().location(),h.absolutePos(BlockPos.ZERO));
        var origin=new BlockPos(site.centerX(),world.getMaxBuildHeight()-21,site.centerZ());
        var eye=new Soldier(world,"Spotter");
        var foe=new Soldier(world,"Target");
        eye.setPos(Vec3.atBottomCenterOf(origin));eye.setYRot(-90);eye.setXRot(0);
        foe.setPos(eye.position().add(21,0,0));
        long now=1_800_000_000_000L;
        var recon=new WarRecon();var a=UUID.randomUUID();
        recon.observe(a,site,List.of(eye),List.of(foe),now);
        h.assertTrue(recon.report(a,now).empty(),"distant enemy requires spyglass");
        eye.focus();
        h.assertTrue(eye.isScoping() && eye.getTicksUsingItem()>=20,"server spyglass active");
        var barrier=origin.east(9).above();
        h.assertTrue(world.isEmptyBlock(barrier),"recon fixture starts empty");
        try {
            world.setBlock(barrier,Blocks.STONE.defaultBlockState(),18);
            recon.observe(a,site,List.of(eye),List.of(foe),now);
            h.assertTrue(recon.report(a,now).empty(),"spyglass cannot see through stone");
            world.setBlock(barrier,Blocks.COBBLESTONE_WALL.defaultBlockState(),18);
            recon.observe(a,site,List.of(eye),List.of(foe),now);
            h.assertTrue(recon.report(a,now).empty(),"permanent town wall is not a military marker");
            recon.built(barrier,a);
            recon.observe(a,site,List.of(eye),List.of(foe),now);
            h.assertTrue(recon.report(a,now).empty(),"friendly fortification is not an enemy marker");
            recon.built(barrier,UUID.randomUUID());
            recon.observe(a,site,List.of(eye),List.of(foe),now);
            h.assertTrue(recon.report(a,now).wall()==5 && !recon.report(a,now).seen(),"wall only, no hidden fighter");
            world.setBlock(barrier,Blocks.AIR.defaultBlockState(),18);
            recon.observe(a,site,List.of(eye,eye),List.of(foe),now);
            h.assertTrue(recon.report(a,now).band()==1 && recon.report(a,now).sector()==5,"union of sight lines");
            foe.setInvisible(true);
            recon.observe(a,site,List.of(eye),List.of(foe),now+11_000);
            h.assertTrue(recon.report(a,now+11_000).age()==11,"invisible player cannot refresh intel");
            if(net.neoforged.fml.ModList.get().isLoaded("createbigcannons")){
                var mount=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("createbigcannons","fixed_cannon_mount"))
                        .orElseThrow();
                world.setBlock(barrier,mount.defaultBlockState(),18);
                recon.observe(a,site,List.of(eye),List.of(),now+32_000);
                var gun=recon.report(a,now+36_000);
                h.assertTrue(gun.cannon()==5 && gun.cannonAge()==4 && gun.wall()<0 && !gun.seen(),
                        "spyglass sights actual CBC mount, independent from old fighter and wall");
                h.assertTrue(recon.report(a,now+67_000).empty(),"gun report expiration");
                System.out.println("PASS: reconnaissance of Create Big Cannons fixed mount");
            }
        } finally {world.setBlock(barrier,Blocks.AIR.defaultBlockState(),18);}
        System.out.println("PASS: reconnaissance with ServerPlayer, spyglass, sight obstruction, wall and concealment");
    }
}
