package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerNames;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import static com.example.examplemod.city.ReputationRules.*;

public final class ReputationProduction {
    private ReputationProduction() {}

    static Cause classify(ItemStack stack) {
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (MilitaryRegistry.excluded(stack)) return null;
        for (String line:ITEMS.get()) {
            if (line.startsWith(id+"=")) {
                String type=line.substring(line.indexOf('=')+1);
                return type.equals("none")?null:Cause.valueOf(type.toUpperCase(java.util.Locale.ROOT));
            }
        }
        return MilitaryRegistry.resolve(stack,id.getNamespace(),id.getPath());
    }

    static Cause artillery(String path) {
        if (path.endsWith("_mould") || path.equals("empty_autocannon_cartridge")
                || path.equals("empty_machine_gun_round") || path.equals("empty_powder_charge")
                || path.equals("heavy_autocannon_empty_cartridge")) return Cause.ORDNANCE_SUPPLY;
        if (MilitaryRegistry.unfinished(path)) return null;
        if (path.endsWith("_fuze") || path.equals("tracer_tip")) return Cause.FUZE;
        if (path.endsWith("_breech") || path.endsWith("_qfbreech") || path.endsWith("_cannon_end")
                || path.endsWith("_mortar_end")) return Cause.CANNON;
        if (path.endsWith("_round") && !path.endsWith("_autocannon_round")) return Cause.AMMO;
        if (path.endsWith("_shell") || path.endsWith("_shot") || path.endsWith("_autocannon_round")
                || path.endsWith("_caseless") || path.endsWith("_rocket_item") || path.startsWith("ha_")
                || path.endsWith("_cartridge") && !path.equals("big_cartridge")
                || path.startsWith("medium_") && path.endsWith("_rocket")) return Cause.SHELL;
        if (path.endsWith("_barrel") || path.endsWith("_chamber") || path.endsWith("_recoil_spring")
                || path.endsWith("_breechblock") || path.endsWith("_screw_lock") || path.endsWith("_breech_extractor")
                || path.endsWith("_rail") || path.endsWith("_muzzle_brake") || path.endsWith("_silencer")
                || path.endsWith("_fume_extractor") || path.endsWith("_cannon_layer")) return Cause.CANNON_PART;
        return switch (path) {
            case "mortar_stone","mortar_stone_projectile","traffic_cone","bag_of_grapeshot","shot_balls","cluster","apds_item","apdsfs_item",
                    "he_item","hei_item" -> Cause.SHELL;
            case "powder_charge","big_cartridge","packed_gunpowder","packed_guncotton",
                    "gunpowder_pinch","nitropowder","hardened_nitro","congealed_nitro","guncotton" -> Cause.PROPELLANT;
            case "autocannon_cartridge_sheet","big_cartridge_sheet","spring_wire" -> Cause.GUN_PART;
            case "cannon_crafting_wand","cannon_carriage","cannon_mount","fixed_cannon_mount","cannon_mount_extension",
                    "yaw_controller","pair_of_cannon_wheels","quickfiring_mechanism","cannon_loader",
                    "cannon_builder","cannon_builder_head","cannon_drill","cannon_drill_bit","ram_head",
                    "ram_rod","worm","worm_head","cannon_welder","autocannon_ammo_container",
                    "heavy_autocannon_ammo_box","recoil_spring","screw_lock","sliding_breechblock" -> Cause.CANNON_PART;
            default -> null;
        };
    }

    public static void crafted(ServerLevel level,BlockPos pos,ServerPlayer player,ItemStack stack) {
        if (stack.isEmpty() || player!=null && !ReputationEvents.eligible(player)) return;
        var cause=classify(stack);
        if (cause==null) return;
        record(level,pos,player,cause,stack.getCount(),"×"+stack.getCount());
    }

    public static void mixed(ServerLevel level,BlockPos pos,net.neoforged.neoforge.fluids.FluidStack fluid) {
        if (!fluid.isEmpty() && BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString().equals("tfmg:napalm"))
            record(level,pos,null,Cause.NAPALM,fluid.getAmount()/1000d,fluid.getAmount()+" мВ");
    }

    private static void record(ServerLevel level,BlockPos pos,ServerPlayer player,Cause cause,double units,String amount) {
        var server=level.getServer();
        var cities=CityManager.get(server.overworld());
        var city=player==null?cities.getCityAt(level.dimension().location(),pos):cities.getMemberCity(player.getUUID());
        if (city==null || player!=null && !city.hasPrimaryMember(player.getUUID())) return;
        long now=System.currentTimeMillis();
        var data=ReputationData.get(server);
        double divisor=Math.pow(Math.max(1,data.active(city,now)),POWER.get());
        String who=player==null?"Автокрафт":PlayerNames.name(player);
        ReputationData.charge(data.score(WarService.book(server),city.getId(),now),
                ReputationScore.Axis.PRODUCTION,cause,cost(cause)*units/divisor,false,
                " "+amount+" · "+who);
    }
}
