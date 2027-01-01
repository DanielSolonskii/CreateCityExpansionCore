package com.example.examplemod.client.screen;
import com.example.examplemod.client.shop.RrClient;
import com.example.examplemod.client.shop.RrScreen;

import com.example.examplemod.client.*;
import com.example.examplemod.network.*;
import com.example.examplemod.profile.PlayerProfile;
import com.example.examplemod.social.SocialBook;
import com.example.examplemod.client.uiedit.UiEditLayout;
import com.example.examplemod.client.map.DispatchMotion;
import static org.lwjgl.glfw.GLFW.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import java.util.function.Predicate;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;

/** One actual Minecraft Screen; existing pages keep their widgets, drafts and authoritative protocols. */
public final class SocialHubScreen extends Screen {
    public enum Section { HOME, MESSAGES, FRIENDS, CITY, ALLIANCE, INBOX, PROFILE, FINANCES, COMMUNITY }
    private static final List<Section> NAVIGATION = List.of(
            Section.HOME, Section.COMMUNITY, Section.CITY, Section.ALLIANCE, Section.INBOX, Section.PROFILE, Section.FINANCES);

    private static Section visibleSection(Section section) {
        return section == Section.MESSAGES || section == Section.FRIENDS ? Section.COMMUNITY : section;
    }

    private static Section cacheKey(Screen screen, Section section) {
        if (screen instanceof SocialScreen social) return social.chats() ? Section.MESSAGES : Section.FRIENDS;
        return section;
    }

    static int unreadChats() {
        var hub = current();
        return hub == null ? 0 : hub.community.getInt("Unread") + hub.community.getInt("AllianceUnread");
    }

    static int friendRequests() {
        var hub = current();
        return hub == null ? 0 : hub.community.getInt("FriendRequests");
    }

    private SocialHubLayout.Rect navControl(Section section) {
        return hubControl("nav[" + section.ordinal() + "]", layout.nav(NAVIGATION.indexOf(section)));
    }

    private final Screen parent;private Screen page;private Section section=Section.HOME;
    private final EnumMap<Section,Screen> saved=new EnumMap<>(Section.class);
    private record Trail(Screen page, Section section, boolean nested) {}
    private boolean switchingTab, nested, rememberOnClose;
    private Section socialTab = Section.MESSAGES;
    private final Deque<Trail> history=new ArrayDeque<>();
    private final Set<Screen> initialized=Collections.newSetFromMap(new IdentityHashMap<>());private final Map<Screen,int[]> viewport=new IdentityHashMap<>();
    private boolean suspended,summaryInbox;private int summaryPage;
    private SocialHubLayout layout;private CompoundTag community=new CompoundTag(),inspectedMembership=new CompoundTag();private UUID summaryRequest,inspectRequest,socialRequest,memberRequest,inspected;
    private long summaryAt,summarySent,opened,changed,drawerAt,profileAt,socialAt;private int inboxScroll;
    private boolean showReadNotifications, inboxLoaded;
    private ListTag firstInboxPage = new ListTag();
    private List<CompoundTag> inboxEvents = List.of();
    private List<SocialInboxLayout.Row> inboxRows = List.of();
    private final Map<UUID, UUID> pendingInboxReads = new HashMap<>();
    private final Map<UUID, Long> readDeadlines = new HashMap<>();
    private static final java.time.format.DateTimeFormatter INBOX_TIME =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm");
    private java.util.function.Supplier<net.minecraft.client.resources.PlayerSkin> inspectedSkin;
    private PlayerProfile inspectedProfile;private SocialBook.Action inspectAction=SocialBook.Action.LIST;private SocialStatePayload inspectedSocial;private String inspectResult="loading";
    private long navHoverSince;
    private Section hoveredSection;
    private float indicator;private long lastFrame;private final float[] hover=new float[Section.values().length];
    private SocialHubScreen(Screen parent){super(tr("title"));this.parent=parent;}
    public static Component tr(String key,Object...args){return Component.translatable("gui.createcityexpansioncore.hub."+key,args);}
    public static SocialHubScreen current(){return Minecraft.getInstance().screen instanceof SocialHubScreen h?h:null;}
    public static boolean inSection(Section section){var h=current();return h!=null&&h.section==visibleSection(section);}
    public static boolean unobstructed(Screen child){var h=current();return h==null?Minecraft.getInstance().screen==child:h.page==child&&h.inspected==null&&h.section!=Section.INBOX;}
    public static boolean embedded(Screen child){var h=current();return h!=null&&h.initialized.contains(child);}
    public static SocialHubLayout geometry(Screen child){var h=current();return h!=null&&h.initialized.contains(child)?h.layout:null;}
    public static <T extends Screen>T find(Class<T> type,Predicate<T> predicate){var screen=Minecraft.getInstance().screen;if(type.isInstance(screen)){var v=type.cast(screen);return predicate.test(v)?v:null;}var h=current();if(h==null)return null;for(var p:h.initialized)if(type.isInstance(p)&&predicate.test(type.cast(p)))return type.cast(p);return null;}
    public static <T extends Screen>T active(Class<T> type){var screen=Minecraft.getInstance().screen;if(type.isInstance(screen))return type.cast(screen);var h=current();return h!=null&&type.isInstance(h.page)?type.cast(h.page):null;}
    public static void openLast(Screen parent) {
        String last = CommunityFx.lastTab();
        switch (last) {
            case "PROJECTS" -> CommunityDashboard.openProjects(parent);
            case "CITY" -> CommunityScreen.openOwnCity(parent);
            case "ALLIANCE" -> AllianceScreen.open(parent, null);
            case "BLOCKED" -> SocialScreen.openBlocked(parent);
            case "INBOX" -> openInbox(parent);
            case "FRIENDS" -> SocialScreen.openFriends(parent);
            case "REQUESTS" -> SocialScreen.openRequests(parent);
            case "MESSAGES", "COMMUNITY" -> SocialScreen.openDialogs(parent);
            case "SETTINGS" -> CommunityScreen.settings(parent);
            default -> {
                if (last.startsWith("FINANCES.")) BankScreen.resume(parent, last);
                else if (last.startsWith("ALLIANCE.")) AllianceScreen.resume(parent, last);
                else if (last.startsWith("PROFILE")) PlayerProfileScreen.resume(parent, last);
                else CommunityDashboard.open(parent);
            }
        }
        var hub = current();
        if (hub != null) hub.rememberOnClose = true;
    }

    private String destination() {
        return destination(page, section);
    }

