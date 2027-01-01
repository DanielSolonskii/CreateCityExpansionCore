package com.example.examplemod.city;

import net.neoforged.neoforge.common.ModConfigSpec;
import java.util.*;

public final class ReputationRules {
    private ReputationRules() {}

    enum Cause {
        AMMO(.05,"Патроны"), ARROW(.01,"Стрелы"), MELEE(.5,"Холодное оружие"),
        PISTOL(2,"Пистолет"), SHOTGUN(3,"Дробовик"), RIFLE(5,"Стрелковое оружие"),
        SNIPER(6,"Снайперская винтовка"), MACHINE_GUN(8,"Пулемёт"), GRENADE(1,"Граната"),
        TNT(.5,"Взрывчатка"), SHELL(2,"Артиллерийский боеприпас"), CANNON(15,"Артиллерия"),
        HEAVY(25,"Тяжёлое оружие"), CANNON_PART(1,"Деталь орудия"), FUZE(.25,"Взрыватель"),
        PROPELLANT(.5,"Метательный заряд"), ARMOR(.5,"Незеритовая броня"),
        SHIELD(.5,"Щит"), ELECTRONICS(1,"Обнаружение и наведение"),
        DEFENCE_EQUIPMENT(2,"Оборудование обороны"), NAPALM(1,"Напалм"),
        GUN_PART(.25,"Оружейное оснащение"),
        ORDNANCE_SUPPLY(.1,"Артиллерийское снабжение"),
        KILL(25,"Убийство"), RESIDENT(40,"Убийство согражданина"),
        ALLY(50,"Убийство союзника"), NEUTRAL(60,"Убийство миротворца"),
        HOME(35,"Убийство на земле жертвы"), OFFENSIVE(3,"Убийство в наступлении"),
        DEFENSIVE(0,"Убийство в обороне"), SELF_DEFENCE(0,"Самооборона"), VILLAGER(5,"Убийство жителя"),
        PREPARE(50,"Мобилизация"), FORCED(100,"Принудительная война"), CAPTURE(5,"Захват клетки");
        final double penalty;
        final String label;
        Cause(double penalty,String label) { this.penalty=penalty; this.label=label; }
    }

    public static final ModConfigSpec SPEC;
    private static final Map<Cause,ModConfigSpec.DoubleValue> costs=new EnumMap<>(Cause.class);
    static final ModConfigSpec.DoubleValue FIRST, SECOND, THIRD, LAST, NEUTRAL_BONUS, PEACE, POWER, STOCK;
    static final ModConfigSpec.IntValue SECOND_DAY, THIRD_DAY, LAST_DAY, REPEAT, DEFENCE, ACTIVE;
    static final ModConfigSpec.ConfigValue<List<? extends String>> ITEMS;
    static {
        var b=new ModConfigSpec.Builder();
        b.push("penalties");
        for (Cause c:Cause.values())
            costs.put(c,b.comment(c.label).defineInRange(c.name().toLowerCase(Locale.ROOT),c.penalty,0,1000));
        b.pop().push("recovery");
        FIRST=b.defineInRange("basePerDay",10d,0,3000);
        SECOND=b.defineInRange("secondPerDay",20d,0,3000);
        THIRD=b.defineInRange("thirdPerDay",30d,0,3000);
        LAST=b.defineInRange("lastPerDay",40d,0,3000);
        SECOND_DAY=b.defineInRange("secondAfterDays",1,0,3650);
        THIRD_DAY=b.defineInRange("thirdAfterDays",3,0,3650);
        LAST_DAY=b.defineInRange("lastAfterDays",7,0,3650);
        NEUTRAL_BONUS=b.defineInRange("peacekeeperMultiplier",1.25,0,100);
        PEACE=b.defineInRange("peaceTreatyBonus",30d,0,1000);
        b.pop().push("production");
        STOCK=b.comment("Множитель стоимости запасов при первом запуске обновления.")
                .defineInRange("initialStockMultiplier",1d,0,100);
        POWER=b.comment("Штраф делится на число активных жителей в этой степени.")
                .defineInRange("populationExponent",.5,0,1);
        ACTIVE=b.defineInRange("activeMinutesInWeek",120,1,10080);
        ITEMS=b.comment("Идентификатор предмета=категория из penalties, например mod:gun=rifle. none исключает предмет.")
                .defineListAllowEmpty("items",List.<String>of(),()->"minecraft:arrow=arrow",ReputationRules::valid);
        b.pop().push("combat");
        REPEAT=b.defineInRange("repeatKillSeconds",300,0,86400);
        DEFENCE=b.defineInRange("selfDefenceSeconds",60,0,3600);
        b.pop();
        SPEC=b.build();
    }
    private static boolean valid(Object value) {
        if (!(value instanceof String entry)) return false;
        String[] parts=entry.split("=",-1);
        return parts.length==2 && parts[0].matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")
                && (parts[1].equals("none") || Arrays.stream(Cause.values())
                .anyMatch(c->c.ordinal()<Cause.KILL.ordinal() && c.name().equalsIgnoreCase(parts[1])));
    }
    static double cost(Cause cause) { return costs.get(cause).get(); }
    static ReputationScore.Schedule schedule() {
        return new ReputationScore.Schedule(SECOND_DAY.get(),THIRD_DAY.get(),LAST_DAY.get(),
                FIRST.get(),SECOND.get(),THIRD.get(),LAST.get());
    }
}
