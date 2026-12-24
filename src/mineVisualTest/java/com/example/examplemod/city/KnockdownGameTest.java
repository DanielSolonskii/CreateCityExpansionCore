package com.example.examplemod.city;

import com.example.examplemod.city.KnockdownRules.Action;
import com.example.examplemod.network.KnockdownNetwork.Input;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Pose;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class KnockdownGameTest {
    private static ServerPlayer soldier(ServerLevel level, String name, BlockPos pos) {
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(),name),false);
        var player = new ServerPlayer(level.getServer(),level,cookie.gameProfile(),cookie.clientInformation()) {
            @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player other) { return true; }
        };
        ((com.example.examplemod.mixin.WarSpawnAccess)player).ccec$endSpawnProtection(0);
        new ServerGamePacketListenerImpl(level.getServer(),new Connection(PacketFlow.SERVERBOUND),player,cookie) {
            // These players have no transport or client handshake.
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
        };
        player.getFoodData().setFoodLevel(16);
        player.moveTo(pos,0,0);
        player.setNoGravity(true);
        return player;
    }

    @GameTest(template="auger_empty",timeoutTicks=220)
    public static void fieldRescue(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1,4,1));
        var wounded = soldier(level,"Wounded",pos);
        var ally = soldier(level,"Medic",pos.east());
        var enemy = soldier(level,"Attacker",pos.west());
        var cities = CityManager.get(level.getServer().overworld());
        int site = Math.floorMod(ally.getUUID().hashCode(),100000);
        var city = cities.createCity("Rescue"+site,ally.getUUID(),level.dimension().location(),
                new BlockPos(99251+128*site,70,99251));
        h.assertTrue(city != null,"test rescue city created");
        city.addMember(wounded.getUUID());
        level.addNewPlayer(wounded);
        var hit = enemy.damageSources().playerAttack(enemy);
        wounded.hurt(hit,100);
        h.assertTrue(wounded.isAlive() && KnockdownService.downed(wounded)
                && wounded.getForcedPose() == Pose.SWIMMING,"lethal PvP enters crawl");
        var rescue = new Input(wounded.getId(),Action.REVIVE);
        h.onEachTick(() -> {
            long tick = h.getTick();
            if (tick < 15) KnockdownService.handle(enemy,rescue);
            if (tick >= 15 && tick < 140) KnockdownService.handle(ally,rescue);
            if (tick == 30) ally.hurt(hit,2);
        });
        h.runAfterDelay(122,() -> h.assertTrue(KnockdownService.downed(wounded),"damage resets rescue"));
        h.runAfterDelay(141,() -> {
            h.assertTrue(!KnockdownService.downed(wounded) && wounded.getForcedPose() == null
                    && wounded.getHealth() == 6,"five-second rescue restores three hearts");
            wounded.hurt(hit,100);
            h.assertTrue(wounded.getHealth() == 6,"post-rescue protection");
            h.assertTrue(KnockdownRules.wounded(1200,2.5f) == 1050,"damage costs three seconds per point");
            h.assertTrue(!KnockdownRules.canStart(true,false,1) && !KnockdownRules.canStart(false,false,0)
                    && !KnockdownRules.canStart(true,true,0),"cooldown, environmental damage and bypass");
            h.assertTrue(!KnockdownRules.valid(Action.REVIVE,false,false,1,true)
                    && !KnockdownRules.valid(Action.REVIVE,false,true,10,true)
                    && !KnockdownRules.valid(Action.REVIVE,false,true,1,false),"relation, range and wall checks");
            wounded.discard();
            h.succeed();
        });
    }
}