    private String destination(Screen page, Section section) {
        if (page instanceof CommunityDashboard dashboard && !dashboard.home()) return "PROJECTS";
        if (page instanceof ProjectWorkspaceScreen) return "PROJECTS";
        if (page instanceof SocialScreen social) {
            if (social.chats()) return "MESSAGES";
            if (social.blockedView()) return "BLOCKED";
            return social.requestsView() ? "REQUESTS" : "FRIENDS";
        }
        if (page instanceof BankScreen bank) return bank.tabName();
        if (page instanceof PlayerProfileScreen profile && profile.ownProfileView()) return profile.tabName();
        if (page instanceof AllianceScreen alliance && section == Section.ALLIANCE) return alliance.tabName();
        if (page instanceof CommunityScreen city && city.settingsView()) return "SETTINGS";
        // Search, invite and stranger cards have no persistent destination of their own.
        if (page != null && !cacheable(page, section)) {
            for (var entry : history) {
                if (entry.page() == null || cacheable(entry.page(), entry.section()))
                    return destination(entry.page(), entry.section());
            }
        }
        return section.name();
    }

    private boolean settingsOpen() {
        return page instanceof CommunityScreen communityPage && communityPage.settingsView();
    }

    public static void show(Screen parent, Screen child, Section requested) {
        var section = visibleSection(requested);
        var hub = current();
        if (hub == null) {
            hub = new SocialHubScreen(parent);
            hub.page = child;
            hub.section = section;
            hub.cachePage(child, section);
            Minecraft.getInstance().setScreen(hub);
        } else hub.mount(child, section, true);
    }

    public static void openInbox(Screen parent) {
        var hub = current();
        if (hub != null) {
            hub.select(Section.INBOX);
            return;
        }
        hub = new SocialHubScreen(parent);
        hub.section = Section.INBOX;
        Minecraft.getInstance().setScreen(hub);
    }
    void suspendForChild() { suspended=true; }
    static void openNewspaper() {
        var hub=current();
        if (hub==null || !ReleaseNewsClient.available()) return;
        hub.suspendForChild();
        ReleaseNewsClient.openNewspaper(hub);
    }
    public static boolean back(Screen child) {
        var hub = current();
        if (hub == null || hub.page != child) return false;
        if (hub.nested) hub.goBack();
        else hub.onClose();
        return true;
    }

    private boolean cacheable(Screen child, Section section) {
        if (child instanceof ProjectWorkspaceScreen) return false;
        if (child instanceof PlayerProfileScreen profile) return profile.ownProfileView();
        if (child instanceof CommunityScreen city) return section == Section.HOME ? city.homeView() : city.ownCityView();
        return section != Section.COMMUNITY || child instanceof SocialScreen;
    }

    private void cachePage(Screen child, Section section) {
        if (child == null || !cacheable(child, section)) return;
        Section key = cacheKey(child, section);
        if (child instanceof SocialScreen) socialTab = key;
        saved.put(key, child);
    }

    private void releaseUnusedPages() {
        initialized.removeIf(child -> {
            if (page == child || saved.containsValue(child) || history.stream().anyMatch(t -> t.page() == child)) return false;
            viewport.remove(child);
            child.removed();
            return true;
        });
    }

    private void mount(Screen next, Section target, boolean remember) {
        inspected = null;
        if (page == next && section == target) return;
        if (page instanceof CommunityScreen city) city.finishVolumeDrag();
        if (remember) {
            boolean socialSwitch = page instanceof SocialScreen && next instanceof SocialScreen;
            if (!socialSwitch) {
                history.push(new Trail(page, section, nested));
                while (history.size() > 16) history.removeLast();
                nested = !switchingTab;
            }
        }
        page = next;
        section = target;
        changed = net.minecraft.Util.getMillis();
        cachePage(next, target);
        releaseUnusedPages();
        if (target == Section.INBOX) requestSummary();
        else preparePage();
        CommunityFx.sound("click");
    }

    private void preparePage() {
        var size = viewport.get(page);
        if (initialized.add(page)) page.init(minecraft, width, height);
        else if (size == null || size[0] != width || size[1] != height) page.resize(minecraft, width, height);
        else return;
        viewport.put(page, new int[]{width, height});
    }

    @Override protected void init() {
        layout = SocialHubLayout.calculate(width, height);
        CommunityFx.load();
        if (opened == 0) {
            opened = changed = net.minecraft.Util.getMillis();
            CommunityFx.sound("open");
        }
        if (page != null) preparePage();
        requestSummary();
    }

    static void noticeReceived() {
        var hub = current();
        if (hub != null) hub.summaryAt = Math.min(hub.summaryAt, net.minecraft.Util.getMillis() - 4750);
    }

    private void requestSummary() {
        if (summaryRequest == null) requestSummary(section == Section.INBOX, 0);
    }

    private void requestSummary(boolean inbox, int pageIndex) {
        summaryRequest = UUID.randomUUID();
        summarySent = net.minecraft.Util.getMillis();
        summaryInbox = inbox;
        summaryPage = pageIndex;
        var action = inbox ? CommunityRequestPayload.Action.INBOX : CommunityRequestPayload.Action.SUMMARY;
        PacketDistributor.sendToServer(new CommunityRequestPayload(summaryRequest, action, null, null, null, 0, pageIndex, ""));
    }

    public static void acceptCommunity(CommunityStatePayload payload) {
        var hub = current();
        if (hub == null) return;
        var data = payload.data();
        if (!data.hasUUID("Request")) return;
        UUID request = data.getUUID("Request");
        if (request.equals(hub.memberRequest)) {
            hub.memberRequest = null;
            hub.inspectedMembership = data;
        }
        if (hub.pendingInboxReads.containsValue(request)) {
            hub.finishInboxRead(request, data);
        }
        if (!request.equals(hub.summaryRequest)) return;
        hub.summaryRequest = null;
        hub.summaryAt = net.minecraft.Util.getMillis();
        if ("busy".equals(data.getString("Result"))) return;
        hub.community = data;
        if (hub.summaryInbox) {
            var entries = data.getList("Inbox", Tag.TAG_COMPOUND);
            if (hub.summaryPage == 0 && data.getInt("InboxTotal") > entries.size() && hub.section == Section.INBOX) {
                hub.firstInboxPage = entries;
                hub.requestSummary(true, 1);
                return;
            }
            hub.acceptInboxPages(hub.summaryPage == 1 ? hub.firstInboxPage : entries,
                    hub.summaryPage == 1 ? entries : new ListTag());
        } else if (hub.section == Section.INBOX) {
            hub.requestSummary();
        }
    }

