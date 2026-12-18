package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.AllianceLayout.Rect;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.diplomacy.DiplomacyClient;
import com.example.examplemod.diplomacy.TreatyBook.Action;
import com.example.examplemod.diplomacy.TreatyBook.Command;
import com.example.examplemod.diplomacy.TreatyBook.Kind;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Only the server snapshot can grant an action. Review always submits the revision the mayor read. */
public final class DiplomacyScreen extends Screen {
    private enum Page { LIST, DETAIL, FORM, ESTATES, BUILDERS, REVIEW }
    private enum Tab { INBOX, SENT, ACTIVE, HISTORY }
    private record Hit(Rect bounds, Rect clip, Runnable action) {}
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm")
            .withZone(ZoneId.systemDefault());
    private static final Kind[] TEMPLATES = {Kind.LEASE, Kind.MANAGEMENT, Kind.TRADE, Kind.TRANSIT};
    private static final int VALID = 0xffb5d796, WARN = 0xfff0ac86;

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final CommunityUnderline underline = new CommunityUnderline();
    private final Map<Tab, List<CompoundTag>> rows = new EnumMap<>(Tab.class);
    private AllianceLayout layout;
    private CompoundTag state, selected;
    private UUID city, estate;
    private Page page = Page.LIST, previous;
    private Tab tab = Tab.INBOX;
    private Kind template = Kind.LEASE;
    private Command review;
    private Component reviewHint, status;
    private EditBox search, days, fee, note;
    private Action pending;
    private int scroll, maxScroll, sideScroll, sideMax, statusColor;
    private boolean counter;
    private long received, sent, readyAt, statusUntil, serverOffset, nextExpiry;
    private double mx, my;
    private Rect clip;

    public DiplomacyScreen(Screen parent, CompoundTag state) {
        super(tr("title"));
        this.parent = parent;
        city = uuid(state,"Selected");
        accept(state);
        if (rows.get(tab).isEmpty()) {
            if (!rows.get(Tab.ACTIVE).isEmpty()) tab = Tab.ACTIVE;
            else if (!rows.get(Tab.SENT).isEmpty()) tab = Tab.SENT;
        }
    }

    static Component tr(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.treaties." + key,args);
    }

    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static UUID uuid(CompoundTag row, String k) { return row.hasUUID(k) ? row.getUUID(k) : null; }
    private static List<CompoundTag> items(CompoundTag root, String k) {
        return root.getList(k,Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast).toList();
    }
    private static String name(List<CompoundTag> options, UUID id) {
        for (var item : options) if (Objects.equals(uuid(item,"Id"),id)) return item.getString("Name");
        return "—";
    }
    private boolean us(CompoundTag entry, String role) {
        return state.hasUUID("Own") && state.getUUID("Own").equals(uuid(entry,role));
    }
    private boolean available() {
        return state.hasUUID("Own") && state.contains("Now",Tag.TAG_LONG)
                && !"unavailable".equals(state.getString("Result"));
    }
    private boolean mayor() { return available() && state.getBoolean("Mayor"); }
    private boolean requiresLand() { return template.land(); }
    private boolean currentCity(CompoundTag entry) {
        return city == null || city.equals(uuid(entry,"Owner")) || city.equals(uuid(entry,"Guest"));
    }
    private long now() { return Util.getMillis() + serverOffset; }

    private void index() {
        for (var t : Tab.values()) rows.put(t,new ArrayList<>());
        nextExpiry = Long.MAX_VALUE;
        if (!available()) return;
        for (var entry : items(state,"Treaties")) {
            if (!currentCity(entry) || !entry.hasUUID("Id") || !entry.hasUUID("Owner")
                    || !entry.hasUUID("Guest") || entry.getLong("Expires")<=0
                    || Arrays.stream(TEMPLATES).noneMatch(k -> k.name().equals(entry.getString("Kind")))) continue;
            nextExpiry = Math.min(nextExpiry,entry.getLong("Expires"));
            if ("ACTIVE".equals(entry.getString("Status"))) rows.get(Tab.ACTIVE).add(entry);
            if ("PENDING".equals(entry.getString("Status")))
                rows.get(us(entry,"Next") ? Tab.INBOX : Tab.SENT).add(entry);
        }
        for (var event : items(state,"History")) if (currentCity(event)) rows.get(Tab.HISTORY).add(event);
        for (var t : Tab.values()) {
            var field = t == Tab.HISTORY ? "Time" : "Updated";
            rows.get(t).sort(Comparator.comparingLong((CompoundTag entry) -> entry.getLong(field)).reversed());
        }
    }

