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
        if (id.equals("alliance") || id.equals("treasury") || id.startsWith("state-")) {
            openState(view, id.equals("treasury"));
            if(id.startsWith("state-")){
                var hall=SocialHubScreen.active(AllianceScreen.class);
                var state=(CompoundTag)field(hall,"state").get(hall);
                if(id.startsWith("state-council")){
                    field(hall,"tab").setInt(hall,1);
                    var ballot=new CompoundTag();
                    ballot.putUUID("Id",UUID.randomUUID());
                    ballot.putString("Kind","RESOLUTION");
                    ballot.putString("Text","Соединить Ладогу и Приозёрск железной дорогой до конца недели.");
                    ballot.putString("Sponsor","Приозёрск");
                    var seats=new ListTag();
                    for(var raw:state.getList("Cities",10)){
                        var seat=new CompoundTag();
                        seat.putString("Name",((CompoundTag)raw).getString("Name"));
                        seat.putByte("Vote",(byte)seats.size());
                        seats.add(seat);
                    }
                    ballot.put("Seats",seats);
                    ballot.putBoolean("CanVote",true);
                    ballot.putBoolean("Eligible",true);
                    ballot.putInt("Yes",1);
                    ballot.putInt("Needed",2);
                    ballot.putInt("Remaining",1);
                    ballot.putLong("Expires",System.currentTimeMillis()+64_800_000);
                    var motions=new ListTag();
                    if(!id.endsWith("-empty"))motions.add(ballot);
                    state.put("Proposals",motions);
                    var minutes=new ListTag();
                    for(String result:new String[]{"PASSED","REJECTED","EXPIRED","WITHDRAWN","CANCELLED"}){
                        var entry=ballot.copy();
                        entry.putUUID("Id",UUID.randomUUID());
                        entry.putString("Outcome",result);
                        entry.putLong("Closed",System.currentTimeMillis()-86_400_000L*(1+minutes.size()));
                        if(result.equals("PASSED")){
                            entry.putString("Kind","PAYOUT");
                            entry.putString("Text","2500");
                            entry.putString("TargetName","Ладога");
                            entry.putInt("Yes",2);
                            entry.getList("Seats",10).getCompound(0).putByte("Vote",(byte)1);
                        }else if(result.equals("REJECTED")){
                            entry.putString("Kind","RENAME");
                            entry.putString("PreviousName","Медная республика");
                            entry.putString("Text","Республика Ладога");
                            entry.putInt("No",1);
                            entry.getList("Seats",10).getCompound(0).putByte("Vote",(byte)-1);
                        }
                        minutes.add(entry);
                    }
                    state.put("CouncilHistory",minutes);
                    if(id.endsWith("-question") || id.endsWith("-long"))field(hall,"councilPage").setInt(hall,1);
                    if(id.endsWith("-minutes"))field(hall,"councilPage").setInt(hall,2);
                    if(id.endsWith("-observer")){
                        ballot.putBoolean("CanVote",false);
                        state.putBoolean("Council",false);
                        state.putBoolean("Owner",false);
                    }
                    if(id.endsWith("-large")){
                        for(int i=2;i<32;i++){
                            var seat=new CompoundTag();
                            seat.putString("Name","Дальний город "+i);
                            seat.putByte("Vote",(byte)(i<6?-1:0));
                            seats.add(seat);
                        }
                        ballot.putInt("No",4);
                        ballot.putInt("Needed",17);
                        ballot.putInt("Remaining",27);
                    }
                    if(id.endsWith("-withdraw")){
                        ballot.putBoolean("CanVote",false);
                        ballot.putBoolean("CityVote",true);
                        ballot.putBoolean("CanWithdraw",true);
                        ballot.putString("Sponsor","Ладога");
                        seats.getCompound(0).putByte("Vote",(byte)1);
                        seats.getCompound(1).putByte("Vote",(byte)0);
                    }
                }else if(id.equals("state-diplomacy")){
                    field(hall,"tab").setInt(hall,3);
                }else if(id.equals("state-found")){
                    state.getCompound("Alliance").putBoolean("Founded",false);
                    state.getCompound("Alliance").putString("Name","Северное содружество");
                    var method=AllianceScreen.class.getDeclaredMethod("showForm",String.class);
                    method.setAccessible(true);
                    method.invoke(hall,"found");
                    ((net.minecraft.client.gui.components.EditBox)field(hall,"name").get(hall)).setValue("Республика Ладога");
                }
            }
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
        if (id.equals("alliance") || id.equals("treasury") || id.startsWith("state-")) {
            AllianceScreen screen = SocialHubScreen.active(AllianceScreen.class);
            if (screen == null || !Objects.equals(field(screen, "selected").get(screen), view.own())) {
                throw new IllegalStateException("State fixture was replaced before " + id);
            }
            if(id.startsWith("state-council-")){
                var layout=(AllianceLayout)field(screen,"layout").get(screen);
                boolean archive=id.endsWith("-archive");
                if(id.endsWith("-new") || archive){
                    int page=archive?2:1;
                    click(screen,layout,layout.split(layout.body().y()+7,page,3));
                    if(field(screen,"councilPage").getInt(screen)!=page)throw new AssertionError("Council page unreachable");
                }else if(id.endsWith("-minutes")){
                    click(screen,layout,layout.row(layout.body().y()+40,66));
                    var state=(CompoundTag)field(screen,"state").get(screen);
                    if(!state.getList("CouncilHistory",10).getCompound(0).getUUID("Id").equals(field(screen,"expanded").get(screen)))
                        throw new AssertionError("Wrong council verdict expanded");
                }else if(id.endsWith("-question") || id.endsWith("-long")){
                    click(screen,layout,layout.row(layout.body().y()+40,52));
                    if(!"resolution".equals(field(screen,"form").get(screen)))throw new AssertionError("Motion editor unreachable");
                    String wording="Построить вокзал у порта и запустить второй поезд в Приозёрск.";
                    if(id.endsWith("-long"))wording=(wording+" ").repeat(5).substring(0,256);
                    ((net.minecraft.client.gui.components.EditBox)field(screen,"charter").get(screen)).setValue(wording);
                }else if(id.endsWith("-observer")){
                    click(screen,layout,layout.split(layout.body().y()+178,1,2));
                    if(field(screen,"confirm").get(screen)!=null)throw new AssertionError("A resident can cast a vote");
                }else if(id.endsWith("-confirm") || id.endsWith("-withdraw")){
                    click(screen,layout,layout.split(layout.body().y()+178,1,2));
                    if(field(screen,"confirm").get(screen)==null)throw new AssertionError("Confirmation unreachable");
                }else if(id.endsWith("-large")){
                    click(screen,layout,layout.row(layout.body().y()+133,20));
                    if(field(screen,"expanded").get(screen)==null)throw new AssertionError("Roll call unreachable");
                }
            }
            if(id.equals("state-route")){
                var layout=(AllianceLayout)field(screen,"layout").get(screen);
                var tile=layout.screen(layout.split(layout.body().y()+154,1,2),0);
                screen.mouseClicked(tile.x()+tile.width()/2.,tile.y()+tile.height()/2.,0);
                if(!(Minecraft.getInstance().screen instanceof PolishedWorldMapScreen atlas))
                    throw new AssertionError("City card did not open the atlas");
                var seat=(com.example.examplemod.city.CityPlot)field(atlas,"requestedSeat").get(atlas);
                if(seat==null || seat.plotX()!=230 || seat.plotZ()!=0)throw new AssertionError("Wrong city destination");
            }
            if(id.equals("state-rename")){
                var layout=(AllianceLayout)field(screen,"layout").get(screen);
                var button=layout.screen(new AllianceLayout.Rect(layout.width()-230,16,120,25),0);
                screen.mouseClicked(button.x()+button.width()/2.,button.y()+button.height()/2.,0);
                if(!"rename".equals(field(screen,"form").get(screen)))throw new AssertionError("Rename unreachable");
                ((net.minecraft.client.gui.components.EditBox)field(screen,"name").get(screen)).setValue("Республика Ладога");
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

    private static void click(AllianceScreen screen,AllianceLayout layout,AllianceLayout.Rect r){
        var rect=layout.screen(r,0);
        screen.mouseClicked(rect.x()+rect.width()/2.,rect.y()+rect.height()/2.,0);
    }

    private static Action confirmation(String id) {
        return switch (id) {
            case "ultimatum" -> Action.ULTIMATUM;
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
                city.putUUID("Representative",player.getUUID());
                city.putString("RepresentativeName",cities.isEmpty()?"Латунь":"Рудокоп");
                city.putString("SeatDimension","minecraft:overworld");
                city.putInt("SeatX",cities.isEmpty()?0:230);
                city.putInt("SeatZ",0);
                city.putInt("PrivateCount",cities.isEmpty()?15:6);
                city.putLong("TownMask",cities.isEmpty()?0x3e1f0f80000L:0x1c0e00000L);
                city.putLong("LandMask",cities.isEmpty()?0x7fffeffe7f3f883L:0x07c3f1f0fc1800L);
                cities.add(city);
            }
            country.put("Cities", cities);
            directory.add(country);
            if (!side.id().equals(view.own())) continue;
            var capital = cities.getCompound(0);
            country.putUUID("Capital", capital.getUUID("Id"));
            country.putString("ProjectName","Северное содружество");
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
        state.putInt("LandUsed",216);
        state.putInt("LandLimit",com.example.examplemod.city.StateLand.LIMIT);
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