    private void acceptInboxPages(ListTag first, ListTag second) {
        inboxLoaded = true;
        var events = new LinkedHashMap<UUID, CompoundTag>();
        var previouslyRead = new HashSet<UUID>();
        for (var event : inboxEvents) {
            if (event.getBoolean("Read")) previouslyRead.add(event.getUUID("Id"));
        }
        for (ListTag page : List.of(first, second)) {
            for (Tag raw : page) {
                var event = (CompoundTag) raw;
                if (!event.hasUUID("Id")) continue;
                UUID id = event.getUUID("Id");
                var earlier = events.putIfAbsent(id, event);
                var displayed = earlier == null ? event : earlier;
                if (event.getBoolean("Read") || previouslyRead.contains(id)) displayed.putBoolean("Read", true);
            }
        }
        inboxEvents = List.copyOf(events.values());
        rebuildInbox(true);
    }

    private void finishInboxRead(UUID request, CompoundTag reply) {
        UUID eventId = pendingInboxReads.entrySet().stream()
                .filter(entry -> entry.getValue().equals(request)).map(Map.Entry::getKey).findFirst().orElseThrow();
        pendingInboxReads.remove(eventId);
        readDeadlines.remove(eventId);
        if ("ok".equals(reply.getString("Result"))) {
            if (reply.contains("InboxUnread", Tag.TAG_INT))
                community.putInt("InboxUnread", reply.getInt("InboxUnread"));
            inboxEvents.stream().filter(event -> eventId.equals(event.getUUID("Id")))
                    .forEach(event -> event.putBoolean("Read", true));
        }
        rebuildInbox(true);
    }

    private void rebuildInbox(boolean keepPosition) {
        var anchor = keepPosition && inboxScroll > 0
                ? inboxRows.stream().filter(row -> row.top() + row.height() > inboxScroll).findFirst().orElse(null) : null;
        int offset = anchor == null ? 0 : inboxScroll - anchor.top();
        inboxRows = SocialInboxLayout.rows(inboxEvents, showReadNotifications);
        if (anchor != null) {
            inboxRows.stream().filter(row -> row.key().equals(anchor.key())).findFirst()
                    .ifPresent(row -> inboxScroll = row.top() + offset);
        }
        if (layout != null) clampInboxScroll();
    }

    public static boolean acceptProfile(ProfileResponsePayload response){var h=current();if(h==null||h.inspectRequest==null||!h.inspectRequest.equals(response.request()))return false;h.inspectRequest=null;h.inspectResult=response.result();if(response.profile()!=null&&response.profile().id().equals(h.inspected)){h.inspectedProfile=response.profile();var p=response.profile();var gp=new com.mojang.authlib.GameProfile(p.id(),p.skinName().isBlank()?p.name():p.skinName());if(!p.texture().isBlank())gp.getProperties().put("textures",new com.mojang.authlib.properties.Property("textures",p.texture(),p.signature().isBlank()?null:p.signature()));h.inspectedSkin=h.minecraft.getSkinManager().lookupInsecure(gp);}return true;}
    public static boolean acceptSocial(SocialStatePayload response){var h=current();if(h==null||h.socialRequest==null||!h.socialRequest.equals(response.request()))return false;h.socialRequest=null;h.inspectResult=response.result();if(Objects.equals(response.target(),h.inspected)){h.inspectedSocial=response;if(h.inspectAction!=SocialBook.Action.LIST)CommunityFx.sound(response.result().equals("ok")?"success":"error");}return true;}
    public static boolean inspect(UUID id){var h=current();if(h==null)return false;h.inspected=id;h.inspectedProfile=null;h.inspectedSkin=null;h.inspectedSocial=null;h.socialRequest=null;h.inspectedMembership=new CompoundTag();h.memberRequest=UUID.randomUUID();PacketDistributor.sendToServer(new CommunityRequestPayload(h.memberRequest,CommunityRequestPayload.Action.VIEW,null,id,null,0,0,""));h.inspectResult="loading";h.drawerAt=h.profileAt=h.socialAt=net.minecraft.Util.getMillis();h.inspectRequest=UUID.randomUUID();PacketDistributor.sendToServer(new ProfileRequestPayload(h.inspectRequest,id,false,0,PlayerProfile.Settings.defaults()));AllianceClient.profile(id);if(!id.equals(h.minecraft.player.getUUID()))h.inspectSocial(SocialBook.Action.LIST);return true;}
    private void inspectSocial(SocialBook.Action action){if(socialRequest!=null)return;socialRequest=UUID.randomUUID();socialAt=net.minecraft.Util.getMillis();inspectAction=action;PacketDistributor.sendToServer(new SocialRequestPayload(socialRequest,inspected,action,inspectedSocial==null?0:inspectedSocial.revision(),"","",0,0,0));}
    private void select(Section next) {
        rememberOnClose = true;
        switchingTab = true;
        try {
            if (next == Section.INBOX) {
                mount(null, Section.INBOX, true);
                return;
            }
            var cached = saved.get(next == Section.COMMUNITY ? socialTab : next);
            if (cached != null && cacheable(cached, next)) {
                mount(cached, next, true);
                return;
            }
            switch (next) {
                case FINANCES -> BankScreen.open(this, null);
                case HOME -> CommunityDashboard.open(this);
                case COMMUNITY, MESSAGES -> SocialScreen.openDialogs(this);
                case FRIENDS -> SocialScreen.openFriends(this);
                case CITY -> CommunityScreen.openOwnCity(this);
                case ALLIANCE -> AllianceScreen.open(this, null);
                case PROFILE -> PlayerProfileScreen.open(this, minecraft.player.getUUID());
            }
        } finally {
            switchingTab = false;
        }
    }

    private void goBack() {
        if (history.isEmpty()) {
            onClose();
            return;
        }
        var previous = history.pop();
        nested = previous.nested();
        mount(previous.page(), previous.section(), false);
    }