    public void accept(CompoundTag snapshot) {
        hits.clear();
        var action = pending;
        pending = null;
        received = Util.getMillis();
        var result = snapshot.getString("Result");
        if (result.isBlank() || "ok".equals(result) && !snapshot.hasUUID("Own")) result="unavailable";
        boolean ok = "ok".equals(result);
        boolean changed = state != null && !Objects.equals(uuid(snapshot,"Own"),uuid(state,"Own"));
        if (state == null || snapshot.hasUUID("Own") || !"busy".equals(result)) {
            state = snapshot;
            serverOffset = state.getLong("Now") - received;
            if (changed) city = null;
        }
        index();
        if (!ok) {
            feedback(tr("result." + result),WARN);
            if (changed || !mayor() || Set.of("stale","missing","unavailable","permission").contains(result))
                show(Page.LIST);
            else if (page == Page.REVIEW) back();
            return;
        }
        if (action == null || action == Action.VIEW) {
            if (page != Page.LIST) show(Page.LIST);
            return;
        }
        CommunityFx.sound("success");
        feedback(tr("done." + key(action)),VALID);
        tab = switch (action) {
            case PROPOSE, COUNTER -> Tab.SENT;
            case DECLINE, WITHDRAW -> Tab.HISTORY;
            case END -> review != null && rows.get(Tab.ACTIVE).stream()
                    .noneMatch(e -> Objects.equals(uuid(e,"Id"),review.id())) ? Tab.HISTORY : Tab.ACTIVE;
            default -> Tab.ACTIVE;
        };
        if (action == Action.GRANT || action == Action.REVOKE) {
            for (var entry : rows.get(Tab.ACTIVE)) if (Objects.equals(uuid(entry,"Id"),review.id())) {
                selected = entry;
                show(Page.BUILDERS);
                return;
            }
        }
        show(Page.LIST);
    }

    private void feedback(Component text, int color) {
        status = text;
        statusColor = color;
        statusUntil = Util.getMillis()+5000;
    }

    private void submit(Command r) {
        if (pending != null) return;
        sent = Util.getMillis();
        pending = r.action();
        hits.clear();
        DiplomacyClient.send(r.action(),r.id(),r.revision(),r.other(),r.kind(),r.estate(),r.days(),r.fee(),r.note());
    }

    private void refresh() { submit(new Command(Action.VIEW,null,0,city,null,null,0,0,"")); }

    @Override public void tick() {
        if (minecraft.player == null || minecraft.getConnection() == null) {
            minecraft.setScreen(null);
            return;
        }
        long time = Util.getMillis();
        if (pending != null && time - sent > 10000) {
            pending = null;
            received = time;
            show(Page.LIST);
            feedback(tr("result.timeout"),WARN);
        } else if (pending == null && time - received > 1000 && available()) {
            if (page == Page.LIST) {
                if (now() >= nextExpiry || time - received > 15000) refresh();
            } else if (selected != null && tab != Tab.HISTORY && now() >= selected.getLong("Expires")) {
                tab = Tab.HISTORY;
                show(Page.LIST);
                feedback(tr("expired"),WARN);
                refresh();
            }
        }
    }

    @Override protected void init() {
        layout = AllianceLayout.calculate(width,height);
        search = field(search,"search",48,searchRect(),"");
        days = field(days,"days",2,daysRect(),"7");
        fee = field(fee,"fee",10,feeRect(),"0");
        note = field(note,"note",160,noteRect(),"");
        search.setResponder(v -> sideScroll=0);
        days.setFilter(v -> v.isEmpty() || v.matches("[0-9]{1,2}"));
        fee.setFilter(v -> v.isEmpty() || v.matches("[0-9]{1,10}"));
        note.setFilter(v -> v.codePoints().noneMatch(c -> c == 0xA7 || Character.isISOControl(c)
                || Character.getType(c)==Character.FORMAT));
        fields();
    }

    private EditBox field(EditBox old, String label, int limit, Rect r, String value) {
        EditBox box = new EditBox(font,r.x()+7,r.y()+7,r.width()-14,12,tr(label));
        box.setMaxLength(limit);
        box.setBordered(false);
        box.setTextColor(TEXT);
        box.setHint(tr(label));
        box.setValue(old == null ? value : old.getValue());
        return addWidget(box);
    }
    private Rect searchRect() { return new Rect(12,57,151,23); }
    private Rect side() { return new Rect(12,87,151,layout.sidebar().bottom()-87); }
    private Rect daysRect() { return layout.split(layout.body().y()+130,0,2); }
    private Rect feeRect() { return layout.split(layout.body().y()+130,1,2); }
    private Rect noteRect() { return layout.row(layout.body().y()+176,24); }
    private boolean cityPicker() { return page == Page.LIST || page == Page.FORM && !counter; }
    private void fields() {
        if (search == null) return;
        search.setVisible(cityPicker());
        for (var box : List.of(days,fee,note)) box.setVisible(page == Page.FORM);
        if (getFocused() instanceof EditBox box && !box.isVisible()) setFocused(null);
    }
    private void show(Page next) {
        page = next;
        scroll = maxScroll = 0;
        hits.clear();
        setFocused(null);
        fields();
    }
    private void back() {
        switch (page) {
            case REVIEW -> show(previous);
            case ESTATES -> show(Page.FORM);
            case BUILDERS -> show(Page.DETAIL);
            case FORM -> show(counter ? Page.DETAIL : Page.LIST);
            case DETAIL -> show(Page.LIST);
            case LIST -> onClose();
        }
    }
    private void choose(UUID id) {
        city = id;
        index();
        if (page == Page.LIST) {
            scroll = 0;
            if (rows.get(tab).isEmpty()) {
                for (var key : Tab.values()) if (!rows.get(key).isEmpty()) { tab = key; break; }
            }
        }
    }

