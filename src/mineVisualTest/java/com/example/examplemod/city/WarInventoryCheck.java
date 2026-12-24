package com.example.examplemod.city;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Invoke the transformed vanilla equipment branch, with entity drops intercepted by NeoForge. */
final class WarInventoryCheck {
    private static final class Soldier extends ServerPlayer {
        Soldier(ServerLevel world,UUID id) {
            super(world.getServer(),world,new GameProfile(id,"WarGearTest"),ClientInformation.createDefault());
        }
        List<ItemEntity> testDrop() {
            var inv=getInventory();
            inv.selected=4;
            inv.setItem(4,new ItemStack(Items.COPPER_INGOT,18));
            inv.setItem(38,new ItemStack(Items.IRON_CHESTPLATE));
            inv.setItem(40,new ItemStack(Items.SHIELD));
            var drops=new ArrayList<ItemEntity>();
            captureDrops(drops);
            try { dropEquipment(); }
            finally { captureDrops(null); }
            return drops;
        }
        boolean intact() {
            var inv=getInventory();
            return inv.selected==4 && inv.getItem(4).is(Items.COPPER_INGOT)
                    && inv.getItem(4).getCount()==18 && inv.getItem(38).is(Items.IRON_CHESTPLATE)
                    && inv.getItem(40).is(Items.SHIELD);
        }
    }

    private static void respawn(GameTestHelper h,ServerLevel world,Soldier original) {
        var next=new Soldier(world,original.getUUID());
        WarInventory.clone(new PlayerEvent.Clone(next,original,true));
        h.assertTrue(next.intact(),"main inventory, armour and offhand restored at respawn");
        var replay=new Soldier(world,original.getUUID());
        WarInventory.clone(new PlayerEvent.Clone(replay,original,true));
        h.assertTrue(replay.getInventory().isEmpty(),"old death receipt cannot be claimed twice");
    }

    static void lull(GameTestHelper h,ServerLevel world,UUID id) {
        var rule=world.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean initial=rule.get();
        try {
            rule.set(false,null);
            var ordinary=new Soldier(world,id);
            h.assertTrue(ordinary.testDrop().size()==3 && ordinary.getInventory().isEmpty(),
                    "a long pause restores ordinary inventory drops");
            rule.set(true,null);
            var retained=new Soldier(world,id);
            h.assertTrue(retained.testDrop().isEmpty() && retained.intact(),
                    "a long pause never overrides the global keepInventory rule");
        } finally { rule.set(initial,null); }
    }

    static Runnable verify(GameTestHelper h,ServerLevel world,UUID first,UUID second) {
        var rule=world.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean initial=rule.get();
        try {
            if (initial) rule.set(false,null);
            var dead=new Soldier(world,first);
            h.assertTrue(dead.testDrop().isEmpty() && dead.intact(),"no wartime item entities for attacker");
            respawn(h,world,dead);
            var late=new Soldier(world,second);
            h.assertTrue(late.testDrop().isEmpty() && late.intact(),"no wartime item entities for defender");
            var neutral=new Soldier(world,UUID.randomUUID());
            var items=neutral.testDrop();
            h.assertTrue(items.size()==3 && items.stream().mapToInt(e->e.getItem().getCount()).sum()==20
                    && neutral.getInventory().isEmpty(),"neutral has normal drops");
            h.assertTrue(!rule.get(),"per-player death hook cannot alter keepInventory");
            return ()->{
                h.assertTrue(!WarService.book(world.getServer()).isWartime(second),"war ended before respawn");
                respawn(h,world,late);
                h.assertTrue(!WarInventory.keep(new Soldier(world,second),false),"new deaths after peace use world rules");
                h.assertTrue(WarInventory.keep(new Soldier(world,second),true),"vanilla true remains true");
            };
        } finally { if (initial) rule.set(true,null); }
    }
}