    @Override public void tick(){if(minecraft.player==null||minecraft.getConnection()==null){minecraft.setScreen(null);return;}long now=net.minecraft.Util.getMillis();AllianceClient.ensure();readDeadlines.entrySet().removeIf(e->{ if (now<e.getValue()) return false; pendingInboxReads.remove(e.getKey()); return true; });if(summaryRequest!=null&&now-summarySent>8000)summaryRequest=null;if(now-summaryAt>5000)requestSummary();if(inspectRequest!=null&&now-profileAt>8000){inspectRequest=null;inspectResult="timeout";}if(socialRequest!=null&&now-socialAt>8000){socialRequest=null;inspectResult="timeout";}if(section!=Section.INBOX&&page!=null)page.tick();}
    private void text(GuiGraphics g,Component c,int x,int y,int w,int color){g.drawString(font,fit(font,c,Math.max(1,w)),x,y,color,false);}
    private final SocialHubIcons.HoverMotion buttonMotion = new SocialHubIcons.HoverMotion();

    private void button(GuiGraphics g, SocialHubLayout.Rect r, Component label, double mx, double my, boolean enabled) {
        button(g, r, SocialHubIcons.buttonCaption(label), SocialHubIcons.buttonIcon(label), mx, my, enabled);
    }

    private void button(GuiGraphics g, SocialHubLayout.Rect r, Component label, SocialHubIcons.Icon icon,
            double mx, double my, boolean enabled) {
        var bounds = new WorldMapUiLayout.Rect(r.x(), r.y(), r.width(), r.height());
        SocialHubIcons.paintButton(g,font,bounds,label,icon,buttonMotion,r.contains(mx,my),enabled,false,false);
    }