    private void edit(boolean counter) {
        this.counter = counter;
        if (!counter) selected = null;
        template = counter ? Kind.valueOf(selected.getString("Kind")) : Kind.LEASE;
        estate = counter ? uuid(selected,"Estate") : null;
        days.setValue(counter ? String.valueOf(selected.getInt("Days")) : "7");
        fee.setValue(counter ? String.valueOf(selected.getLong("Fee")) : "0");
        note.setValue(counter ? selected.getString("Note") : "");
        show(Page.FORM);
    }
    private void review(Action action, UUID resident, Component hint) {
        boolean draft = action == Action.PROPOSE || action == Action.COUNTER;
        if (draft && problem()!=null) return;
        review = new Command(action, selected == null ? null : uuid(selected,"Id"),
                selected == null ? 0 : selected.getLong("Revision"), action == Action.PROPOSE ? city : resident,
                draft ? template : null, draft && requiresLand() ? estate : null,
                draft ? Integer.parseInt(days.getValue()) : 0, draft ? Long.parseLong(fee.getValue()) : 0,
                draft ? note.getValue().strip() : "");
        previous = page;
        reviewHint = hint;
        readyAt = Util.getMillis()+350;
        show(Page.REVIEW);
    }

    private static String date(long time) { return DATE.format(Instant.ofEpochMilli(time)); }
    private Component remaining(CompoundTag row) {
        long minutes = Math.ceilDiv(row.getLong("Expires") - now(),60_000L);
        if (minutes <= 0) return tr("expired");
        if (minutes < 60) return tr("minutes",minutes);
        if (minutes < 1440) return tr("hours",minutes/60,minutes%60);
        return tr("days_left",minutes/1440,minutes/60%24);
    }
    private void label(GuiGraphics g, Component value, int x, int y, int w, int color) {
        g.drawString(font,fit(font,value,w),x,y,color,false);
    }
    private int wrap(GuiGraphics g, Component value, int y, int color) {
        var row = layout.row(y,0);
        g.drawWordWrap(font,value,row.x()+4,y,row.width()-8,color);
        return y + font.wordWrapHeight(value,row.width()-8) + 7;
    }
    private void surface(GuiGraphics g, Rect r, int color) {
        rounded(g,r.x(),r.y(),r.width(),r.height(),4,color);
    }
    private boolean hover(Rect r) { return r.contains(mx,my) && (clip == null || clip.contains(mx,my)); }
    private void button(GuiGraphics g, Rect r, Component title, boolean enabled, boolean primary, Runnable click) {
        boolean active = enabled && pending == null;
        control(g,new WorldMapUiLayout.Rect(r.x(),r.y(),r.width(),r.height()),false,hover(r),active,primary);
        g.drawCenteredString(font,fit(font,title,r.width()-8),r.x()+r.width()/2,r.y()+(r.height()-8)/2,
                active ? primary ? CommunityPalette.PRIMARY_TEXT : TEXT : CommunityPalette.DISABLED_TEXT);
        if (active) hits.add(new Hit(r,clip,click));
    }
    private void iconButton(GuiGraphics g, Rect r, Icon icon, Runnable click) {
        surface(g,r,hover(r) ? CommunityPalette.SELECTED : RAISED);
        icon.draw(g,r.x()+(r.width()-16)/2,r.y()+(r.height()-16)/2,hover(r),hover(r)?1:0);
        hits.add(new Hit(r,null,click));
    }
    private void drawField(GuiGraphics g, Rect r, EditBox f, float pt) {
        surface(g,r,f.isFocused()?ACCENT:EDGE);
        surface(g,new Rect(r.x()+1,r.y()+1,r.width()-2,r.height()-2),INSET);
        f.render(g,(int)mx,(int)my,pt);
    }
    private void startClip(GuiGraphics g, Rect r) {
        clip = r;
        g.flush();
        var box = layout.screen(r,0);
        g.enableScissor(box.x(),box.y(),box.right(),box.bottom());
    }
    private void finishClip(GuiGraphics g, int position, int max) {
        g.flush();
        g.disableScissor();
        if (max > 0) {
            int height = clip.height();
            int size = Math.max(14,height*height/(height+max));
            int y = clip.y()+(height-size)*position/max;
            g.fill(clip.right()-3,y,clip.right()-1,y+size,ACCENT);
        }
        clip = null;
    }

