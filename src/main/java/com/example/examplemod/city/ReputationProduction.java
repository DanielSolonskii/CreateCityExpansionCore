package com.example.examplemod.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import static com.example.examplemod.city.ReputationRules.*;

public final class ReputationProduction {
    private ReputationProduction() {}

    static Cause classify(ItemStack stack) {
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        for (String line:ITEMS.get()) {
            if (line.startsWith(id+"=")) {
                String type=line.substring(line.indexOf('=')+1);
                return type.equals("none")?null:Cause.valueOf(type.toUpperCase(java.util.Locale.ROOT));
            }
        }
        if (stack.is(ItemTags.ARROWS)) return Cause.ARROW;
        if (stack.is(ItemTags.SWORDS) || stack.getItem() instanceof SwordItem || stack.getItem() instanceof TridentItem
                || stack.getItem() instanceof MaceItem) return Cause.MELEE;
        if (stack.is(Items.TNT) || stack.is(Items.TNT_MINECART)) return Cause.TNT;
        var path=id.getPath();
        if (id.getNamespace().equals("createbigcannons")) {
            if (path.startsWith("incomplete_") || path.startsWith("empty_") || path.startsWith("unbored_")) return null;
            if (path.endsWith("_shell") || path.endsWith("_shot") || path.equals("powder_charge") || path.equals("bag_of_grapeshot")
                    || path.endsWith("_autocannon_round") || path.endsWith("_cartridge")) return Cause.SHELL;
            if (path.endsWith("_breech")) return Cause.CANNON;
        }
        if (path.equals("ammo") || path.endsWith("_ammo") || path.endsWith("_bullet")
                || path.equals("bullet") || path.endsWith("_round")) return Cause.AMMO;
        if (path.contains("grenade_launcher") || path.endsWith("rocket_launcher")) return Cause.HEAVY;
        if (path.endsWith("grenade")) return Cause.GRENADE;
        if (path.endsWith("pistol") || path.endsWith("revolver")) return Cause.PISTOL;
        if (path.endsWith("shotgun")) return Cause.SHOTGUN;
        if (path.endsWith("sniper") || path.endsWith("sniper_rifle")) return Cause.SNIPER;
        if (path.endsWith("machine_gun") || path.endsWith("machinegun")) return Cause.MACHINE_GUN;
        if (path.equals("gun") || path.equals("modern_kinetic_gun") || path.endsWith("_gun")
                || path.endsWith("rifle") || stack.getItem() instanceof ProjectileWeaponItem) return Cause.RIFLE;
        return null;
    }

    public static void crafted(ServerLevel level,BlockPos pos,ServerPlayer player,ItemStack stack) {
        if (stack.isEmpty() || player!=null && !ReputationEvents.eligible(player)) return;
        var cause=classify(stack);
        if (cause==null) return;
        var server=level.getServer();
        var cities=CityManager.get(server.overworld());
        var city=player==null?cities.getCityAt(level.dimension().location(),pos):cities.getMemberCity(player.getUUID());
        if (city==null || player!=null && !city.hasPrimaryMember(player.getUUID())) return;
        long now=System.currentTimeMillis();
        var data=ReputationData.get(server);
        double divisor=Math.pow(Math.max(1,data.active(city,now)),POWER.get());
        String who=player==null?"Автокрафт":player.getGameProfile().getName();
        ReputationData.charge(data.score(WarService.book(server),city.getId(),now),
                ReputationScore.Axis.PRODUCTION,cause,cost(cause)*stack.getCount()/divisor,false,
                " ×"+stack.getCount()+" · "+who);
    }
}
