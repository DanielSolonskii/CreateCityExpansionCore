package com.example.examplemod.hud;

import com.example.examplemod.client.hud.QuietTabLayout;
import com.example.examplemod.client.hud.EstateTitle;
import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.client.LauncherGoal;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import net.minecraft.network.chat.Component;
import java.nio.file.*;
import java.util.*;

/** Registry-free regressions for city identity/colour and small-screen tab geometry. */
public final class QuietTabCheck {
    private static int checks;
    private static void require(boolean value,String message) { checks++;if(!value)throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        require(LauncherGoal.parse("explore") == LauncherGoal.EXPLORE, "launcher exploration goal");
        require(LauncherGoal.parse("city") == LauncherGoal.CITY, "launcher city goal");
        require(LauncherGoal.parse("community") == LauncherGoal.COMMUNITY, "launcher social goal");
        require(LauncherGoal.parse(null) == null, "launch without a goal");
        UUID invitedCity = UUID.randomUUID();
        require(invitedCity.equals(LauncherGoal.inviteCity(invitedCity.toString())), "city selected in launcher");
        require(LauncherGoal.inviteCity(null) == null && LauncherGoal.inviteCity("1-2-3-4-5") == null
                && LauncherGoal.inviteCity(invitedCity + " /cities") == null, "do not trust arbitrary launcher strings");
        for (String invalid : List.of("", "CITY", "explore ", "/ccec guide", "other"))
            require(LauncherGoal.parse(invalid) == null, "ignore unknown launcher value");
        var original=Component.literal("Alex");
        var tab=original.copy().append(" · ").append(TabCityLabel.create(UUID.randomUUID().toString(),"Port",0x2288dd)
                .copy().append(" ").append(WorldAffiliation.badge("North",0xdd9922)));
        var tag=WorldAffiliation.overhead(original,tab,"Alex","Alex");
        require(tag.getString().equals("Alex [North]"),"alliance on public nameplate");
        require(tag.getSiblings().getFirst().getStyle().getColor().getValue()==0x2288dd,"city colour on nickname");
        require(tag.getSiblings().getLast().getStyle().getColor().getValue()==0xdd9922,"separate alliance colour");
        require(WorldAffiliation.overhead(original,null,"Alex","Alex")==original,"cityless name left alone");
        require(WorldAffiliation.overhead(Component.empty(),tab,"Alex","Alex").getString().isBlank(),"hidden name remains hidden");
        require(TabCityLabel.playerName(tab,"").equals("Alex"),"affiliation excluded from identity");
        require(WorldAffiliation.territory("Port",0x2288dd,"",0).getString().equals("Port"),"independent territory");
        var estate=WorldAffiliation.estateTerritory("Красная Поляна","Капибарск",0x2288dd,"Tortuga",0xdd9922);
        require(EstateTitle.matches(estate) && estate.getString().contains("Красная Поляна")
                && estate.getString().contains("Капибарск") && estate.getString().contains("Tortuga")
                && !estate.getString().contains("…"),"each estate identity is sent in full");
        java.util.function.ToIntFunction<Component> widthOf=c->c.getString().codePoints().map(cp->cp==' '?4:6).sum();
        require(EstateTitle.fit(estate,600,widthOf)==estate,"wide screen keeps the complete title");
        var compact=EstateTitle.fit(estate,240,widthOf);
        require(compact.getString().equals("Красная Поляна · Капибарск · Tortuga"),"compact before shortening");
        require(compact.getSiblings().get(2).getStyle().getColor().getValue()==0x2288dd
                && compact.getSiblings().getLast().getStyle().getColor().getValue()==0xdd9922,"compact colours");
        var independent=WorldAffiliation.estateTerritory("Дальний берег","Port",0x2288dd,"",0);
        require(EstateTitle.matches(independent) && !independent.getString().contains("State"),"estate without a state");
        var longName=WorldAffiliation.estateTerritory("А".repeat(48),"Б".repeat(40),1,"C",2);
        for(int w=150;w<=640;w+=5) {
            var line=EstateTitle.fit(longName,w,widthOf);
            require(widthOf.applyAsInt(line)<=w && line.getString().contains("А") && line.getString().contains("Б")
                    && line.getString().endsWith("C"),"narrow screen shares space with all names");
        }
        require(EstateTitle.fit(original,8,widthOf)==original,"other bosses are untouched");
        require(TabCityLabel.playerName(null,"Fallback").equals("Fallback"),"missing display name preserves profile fallback");
        require(TabCityLabel.playerName(Component.literal("RealNickname"),"cs0123456789abcd").equals("RealNickname"),"authenticated display name replaces technical join profile");
        require(TabCityLabel.playerName(Component.literal("cs0123456789abcd"),"Fallback").equals("Fallback"),"technical name is not mistaken for an account display name");
        require(TabCityLabel.playerName(Component.empty().append(Component.literal("RealNickname")).append(" · ")
                .append(TabCityLabel.create(UUID.randomUUID().toString(),"My city",0x123456)),"Fallback").equals("RealNickname"),"nested account name is separated from city metadata");
        require(TabCityLabel.playerName(Component.literal("Actual").append(" · ")
                .append(TabCityLabel.create(UUID.randomUUID().toString(),"Actual",0x123456)),"Fallback").equals("Actual"),"identical city and account names do not remove the account");
        String id=UUID.randomUUID().toString();
        for(int rgb:List.of(0xD0483C,0x3A78C4,0x4C7F6B)) {
            var label=TabCityLabel.create(id,"Северный порт",rgb);
            var name=Component.literal("Player").append(" · ").append(label);
            var city=TabCityLabel.read(name.copy());
            require(city!=null&&city.id().equals(id),"city UUID survives component composition and copy");
            require(city.name().equals("Северный порт")&&city.rgb()==rgb,"name and exact configured RGB retained");
            require(!name.getString().contains(id)&&name.getString().contains("Северный порт"),"metadata does not leak into visible text");
        }
        require(TabCityLabel.read(Component.literal("Player [Town]").withColor(0x00AAAA))==null,"colour and brackets cannot impersonate city metadata");
        require(TabCityLabel.read(null)==null,"players without a city are supported");
        var malformed=Component.translatable(TabCityLabel.KEY,"invalid","Town");
        require(TabCityLabel.read(malformed)==null,"malformed metadata ignored");
        for(int width:new int[]{240,320,480,640,960,1920})for(int height:new int[]{135,180,240,360,540})
            for(int count:new int[]{0,1,4,15,20,21,40,80})for(int bosses:new int[]{0,1,3,12}) {
                var l=QuietTabLayout.calculate(width,height,count,294,bosses);
                require(l.scale()>0&&l.scale()<=1,"valid scale");
                require(l.x()>=0&&l.x()+Math.ceil(l.width()*l.scale())<=width,"panel fits screen width");
                require(l.y()+Math.ceil(l.height()*l.scale())<=height,"panel fits below boss reservation");
                require(l.rows()*l.columns()>=count,"all listed players fit");
                require(l.columns()<=4,"bounded columns");
                if(bosses==1)require(l.y()>=39,"single raid title/bar clear of panel");
            }
        for(String locale:List.of("ru_ru","en_us")) {
            var file=Path.of("src/main/resources/assets/createcityexpansioncore/lang/"+locale+".json");
            // JsonObject keeps only the last occurrence, hiding accidental key reuse.
            try(var reader=new JsonReader(Files.newBufferedReader(file))) {
                var keys=new HashSet<String>();
                reader.beginObject();
                while(reader.hasNext()) {
                    var key=reader.nextName();
                    require(keys.add(key),locale+" duplicate translation "+key);
                    reader.skipValue();
                }
                reader.endObject();
            }
            var json=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            String menu = "gui.createcityexpansioncore.menu.";
            String server = "message.createcityexpansioncore.server.";
            String recruit = "gui.createcityexpansioncore.recruit.";
            for (String key : List.of("build", "rail", "industry", "community", "open", "selected", "copy", "site", "welcome", "postcard"))
                require(!json.get(recruit + key).getAsString().isBlank(), locale + " invitation label " + key);
            require(json.get(recruit + "welcome").getAsString().formatted("Harbour", "Card").contains("Card"),
                    locale + " welcome includes the postcard action");
            String goals = "gui.createcityexpansioncore.first_goal.";
            require(json.get(goals + "assign").getAsString().formatted("Journal").contains("Journal"), locale + " unbound goal");
            for (var goal : LauncherGoal.values()) {
                String prefix = goals + goal.name().toLowerCase(Locale.ROOT);
                require(!json.get(prefix).getAsString().isBlank(), locale + " goal title " + goal);
                var controls = switch (goal) {
                    case EXPLORE -> List.of("journey.journal", "journey.track_place");
                    case CITY -> List.of("onboarding.step.materials", "onboarding.step.land");
                    case COMMUNITY -> List.of("hub.section.home", "community2.wall", "community2.wall.topic.team");
                };
                for (String control : controls) {
                    String label = json.get("gui.createcityexpansioncore." + control).getAsString();
                    require(json.get(prefix + ".hint").getAsString().contains(label), locale + " goal points to " + control);
                }
                for (String suffix : List.of(".shortcut", ".hint")) {
                    String instruction = json.get(prefix + suffix).getAsString();
                    require(instruction.formatted("F11").contains("F11") && !instruction.contains("F8") && !instruction.contains("F9"),
                            locale + " remapped launcher goal " + goal + suffix);
                }
            }
            String fallback = json.get(menu + "welcome").getAsString();
            UUID player = UUID.randomUUID();
            for (String technical : List.of("cs0123456789abcd", player.toString(), ""))
                require(PlayerDisplayNames.orElse(player, technical, fallback).equals(fallback), "menu hides technical names");
            require(PlayerDisplayNames.orElse(player, "Alex", fallback).equals("Alex"), "menu preserves public nickname");
            for (String suffix : List.of("welcome", "join", "launcher_required", "already_connecting", "login_retry", "balance", "in_game")) {
                String label = json.get(menu + suffix).getAsString();
                require(!label.isBlank() && !label.contains("%"), locale + " menu " + suffix);
            }
            String welcome = json.get(server + "welcome").getAsString();
            String returning = json.get(server + "welcome_back").getAsString();
            require(!welcome.equals(returning), locale + " distinct greeting for returning players");
            for (String key : List.of(server + "welcome", server + "welcome_back", menu + "first_steps", menu + "journal", menu + "residents")) {
                String label = json.get(key).getAsString();
                require(label.contains("%s") && label.chars().filter(c -> c == '%').count() == 1, locale + " one argument for " + key);
            }
            for (String suffix : List.of("knowledge.empty_list", "profile.statistics_source", "social.login_notice", "world_map.title")) {
                String label = json.get("gui.createcityexpansioncore." + suffix).getAsString();
                require(!label.contains("CCEC") && !label.contains(".md"), locale + " player-facing " + suffix);
            }
            require(json.get("gui.createcityexpansioncore.tab.city_header").getAsString()
                    .equals(locale.equals("ru_ru") ? "Город" : "City"),"city column needs no arguments");
            for(String suffix:List.of("title","giving_up","reviving","finishing","revive","finish","progress","distance","called","wait","keys")) {
                String value=json.get("gui.createcityexpansioncore.knockdown."+suffix).getAsString();
                require(!value.isBlank() && (!locale.equals("en_us") || !value.matches(".*[А-Яа-яЁё].*")),
                        "localized knockdown label "+suffix);
                if(suffix.equals("keys")) {
                    String hint=value.formatted("F7","F8",3);
                    require(hint.contains("F7") && hint.contains("F8") && hint.contains("3"),"remapped knockdown controls");
                }
            }
            for(String key:List.of("help","give_up"))
                require(json.has("key.createcityexpansioncore.knockdown."+key),"knockdown binding "+key);
            require(json.get(TabCityLabel.KEY).getAsString().equals("%2$s"),"only city label rendered, UUID hidden");
            for(String suffix:List.of("header","map","logistics","online"))require(json.has("gui.createcityexpansioncore.tab."+suffix),"tab labels translated");
        }
        System.out.println("PASS: "+checks+" tab identity, RGB, component, locale and screen-boundary checks");
    }
}