    @Override public void render(GuiGraphics g, int rawX, int rawY, float pt) {
        mx = layout.localX(rawX);
        my = layout.localY(rawY);
        hits.clear();
        g.fill(0,0,width,height,CommunityPalette.SCRIM);
        g.pose().pushPose();
        g.pose().translate(layout.x(),layout.y(),0);
        g.pose().scale(layout.scale(),layout.scale(),1);
        panel(g,0,0,layout.width(),layout.height());
        heading(g);
        sidebar(g,pt);
        tabs(g);
        var body = layout.body();
        surface(g,body,INSET);
        startClip(g,body);
        int start = body.y()+8-scroll;
        int bottom = switch (page) {
            case LIST -> list(g,start);
            case FORM -> form(g,pt,start);
            case ESTATES, BUILDERS -> options(g,start);
            case DETAIL, REVIEW -> document(g,start);
        };
        maxScroll = Math.max(0,bottom - start + 16 - body.height());
        scroll = Math.min(maxScroll,scroll);
        finishClip(g,scroll,maxScroll);
        footer(g);
        g.pose().popPose();
    }

    private void heading(GuiGraphics g) {
        surface(g,new Rect(12,9,494,40),RAISED);
        Icon.RECEIPT.draw(g,24,21,true,0);
        label(g,title,50,16,165,ACCENT);
        label(g,Component.literal(state.getString("OwnName")),50,32,165,TEXT);
        if (mayor()) {
            label(g,tr("balance"),224,16,127,MUTED);
            label(g,tr("credit",state.getLong("Balance")),224,32,127,TEXT);
        } else label(g,tr("read_only"),224,24,128,MUTED);
        button(g,new Rect(357,16,141,25),tr("new"),mayor() && page == Page.LIST,true,()->edit(false));
        iconButton(g,new Rect(516,13,30,30),Icon.CLOSE,this::onClose);
    }

    private void tabs(GuiGraphics g) {
        if (page == Page.LIST || page == Page.FORM && !counter) {
            for (int i=0;i<4;i++) {
                var t = Tab.values()[i];
                var type = TEMPLATES[i];
                boolean list = page == Page.LIST;
                boolean active = list ? tab == t : template == type;
                var r = layout.tab(i);
                if (hover(r)) surface(g,r,RAISED);
                var value = list ? tr("tab."+key(t),rows.get(t).size()) : tr("kind."+key(type));
                g.drawCenteredString(font,fit(font,value,r.width()-3),r.x()+r.width()/2,r.y()+8,
                        active ? ACCENT : hover(r) ? TEXT : MUTED);
                if (active) underline.draw(g,r.x()+3,r.bottom()-2,r.width()-6);
                if (!active && pending == null) hits.add(new Hit(r,null,()->{
                    if (list) { tab = t; scroll = 0; }
                    else template = type;
                }));
            }
        } else {
            var r = layout.body();
            Icon.RECEIPT.draw(g,r.x()+9,61,true,0);
            Component heading = switch (page) {
                case REVIEW -> tr("review");
                case FORM -> tr("counter");
                case ESTATES -> tr("select_estate");
                case BUILDERS -> tr("builders");
                default -> tr(tab == Tab.HISTORY ? "record" : "terms");
            };
            label(g,heading,r.x()+35,65,r.width()-42,ACCENT);
        }
    }

