package com.example.examplemod.client.screen;

import com.example.examplemod.client.BankClient;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.BankOverview.Contact;
import com.example.examplemod.client.screen.SocialHubLayout.Rect;
import com.example.examplemod.economy.BankBook;
import com.example.examplemod.economy.BankBook.Action;
import com.example.examplemod.network.BankRequest;
import com.example.examplemod.network.BankState;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.example.examplemod.client.screen.WorldMapChrome.*;

public final class BankScreen extends CommunityPage {
    static final int PERSONAL = 0xff394332, MINT = 0xffbadb92;
    private static final int GOLD = 0xffffce83, BRONZE = 0xff513b24, GRAPHITE = 0xff24231f;
    private static final int RAISED = 0xff36342d, INSET = 0xff1c1b18, EDGE = 0xff585244;
    private static final int TEXT = 0xfff2eddd, MUTED = 0xffc2bbab;
    private static final int CITY = 4;
    private static final String[] TABS = {"personal", "transfer", "requests", "history", "treasury"};
    private static final int[] ORDER = {0, CITY, 1, 2, 3};
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm")
            .withZone(ZoneId.systemDefault());
    private enum Form { NONE, CREATE, EDIT, MOVE, CITY_DEPOSIT, CITY_WITHDRAW }
    private record Review(Contact recipient, long amount, UUID debit, String memo, boolean request) {}

    private CompoundTag state = new CompoundTag();
    private BankOverview overview = BankOverview.read(state);
    private final BankMotion motion = new BankMotion();
    private UUID pending, selected, source, resolvePeer;
    private Contact peer;
    private long sent, updated, confirmRevision;
    private Action action;
    private boolean choosingSource, requesting, moveOut;
    private int tab, contactOffset;
    private Form form = Form.NONE;
    private String result = "loading";
    private EditBox name, amount, note;
    private Runnable confirmation;
    private Component confirmTitle;
    private Review review;
    private List<Contact> online = List.of();
    private long contactUpdate;

    private BankScreen(Screen parent, UUID peer) {
        super(parent, "center");
        resolvePeer = peer;
        tab = peer == null ? 0 : 1;
        motion.select(slot(tab));
    }

