package com.example.examplemod.city;

import net.minecraft.nbt.CompoundTag;
import java.util.UUID;
import static com.example.examplemod.city.ReputationScore.*;
import static com.example.examplemod.city.ReputationScore.Axis.*;

public final class ReputationCheck {
    private static void equal(double actual,double expected) {
        if (!(Math.abs(actual-expected)<1e-7)) throw new AssertionError(actual+" != "+expected);
    }
    public static void main(String[] args) throws Exception {
        var rates=new Schedule(1,3,7,10,20,30,40);
        var s=new ReputationScore(0);
        equal(s.total(),1000);
        s.charge(PRODUCTION,100,false);
        s.charge(AGGRESSION,100,true);
        s.charge(DIPLOMACY,200,true);
        equal(s.total(),600);
        s.advance(DAY/2,rates,1);
        equal(s.total(),605);
        equal(s.loss(DIPLOMACY),197.5);
        var offline=ReputationScore.load(s.save());
        for (long step=1;step<=8*24;step++) s.advance(step*DAY/24,rates,1);
        offline.advance(8*DAY,rates,1);
        equal(s.total(),810);
        equal(offline.total(),s.total());
        s.charge(PRODUCTION,10,false);
        s.advance(9*DAY,rates,1);
        equal(s.total(),840);
        s.charge(AGGRESSION,25,true);
        s.advance(10*DAY,rates,1.25);
        equal(s.total(),827.5);
        s.paused=true;
        s.log("test");
        s=ReputationScore.load(s.save());
        if (!s.paused || !"test".equals(s.history.peek())) throw new AssertionError("saved state");
        s.advance(20*DAY,rates,1);
        equal(s.total(),827.5);
        s.paused=false;
        s.advance(21*DAY,rates,1);
        equal(s.total(),837.5);
        s.advance(20*DAY,rates,1);
        equal(s.total(),837.5);
        s.advance(100*DAY,rates,1);
        equal(s.total(),1000);
        s.charge(PRODUCTION,2500,false);
        equal(s.total(),0);
        equal(s.loss(PRODUCTION),1000);
        var data=new ReputationData();
        var pair=new ReputationData.Pair(UUID.randomUUID(),UUID.randomUUID());
        data.kills.put(pair,1234L);
        var copy=ReputationData.load(data.save(new CompoundTag(),null),null);
        equal(copy.kills.get(pair),1234);
        equal(copy.stock.save().getInt("Version"),0);
        var migration=new CompoundTag();
        migration.putInt("Version",1);
        var member=new CompoundTag();
        member.putUUID("Player",pair.attacker());
        member.putUUID("City",pair.target());
        member.putDouble("Credit",20);
        member.putDouble("Factor",.5);
        var waiting=new net.minecraft.nbt.ListTag();
        waiting.add(member);
        migration.put("Pending",waiting);
        copy.stock.load(migration);
        var stockCopy=ReputationData.load(copy.save(new CompoundTag(),null),null).stock.save();
        equal(stockCopy.getInt("Version"),1);
        if (!waiting.equals(stockCopy.get("Pending"))) throw new AssertionError("Lost pending stock");
        var existing=new ReputationScore(0);
        existing.charge(PRODUCTION,30,false);
        existing.charge(AGGRESSION,5,true);
        ReputationData.stockCharge(existing,4,20);
        equal(existing.loss(PRODUCTION),50);
        equal(existing.loss(AGGRESSION),5);
        equal(existing.loss(DIPLOMACY),0);
        equal(ReputationRules.POWER.getDefault(),.5);
        var spec=ReputationRules.SPEC;
        var config=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        spec.correct(config);
        config.set("penalties.prepare",75d);
        config.set("recovery.peaceTreatyBonus",15d);
        config.set("production.items",java.util.List.of("test:gun=rifle","test:tool=none"));
        if (!spec.isCorrect(config)) throw new AssertionError("config overrides");
        var ctor=Class.forName("net.neoforged.fml.config.LoadedConfig").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        spec.acceptConfig((net.neoforged.fml.config.IConfigSpec.ILoadedConfig)ctor.newInstance(config,null,null));
        for (String id:java.util.List.of("ap_shell","solid_shot","ap_autocannon_round","mortar_stone","ha_ap_item"))
            if (ReputationProduction.artillery(id)!=ReputationRules.Cause.SHELL) throw new AssertionError(id);
        for (String id:java.util.List.of("heavy_autocannon_empty_cartridge","empty_autocannon_cartridge","large_cast_mould"))
            if (ReputationProduction.artillery(id)!=ReputationRules.Cause.ORDNANCE_SUPPLY) throw new AssertionError(id);
        for (String id:java.util.List.of("incomplete_steel_sliding_breech","unbored_cast_iron_cannon_barrel","cast_iron_ingot"))
            if (ReputationProduction.artillery(id)!=null) throw new AssertionError(id);
        if (ReputationProduction.artillery("machine_gun_round")!=ReputationRules.Cause.AMMO
                || ReputationProduction.artillery("steel_sliding_breech")!=ReputationRules.Cause.CANNON
                || ReputationProduction.artillery("steel_cannon_barrel")!=ReputationRules.Cause.CANNON_PART
                || ReputationProduction.artillery("impact_fuze")!=ReputationRules.Cause.FUZE
                || ReputationProduction.artillery("powder_charge")!=ReputationRules.Cause.PROPELLANT)
            throw new AssertionError("Artillery production categories");
        for (String id:java.util.List.of("field_musket","experimental_rifle","ap_cartridge","combat_knife",
                "heavy_torpedo","smart_missile","tank_cannon","fragmentation_grenade","siege_howitzer"))
            if (MilitaryRegistry.byId("new_mod",id)==null) throw new AssertionError(id);
        for (String id:java.util.List.of("fuse","mixer_blade","schematicannon","knife_rest","empty_cartridge",
                "incomplete_rifle","creative_ammo","trade_controller","iron_pickaxe","classical_white_window_top_round"))
            if (MilitaryRegistry.byId("new_mod",id)!=null) throw new AssertionError(id);
        if (MilitaryRegistry.byId("tfmg","flamethrower")!=ReputationRules.Cause.HEAVY
                || MilitaryRegistry.byId("create_radar","guided_fuze")!=ReputationRules.Cause.FUZE
                || MilitaryRegistry.byId("create_radar","fire_controller")!=ReputationRules.Cause.ELECTRONICS
                || !MilitaryRegistry.suspect("future:plasma_weapon_mk2"))
            throw new AssertionError("Mod registry");
        var manager=new CityManager();
        manager.attachPolitics(new com.example.examplemod.alliance.AllianceBook());
        var city=manager.createCity("West",UUID.randomUUID(),net.minecraft.core.BlockPos.ZERO);
        var wars=manager.stateLand().wars();
        var id=city.getId();
        data.political(wars,id,"PREPARE",DAY);
        equal(data.score(wars,id,DAY).total(),925);
        data.political(wars,id,"CAPTURE",2*DAY);
        equal(data.score(wars,id,2*DAY).total(),920);
        data.political(wars,id,"PEACE",3*DAY);
        data.political(wars,id,"END",3*DAY);
        copy=ReputationData.load(data.save(new CompoundTag(),null),null);
        equal(copy.score(wars,id,4*DAY).total(),945);
        equal(copy.score(wars,id,4*DAY).history.size(),3);
        var current=copy.score(wars,id,4*DAY);
        String alias="cs0123456789abcd";
        UUID actor=UUID.nameUUIDFromBytes(("OfflinePlayer:"+alias).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String craft="01.02 10:11 Патроны ×3 · ";
        String kill="01.02 10:12 Убийство жителя · ";
        current.log(craft+"Автокрафт −1.50");
        current.log(craft+"deadbeef −1.50");
        current.log(kill+UUID.randomUUID()+" −5.00");
        current.log(kill+actor+" −5.00");
        current.log(craft+alias+" −1.50");
        var saved=current.save();
        current=ReputationScore.load(saved);
        var publicView=ReputationDelivery.snapshot(12,current,4*DAY,true,false,
                key->{throw new AssertionError("public view resolved a player");});
        equal(publicView.total(),945);
        equal(publicView.diplomacy(),55);
        equal(publicView.daily(),25);
        if (publicView.privileged() || !publicView.events().isEmpty()) throw new AssertionError("private log exposed");
        current.paused=true;
        var privateView=ReputationDelivery.snapshot(12,current,4*DAY,true,true,
                key->key.equals(actor)?"Builder":null);
        equal(privateView.daily(),0);
        equal(privateView.events().size(),8);
        if (!privateView.events().subList(0,5).equals(java.util.List.of(craft+"Builder −1.50",
                kill+"Builder −5.00",kill+"Игрок −5.00",craft+"deadbeef −1.50",craft+"Автокрафт −1.50")))
            throw new AssertionError(privateView.events());
        if (!current.history.getFirst().equals(craft+alias+" −1.50")) throw new AssertionError("history rewritten");
        var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),
                net.minecraft.core.RegistryAccess.EMPTY);
        try {
            var codec=com.example.examplemod.network.ReputationPayload.CODEC;
            for (var view:java.util.List.of(publicView,privateView)) {
                codec.encode(buffer,view);
                if (!view.equals(codec.decode(buffer)) || buffer.isReadable()) throw new AssertionError("rating packet");
            }
        } finally { buffer.release(); }
        System.out.println("Reputation checks passed");
    }
}