    private void sidebar(GuiGraphics g, float pt) {
        if (cityPicker()) drawField(g,searchRect(),search,pt);
        else label(g,tr("parties"),20,65,136,MUTED);
        var view = side();
        surface(g,view,INSET);
        startClip(g,view);
        if (cityPicker()) {
            int y = view.y()+5-sideScroll;
            if (page == Page.LIST) {
                cityRow(g,y,tr("all"),null);
                y += 30;
            }
            String text = search.getValue().strip().toLowerCase(Locale.ROOT);
            boolean any = false;
            for (var option : items(state,"Cities")) {
                if (us(option,"Id") || !option.getString("Name").toLowerCase(Locale.ROOT).contains(text)) continue;
                if (y+27 > view.y() && y < view.bottom())
                    cityRow(g,y,Component.literal(option.getString("Name")),uuid(option,"Id"));
                y += 30;
                any = true;
            }
            if (!any) label(g,tr("empty.cities"),22,y+9,131,MUTED);
            sideMax = Math.max(0,y+sideScroll-view.bottom()+2);
            sideScroll = Math.min(sideMax,sideScroll);
            finishClip(g,sideScroll,sideMax);
        } else {
            var doc = documentData();
            int y = view.y()+15;
            for (String key : List.of("Owner","Guest")) {
                Icon.CITY.draw(g,22,y,true,0);
                label(g,tr(key.equals("Owner") ? "owner" : "guest"),43,y+4,116,MUTED);
                label(g,Component.literal(doc.getString(key+"Name")),22,y+26,132,TEXT);
                label(g,tr(us(doc,key)?"our_city":"partner"),22,y+42,132,us(doc,key)?ACCENT:MUTED);
                y += 62;
                g.fill(22,y,152,y+1,EDGE);
                y += 11;
            }
            label(g,tr("term",doc.getInt("Days")),22,y+3,130,TEXT);
            label(g,tr("credit",doc.getLong("Fee")),22,y+22,130,ACCENT);
            if (doc.getLong("Expires") > 0 && tab != Tab.HISTORY)
                label(g,remaining(doc),22,y+42,130,MUTED);
            finishClip(g,0,0);
        }
        if (page == Page.LIST) {
            button(g,layout.sideFooter(0),tr("refresh"),true,false,this::refresh);
            iconButton(g,layout.sideFooter(1),Icon.CHAT_BACK,this::onClose);
        } else button(g,new Rect(12,layout.height()-32,151,22),tr(page == Page.FORM ? "cancel" : "back"),
                true,false,this::back);
    }
    private void cityRow(GuiGraphics g,int y,Component name,UUID id) {
        boolean current = Objects.equals(id,city);
        var r = new Rect(16,y,142,26);
        if (current || hover(r)) surface(g,r,current ? CommunityPalette.SELECTED : RAISED);
        if (current) g.fill(r.x(),y+5,r.x()+2,y+21,ACCENT);
        (id == null ? Icon.ALLIANCE : Icon.CITY).draw(g,r.x()+7,y+5,current || hover(r),0);
        label(g,name,r.x()+27,y+9,r.width()-31,current ? ACCENT : TEXT);
        hits.add(new Hit(r,clip,()->choose(id)));
    }

    private int list(GuiGraphics g,int y) {
        if (!available()) {
            Icon.ACCESS.draw(g,layout.body().x()+14,y+11,true,0);
            String result=state.getString("Result");
            label(g,tr("result."+("busy".equals(result) ? "busy" : "permission".equals(result)
                    ? "city_required" : "unavailable")),layout.body().x()+41,y+14,325,WARN);
            return y+42;
        }
        var list = rows.get(tab);
        boolean history = tab == Tab.HISTORY;
        if (list.isEmpty()) {
            var b = layout.body();
            int center = b.x()+b.width()/2;
            Icon.RECEIPT.draw(g,center-8,y+62,true,0);
            g.drawCenteredString(font,tr("empty."+key(tab)),center,y+94,TEXT);
            Component hint = tr(mayor()?"empty.hint":"empty.read");
            for (var line : font.split(hint,285)) {
                y+=13;
                g.drawCenteredString(font,line,center,y+107,MUTED);
            }
            return y+125;
        }
        for (var entry : list) {
            var r = layout.row(y,62);
            if (r.bottom()>clip.y() && y<clip.bottom()) {
                boolean end = entry.hasUUID("EndBy");
                boolean attention = tab == Tab.INBOX || tab == Tab.ACTIVE && end && !us(entry,"EndBy");
                surface(g,r,hover(r) ? RAISED : SURFACE);
                if (attention) g.fill(r.x(),y+7,r.x()+2,y+55,ACCENT);
                var icon = history ? Icon.RECEIPT : attention ? Icon.NOTIFICATIONS : Icon.PROJECTS;
                icon.draw(g,r.x()+9,y+10,attention || hover(r),0);
                int x = r.x()+34;
                var kind = tr("kind."+entry.getString("Kind").toLowerCase(Locale.ROOT));
                label(g,kind,x,y+9,116,TEXT);
                var detail = history ? tr("action."+entry.getString("Action").toLowerCase(Locale.ROOT))
                        : end ? tr(us(entry,"EndBy") ? "end_wait" : "end_request") : remaining(entry);
                label(g,detail,x+122,y+9,166,attention ? ACCENT : MUTED);
                label(g,tr("pair",entry.getString("OwnerName"),entry.getString("GuestName")),x,y+26,293,TEXT);
                label(g,history ? tr("event",date(entry.getLong("Time")),entry.getString("Actor"))
                        : tr("summary",entry.getInt("Days"),entry.getLong("Fee"),entry.getString("EstateName")),
                        x,y+43,293,MUTED);
                Icon.CHEVRON.draw(g,r.right()-22,y+23,hover(r),0);
                hits.add(new Hit(r,clip,()->{ selected = entry; show(Page.DETAIL); }));
            }
            y += 68;
        }
        return y-6;
    }