    private static int slot(int tab) {
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i] == tab) return i;
        throw new IllegalArgumentException("Bank tab");
    }

    Component tabLabel() {
        return tr(TABS[tab]);
    }

    String tabName() {
        return "FINANCES." + TABS[tab];
    }

    static void resume(Screen parent, String name) {
        var page = new BankScreen(parent, null);
        for (int i = 0; i < TABS.length; i++) {
            if (name.equals("FINANCES." + TABS[i])) page.tab = i;
        }
        page.motion.select(slot(page.tab));
        SocialHubScreen.show(parent, page, SocialHubScreen.Section.FINANCES);
    }

    static void openNotice(Screen parent, String kind) {
        var page = new BankScreen(parent, null);
        page.tab = switch (kind) {
            case "cr_deposit", "cr_withdraw" -> CITY;
            case "cr_in", "cr_out" -> 3;
            default -> 2;
        };
        page.motion.select(slot(page.tab));
        SocialHubScreen.show(parent, page, SocialHubScreen.Section.FINANCES);
    }

    public static Component tr(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.bank." + key, args);
    }

    public static void open(Screen parent, UUID peer) {
        SocialHubScreen.show(parent, new BankScreen(parent, peer), SocialHubScreen.Section.FINANCES);
    }

    @Override protected void init() {
        super.init();
        name = field(96, name, "recipient");
        amount = field(19, amount, "amount");
        amount.setFilter(value -> value.isEmpty() || value.matches("[0-9]{1,19}"));
        note = field(96, note, "note");
        name.setResponder(value -> { peer = null; contactOffset = 0; });
        if (pending == null && confirmation == null) {
            if (resolvePeer != null) send(Action.RESOLVE, null, null, resolvePeer, 0, 0, "", 0);
            else refresh();
        }
    }

    private EditBox field(int max, EditBox old, String label) {
        // The bank is rendered in page coordinates. Only CommunityPage clips in screen coordinates.
        var field = new EditBox(font, 0, 0, 328, 23, tr(label)) {
            @Override public int getInnerWidth() { return getWidth() - 10; }
            @Override public void onClick(double x, double y) { super.onClick(x - 5, y); }
        };
        field.setBordered(false);
        field.setTextColor(TEXT);
        field.setTextColorUneditable(MUTED);
        field.setMaxLength(max);
        if (old != null) field.setValue(old.getValue());
        addWidget(field);
        return field;
    }

    public static void accept(BankState response) {
        var data = response.data();
        if (!data.hasUUID("Request")) return;
        var page = SocialHubScreen.find(BankScreen.class, p -> data.getUUID("Request").equals(p.pending));
        if (page != null) page.receive(data);
    }

    private void receive(CompoundTag data) {
        pending = null;
        updated = Util.getMillis();
        result = data.getString("Result");
        boolean success = result.equals("ok") || result.equals("duplicate");
        boolean lostSource = false;
        if (data.contains("Wallet")) {
            var previousCity = treasury();
            state = data;
            overview = BankOverview.read(data);
            if (tab == CITY && previousCity.hasUUID("Id") && treasury().hasUUID("Id")
                    && previousCity.getUUID("Id").equals(treasury().getUUID("Id")))
                motion.balance(previousCity.getLong("Balance"), treasury().getLong("Balance"));
            if (tab == CITY && form != Form.NONE && (!treasury().hasUUID("Id")
                    || !previousCity.hasUUID("Id") || !previousCity.getUUID("Id").equals(treasury().getUUID("Id"))
                    || form == Form.CITY_WITHDRAW && !treasury().getBoolean("CanWithdraw"))) {
                resetForm();
                result = "permission";
            }
            if (source != null && account(source) == null) {
                source = null;
                lostSource = true;
            }
            if (selected != null && account(selected) == null) {
                selected = null;
                if (form == Form.EDIT || form == Form.MOVE) resetForm();
            }
        }
        if (action == Action.RESOLVE) {
            boolean fromProfile = resolvePeer != null;
            resolvePeer = null;
            if (data.hasUUID("Resolved")) {
                UUID recipient = data.getUUID("Resolved");
                String resolved = ClientPlayerNames.display(recipient,data.getString("ResolvedName"));
                if (resolved.equals(ClientPlayerNames.unknown())) {
                    result = "unknown";
                    return;
                }
                choose(new Contact(recipient,resolved));
                if (lostSource && !requesting) result = "stale";
                else if (!fromProfile) confirmTransfer();
            }
            return;
        }
        if (action == Action.VIEW) {
            if (lostSource) result = "stale";
            return;
        }
        // Transfers and request status sounds are played once by the receipt, even with the page closed.
        if (!success) CommunityFx.sound("error");
        else if (result.equals("ok") && (form == Form.MOVE || action == Action.CREATE
                || action == Action.EDIT || action == Action.CLOSE)) CommunityFx.sound("success");
        if (!success) return;
        if (action == Action.CREATE) selected = data.getUUID("Request");
        if (result.equals("ok")) {
            if (action == Action.REQUEST) result = "requested";
            if (action == Action.DECLINE) result = "declined";
            if (action == Action.CANCEL) result = "cancelled";
            if (action == Action.PAY_REQUEST) result = "paid";
            if (action == Action.CITY_DEPOSIT) result = "city_deposit";
            if (action == Action.CITY_WITHDRAW) result = "city_withdraw";
            if (action == Action.TRANSFER)
                result = form == Form.MOVE ? "moved" : "sent";
        }
        if (action == Action.REQUEST) {
            tab = 2;
            motion.select(slot(tab));
        }
        resetForm();
        scroll = 0;
    }

    private void refresh() {
        send(Action.VIEW, null, null, null, 0, 0, "", 0);
    }

    private void send(Action action, UUID source, UUID destination, UUID peer, long value, long goal, String text, int kind) {
        if (pending != null || minecraft.getConnection() == null) return;
        pending = UUID.randomUUID();
        this.action = action;
        sent = Util.getMillis();
        long revision = confirmation == null ? state.getLong("Revision") : confirmRevision;
        PacketDistributor.sendToServer(new BankRequest(pending, revision, action, source, destination,
                peer, value, goal, text, kind, false));
    }

    @Override public void tick() {
        if (!SocialHubScreen.unobstructed(this)) return;
        long now = Util.getMillis();
        if (pending != null && now - sent > 8000) {
            pending = null;
            resolvePeer = null;
            result = "timeout";
            if (action != Action.VIEW) CommunityFx.sound("error");
            updated = now;
        }
        if (pending == null && confirmation == null && !choosingSource && form == Form.NONE
                && now - updated > 4000) refresh();
        if (tab == 1 && now >= contactUpdate && minecraft.getConnection() != null) {
            online = minecraft.getConnection().getListedOnlinePlayers().stream()
                    .map(p -> new Contact(p.getProfile().getId(),ClientPlayerNames.online(p)))
                    .filter(contact -> !contact.name().equals(ClientPlayerNames.unknown()))
                    .sorted(Comparator.comparing(Contact::name, String.CASE_INSENSITIVE_ORDER)).toList();
            contactUpdate = now + 1000;
        }
    }

    private long value() {
        try { return Long.parseLong(amount.getValue()); }
        catch (NumberFormatException e) { return -1; }
    }

    private void resetForm() {
        form = Form.NONE;
        name.setValue("");
        amount.setValue("");
        note.setValue("");
        requesting = false;
        focus(null);
        clearHits();
    }

    private void select(int next) {
        if (tab != next || form != Form.NONE) resetForm();
        if (next == CITY && tab != CITY) CommunityFx.sound("bank_open");
        tab = next;
        motion.select(slot(next));
        transition();
        if (next == 1) focus(peer == null ? name : amount);
    }

    private void focus(EditBox input) {
        for (var field : List.of(name, amount, note)) field.setFocused(field == input);
        setFocused(input);
    }

    private CompoundTag account(UUID id) {
        for (Tag raw : state.getList("Accounts", 10)) {
            var a = (CompoundTag) raw;
            if (a.getUUID("Id").equals(id)) return a;
        }
        return null;
    }

    private Component accountName(UUID id) {
        return id == null ? tr("primary") : Component.literal(account(id).getString("Name"));
    }

    private long balance(UUID id) {
        return id == null ? state.getLong("Wallet") : account(id).getLong("Balance");
    }

    private boolean ready() { return state.contains("Wallet") && pending == null; }
    private static String cr(long value) { return BankClient.money(value) + " CR"; }

    private void figure(GuiGraphics g, String value, int x, int y, int width, float scale, int color) {
        float size = Math.min(scale, width / (float) Math.max(1, font.width(value)));
        g.pose().pushPose();
        g.pose().translate(x, y + (scale - size) * font.lineHeight / 2, 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, value, 0, 0, color, false);
        g.pose().popPose();
    }

    private void face(GuiGraphics g, UUID id, int x, int y, int size) {
        var connection = minecraft.getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(id);
        PlayerFaceRenderer.draw(g, info == null ? DefaultPlayerSkin.get(id) : info.getSkin(), x, y, size);
    }

    private void drawHeader(GuiGraphics g) {
        if (tab == CITY) {
            var city = treasury();
            boolean member = city.hasUUID("Id");
            rounded(g, 12, 10, 428, 64, 7, BRONZE);
            SocialHubIcons.Icon.CITY.draw(g, 24, 19, true, 0);
            var title = member ? tr("city_account", city.getString("Name")) : tr("treasury");
            text(g, title, 47, 23, 291, GOLD);
            figure(g, member ? cr(city.getLong("Balance")) : "— CR", 26, 43, 188, 1.85f, TEXT);
            if (member) motion.treasury(g, font);
            hint(new Rect(12, 10, 428, 64), title.copy().append(" · ").append(tr("city_hint")));
            drawMetric(g, 448, BankIcons.Icon.LOCK, "reserved", member ? cr(city.getLong("Reserved")) : "— CR",
                    GOLD, tr("reserve_hint"));
            return;
        }
        boolean paying = tab == 2 || tab == 1 && !requesting;
        UUID id = paying ? source : null;
        boolean loaded = state.contains("Wallet");
        int width = paying ? 596 : 260;
        rounded(g, 12, 10, width, 64, 7, PERSONAL);
        BankIcons.draw(g, id == null ? BankIcons.Icon.CARD : BankIcons.Icon.SAVINGS, 24, 19);
        Component caption = paying ? tr("source", accountName(id)) : tr("available_primary");
        text(g, caption, 47, 23, paying ? 392 : 216, MINT);
        figure(g, loaded ? cr(balance(id)) : "— CR", 26, 43, width - (paying ? 160 : 28), 1.85f, TEXT);
        hint(new Rect(12, 10, width, 64), paying ? caption : tr("primary_hint"));
        if (paying) {
            button(g, new Rect(463, 28, 132, 28), tr("choose"), SocialHubIcons.Icon.EXPAND, () -> {
                focus(null);
                clearHits();
                choosingSource = true;
            }, ready() && !state.getList("Accounts", 10).isEmpty(), false);
        } else {
            drawMetric(g, 280, BankIcons.Icon.SAVINGS, "saved", loaded ? overview.savings() + " CR" : "— CR",
                    MINT, tr("saved_hint"));
            drawMetric(g, 448, BankIcons.Icon.LOCK, "reserved", loaded ? cr(state.getLong("ProjectReserved")) : "— CR",
                    GOLD, tr("reserve_hint"));
        }
    }

    private void drawMetric(GuiGraphics g, int x, BankIcons.Icon icon, String label, String value, int color, Component tip) {
        rounded(g, x, 10, 160, 64, 6, RAISED);
        BankIcons.draw(g, icon, x + 10, 19);
        text(g, tr(label), x + 32, 23, 124, MUTED);
        figure(g, value, x + 12, 45, 136, 1.3f, color);
        hint(new Rect(x, 10, 160, 64), tip.copy().append(" · ").append(value));
    }

    private void drawSourcePicker(GuiGraphics g) {
        clearHits();
        var accounts = state.getList("Accounts",10);
        var picker = new BankSourceLayout(layout.height(),accounts.size());
        g.fill(0,0,CommunityV2Layout.WIDTH,layout.height(),0xC0090F11);
        var box = picker.panel();
        rounded(g, box.x(), box.y(), box.width(), box.height(), 6, GRAPHITE);
        text(g,tr("debit"),box.x()+14,box.y()+13,box.width()-28,ACCENT);
        for (int i=0;i<=accounts.size();i++) {
            UUID id = i == 0 ? null : accounts.getCompound(i-1).getUUID("Id");
            var r = picker.option(i);
            boolean current = Objects.equals(id,source);
            var icon = current ? SocialHubIcons.Icon.CHECK : id == null ? SocialHubIcons.Icon.BANK : SocialHubIcons.Icon.SAVINGS;
            Component label = tr("source_details",accountName(id),BankClient.money(balance(id)));
            button(g,r,label,icon,()->{
                source = id;
                choosingSource = false;
                clearHits();
            },true,current);
            hint(r,label);
        }
        button(g,picker.cancel(),tr("cancel"),()->{choosingSource=false;clearHits();},true,false);
    }

    @Override protected void draw(GuiGraphics g, float partial) {
        for (var field : List.of(name, amount, note)) field.setVisible(false);
        rounded(g, 0, 0, CommunityV2Layout.WIDTH, layout.height(), 6, EDGE);
        rounded(g, 1, 1, CommunityV2Layout.WIDTH - 2, layout.height() - 2, 5, GRAPHITE);
        drawHeader(g);
        motion.tabHover.beginFrame();
        for (int slot = 0; slot < ORDER.length; slot++) {
            int i = ORDER[slot];
            var r = layout.tab(slot, ORDER.length);
            var label = tr(TABS[i]);
            var icon = i == CITY ? SocialHubIcons.Icon.CITY : i == 0 ? SocialHubIcons.Icon.BANK : SocialHubIcons.buttonIcon(label);
            if (i == 2 && overview.incoming() > 0) label = label.copy().append("  " + overview.incoming());
            if (r.contains(mx, my)) rounded(g, r.x(), r.y(), r.width(), r.height(), 4, RAISED);
            int x = r.x() + (r.width() - font.width(label) - 22) / 2;
            boolean over = pending == null && r.contains(mx, my);
            var bounds = new WorldMapUiLayout.Rect(r.x(), r.y(), r.width(), r.height());
            icon.draw(g, x, r.y() + 5, tab == i || over, motion.tabHover.amount(bounds, over));
            text(g, label, x + 22, r.y() + 9, r.width() - 22, tab == i ? GOLD : MUTED);
            if (pending == null) buttonArea(r, () -> select(i));
        }
        motion.underline(g, layout, ORDER.length);
        clip(g);
        if (!state.contains("Wallet")) text(g, tr("result." + result), 28, body().y() + 22, 550, MUTED);
        else if (tab == CITY) drawTreasury(g, partial);
        else if (form != Form.NONE || tab == 1) drawForm(g, partial);
        else if (tab == 0) drawAccounts(g);
        else if (tab == 2) drawRequests(g);
        else drawHistory(g, 0, 100);
        unclip(g);

        button(g, new Rect(14, layout.height() - 31, 102, 23), tr(form == Form.NONE ? "back" : "cancel"), () -> {
            if (form == Form.NONE) onClose();
            else select(tab);
        }, pending == null || form == Form.NONE, false);
        var status = new Rect(122, layout.height() - 31, 364, 23);
        var message = pending != null && action != Action.VIEW ? tr("result.loading")
                : tr("result." + result, cr(state.getLong("Maximum")));
        boolean success = switch (result) {
            case "ok", "loading", "sent", "requested", "paid", "declined", "cancelled", "moved",
                 "duplicate", "city_deposit", "city_withdraw" -> true;
            default -> false;
        };
        text(g, message, status.x() + 4, status.y() + 7, status.width() - 8, success ? MUTED : WARNING);
        hint(status, message);
        var right = new Rect(492, layout.height() - 31, 114, 23);
        if (tab == 1 && body().height() < 244 && state.contains("Wallet"))
            button(g, right, tr("continue"), this::resolve, ready(), true);
        else button(g, right, tr("refresh"), this::refresh, pending == null, false);
        if (choosingSource) drawSourcePicker(g);
        if (confirmation != null) drawConfirmation(g);
    }

    private CompoundTag treasury() {
        return state.getCompound("CityTreasury");
    }

    private void drawTreasury(GuiGraphics g, float partial) {
        var city = treasury();
        int y = body().y() - scroll;
        if (!city.hasUUID("Id")) {
            SocialHubIcons.Icon.CITY.draw(g, 28, y + 14, true, 0);
            text(g, tr(state.getBoolean("HasCity") ? "city_unavailable" : "no_city"), 54, y + 18, 535, TEXT);
            text(g, tr("city_hint"), 54, y + 40, 535, MUTED);
            return;
        }
        if (form != Form.NONE) {
            content = 192;
            boolean withdraw = form == Form.CITY_WITHDRAW;
            drawCityBalances(g, y, withdraw);
            labelField(g, amount, tr("amount"), 28, y + 67, 328, partial);
            shortcuts(g, y + 110, null);
            String problem = amount.getValue().isBlank() ? "" : cityError();
            Component message = problem.isEmpty() ? tr("limit_hint", cr(state.getLong("Maximum")))
                    : tr("result." + problem, cr(state.getLong("Maximum")));
            text(g, message, 28, y + 144, 328, problem.isEmpty() ? MUTED : WARNING);
            g.drawWordWrap(font, tr(withdraw ? "withdraw_hint" : "deposit_hint"), 382, y + 81, 206, MUTED);
            button(g, new Rect(382, y + 131, 206, 29), tr("continue"), this::confirmCity,
                    ready() && value() > 0 && problem.isEmpty(), true);
            return;
        }
        boolean admin = city.getBoolean("CanWithdraw");
        button(g, new Rect(16, y, 286, 30), tr("to_city"), SocialHubIcons.Icon.CITY,
                () -> startCity(Form.CITY_DEPOSIT), ready(), true);
        var withdraw = new Rect(312, y, 292, 30);
        button(g, withdraw, tr("from_city"), SocialHubIcons.Icon.BANK,
                () -> startCity(Form.CITY_WITHDRAW), ready() && admin, false);
        if (!admin) hint(withdraw, tr("withdraw_role"));
        text(g, tr(admin ? "city_hint" : "withdraw_role"), 22, y + 41, 570, MUTED);
        text(g, tr("city_history"), 22, y + 67, 565, GOLD);
        drawHistory(g, 84, 50);
    }

    private void startCity(Form next) {
        resetForm();
        form = next;
        transition();
        focus(amount);
    }

    private String cityError() {
        boolean withdraw = form == Form.CITY_WITHDRAW;
        var city = treasury();
        if (!city.hasUUID("Id") || withdraw && !city.getBoolean("CanWithdraw")) return "permission";
        long wallet = balance(null), funds = city.getLong("Balance");
        String error = BankOverview.error(value(), state.getLong("Maximum"), withdraw ? funds : wallet, false);
        if (!error.isEmpty()) return error;
        return (withdraw ? wallet : funds) > Long.MAX_VALUE - value() ? "overflow" : "";
    }

    private void drawCityBalances(GuiGraphics g, int y, boolean withdraw) {
        long change = cityError().isEmpty() ? value() : 0;
        for (int i = 0; i < 2; i++) {
            boolean city = i == 0 ? withdraw : !withdraw;
            int x = i == 0 ? 16 : 330;
            long current = city ? treasury().getLong("Balance") : balance(null);
            long after = current + (i == 0 ? -change : change);
            rounded(g, x, y, 274, 58, 5, city ? BRONZE : PERSONAL);
            var title = city ? tr("city_account", treasury().getString("Name")) : tr("primary");
            text(g, title, x + 12, y + 8, 250, city ? GOLD : MINT);
            figure(g, cr(current), x + 12, y + 23, 250, 1.25f, TEXT);
            if (change > 0) text(g, tr("after", cr(after)), x + 12, y + 41, 250, TEXT);
            hint(new Rect(x, y, 274, 58), title.copy().append(" · ").append(cr(current)));
        }
        BankMotion.flow(g, y, change > 0 && confirmation == null);
    }

    private void confirmCity() {
        String problem = cityError();
        if (!problem.isEmpty()) {
            result = problem;
            return;
        }
        var city = treasury();
        UUID id = city.getUUID("Id");
        boolean withdraw = form == Form.CITY_WITHDRAW;
        long amount = value(), funds = city.getLong("Balance");
        Action operation = withdraw ? Action.CITY_WITHDRAW : Action.CITY_DEPOSIT;
        confirm(tr(withdraw ? "from_city" : "to_city"), () ->
                send(operation, null, id, null, amount, funds, "", 0));
    }

    private void drawAccounts(GuiGraphics g) {
        int y = body().y() - scroll;
        button(g, new Rect(16, y, 186, 30), tr("send_money"), () -> select(1), ready(), true);
        button(g, new Rect(210, y, 186, 30), tr("request_money"), () -> {
            select(1);
            requesting = true;
        }, ready(), false);
        var accounts = state.getList("Accounts", 10);
        button(g, new Rect(404, y, 200, 30), tr("create"), () -> {
            resetForm();
            form = Form.CREATE;
            transition();
            focus(name);
        }, ready() && accounts.size() < 8, false);

        int offset = 42;
        for (int i = 0; i < accounts.size(); i += 2) {
            var pair = row(offset, 68);
            boolean expanded = false;
            for (int j = 0; j < 2 && i + j < accounts.size(); j++) {
                var a = accounts.getCompound(i + j);
                UUID id = a.getUUID("Id");
                boolean active = id.equals(selected);
                expanded |= active;
                var r = new Rect(pair.x() + j * 298, pair.y(), 290, 68);
                rounded(g, r.x(), r.y(), r.width(), r.height(), 5, active ? PERSONAL : r.contains(mx, my) ? RAISED : INSET);
                BankIcons.draw(g, BankIcons.Icon.SAVINGS, r.x() + 9, r.y() + 6);
                text(g, accountName(id), r.x() + 32, r.y() + 10, 225, TEXT);
                (active ? SocialHubIcons.Icon.COLLAPSE : SocialHubIcons.Icon.EXPAND)
                        .draw(g, r.right() - 24, r.y() + 6, active, 0);
                long saved = a.getLong("Balance"), goal = a.getLong("Goal");
                figure(g, cr(saved), r.x() + 12, r.y() + 30, 260, 1.35f, MINT);
                var tip = accountName(id).copy().append(" · ");
                if (goal > 0) {
                    int progress = (int) (154 * Math.min(1, saved / (double) goal));
                    rounded(g, r.x() + 12, r.y() + 54, 154, 4, 2, EDGE);
                    if (progress > 0) g.fill(r.x() + 12, r.y() + 54, r.x() + 12 + progress, r.y() + 58, MINT);
                    text(g, tr("goal_short", cr(goal)), r.x() + 175, r.y() + 52, 107, MUTED);
                    tip.append(tr("goal", BankClient.money(saved), BankClient.money(goal)));
                } else {
                    text(g, tr("savings"), r.x() + 12, r.y() + 51, 264, MUTED);
                    tip.append(cr(saved));
                }
                hint(r, tip.append(" · ").append(tr(active ? "collapse" : "manage")));
                if (ready()) buttonArea(r, () -> {
                    selected = active ? null : id;
                    if (!active) scroll += Math.max(0, r.bottom() + 36 - body().bottom());
                    clearHits();
                });
            }
            offset += 76;
            if (expanded) {
                drawManagement(g, row(offset, 25), selected);
                offset += 35;
            }
        }

        var reserves = state.getList("Reserves", 10);
        if (!reserves.isEmpty()) {
            for (Tag raw : reserves) {
                var t = (CompoundTag) raw;
                var r = row(offset, 27);
                button(g, r, tr("source_details", t.getString("Title"), BankClient.money(t.getLong("Amount"))),
                        SocialHubIcons.Icon.PROJECTS, () -> ProjectWorkspaceScreen.open(this, t.getUUID("Id")), ready(), false);
                hint(r, tr("project_reserved", BankClient.money(t.getLong("Amount"))).copy().append(" · ").append(t.getString("Title")));
                offset += 33;
            }
            offset += 6;
        }
        text(g, tr("recent_activity"), 18, y + offset + 5, 400, TEXT);
        drawHistory(g, offset + 23, 3);
    }

    private void drawManagement(GuiGraphics g, Rect r, UUID id) {
        var a = account(id);
        button(g, new Rect(16, r.y(), 138, 25), tr("deposit"), () -> move(false), ready(), false);
        button(g, new Rect(161, r.y(), 144, 25), tr("withdraw"), () -> move(true), ready(), false);
        button(g, new Rect(312, r.y(), 144, 25), tr("edit"), () -> {
            resetForm();
            form = Form.EDIT;
            name.setValue(a.getString("Name"));
            if (a.getLong("Goal") > 0) amount.setValue(Long.toString(a.getLong("Goal")));
            transition();
            focus(name);
        }, ready(), false);
        var close = new Rect(463, r.y(), 141, 25);
        button(g, close, tr("close"), () -> confirm(tr("confirm_close", a.getString("Name")),
                () -> send(Action.CLOSE, id, null, null, 0, 0, "", 0)), ready() && balance(id) == 0, false);
        if (balance(id) > 0) hint(close, tr("result.not_empty"));
    }

    private void move(boolean out) {
        resetForm();
        moveOut = out;
        form = Form.MOVE;
        transition();
        focus(amount);
    }

    private void drawHistory(GuiGraphics g, int offset, int limit) {
        var entries = (tab == CITY ? treasury() : state).getList("History", 10);
        if (entries.isEmpty()) {
            var r = row(offset, 53);
            BankIcons.draw(g, BankIcons.Icon.RECEIPT, 24, r.y() + 15);
            text(g, tr(tab == CITY ? "no_city_history" : "no_history"), 50, r.y() + 19, 526, MUTED);
        }
        for (int i = 0; i < Math.min(entries.size(), limit); i++) {
            var t = entries.getCompound(i);
            var r = row(offset + i * 55, 54);
            if (r.bottom() < body().y() || r.y() > body().bottom()) continue;
            long delta = t.getLong("Amount");
            boolean player = tab != CITY && t.hasUUID("Peer");
            Component kind = tr("entry." + t.getString("Kind"));
            String memo = t.getString("Note");
            if (tab == CITY && !memo.isBlank()
                    && (t.getString("Kind").equals("contribution") || t.getString("Kind").equals("withdrawal")))
                memo = ClientPlayerNames.display(null,memo);
            String peerName = player ? ClientPlayerNames.display(t.getUUID("Peer"),t.getString("Name")) : "";
            g.fill(24, r.bottom() - 1, 596, r.bottom(), RAISED);
            if (player) face(g, t.getUUID("Peer"), 24, r.y() + 13, 26);
            else BankIcons.draw(g, BankIcons.Icon.RECEIPT, 29, r.y() + 18);
            text(g, player ? Component.literal(peerName) : kind, 62, r.y() + 10, 310, TEXT);
            String details = player ? kind.getString() + (memo.isBlank() ? "" : " · ") + memo : memo;
            text(g, Component.literal(details), 62, r.y() + 30, 310, MUTED);
            if (delta != 0) {
                String change = (delta > 0 ? "+" : "") + cr(delta);
                figure(g, change, 596 - Math.min(210, font.width(change)), r.y() + 10, 210, 1, delta > 0 ? MINT : GOLD);
            }
            String date = DATE.format(Instant.ofEpochMilli(t.getLong("Time"))) + " · #" + t.getUUID("Id").toString().substring(0, 8);
            text(g, Component.literal(date), 596 - font.width(date), r.y() + 30, 210, MUTED);
            Component tip = Component.literal(details + " · " + t.getUUID("Id"));
            if (player) {
                tip = tr("send_again", peerName).copy().append("\n").append(tip);
                if (ready()) buttonArea(r, () -> {
                    select(1);
                    choose(new Contact(t.getUUID("Peer"), peerName));
                });
            }
            hint(r, tip);
        }
    }

    private void drawRequests(GuiGraphics g) {
        int y = 0;
        for (Tag raw : state.getList("Requests", 10)) {
            var t = (CompoundTag) raw;
            boolean incoming = t.getBoolean("Incoming"), open = t.getString("State").equals("OPEN");
            UUID id = t.getUUID("Id");
            UUID peerId = t.getUUID("Peer");
            var recipient = new Contact(peerId,ClientPlayerNames.display(peerId,t.getString("Name")));
            long amountDue = t.getLong("Amount");
            var r = row(y, open ? 96 : 63);
            y += r.height() + 8;
            if (r.bottom() < body().y() || r.y() > body().bottom()) continue;
            rounded(g, r.x(), r.y(), r.width(), r.height(), 5, INSET);
            g.fill(r.x() + 1, r.y() + 10, r.x() + 3, r.bottom() - 10, incoming ? GOLD : MINT);
            face(g, recipient.id(), 30, r.y() + 13, 26);
            text(g, tr(incoming ? "incoming" : "outgoing", recipient.name()), 66, r.y() + 10, 310, TEXT);
            text(g, Component.literal(t.getString("Note")), 66, r.y() + 27, 515, MUTED);
            text(g, tr("state." + t.getString("State").toLowerCase(Locale.ROOT)), 66, r.y() + 44, 500, MUTED);
            figure(g, cr(amountDue), 594 - font.width(cr(amountDue)), r.y() + 10, 195, 1, incoming ? GOLD : MINT);
            hint(r, Component.literal(recipient.name()+"\n"+t.getString("Note")));
            if (!open) continue;
            if (incoming) {
                UUID debit = source;
                button(g, new Rect(30, r.y() + 62, 160, 25), tr("decline"), () ->
                        confirm(tr("confirm_decline"), () -> send(Action.DECLINE, null, id, null, 0, 0, "", 0)), ready(), false);
                var pay = new Rect(200, r.y() + 62, 390, 25);
                String problem = recipient.name().equals(ClientPlayerNames.unknown()) ? "unknown" : error(amountDue, debit, false);
                button(g, pay, tr("pay_from", accountName(debit)), () -> {
                    confirm(tr("send_money"), () -> send(Action.PAY_REQUEST, debit, id, null, 0, 0, "", 0));
                    review = new Review(recipient, amountDue, debit, t.getString("Note"), false);
                }, ready() && problem.isEmpty(), true);
                if (!problem.isEmpty()) hint(pay, tr("result." + problem, cr(state.getLong("Maximum"))));
            } else {
                button(g, new Rect(30, r.y() + 62, 220, 25), tr("cancel_request"), () ->
                        confirm(tr("confirm_cancel"), () -> send(Action.CANCEL, null, id, null, 0, 0, "", 0)), ready(), false);
            }
        }
        if (y == 0) text(g, tr("no_requests"), 28, body().y() + 20, 560, MUTED);
    }

    private String error(long value, UUID debit, boolean request) {
        return BankOverview.error(value, state.getLong("Maximum"), balance(debit), request);
    }

    private void choose(Contact contact) {
        name.setValue(contact.name());
        peer = contact;
        focus(amount);
        amount.moveCursorToEnd(false);
        amount.setHighlightPos(0);
    }

    private void resolve() {
        if (!ready()) return;
        String query = name.getValue().strip();
        String problem = error(value(), source, requesting);
        if (query.isBlank() || !problem.isEmpty()) {
            result = query.isBlank() ? "unknown" : problem;
            focus(query.isBlank() ? name : amount);
            return;
        }
        UUID id = peer == null ? null : peer.id();
        if (id == null && query.length() == 36) {
            try { id = UUID.fromString(query); }
            catch (IllegalArgumentException ignored) { /* Exact name lookup below. */ }
        }
        send(Action.RESOLVE, null, null, id, 0, 0, query, 0);
    }

    private void confirmTransfer() {
        String problem = error(value(), source, requesting);
        if (!problem.isEmpty() || peer.id().equals(state.getUUID("Owner"))) {
            result = problem.isEmpty() ? "self" : problem;
            return;
        }
        String memo = note.getValue().strip();
        if (memo.isEmpty() && requesting) memo = tr("payment_note").getString();
        var payment = new Review(peer, value(), requesting ? null : source, memo, requesting);
        confirm(tr(requesting ? "request_money" : "send_money"), () ->
                send(payment.request() ? Action.REQUEST : Action.TRANSFER, payment.debit(), null,
                        payment.recipient().id(), payment.amount(), 0, payment.memo(), 0));
        review = payment;
    }

    private void confirm(Component title, Runnable task) {
        confirmRevision = state.getLong("Revision");
        confirmTitle = title;
        motion.confirm();
        confirmation = task;
        review = null;
        clearHits();
        focus(null);
    }

    private void dismiss() {
        confirmation = null;
        review = null;
        choosingSource = false;
        clearHits();
    }

    private void drawConfirmation(GuiGraphics g) {
        clearHits();
        g.fill(0, 0, 620, layout.height(), 0xc0090f11);
        int height = tab == CITY ? 206 : review == null ? 144 : 234;
        int top = (layout.height() - height) / 2;
        rounded(g, 70, top, 480, height, 6, EDGE);
        rounded(g, 71, top + 1, 478, height - 2, 5, GRAPHITE);
        g.drawWordWrap(font, confirmTitle, 88, top + 16, 444, TEXT);
        if (tab == CITY) {
            boolean withdraw = form == Form.CITY_WITHDRAW;
            motion.seal(g, 310, top + 155);
            long delta = withdraw ? -value() : value();
            figure(g, cr(value()), 88, top + 39, 440, 2, GOLD);
            text(g, tr("city_account", treasury().getString("Name")), 88, top + 73, 440, TEXT);
            text(g, tr("after", cr(treasury().getLong("Balance") + delta)), 88, top + 90, 440, GOLD);
            text(g, tr("primary"), 88, top + 116, 440, TEXT);
            text(g, tr("after", cr(balance(null) - delta)), 88, top + 133, 440, MINT);
        } else if (review != null) {
            var player = review.recipient();
            face(g, player.id(), 88, top + 40, 30);
            text(g, Component.literal(player.name()), 130, top + 41, 395, TEXT);
            var profile = new Rect(88,top+36,440,40);
            text(g, Component.translatable("gui.createcityexpansioncore.profile.open_hint"),
                    130,top+58,395,profile.contains(mx,my)?GOLD:MUTED);
            buttonArea(profile,()->SocialHubScreen.inspect(player.id()));
            figure(g, cr(review.amount()), 88, top + 85, 440, 2, GOLD);
            if (review.request()) text(g, tr("no_debit"), 88, top + 119, 440, MINT);
            else {
                text(g, tr("source", accountName(review.debit())), 88, top + 117, 440, TEXT);
                text(g, tr("remaining", cr(balance(review.debit()) - review.amount())), 88, top + 134, 440, MINT);
            }
            g.drawWordWrap(font, Component.literal(review.memo()), 88, top + 155, 442, MUTED);
        }
        int y = top + height - 40;
        button(g, new Rect(88, y, 212, 26), tr("cancel"), this::dismiss, true, false);
        button(g, new Rect(312, y, 220, 26), tr("confirm"), () -> {
            confirmation.run();
            dismiss();
        }, ready(), true);
    }

    private void drawForm(GuiGraphics g, float partial) {
        int y = body().y() - scroll;
        if (form == Form.CREATE || form == Form.EDIT) {
            content = 165;
            labelField(g, name, tr("account_name"), 28, y + 8, 550, partial);
            labelField(g, amount, tr("goal_optional"), 28, y + 59, 550, partial);
            button(g, new Rect(28, y + 120, 550, 28), tr("save"), this::saveAccount, ready(), true);
        } else if (form == Form.MOVE) {
            content = 196;
            UUID debit = moveOut ? selected : null;
            text(g, tr("move", accountName(debit), accountName(moveOut ? null : selected)), 28, y + 10, 550, TEXT);
            text(g, tr("source_details", accountName(debit), BankClient.money(balance(debit))), 28, y + 30, 550, MINT);
            labelField(g, amount, tr("amount"), 28, y + 54, 328, partial);
            shortcuts(g, y + 99, debit);
            preview(g, y + 132, debit);
            button(g, new Rect(28, y + 155, 328, 28), tr("continue"), this::moveFunds, ready(), true);
        } else {
            boolean compact = body().height() < 244;
            content = compact ? 198 : 244;
            button(g, new Rect(28, y, 161, 25), tr("send_money"), () -> requesting = false, ready(), !requesting);
            button(g, new Rect(195, y, 161, 25), tr("request_money"), () -> requesting = true, ready(), requesting);
            labelField(g, name, tr("recipient"), 28, y + (compact ? 30 : 33), 328, partial);
            labelField(g, amount, tr("amount"), 28, y + (compact ? 72 : 77), 328, partial);
            shortcuts(g, y + (compact ? 113 : 121), source);
            labelField(g, note, tr("optional_note"), 28, y + (compact ? 139 : 149), 328, partial);
            preview(g, y + (compact ? 183 : 194), source);
            if (!compact) button(g, new Rect(28, y + 213, 328, 29), tr("continue"), this::resolve, ready(), true);
            drawContacts(g, y, compact ? 4 : 6);
        }
    }

    private void saveAccount() {
        long goal = amount.getValue().isBlank() ? 0 : value();
        String title = name.getValue().strip();
        if (goal < 0 || !BankBook.text(title, 32)) {
            result = "invalid";
            return;
        }
        Action operation = form == Form.CREATE ? Action.CREATE : Action.EDIT;
        UUID id = operation == Action.CREATE ? null : selected;
        confirm(tr("confirm_account", title), () -> send(operation, id, null, null, 0, goal, title, goal > 0 ? 1 : 0));
    }

    private void moveFunds() {
        UUID from = moveOut ? selected : null, to = moveOut ? null : selected;
        long value = value();
        String problem = error(value, from, false);
        if (!problem.isEmpty()) {
            result = problem;
            return;
        }
        confirm(tr("confirm_move", BankClient.money(value), accountName(from), accountName(to)),
                () -> send(Action.TRANSFER, from, to, null, value, 0, "", 0));
    }

    private void preview(GuiGraphics g, int y, UUID debit) {
        String problem = amount.getValue().isEmpty() ? "" : error(value(), debit, requesting);
        Component message;
        if (!problem.isEmpty()) message = tr("result." + problem, cr(state.getLong("Maximum")));
        else if (requesting) message = tr("no_debit");
        else if (value() > 0) message = tr("remaining", cr(balance(debit) - value()));
        else message = tr("limit_hint", cr(state.getLong("Maximum")));
        text(g, message, 28, y, 328, problem.isEmpty() ? MINT : WARNING);
        hint(new Rect(28, y, 328, 14), message);
    }

    private void shortcuts(GuiGraphics g, int y, UUID debit) {
        long max = state.getLong("Maximum");
        long funds = form == Form.CITY_WITHDRAW ? treasury().getLong("Balance") : balance(debit);
        long available = requesting ? max : Math.min(max, funds);
        long[] choices = {100, 500, 1000, requesting ? 5000 : available};
        for (int i = 0; i < choices.length; i++) {
            long choice = choices[i];
            var r = new Rect(28 + i * 83, y, 79, 21);
            boolean enabled = ready() && choice > 0 && choice <= available;
            boolean custom = i == 3 && !requesting;
            var caption = custom ? tr("max") : Component.literal(BankClient.money(choice));
            boolean hover = r.contains(mx, my);
            rounded(g, r.x(), r.y(), r.width(), r.height(), 4, hover && enabled ? RAISED : INSET);
            text(g, caption, r.x() + (r.width() - font.width(caption)) / 2, y + 6, 74, enabled ? MINT : MUTED);
            if (custom) hint(r, Component.literal(cr(choice)));
            if (enabled) buttonArea(r, () -> {
                amount.setValue(Long.toString(choice));
                focus(amount);
            });
        }
    }

    private void drawContacts(GuiGraphics g, int y, int count) {
        int height = content - 2;
        rounded(g, 372, y, 232, height, 6, INSET);
        text(g, tr("contacts"), 384, y + 10, 213, TEXT);
        var matches = overview.contacts(state.getUUID("Owner"), online, peer == null ? name.getValue() : "");
        int max = Math.max(0, matches.size() - count);
        contactOffset = Math.clamp(contactOffset, 0, max);
        if (matches.isEmpty()) {
            g.drawWordWrap(font, tr("no_contacts"), 384, y + 40, 204, MUTED);
            return;
        }
        for (int i = 0; i < Math.min(count, matches.size() - contactOffset); i++) {
            var contact = matches.get(i + contactOffset);
            var r = new Rect(379, y + 26 + 31 * i, 218, 29);
            boolean selected = peer != null && peer.id().equals(contact.id());
            if (selected || r.contains(mx, my)) rounded(g, r.x(), r.y(), r.width(), r.height(), 4, selected ? PERSONAL : RAISED);
            face(g, contact.id(), 385, r.y() + 5, 19);
            text(g, Component.literal(contact.name()), 413, r.y() + 10, 154, selected ? MINT : TEXT);
            if (selected) SocialHubIcons.Icon.CHECK.draw(g, 574, r.y() + 6, true, 0);
            hint(r, Component.literal(contact.name()));
            if (ready()) buttonArea(r, () -> choose(contact));
        }
        if (max > 0) {
            int bottom = y + height - 28;
            button(g, new Rect(380, bottom, 26, 22), Component.literal("‹"),
                    () -> contactOffset = Math.max(0, contactOffset - count), contactOffset > 0, false);
            text(g, Component.literal((contactOffset + 1) + "–" + (contactOffset + count) + " / " + matches.size()),
                    439, bottom + 7, 110, MUTED);
            button(g, new Rect(570, bottom, 26, 22), Component.literal("›"),
                    () -> contactOffset = Math.min(max, contactOffset + count), contactOffset < max, false);
        }
    }

    private void labelField(GuiGraphics g, EditBox field, Component label, int x, int y, int width, float partial) {
        text(g, label, x, y, width, MUTED);
        field.setX(x);
        field.setY(y + 14);
        field.setWidth(width);
        field.setVisible(true);
        field.setEditable((pending == null || action == Action.VIEW) && confirmation == null && !choosingSource);
        rounded(g, x, y + 14, width, field.getHeight(), 3, field.isFocused() ? ACCENT : field.isMouseOver(mx, my) ? MUTED : EDGE);
        rounded(g, x + 1, y + 15, width - 2, field.getHeight() - 2, 2, INSET);
        g.pose().pushPose();
        g.pose().translate(5, (field.getHeight() - font.lineHeight) / 2 + 1, 0);
        field.render(g, (int) mx, (int) my, partial);
        g.pose().popPose();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (choosingSource || confirmation != null) {
            super.mouseClicked(x, y, button);
            return true;
        }
        double localX = layout.localX(x), localY = layout.localY(y);
        if (body().contains(localX, localY)) {
            for (var field : List.of(name, amount, note)) {
                if (field.isVisible() && field.mouseClicked(localX, localY, button)) {
                    focus(field);
                    return true;
                }
            }
        }
        focus(null);
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (choosingSource || confirmation != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) dismiss();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && form != Form.NONE && pending == null) {
            select(tab);
            return true;
        }
        if (tab == 1 || form != Form.NONE) {
            if (key == GLFW.GLFW_KEY_TAB) {
                var fields = form == Form.MOVE || tab == CITY ? List.of(amount) : tab == 1 ? List.of(name, amount, note) : List.of(name, amount);
                int index = getFocused() == null ? (hasShiftDown() ? 0 : -1) : fields.indexOf(getFocused());
                focus(fields.get(Math.floorMod(index + (hasShiftDown() ? -1 : 1), fields.size())));
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (!ready()) return true;
                if (tab == CITY) confirmCity();
                else if (name.isFocused() && !name.getValue().isBlank()) focus(amount);
                else if (form == Form.MOVE) moveFunds();
                else if (form != Form.NONE) saveAccount();
                else resolve();
                return true;
            }
        }
        for (var field : List.of(name, amount, note)) {
            if (field.isVisible() && field.isFocused() && key != GLFW.GLFW_KEY_ESCAPE && field.keyPressed(key, scan, mods))
                return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean charTyped(char c, int mods) {
        if (choosingSource || confirmation != null) return false;
        for (var field : List.of(name, amount, note)) {
            if (field.isVisible() && field.isFocused() && field.charTyped(c, mods)) return true;
        }
        return false;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (choosingSource || confirmation != null) return true;
        if (tab == 1 && body().contains(layout.localX(x), layout.localY(y)) && layout.localX(x) >= 372) {
            contactOffset = Math.max(0, contactOffset - (int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }
}
