package com.example.examplemod.city;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import java.util.*;
import java.util.regex.Pattern;
import static com.example.examplemod.city.ReputationRules.Cause;
import static com.example.examplemod.city.ReputationRules.Cause.*;

final class MilitaryRegistry {
    private MilitaryRegistry() {}

    // Keep pack-specific exceptions separate from cross-mod conventions.
    private static final Map<String,Cause> KNOWN=new HashMap<>();
    static {
        add("tfmg",HEAVY,"flamethrower");
        add("tfmg",MELEE,"lead_axe","lithium_blade");
        add("tfmg",GRENADE,"pipe_bomb","napalm_bomb","zinc_grenade","copper_grenade","thermite_grenade");
        add("tfmg",PROPELLANT,"thermite_powder");
        add("tfmg",AMMO,"napalm_potato");
        add("tfmg",RIFLE,"advanced_potato_cannon","quad_potato_cannon");
        add("create",RIFLE,"potato_cannon");
        add("create",MELEE,"cardboard_sword");
        add("aeronautics",RIFLE,"mounted_potato_cannon");
        add("simulated",RIFLE,"plunger_launcher");
        add("create_submarine",TNT,"underwater_mine");
        add("create_submarine",ELECTRONICS,"sonar");
        add("createcityexpansioncore",DEFENCE_EQUIPMENT,"defense_controller","ward_shell");
        add("irons_artifice",PISTOL,"flintlock","six_shooter","blackpowder_revolver");
        add("irons_artifice",SHOTGUN,"blunderbuss");
        add("irons_artifice",RIFLE,"musket","arquebus","clockwork_rifle");
        add("irons_artifice",AMMO,"bullet");
        add("irons_artifice",PROPELLANT,"blackpowder");
        add("irons_artifice",GUN_PART,"bullet_box","simple_mechanical_components",
                "mechanical_components","clockwork_components");
        add("create_radar",FUZE,"advanced_proxy_fuze","guided_fuze");
        add("create_radar",ELECTRONICS,"arad_guidance","auto_pitch_controller","auto_yaw_controller",
                "binoculars","data_link","directional_jammer","fire_controller","ident_filter_item",
                "identification_transponder","jammer","monitor","network_filterer","plane_radar",
                "radar_bearing","radar_dish_block","radar_filter_item","radar_plate_block",
                "radar_receiver_block","radar_safe_zone_designator","radar_warning_receiver",
                "radio","sky_radar","sonar_bearing","sonar_sensor","target_filter_item","track_controller");
    }

    private static void add(String mod,Cause cause,String... ids) {
        for (String id:ids) KNOWN.put(mod+":"+id,cause);
    }

    static boolean excluded(ItemStack stack) {
        var item=stack.getItem();
        var id=BuiltInRegistries.ITEM.getKey(item);
        if (id.getNamespace().equals("minecraft") && item instanceof SwordItem) return true;
        if (item instanceof ArmorItem armor) return !armor.getMaterial().equals(ArmorMaterials.NETHERITE);
        return stack.is(Items.WOLF_ARMOR) || stack.is(ItemTags.HEAD_ARMOR) || stack.is(ItemTags.CHEST_ARMOR)
                || stack.is(ItemTags.LEG_ARMOR) || stack.is(ItemTags.FOOT_ARMOR);
    }

    static Cause resolve(ItemStack stack,String mod,String path) {
        // Create also produces ordinary gunpowder as a byproduct of washing crushed zinc.
        if (stack.is(Items.GUNPOWDER)) return null;
        var item=stack.getItem();
        if (item instanceof ArmorItem) return ARMOR;
        if (item instanceof ShieldItem) return SHIELD;
        if (stack.is(ItemTags.ARROWS)) return ARROW;
        if (stack.is(ItemTags.SWORDS) || item instanceof SwordItem || item instanceof TridentItem
                || item instanceof MaceItem) return MELEE;
        if (stack.is(Items.TNT) || stack.is(Items.TNT_MINECART) || stack.is(Items.END_CRYSTAL)) return TNT;
        if (stack.is(Items.FIREWORK_ROCKET)) {
            var fireworks=stack.get(DataComponents.FIREWORKS);
            return fireworks!=null && !fireworks.explosions().isEmpty()?AMMO:null;
        }
        var cause=byId(mod,path);
        if (cause!=null) return cause;
        if (mod.equals("createbigcannons") || mod.equals("cbc_at") || unfinished(path)) return null;
        if (item instanceof ProjectileWeaponItem) return RIFLE;
        if (item instanceof ArrowItem) return ARROW;
        return stack.getTags().map(tag->tag.location().getPath()).map(MilitaryRegistry::byTag)
                .filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
    }