    private int form(GuiGraphics g, float pt, int y) {
        int x = layout.row(y,0).x();
        String owner = counter ? selected.getString("OwnerName") : state.getString("OwnName");
        String guest = counter ? selected.getString("GuestName") : name(items(state,"Cities"),city);
        label(g,city == null && !counter ? tr("select_city") : tr("pair",owner,guest),x,y+3,350,ACCENT);
        wrap(g,tr("rule."+key(template)),y+22,TEXT);
        if (requiresLand()) {
            String land = counter ? selected.getString("EstateName") : name(items(state,"Estates"),estate);
            boolean empty = !counter && items(state,"Estates").isEmpty();
            var title = empty ? tr("empty.estates") : estate == null ? tr("select_estate") : tr("estate",land);
            if (counter) label(g,title,x,y+77,347,MUTED);
            else button(g,layout.row(y+66,25),title,!empty,false,()->show(Page.ESTATES));
        } else label(g,tr("no_land"),x,y+76,347,MUTED);
        label(g,tr("days"),daysRect().x(),y+107,168,MUTED);
        label(g,tr("fee"),feeRect().x(),y+107,168,MUTED);
        drawField(g,daysRect(),days,pt);
        drawField(g,feeRect(),fee,pt);
        label(g,tr("note_count",note.getValue().length()),x,y+153,350,MUTED);
        drawField(g,noteRect(),note,pt);
        return wrap(g,tr(counter?"counter_rule":"fee_rule"),y+206,ACCENT);
    }

    private Component problem() {
        if (!counter && (city == null || items(state,"Cities").stream().noneMatch(c -> city.equals(uuid(c,"Id")))))
            return tr("select_city");
        if (requiresLand() && estate == null) return tr("select_estate");
        if (days.getValue().isBlank() || Integer.parseInt(days.getValue()) < 1 || Integer.parseInt(days.getValue())>90)
            return tr("days_error");
        if (fee.getValue().isBlank() || Long.parseLong(fee.getValue())>1_000_000_000L) return tr("fee_error");
        return null;
    }

    private int options(GuiGraphics g, int y) {
        boolean residents = page == Page.BUILDERS;
        var options = items(state,residents?"Residents":"Estates");
        var allowed = new HashSet<UUID>();
        if (residents) {
            for (var row : items(selected,"Builders")) allowed.add(uuid(row,"Id"));
            y = wrap(g,tr("builders_hint"),y+4,MUTED);
        }
        if (options.isEmpty()) return wrap(g,tr(residents?"empty.members":"empty.estates"),y+8,MUTED);
        for (var row : options) {
            UUID id = uuid(row,"Id");
            if (residents && id.equals(minecraft.player.getUUID())) continue;
            var bounds = layout.row(y,35);
            boolean active = residents ? allowed.contains(id) : id.equals(estate);
            var value = row.getString("Name");
            surface(g,bounds,active ? CommunityPalette.SELECTED : SURFACE);
            (active ? Icon.CHECK : residents ? Icon.PROFILE : Icon.HOME).draw(g,bounds.x()+9,y+9,active,0);
            label(g,Component.literal(value),bounds.x()+34,y+13,190,TEXT);
            var action = active ? Action.REVOKE : Action.GRANT;
            button(g,new Rect(bounds.right()-116,y+6,108,23),tr(residents?"verb."+key(action):"select"),
                    true,!active,()->{
                        if (residents) review(action,id,tr("hint."+key(action),value));
                        else { estate = id; show(Page.FORM); }
                    });
            y += 40;
        }
        return y;
    }

    private CompoundTag documentData() {
        if (page == Page.ESTATES) {
            var draft = new CompoundTag();
            draft.putUUID("Owner",state.getUUID("Own"));
            draft.putString("OwnerName",state.getString("OwnName"));
            draft.putString("GuestName",name(items(state,"Cities"),city));
            if (!days.getValue().isBlank()) draft.putInt("Days",Integer.parseInt(days.getValue()));
            if (!fee.getValue().isBlank()) draft.putLong("Fee",Long.parseLong(fee.getValue()));
            return draft;
        }
        if (page != Page.REVIEW || previous != Page.FORM) return selected;
        var doc = counter ? selected.copy() : new CompoundTag();
        if (!counter) {
            doc.putUUID("Owner",state.getUUID("Own"));
            doc.putString("OwnerName",state.getString("OwnName"));
            doc.putUUID("Guest",review.other());
            doc.putString("GuestName",name(items(state,"Cities"),review.other()));
            if (review.estate()!=null) doc.putString("EstateName",name(items(state,"Estates"),review.estate()));
        }
        doc.putString("Kind",review.kind().name());
        doc.putString("Note",review.note());
        doc.putInt("Days",review.days());
        doc.putLong("Fee",review.fee());
        doc.remove("Expires");
        return doc;
    }

