package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.Action;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Dev-client fixtures. Use the actual screens and their normal rendering and layout code.
 * The runner supplies a frozen WarClient snapshot. No confirmation is submitted.
 */
public final class WarDeskProbe {
    private WarDeskProbe() {}

    public static void open(String id, WarView view) throws Exception {
        if (id.equals("alliance") || id.equals("treasury")) {
            openState(view, id.equals("treasury"));
            return;
        }

        Action action = confirmation(id);
        var mine = view.mine();
        UUID opponent = mine != null ? mine.other(view.own()) : view.sides().stream()
                .filter(s -> !s.id().equals(view.own()) && s.neighbor() && !s.busy())
                .map(WarView.Side::id).findFirst().orElse(null);
        var desk = new WarScreen(null, opponent);
        Minecraft.getInstance().setScreen(desk);
        if (action != null) {
            var prepare = WarScreen.class.getDeclaredMethod("prepare", Action.class);
            prepare.setAccessible(true);
            prepare.invoke(desk, action);
        } else {
            switch (id) {
                case "history" -> tab(desk, "LOG");
                case "wars" -> tab(desk, "WARS");
                case "rules", "rules2", "rules3", "rules4" -> tab(desk, "RULES");
                case "quiet","link","alone","return","truce", "recovery", "desk", "small", "retry", "offer", "prepare", "attack", "contested", "paused",
                        "peace", "resident", "triumph", "settled", "border" -> { /* Front is selected on open. */ }
                default -> throw new IllegalArgumentException("Unknown war desk scene " + id);
            }
        }
    }

    /** The rendered page determines its scroll range, including the current font and scale. */
    public static void ready(String id, WarView view) throws Exception {
        if (id.equals("alliance") || id.equals("treasury")) {
            AllianceScreen screen = SocialHubScreen.active(AllianceScreen.class);
            if (screen == null || !Objects.equals(field(screen, "selected").get(screen), view.own())) {
                throw new IllegalStateException("State fixture was replaced before " + id);
            }
            return;
        }
        var desk = (WarScreen) Minecraft.getInstance().screen;
        if (field(desk, "view").get(desk) == null) {
            throw new IllegalStateException("Missing WarClient snapshot for " + id);
        }
        if (confirmation(id) != null && field(desk, "order").get(desk) == null) {
            throw new IllegalStateException("Confirmation unavailable for " + id);
        }
        if (id.startsWith("rules")) {
            int limit = field(desk, "limit").getInt(desk);
            int part = id.equals("rules") ? 0 : Integer.parseInt(id.substring("rules".length())) - 1;
            field(desk, "scroll").setInt(desk, limit * part / 3);
        }
    }

    private static Action confirmation(String id) {
        return switch (id) {
            case "quiet-file" -> Action.REQUEST_END;
            case "quiet-close" -> Action.END_ABSENCE;
            case "declare","forced" -> Action.DECLARE;
            case "neutralize" -> Action.NEUTRALIZE;
            case "mobilize" -> Action.MOBILIZE;
            case "reparations" -> Action.REPARATIONS;
            case "accept" -> Action.ACCEPT;
            case "decline" -> Action.DECLINE;
            case "withdraw" -> Action.WITHDRAW;
            case "peace_offer" -> Action.PEACE_OFFER;
            case "peace_reject" -> Action.PEACE_REJECT;
            case "peace_withdraw" -> Action.PEACE_WITHDRAW;
            case "defend-bill", "surrender" -> Action.SURRENDER;
            case "peace_accept" -> Action.PEACE_ACCEPT;
            default -> null;
        };
    }

    private static void tab(WarScreen desk, String name) throws ReflectiveOperationException {
        Field tab = field(desk, "tab");
        for (Object value : tab.getType().getEnumConstants()) {
            if (((Enum<?>) value).name().equals(name)) {
                tab.set(desk, value);
                return;
            }
        }
        throw new IllegalStateException("Missing WarScreen tab " + name);
    }

    private static Field field(Object owner, String name) throws NoSuchFieldException {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void openState(WarView view, boolean treasury) throws ReflectiveOperationException {
        var constructor = AllianceScreen.class.getDeclaredConstructor(Screen.class, UUID.class);
        constructor.setAccessible(true);
        AllianceScreen screen = constructor.newInstance(null, null);
        // Preload the response before the community hub initializes its page. Only this fixture
        // skips the initial VIEW and periodic refresh. The hub and the page keep their real UI.
        field(screen, "opened").setLong(screen, Util.getMillis() - 1_000);
        field(screen, "received").setLong(screen, Long.MAX_VALUE);
        field(screen, "selected").set(screen, view.own());
        field(screen, "tab").setInt(screen, treasury ? 2 : 0);
        field(screen, "state").set(screen, state(view));
        field(screen, "result").set(screen, "ok");
        SocialHubScreen.show(null, screen, SocialHubScreen.Section.ALLIANCE);
    }

    private static CompoundTag state(WarView view) {
        var player = Objects.requireNonNull(Minecraft.getInstance().player);
        var state = new CompoundTag();
        var directory = new ListTag();
        for (var side : view.sides()) {
            var country = new CompoundTag();
            country.putUUID("Id", side.id());
            country.putString("Name", side.name());
            country.putBoolean("Founded", true);
            country.putInt("Color", side.color());
            country.putInt("Emblem", 2);
            var cities = new ListTag();
            for (String name : new String[]{"Ладога", "Приозёрск"}) {
                var city = new CompoundTag();
                city.putUUID("Id", UUID.nameUUIDFromBytes((side.id() + name).getBytes(StandardCharsets.UTF_8)));
                city.putString("Name", name);
                city.putInt("CityColor", side.color());
                cities.add(city);
            }
            country.put("Cities", cities);
            directory.add(country);
            if (!side.id().equals(view.own())) continue;
            var capital = cities.getCompound(0);
            country.putUUID("Capital", capital.getUUID("Id"));
            country.putUUID("LeaderCity", capital.getUUID("Id"));
            country.putUUID("Leader", player.getUUID());
            country.putString("LeaderName", player.getGameProfile().getName());
            country.putLong("TermEnds", System.currentTimeMillis() + 21L * 86_400_000);
            country.putString("Charter", "Совет представляет оба города. Расходы из общей казны утверждаются голосованием.");
            state.put("Alliance", country);
            state.put("OwnSummary", country);
            state.put("Cities", cities);
            state.putUUID("OwnCity", capital.getUUID("Id"));
            state.putString("OwnCityName", capital.getString("Name"));
        }
        state.putUUID("OwnAlliance", Objects.requireNonNull(view.own()));
        state.put("Directory", directory);
        state.putInt("DirectoryTotal", directory.size());
        for (String role : new String[]{"Member", "Owner", "Council", "LeaderRole"}) state.putBoolean(role, true);
        state.putLong("CityBalance", 24_500);
        boolean reserve=view.debt()==0;
        state.putLong("Balance",reserve?100_000:0);
        state.putLong("WarDebt",view.debt());
        if (reserve) {
            state.putLong("DefenceHold",20_000);
            state.putLong("DefenceUntil",System.currentTimeMillis()+94_000_000L);
        }
        state.putBoolean("WarObligations",!reserve);
        return state;
    }
}