    private static Cause byTag(String name) {
        return switch (name) {
            case "weapons/ranged","guns","weapons/guns","tools/bows","tools/crossbows","ranged_weapons" -> RIFLE;
            case "weapons/melee","melee_weapons","tools/knives","tools/swords","tools/spears" -> MELEE;
            case "ammunition","bullets","ammo" -> AMMO;
            case "grenades" -> GRENADE;
            case "cannon_projectiles","artillery_shells" -> SHELL;
            default -> null;
        };
    }

    static Cause byId(String mod,String path) {
        if (mod.equals("createbigcannons") || mod.equals("cbc_at")) return ReputationProduction.artillery(path);
        if (mod.equals("minecraft") || unfinished(path)) return null;
        if (mod.equals("yuushya") || path.contains("window_") || path.contains("_gift_box")) return null;
        var known=KNOWN.get(mod+":"+path);
        if (known!=null) return known;
        if (mod.equals("irons_artifice") && path.endsWith("_modifier")) return GUN_PART;
        if (mod.equals("irons_artifice")) return null;
        String p="_"+path;
        if (ends(p,"_grenade_launcher","_rocket_launcher","_missile_launcher","_flamethrower","_bazooka","_minigun")) return HEAVY;
        if (ends(p,"_artillery_shell","_cannonball","_cannon_ball","_missile","_torpedo","_warhead","_autocannon_round")) return SHELL;
        if (ends(p,"_ammo","_bullet","_bullets","_ammunition","_cartridge","_round","_buckshot","_shotgun_shell")) return AMMO;
        if (ends(p,"_grenade","_flashbang","_molotov")) return GRENADE;
        if (ends(p,"_tnt","_dynamite","_bomb","_landmine","_land_mine","_underwater_mine","_explosive_charge")) return TNT;
        if (ends(p,"_fuze")) return FUZE;
        if (ends(p,"_pistol","_revolver","_handgun","_flintlock")) return PISTOL;
        if (ends(p,"_shotgun","_blunderbuss")) return SHOTGUN;
        if (ends(p,"_sniper","_sniper_rifle")) return SNIPER;
        if (ends(p,"_machine_gun","_machinegun","_smg")) return MACHINE_GUN;
        if (ends(p,"_rifle","_musket","_arquebus","_gun","_carbine","_crossbow","_longbow","_shortbow","_bow")) return RIFLE;
        if (ends(p,"_knife","_dagger","_sabre","_saber","_spear","_sword","_katana","_rapier","_halberd",
                "_battleaxe","_battle_axe","_warhammer","_mace","_trident","_bayonet","_glaive")) return MELEE;
        if (ends(p,"_autocannon","_cannon","_gun_turret","_howitzer")) return CANNON;
        if (ends(p,"_radar","_sonar","_jammer","_fire_controller")) return ELECTRONICS;
        return null;
    }

    private static boolean ends(String path,String... suffixes) {
        for (String suffix:suffixes) if (path.endsWith(suffix)) return true;
        return false;
    }

    static boolean unfinished(String path) {
        return path.startsWith("incomplete_") || path.startsWith("unbored_") || path.startsWith("partial")
                || path.startsWith("empty_") || path.startsWith("creative_") || path.contains("_empty_")
                || path.endsWith("_mould");
    }

    private static final Pattern SUSPECT=Pattern.compile("weapon|firearm|ammunition|projectile|grenade|missile|torpedo|"
            +"cannon|artillery|musket|flamethrower|bullet|turret|gunitem|sworditem|warhead|explosive|munition|"
            +"(?:^|[_./:])(gun|ammo|shell|rocket|bomb|radar|sonar|fuze|rifle|pistol|shotgun|launcher|mortar|"
            +"spear|knife|sword|blade|arrow|bow|combat|ballistic|military|tnt|mine|shot|cartridge|round)(?:$|[_./:])",
            Pattern.CASE_INSENSITIVE);

    static boolean suspect(String text) {
        if (text.contains("window") || text.contains("gift_box")) return false;
        return SUSPECT.matcher(text).find();
    }
}