    private int document(GuiGraphics g,int y) {
        var doc = documentData();
        var kind = doc.getString("Kind").toLowerCase(Locale.ROOT);
        var owner = doc.getString("OwnerName");
        var guest = doc.getString("GuestName");
        var estateName = doc.getString("EstateName");
        boolean record = page == Page.DETAIL && tab == Tab.HISTORY;
        var stamp = layout.row(y,30);
        surface(g,stamp,RAISED);
        Icon.RECEIPT.draw(g,stamp.x()+8,y+7,true,0);
        label(g,tr("kind."+kind),stamp.x()+32,y+11,144,TEXT);
        var stateLabel = page == Page.REVIEW ? tr("review")
                : tr("state."+doc.getString("Status").toLowerCase(Locale.ROOT));
        label(g,stateLabel,stamp.x()+183,y+11,166,ACCENT);
        y += 40;
        if (record) {
            y = wrap(g,tr("action."+doc.getString("Action").toLowerCase(Locale.ROOT)),y,ACCENT);
            y = wrap(g,tr("event",date(doc.getLong("Time")),doc.getString("Actor")),y,MUTED);
            if (!doc.getString("City").isEmpty()) y = wrap(g,tr("author",doc.getString("City")),y,MUTED);
            if ("relation".equals(kind)) {
                y = wrap(g,tr("pair",owner,guest),y,TEXT);
                return wrap(g,tr("relation_note"),y,MUTED);
            }
        }
        y = wrap(g,tr("direction",owner,guest),y,TEXT);
        if (!estateName.isEmpty()) y = wrap(g,tr("estate",estateName),y,ACCENT);
        y = wrap(g,tr("rule."+kind),y,MUTED);
        y = wrap(g,tr("term",doc.getInt("Days")),y,TEXT);
        y = wrap(g,doc.getLong("Fee") == 0 ? tr("free")
                : tr("payment",guest,owner,doc.getLong("Fee")),y,ACCENT);
        if (doc.getLong("Expires") > 0) {
            if ("PENDING".equals(doc.getString("Status"))) {
                String next = Objects.equals(uuid(doc,"Next"),uuid(doc,"Owner")) ? owner : guest;
                if (!record) y = wrap(g,tr("signed",doc.getBoolean("SignedByUs") ? state.getString("OwnName")
                        : us(doc,"Owner") ? guest : owner),y,VALID);
                y = wrap(g,tr("waiting",next,date(doc.getLong("Expires"))),y,MUTED);
            } else if ("ACTIVE".equals(doc.getString("Status"))) {
                y = wrap(g,tr("until",date(doc.getLong("Expires"))),y,VALID);
                if (doc.hasUUID("EndBy")) y = wrap(g,tr(us(doc,"EndBy") ? "end_wait" : "end_request"),y,WARN);
            }
        }
        if (!doc.getString("Note").isBlank()) y = wrap(g,tr("terms_note",doc.getString("Note")),y,TEXT);
        if (page == Page.REVIEW) {
            g.fill(stamp.x(),y+1,stamp.right(),y+2,EDGE);
            y = wrap(g,reviewHint,y+10,WARN);
        } else if (!record && "MANAGEMENT".equals(doc.getString("Kind")) && "ACTIVE".equals(doc.getString("Status"))) {
            var builders = new StringJoiner(", ");
            for (var row : items(doc,"Builders")) builders.add(row.getString("Name"));
            y = wrap(g,tr("allowed",builders.length()==0 ? "—" : builders.toString()),y,MUTED);
        }
        return y;
    }