    private void renderNavigation(GuiGraphics g, double mx, double my, float blend) {
        if (RrClient.available()) {
            var shop = hubControl("rrShop", layout.nav(NAVIGATION.size()));
            RrScreen.entry(g, shop.x(), shop.y(), shop.width(), shop.height(),
                    inspected == null && shop.contains(mx,my));
        }
        Section underPointer = null;
        for (var tab : NAVIGATION) {
            int index = tab.ordinal();
            var row = navControl(tab);

            boolean hovered = inspected == null && row.contains(mx, my);
            if (hovered) underPointer = tab;
            boolean active = tab == section && !settingsOpen();
            hover[index] += ((hovered ? 1 : 0) - hover[index]) * blend;
            float motion = CommunityFx.reduced ? 0 : hover[index];
            int badge = switch (tab) {
                case COMMUNITY -> unreadChats() + friendRequests();
                case INBOX -> community.getInt("InboxUnread");
                default -> 0;
            };
            rounded(g, row.x(), row.y(), row.width(), row.height(), 4,
                    active ? 0xff433725 : DispatchMotion.tint(INSET, RAISED, hover[index]));
            if (active && !CommunityFx.reduced) {
                double t = Math.clamp((net.minecraft.Util.getMillis() - changed) / 300.0, 0, 1);
                motion = Math.max(motion, (float) Math.sin(Math.PI * t));
            }
            float angle = tab == Section.INBOX ? CommunityNoticeClient.bellAngle() : 0;
            if (angle != 0) {
                g.pose().pushPose();
                float cx = row.x() + SocialHubIcons.INSET + 8, cy = row.y() + row.height() / 2f - 4;
                g.pose().translate(cx, cy, 0);
                g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(angle));
                g.pose().translate(-cx, -cy, 0);
            }
            SocialHubIcons.navigation(g, row, tab, active || hovered || badge > 0, motion);
            if (angle != 0) g.pose().popPose();
            text(g, tr("section." + tab.name().toLowerCase(Locale.ROOT)),
                    row.x() + SocialHubIcons.LABEL_OFFSET, row.y() + (row.height() - font.lineHeight) / 2,
                    row.width() - SocialHubIcons.LABEL_OFFSET - (badge > 0 ? 30 : 8), active ? 0xffffce83 : TEXT);
            if (badge > 0) {
                String count = badge > 99 ? "99+" : Integer.toString(badge);
                int badgeWidth = Math.max(16, font.width(count) + 7);
                int left = row.right() - badgeWidth - 5;
                rounded(g, left, row.y() + 7, badgeWidth, 16, 5, 0xff604827);
                g.drawString(font, count, left + (badgeWidth - font.width(count)) / 2,
                        row.y() + 11, 0xffffdf93, false);
            }
        }
        if (underPointer != hoveredSection) {
            hoveredSection = underPointer;
            navHoverSince = net.minecraft.Util.getMillis();
        }
    }

    private Component pageTitle() {
        if (settingsOpen()) return tr("settings");
        if (page instanceof PlayerProfileScreen profile && profile.searchView()) return tr("search");
        if (page instanceof ProjectWorkspaceScreen) return CommunityPage.tr("workspace");
        if (page instanceof WallScreen) return tr("section.community").copy().append("  ›  ").append(CommunityPage.tr("wall"));
        if (page instanceof CommunityDashboard dashboard && !dashboard.home()) return CommunityPage.tr("projects");
        if (page instanceof SocialScreen social) {
            String name = social.chats() ? "chats" : social.requestsView() ? "requests" :
                    social.blockedView() ? "blocked" : "friends";
            return Component.translatable("gui.createcityexpansioncore.social." + name);
        }
        if (page instanceof BankScreen bank) return tr("section.finances").copy().append("  ›  ").append(bank.tabLabel());
        return tr("section." + section.name().toLowerCase(Locale.ROOT));
    }

    private double progress(){return CommunityFx.ease((net.minecraft.Util.getMillis()-drawerAt)/180.0);}
    private SocialHubLayout.Rect hubControl(String name, SocialHubLayout.Rect bounds) {
        return UiEditLayout.apply("hub." + name, bounds.x(), bounds.y(), bounds.width(), bounds.height(),
                layout.scale(), layout.x(), layout.y(), SocialHubLayout.Rect::new);
    }

    private SocialHubLayout.Rect drawerClose(SocialHubLayout.Rect drawer) {
        return hubControl("drawerClose", new SocialHubLayout.Rect(drawer.right()-34, drawer.y(), 34, 34));
    }

    static String playerName(String synced) {
        var mc=net.minecraft.client.Minecraft.getInstance();
        return ClientPlayerNames.display(mc.player==null?null:mc.player.getUUID(),synced);
    }

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float pt){UiEditLayout.clearElements("");buttonMotion.beginFrame();double mx=layout.localX(mouseX),my=layout.localY(mouseY);g.fill(0,0,width,height,CommunityPalette.SCRIM);g.pose().pushPose();g.pose().translate(layout.x(),layout.y(),0);g.pose().scale(layout.scale(),layout.scale(),1);panel(g,0,0,SocialHubLayout.WIDTH,layout.height());g.fill(SocialHubLayout.SIDEBAR,9,SocialHubLayout.SIDEBAR+1,layout.height()-9,EDGE);g.pose().popPose();
        if(section!=Section.INBOX&&page!=null)page.render(g,inspected==null?mouseX:-10000,inspected==null?mouseY:-10000,pt);
        g.pose().pushPose();g.pose().translate(layout.x(),layout.y(),0);g.pose().scale(layout.scale(),layout.scale(),1);
        NewYearHeader.draw(g, 10, 6, SocialHubLayout.SIDEBAR-20);
        text(g, tr("title"), 10+NewYearHeader.TITLE_X, 18, SocialHubLayout.SIDEBAR-26-NewYearHeader.TITLE_X, NewYearHeader.GOLD);
        button(g, hubControl("back", layout.back()), Component.literal("‹"), mx, my, !history.isEmpty());
        var search = hubControl("search", layout.search());
        int titleX = 201;
        text(g, pageTitle(), titleX, 18, search.x() - titleX - 10, TEXT);
        button(g, search, tr("search"), SocialHubIcons.Icon.SEARCH, mx, my, true);
        button(g, hubControl("close", layout.close()), Component.empty(), SocialHubIcons.Icon.CLOSE, mx, my, true);

        var info = minecraft.getConnection().getPlayerInfo(minecraft.player.getUUID());
        var skin = info == null ? DefaultPlayerSkin.get(minecraft.player.getUUID()) : info.getSkin();
        rounded(g, 10, 43, 140, 61, 5, RAISED);
        rounded(g, 15, 49, 35, 35, 4, INSET);
        PlayerFaceRenderer.draw(g, skin, 18, 52, 29);
        text(g, Component.literal(playerName(community.getString("SelfName"))), 56, 54, 89, TEXT);
        boolean resident = community.hasUUID("OwnCity");
        text(g, resident ? Component.literal(community.getString("OwnName")) : tr("no_city"), 56, 70, 89, MUTED);
        Component role = resident ? Component.translatable("role.createcityexpansioncore." +
                community.getString("OwnRole").toLowerCase(Locale.ROOT)) : tr("independent");
        text(g, role, 16, 89, 128, ACCENT);

        long now = net.minecraft.Util.getMillis();
        float blend = CommunityFx.reduced || lastFrame == 0 ? 1 :
                (float) (1 - Math.exp(-(now - lastFrame) / 65.0));
        lastFrame = now;
        var active = settingsOpen() ? hubControl("settings", layout.settings()) : navControl(section);
        indicator += (active.y() + active.height() / 2f - indicator) * blend;
        renderNavigation(g, mx, my, blend);
        rounded(g, 5, Math.round(indicator) - 10, 3, 20, 1, ACCENT);
        BankClient.ensure();
        var cash=hubControl("balance",layout.balance());
        button(g,cash,Component.literal(BankClient.ready()?BankClient.money(BankClient.wallet())+" CR":"— CR"),
                SocialHubIcons.Icon.BANK,mx,my,true);
        var settings = hubControl("settings", layout.settings());
        SocialHubIcons.paintButton(g, font, new WorldMapUiLayout.Rect(settings.x(), settings.y(), settings.width(), settings.height()),
                tr("settings"), SocialHubIcons.Icon.SETTINGS, buttonMotion, settings.contains(mx,my), true, settingsOpen(), false);
        if(section==Section.INBOX)inbox(g,mx,my);
        float fade=1-CommunityFx.ease((now-changed)/140.0);if(fade>0){var r=layout.content();g.fill(r.x(),r.y(),r.right(),r.bottom(),((int)(95*fade)<<24)|(SURFACE&0xFFFFFF));}
        if(inspected!=null)drawer(g,mx,my);
        float opening=1-CommunityFx.ease((now-opened)/180.0);if(opening>0)g.fill(1,1,SocialHubLayout.WIDTH-1,layout.height()-1,((int)(100*opening)<<24)|(SURFACE&0xFFFFFF));g.flush();g.pose().popPose();
        if (inspected == null && hubControl("back", layout.back()).contains(mx, my) && !history.isEmpty()) {
            g.renderTooltip(font, Component.translatable("gui.back"), mouseX, mouseY);
        } else if (inspected == null && hoveredSection != null && now - navHoverSince > 850) {
            g.renderTooltip(font, tr("switch_hint"), mouseX, mouseY);
        } else if(inspected==null && hubControl("close",layout.close()).contains(mx,my)) {
            g.renderTooltip(font,Component.translatable("gui.createcityexpansioncore.common.close"),mouseX,mouseY);
        }
    }
    private SocialHubLayout.Rect inboxViewport() {
        var content = layout.content();
        return new SocialHubLayout.Rect(content.x(), content.y() + 36, content.width(), content.height() - 36);
    }

    private void clampInboxScroll() {
        inboxScroll = Math.clamp(inboxScroll, 0,
                Math.max(0, SocialInboxLayout.height(inboxRows) - inboxViewport().height() + 6));
    }

    private SocialHubLayout.Rect inboxBounds(SocialInboxLayout.Row row, SocialHubLayout.Rect viewport) {
        var bounds = new SocialHubLayout.Rect(viewport.x() + 12, viewport.y() + 6 + row.top() - inboxScroll,
                viewport.width() - 24, row.height());
        if (row.kind() == SocialInboxLayout.Kind.GROUP) return bounds;
        String key = "inbox." + row.key();
        var clip = layout.screen(viewport);
        UiEditLayout.setElementViewport("hub." + key,
                new com.example.examplemod.client.uiedit.UiEditModel.Bounds(clip.x(), clip.y(), clip.width(), clip.height()));
        return hubControl(key, bounds);
    }

    private void inbox(GuiGraphics g, double mx, double my) {
        var viewport = inboxViewport();
        var panel = layout.content();
        panel(g, panel.x() + 2, panel.y(), panel.width() - 4, panel.height());
        int top = panel.y() + 8;
        rounded(g, panel.x() + 12, top, panel.width() - 24, 26, 4, RAISED);
        SocialHubIcons.Icon.NOTIFICATIONS.draw(g, panel.x() + 20, top + 5, true, 0);
        text(g, tr(inboxRows.isEmpty() ? "inbox_info" : "inbox_hint"), panel.x() + 46, top + 9, panel.width() - 100, MUTED);
        if (inboxRows.isEmpty()) {
            int center = viewport.x() + viewport.width() / 2;
            int y = viewport.y() + viewport.height() / 2 - 33;
            boolean loading = !inboxLoaded && summaryRequest != null;
            float t = CommunityFx.ease((net.minecraft.Util.getMillis() - changed) / 320.0);
            int iconY = y + Math.round(9 * (1 - t));
            rounded(g, center - 21, iconY, 42, 34, 6, 0xff314438);
            var icon = loading ? SocialHubIcons.Icon.REFRESH : SocialHubIcons.Icon.CHECK;
            icon.draw(g, center - 8, iconY + 9, true, 0);
            g.drawCenteredString(font, tr(loading ? "inbox_loading" : "inbox_empty"), center, y + 50, TEXT);
            return;
        }
        clampInboxScroll();
        var clip = layout.screen(viewport);
        g.flush();
        g.enableScissor(clip.x(), clip.y(), clip.right(), clip.bottom());
        try {
            for (var row : inboxRows) {
                var bounds = inboxBounds(row, viewport);
                if (bounds.bottom() <= viewport.y() || bounds.y() >= viewport.bottom()) continue;
                boolean hovered = viewport.contains(mx, my) && bounds.contains(mx, my);
                switch (row.kind()) {
                    case GROUP -> drawInboxGroup(g, row, bounds);
                    case EVENT -> drawInboxEvent(g, row.event(), bounds, hovered);
                    case READ_TOGGLE -> drawReadToggle(g, row.count(), bounds, hovered);
                }
            }
            g.flush();
        } finally {
            g.disableScissor();
        }
        CommunityPage.scrollIndicator(g, viewport, SocialInboxLayout.height(inboxRows) + 6, inboxScroll);
    }

    private void drawInboxGroup(GuiGraphics g, SocialInboxLayout.Row row, SocialHubLayout.Rect bounds) {
        rounded(g, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 4, SURFACE);
        int x = bounds.x() + 8;
        int y = bounds.y() + (bounds.height() - SocialHubIcons.SIZE) / 2;
        switch (row.group()) {
            case CITY -> SocialHubIcons.navigation(g, bounds, Section.CITY, false);
            case FRIENDS -> SocialHubIcons.navigation(g, bounds, Section.FRIENDS, false);
            case MESSAGES -> SocialHubIcons.navigation(g, bounds, Section.MESSAGES, false);
            case WALL -> SocialHubIcons.Icon.WALL.draw(g, x, y, false, 0);
            case PROJECTS -> SocialHubIcons.Icon.PROJECTS.draw(g, x, y, false, 0);
            case FINANCES -> SocialHubIcons.navigation(g, bounds, Section.FINANCES, false);
            case ALLIANCE -> SocialHubIcons.navigation(g, bounds, Section.ALLIANCE, false);
            case OTHER -> SocialHubIcons.navigation(g, bounds, Section.INBOX, false);
        }
        int labelX = bounds.x() + SocialHubIcons.LABEL_OFFSET;
        text(g, tr("inbox_group." + row.group().name().toLowerCase(Locale.ROOT)),
                labelX, bounds.y() + 6, bounds.right() - labelX - 32, TEXT);
        g.drawCenteredString(font, Integer.toString(row.count()), bounds.right() - 16, bounds.y() + 6, MUTED);
    }

    private void drawInboxEvent(GuiGraphics g, CompoundTag event, SocialHubLayout.Rect bounds, boolean hovered) {
        boolean unread = !event.getBoolean("Read");
        String kind = event.getString("Kind");
        boolean canOpen = !kind.equals("wall_comment") || event.hasUUID("Post") && WallScreen.enhanced();
        var rect = new WorldMapUiLayout.Rect(bounds.x(), bounds.y(), bounds.width(), bounds.height());
        float hoverAmount = buttonMotion.amount(rect, hovered);
        int color = DispatchMotion.tint(unread ? 0xff2e302a : INSET, RAISED, CommunityFx.reduced ? (hovered ? 1 : 0) : hoverAmount);
        rounded(g, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 5, color);
        if (canOpen && !event.getBoolean("Resolved")) SocialHubIcons.Icon.CHEVRON.draw(g,
                bounds.right() - 28 + Math.round(3 * hoverAmount), bounds.y() + 16, hovered, hoverAmount);
        if (unread) g.fill(bounds.x() + 1, bounds.y() + 7, bounds.x() + 3, bounds.bottom() - 7, ACCENT);
        String translation = "gui.createcityexpansioncore.hub.event." + kind;
        text(g, Component.translatableWithFallback(translation, tr("inbox_event").getString()),
                bounds.x() + 12, bounds.y() + 7, bounds.width() - 50, unread ? TEXT : MUTED);
        String name = event.getString("Name");
        if (event.hasUUID("Peer") && (kind.startsWith("friend_") || kind.equals("message") || kind.equals("wall_comment"))) {
            name = ClientPlayerNames.display(event.getUUID("Peer"),name);
        } else if (kind.startsWith("cr_") && !kind.equals("cr_deposit") && !kind.equals("cr_withdraw")) {
            int split = name.indexOf(" CR · ");
            if (split>=0) name = name.substring(0,split+6)+ClientPlayerNames.display(null,name.substring(split+6));
        }
        var detail = Component.literal(name);
        if (event.getBoolean("Resolved")) detail.append(" · ").append(tr("project_closed"));
        text(g, detail, bounds.x() + 12, bounds.y() + 21, bounds.width() - 50, MUTED);
        String when = INBOX_TIME.format(java.time.Instant.ofEpochMilli(event.getLong("Time"))
                .atZone(java.time.ZoneId.systemDefault()));
        Component caption=pendingInboxReads.containsKey(event.getUUID("Id"))
                ? PolishedWorldMapScreen.atlasText("read_pending") : Component.literal(when);
        text(g, caption, bounds.x() + 12, bounds.y() + 35, bounds.width() - 24, MUTED);
    }

    private void drawReadToggle(GuiGraphics g, int count, SocialHubLayout.Rect bounds, boolean hovered) {
        var rect = new WorldMapUiLayout.Rect(bounds.x(), bounds.y(), bounds.width(), bounds.height());
        SocialHubIcons.paintButton(g,font,rect,tr("inbox_read",count),SocialHubIcons.Icon.NOTIFICATIONS,
                buttonMotion,hovered,true,showReadNotifications,false);
        int textY = bounds.y() + (bounds.height() - font.lineHeight) / 2;
        g.drawCenteredString(font, showReadNotifications ? "⌃" : "⌄", bounds.right() - 14, textY, ACCENT);
    }

    private boolean clickInbox(double x, double y) {
        var viewport = inboxViewport();
        if (!viewport.contains(x, y)) return true;
        for (var row : inboxRows) {
            if (row.kind() == SocialInboxLayout.Kind.GROUP || !inboxBounds(row, viewport).contains(x, y)) continue;
            if (row.kind() == SocialInboxLayout.Kind.READ_TOGGLE) {
                showReadNotifications = !showReadNotifications;
                rebuildInbox(false);
            } else {
                openInboxEvent(row.event());
            }
            return true;
        }
        return true;
    }

    private void openInboxEvent(CompoundTag event) {
        UUID eventId = event.getUUID("Id");
        if (!event.getBoolean("Read") && !pendingInboxReads.containsKey(eventId)) {
            UUID request = UUID.randomUUID();
            pendingInboxReads.put(eventId, request);
            readDeadlines.put(eventId,net.minecraft.Util.getMillis()+8000);
            PacketDistributor.sendToServer(new CommunityRequestPayload(request, CommunityRequestPayload.Action.READ_INBOX,
                    null, null, eventId, 0, 0, ""));
            rebuildInbox(true);
        }
        UUID peer = event.hasUUID("Peer") ? event.getUUID("Peer") : null;
        String kind = event.getString("Kind");
        if (kind.equals("wall_comment")) {
            if (event.hasUUID("Post") && WallScreen.enhanced()) WallScreen.openThread(this, event.getUUID("Post"));
            return;
        }
        if (kind.startsWith("cr_")) {
            BankScreen.openNotice(this, kind);
            return;
        }
        if (event.hasUUID("Project")) {
            if (!event.getBoolean("Resolved")) ProjectWorkspaceScreen.open(this, event.getUUID("Project"));
            return;
        }
        if (event.hasUUID("Group")) {
            SocialScreen.openGroup(this, event.getUUID("Group"));
            return;
        }
        if ("friend_request".equals(kind)) {
            SocialScreen.openRequests(this);
            return;
        }
        if (event.hasUUID("Alliance")) {
            if ("alliance_message".equals(kind)) AllianceScreen.openChat(this, event.getUUID("Alliance"));
            else AllianceScreen.openCouncil(this, event.getUUID("Alliance"));
        } else if ("message".equals(kind) && peer != null) SocialScreen.open(this, peer);
        else if ("city_invite".equals(kind)) CommunityScreen.open(this);
        else if (event.hasUUID("City")) CommunityScreen.openCity(this, event.getUUID("City"));
        else if (peer != null) inspect(peer);
    }

    private boolean canManageInspected(){return inspected!=null&&inspectedMembership.hasUUID("Selected")&&inspected.equals(inspectedMembership.getUUID("Selected"))&&inspectedMembership.getBoolean("Manage");}
    private void drawer(GuiGraphics g,double mx,double my){var c=layout.content();g.fill(c.x(),c.y(),c.right(),c.bottom(),CommunityPalette.SCRIM);var r=layout.drawer(progress());var clip=layout.screen(c);g.flush();g.enableScissor(clip.x(),clip.y(),clip.right(),clip.bottom());panel(g,r.x(),r.y(),r.width(),r.height());text(g,tr("player_card"),r.x()+13,r.y()+15,r.width()-50,ACCENT);var close=drawerClose(r);button(g,close,Component.empty(),SocialHubIcons.Icon.CLOSE,mx,my,true);
        var info=minecraft.getConnection().getPlayerInfo(inspected);var skin=info==null?com.example.examplemod.client.LauncherSkins.resolve(inspected,inspectedSkin==null?DefaultPlayerSkin.get(inspected):inspectedSkin.get()):info.getSkin();PlayerFaceRenderer.draw(g,skin,r.x()+14,r.y()+44,38);text(g,inspectedProfile==null?tr(inspectRequest==null?"unavailable":"loading"):Component.literal(ClientPlayerNames.display(inspected,inspectedProfile.name())),r.x()+63,r.y()+47,r.width()-75,TEXT);text(g,inspectedProfile==null?tr("loading"):tr(inspectedProfile.online()?"online":"offline"),r.x()+63,r.y()+65,r.width()-75,MUTED);
        if (inspectedProfile != null) {
            var p = inspectedProfile;
            text(g, p.city().isBlank() ? tr("no_city") : Component.literal(p.city()), r.x()+14, r.y()+100, r.width()-28, TEXT);
            text(g, p.cityRole().isBlank() ? tr("independent") :
                    Component.translatable("role.createcityexpansioncore."+p.cityRole().toLowerCase(Locale.ROOT)),
                    r.x()+14, r.y()+118, r.width()-28, ACCENT);
            var state = AllianceClient.forPlayer(inspected);
            if (state != null) {
                boolean founded = state.getBoolean("Founded");
                String name = state.getString("Name");
                text(g, founded ? AllianceScreen.tr("badge", name) : tr("state_draft", name),
                        r.x()+14, r.y()+138, r.width()-28, founded ? ACCENT : MUTED);
            }
            var about = font.split(Component.literal(p.settings().about()), r.width()-28);
            if (!about.isEmpty()) g.drawString(font, about.getFirst(), r.x()+14, r.y()+165, MUTED, false);
        }
        String result=inspectResult;boolean loading=inspectRequest!=null||socialRequest!=null;boolean self=inspected.equals(minecraft.player.getUUID());var relation=inspectedSocial==null?SocialBook.Relation.UNAVAILABLE:inspectedSocial.relation();Component friendship=tr("friend");if(relation==SocialBook.Relation.OUTGOING)friendship=tr("request_sent");if(relation==SocialBook.Relation.FRIEND)friendship=tr("friends_already");if(relation==SocialBook.Relation.INCOMING)friendship=tr("accept_friend");
        button(g,hubControl("drawerAction[" + 0 + "]", layout.drawerAction(progress(),0)),tr("write"),SocialHubIcons.Icon.MESSAGES,mx,my,!loading&&!self&&SocialBook.canMessage(relation));button(g,hubControl("drawerAction[" + 1 + "]", layout.drawerAction(progress(),1)),friendship,SocialHubIcons.Icon.FRIENDS,mx,my,!loading&&!self&&(relation==SocialBook.Relation.NONE||relation==SocialBook.Relation.INCOMING));button(g,hubControl("drawerAction[" + 2 + "]", layout.drawerAction(progress(),2)),tr("full_profile"),SocialHubIcons.Icon.PROFILE,mx,my,inspectedProfile!=null);button(g,hubControl("drawerAction[" + 3 + "]", layout.drawerAction(progress(),3)),tr("invite_city"),SocialHubIcons.Icon.CITY,mx,my,inspectedProfile!=null&&inspectedProfile.city().isBlank()&&CommunityClient.canInvite()&&!self);button(g,hubControl("drawerAction[" + 4 + "]", layout.drawerAction(progress(),4)),tr("manage_member"),SocialHubIcons.Icon.EDIT,mx,my,!self&&canManageInspected());button(g,hubControl("drawerAction[" + 5 + "]", layout.drawerAction(progress(),5)),BankScreen.tr("send_money"),SocialHubIcons.Icon.BANK,mx,my,!self&&inspectedProfile!=null);
        if(!result.equals("ok")&&!result.equals("loading"))text(g,Component.translatable("gui.createcityexpansioncore.social.result."+result),r.x()+14,r.bottom()-228,r.width()-28,MUTED);g.flush();g.disableScissor();
    }
    @Override public boolean mouseClicked(double x,double y,int button){if (button == 3) { if (inspected != null) inspected = null; else goBack(); return true; }
        if (button == 1 && inspected == null && section != Section.INBOX
                && (page instanceof SocialScreen || page instanceof AllianceScreen)
                && layout.content().contains(layout.localX(x),layout.localY(y)))
            return page.mouseClicked(x,y,button);
        if(button!=0)return false;double mx=layout.localX(x),my=layout.localY(y);if(inspected!=null){var r=layout.drawer(progress());if(!r.contains(mx,my)||drawerClose(r).contains(mx,my)){inspected=null;return true;}boolean busy=inspectRequest!=null||socialRequest!=null;var relation=inspectedSocial==null?SocialBook.Relation.UNAVAILABLE:inspectedSocial.relation();UUID id=inspected;
            if(hubControl("drawerAction[" + 0 + "]", layout.drawerAction(progress(),0)).contains(mx,my)&&!busy&&!id.equals(minecraft.player.getUUID())&&SocialBook.canMessage(relation))SocialScreen.open(this,id);else if(hubControl("drawerAction[" + 1 + "]", layout.drawerAction(progress(),1)).contains(mx,my)&&!busy){if(relation==SocialBook.Relation.NONE)inspectSocial(SocialBook.Action.REQUEST);else if(relation==SocialBook.Relation.INCOMING)inspectSocial(SocialBook.Action.ACCEPT);}else if(hubControl("drawerAction[" + 2 + "]", layout.drawerAction(progress(),2)).contains(mx,my)&&inspectedProfile!=null)PlayerProfileScreen.open(this,id);else if(hubControl("drawerAction[" + 3 + "]", layout.drawerAction(progress(),3)).contains(mx,my)&&inspectedProfile!=null&&inspectedProfile.city().isBlank()&&CommunityClient.canInvite()&&!id.equals(minecraft.player.getUUID()))CommunityScreen.invite(this,id);else if(hubControl("drawerAction[" + 4 + "]", layout.drawerAction(progress(),4)).contains(mx,my)&&!id.equals(minecraft.player.getUUID())&&canManageInspected())CommunityScreen.openRoles(this,id);else if(hubControl("drawerAction[" + 5 + "]", layout.drawerAction(progress(),5)).contains(mx,my)&&!id.equals(minecraft.player.getUUID())&&inspectedProfile!=null)BankScreen.open(this,id);return true;}
        if (RrClient.available() && hubControl("rrShop", layout.nav(NAVIGATION.size())).contains(mx,my)) {
            suspendForChild();
            CommunityFx.sound("click");
            minecraft.setScreen(new RrScreen(this));
            return true;
        }
        if(hubControl("balance", layout.balance()).contains(mx,my)){select(Section.FINANCES);return true;}if(hubControl("close", layout.close()).contains(mx,my)){onClose();return true;}if(hubControl("back", layout.back()).contains(mx,my)){if (!history.isEmpty()) goBack();return true;}if(hubControl("search", layout.search()).contains(mx,my)){if (!(page instanceof PlayerProfileScreen p && p.searchView())) PlayerProfileScreen.openSearch(this);return true;}if(hubControl("settings", layout.settings()).contains(mx,my)){if(!settingsOpen()) CommunityScreen.settings(this);return true;}for(var tab:NAVIGATION)if(navControl(tab).contains(mx,my)){select(tab);return true;}
        if (section == Section.INBOX) return clickInbox(mx, my);
        return page!=null&&layout.content().contains(mx,my)&&page.mouseClicked(x,y,button);}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){if(inspected!=null)return true;if(section==Section.INBOX){inboxScroll-=(int)(dy*30);clampInboxScroll();return true;}return page!=null&&page.mouseScrolled(x,y,dx,dy);}
    @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy){return inspected==null&&section!=Section.INBOX&&page!=null&&page.mouseDragged(x,y,b,dx,dy);}
    @Override public boolean mouseReleased(double x,double y,int b){return inspected==null&&page!=null&&page.mouseReleased(x,y,b);}
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (inspected != null) {
            if (key == GLFW_KEY_ESCAPE) inspected = null;
            return true;
        }
        if (key == GLFW_KEY_TAB && (mods & GLFW_MOD_CONTROL) != 0) {
            int step = (mods & GLFW_MOD_SHIFT) == 0 ? 1 : -1;
            int index = NAVIGATION.indexOf(section);
            select(NAVIGATION.get(Math.floorMod(index + step, NAVIGATION.size())));
            return true;
        }
        if (section == Section.INBOX) {
            if (key == GLFW_KEY_ESCAPE) onClose();
            return true;
        }
        return page != null && page.keyPressed(key, scan, mods);
    }
    @Override public boolean keyReleased(int key,int scan,int mods){return inspected==null&&page!=null&&page.keyReleased(key,scan,mods);}
    @Override public boolean charTyped(char c,int mods){return inspected==null&&section!=Section.INBOX&&page!=null&&page.charTyped(c,mods);}
    @Override public void onClose(){minecraft.setScreen(parent instanceof PolishedWorldMapScreen atlas && !atlas.validReturn()?null:parent);}@Override public boolean isPauseScreen(){return false;}
    public static PolishedWorldMapScreen retainMap(PolishedWorldMapScreen map){var h=current();if(h!=null){h.suspended=true;map.returnToCommunity(h);}return map;}
    @Override public void removed() {
        if (suspended) {
            suspended = false;
            return;
        }
        if (rememberOnClose && minecraft.player != null) CommunityFx.rememberTab(destination());
        for (var child : initialized) child.removed();
        initialized.clear();
        history.clear();
        saved.clear();
        viewport.clear();
        super.removed();
    }
}