    private Rect foot(int i,int count) {
        Rect r = layout.footer();
        int w = (r.width()-(count-1)*6)/count;
        return new Rect(r.x()+i*(w+6),r.y(),w,r.height());
    }
    private void action(GuiGraphics g, int i, int total, Action action, boolean primary) {
        String suffix = action == Action.END && selected.hasUUID("EndBy") ? "confirm_end" : key(action);
        button(g,foot(i,total),tr("verb."+suffix),true,primary,()->review(action,null,tr("hint."+suffix)));
    }
    private void footer(GuiGraphics g) {
        var r = layout.footer();
        if (pending != null) {
            label(g,tr("loading"),r.x(),r.y()+7,r.width(),MUTED);
        } else if (page == Page.REVIEW) {
            boolean bottom = scroll >= maxScroll;
            var verb = review.action() == Action.END && selected.hasUUID("EndBy") ? "confirm_end" : key(review.action());
            button(g,foot(0,2),tr("cancel"),true,false,this::back);
            button(g,foot(1,2),tr(bottom ? "verb."+verb : "scroll"),bottom && Util.getMillis()>=readyAt,
                    true,()->submit(review));
        } else if (page == Page.FORM) {
            var problem = problem();
            if (problem != null) label(g,problem,r.x(),r.y()+7,230,WARN);
            button(g,new Rect(r.right()-137,r.y(),137,r.height()),tr("review"),problem == null,true,()->{
                var a = counter ? Action.COUNTER : Action.PROPOSE;
                review(a,null,tr("hint."+key(a)));
            });
        } else if (page == Page.DETAIL && tab != Tab.HISTORY && mayor()) {
            if (selected.getLong("Expires")<=now()) {
                button(g,r,tr("expired_refresh"),true,false,this::refresh);
            } else if (tab == Tab.INBOX) {
                action(g,0,3,Action.DECLINE,false);
                button(g,foot(1,3),tr("counter"),true,false,()->edit(true));
                action(g,2,3,Action.SIGN,true);
            } else if (tab == Tab.SENT) {
                action(g,0,1,Action.WITHDRAW,false);
            } else {
                boolean manage = us(selected,"Guest") && "MANAGEMENT".equals(selected.getString("Kind"));
                if (manage) button(g,foot(0,2),tr("builders"),true,true,()->show(Page.BUILDERS));
                action(g,manage?1:0,manage?2:1,us(selected,"EndBy")?Action.CANCEL_END:Action.END,false);
            }
        } else if (!available()) {
            label(g,tr("try_refresh"),r.x(),r.y()+7,r.width(),MUTED);
        } else if (status != null && Util.getMillis()<statusUntil) {
            label(g,status,r.x(),r.y()+7,r.width(),statusColor);
        } else {
            var hint = switch (page) {
                case LIST -> tr(mayor()?"list_hint":"empty.read");
                case ESTATES -> tr("estate_hint");
                case BUILDERS -> tr("builders_short");
                default -> tr("revision",selected.getLong("Revision"));
            };
            label(g,hint,r.x(),r.y()+7,r.width(),MUTED);
        }
        if (status != null && Util.getMillis()<statusUntil && statusColor==WARN && page != Page.LIST) {
            var warning = new Rect(12,9,494,40);
            surface(g,warning,RAISED);
            label(g,status,23,25,472,WARN);
        }
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        if (button != 0) return false;
        double px = layout.localX(x), py = layout.localY(y);
        if (pending == null) {
            for (var field : List.of(search,days,fee,note)) {
                if (!field.isVisible()) continue;
                if (px>=field.getX()-7 && px<field.getX()+field.getWidth()+7
                        && py>=field.getY()-7 && py<field.getY()+16) {
                    setFocused(field);
                    field.setFocused(true);
                    field.mouseClicked(Math.clamp(px,field.getX(),field.getX()+field.getWidth()-1),field.getY()+5,button);
                    return true;
                }
            }
        }
        setFocused(null);
        for (int i=hits.size()-1;i>=0;i--) {
            var hit = hits.get(i);
            if (hit.bounds().contains(px,py) && (hit.clip()==null || hit.clip().contains(px,py))) {
                if (pending == null) {
                    CommunityFx.sound("click");
                    hit.action().run();
                }
                return true;
            }
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        double px = layout.localX(x), py = layout.localY(y);
        int delta = (int)Math.round(29*dy);
        if (cityPicker() && side().contains(px,py)) sideScroll = Math.clamp(sideScroll-delta,0,sideMax);
        else if (page!=Page.FORM && layout.body().contains(px,py)) scroll = Math.clamp(scroll-delta,0,maxScroll);
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy) {
        return getFocused() instanceof EditBox f && f.isVisible()
                && f.mouseDragged(layout.localX(x),layout.localY(y),b,dx/layout.scale(),dy/layout.scale());
    }
    @Override public boolean keyPressed(int code,int scan,int mods) {
        if (code==256) {
            if (pending == null) back();
            else onClose();
            return true;
        }
        if (pending == null && getFocused()==null && page != Page.FORM) {
            if (code==267 || code==264) { scroll=Math.min(maxScroll,scroll+(code==267?160:28)); return true; }
            if (code==266 || code==265) { scroll=Math.max(0,scroll-(code==266?160:28)); return true; }
        }
        return pending!=null || super.keyPressed(code,scan,mods);
    }
    @Override public boolean charTyped(char c,int mods) { return pending!=null || super.charTyped(c,mods); }
    @Override public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
