package com.example.examplemod.client.screen;
import com.example.examplemod.client.*;
import com.example.examplemod.network.*;
import com.example.examplemod.projects.Project;
import net.minecraft.Util;
import net.minecraft.nbt.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.client.screen.WorldMapChrome.MODAL_SCRIM;

public final class CommunityDashboard extends CommunityPage {
    private CompoundTag summary=new CompoundTag(),listing=new CompoundTag();private UUID summaryRequest,listRequest;private long summaryAt,listAt,summarySent,listSent;private int tab,page,category=6;private boolean history;private String result="loading";private Runnable confirmation;private boolean declining;
    private CommunityDashboard(Screen parent){super(parent,"center");}
    public static void open(Screen parent){SocialHubScreen.show(parent,new CommunityDashboard(parent),SocialHubScreen.Section.HOME);}
    static void openProjects(Screen parent) {
        var dashboard = new CommunityDashboard(parent);
        dashboard.tab = 1;
        SocialHubScreen.show(parent, dashboard, SocialHubScreen.Section.HOME);
    }

    private final int[] tabScroll = new int[2];
    private final SocialHubIcons.HoverMotion shortcuts = new SocialHubIcons.HoverMotion();
    private static final int[] ROOFLINE = {12, 21, 15, 29, 19, 13, 23, 16, 11};
    private static final int PROJECTS_PER_PAGE = 16;
    private String projectResult = "loading";
    public boolean home(){return tab==0;}
    public static void acceptCommunity(CommunityStatePayload payload){var page=SocialHubScreen.find(CommunityDashboard.class,p->p.summaryRequest!=null&&payload.data().hasUUID("Request")&&p.summaryRequest.equals(payload.data().getUUID("Request")));if(page==null)return;page.summaryRequest=null;page.summaryAt=net.minecraft.Util.getMillis()-(payload.data().getString("Result").equals("ok")&&!payload.data().contains("Tasks")?4500:0);if(payload.data().getString("Result").equals("ok")&&payload.data().contains("Tasks"))page.summary=payload.data();page.result=payload.data().getString("Result");}
    public static void acceptWorkspace(WorkspaceState payload) {
        var data = payload.data();
        if (!data.hasUUID("Request")) return;
        var screen = SocialHubScreen.find(CommunityDashboard.class, p -> data.getUUID("Request").equals(p.listRequest));
        if (screen == null) return;
        screen.listRequest = null;
        screen.listAt = Util.getMillis();
        screen.projectResult = data.getString("Result");
        if (screen.projectResult.equals("ok")) {
            screen.listing = data;
            screen.page = data.getInt("Page");
        }
    }
    @Override protected void init(){super.init();summaryRequest=null;listRequest=null;refresh();}
    private void refresh() {
        if (summaryRequest != null) return;
        summaryRequest = UUID.randomUUID();
        summarySent = Util.getMillis();
        PacketDistributor.sendToServer(new CommunityRequestPayload(summaryRequest, CommunityRequestPayload.Action.SUMMARY,
                null, null, null, 0, 0, ""));
        if (tab == 1 && (listing.isEmpty() || summarySent - listAt > 5000)) request(WorkspaceRequest.Action.DIRECTORY, 0);
    }
    private void request(WorkspaceRequest.Action action,int value){if(listRequest!=null)return;listRequest=UUID.randomUUID();listSent=net.minecraft.Util.getMillis();PacketDistributor.sendToServer(new WorkspaceRequest(listRequest,action,null,null,0,0,page,category,value,history,"",0,0,0,0));}
    @Override public void tick() {
        long now = Util.getMillis();
        if (summaryRequest != null && now - summarySent > 8000) {
            summaryRequest = null;
            summaryAt = now;
            result = "timeout";
        }
        if (listRequest != null && now - listSent > 8000) {
            listRequest = null;
            listAt = now;
            projectResult = "timeout";
        }
        if (confirmation == null && summaryRequest == null && now - summaryAt > 5000) refresh();
        if (tab == 1 && listRequest == null && now - listAt > 5000) request(WorkspaceRequest.Action.DIRECTORY, 0);
    }

    private void select(int next) {
        if (tab == next) return;
        tabScroll[tab] = scroll;
        tab = next;
        scroll = tabScroll[tab];
        changed = Util.getMillis();
        clearHits();
        if (tab == 1 && (listing.isEmpty() || changed - listAt > 5000)) request(WorkspaceRequest.Action.DIRECTORY, 0);
    }

    private void drawHeader(GuiGraphics g) {
        rounded(g, 12, 12, 596, 60, 6, RAISED);
        rounded(g, 22, 20, 44, 44, 5, INSET);
        Component subtitle = tr("welcome");
        if (summary.hasUUID("OwnCity")) {
            AllianceScreen.drawEmblem(g, 26, 24, 36, summary.getInt("OwnColor") & 0xffffff, 0);
            subtitle = Component.literal(summary.getString("OwnName")).append(" · ").append(Component.translatable(
                    "role.createcityexpansioncore." + summary.getString("OwnRole").toLowerCase(Locale.ROOT)));
        } else {
            var id = minecraft.player.getUUID();
            var info = minecraft.getConnection().getPlayerInfo(id);
            PlayerFaceRenderer.draw(g, info == null ? DefaultPlayerSkin.get(id) : info.getSkin(), 26, 24, 36);
        }
        text(g, tr("center"), 78, 27, 360, TEXT);
        text(g, subtitle, 78, 46, 360, MUTED);
        if (font.width(subtitle) > 360) hint(new SocialHubLayout.Rect(78, 43, 360, 15), subtitle);

        // A short sunrise lights the windows in sequence. Text and input stay fixed.
        long age = Util.getMillis() - changed;
        int sun = 41 - Math.round(19 * CommunityFx.ease(age / 540.0));
        rounded(g, 543, sun, 18, 18, 8, 0xffe6ae6e);
        for (int i = 0; i < ROOFLINE.length; i++) {
            int x = 452 + 16 * i;
            int roof = 62 - ROOFLINE[i];
            g.fill(x, roof, x + 15, 62, INSET);
            g.fill(x, roof, x + 15, roof + 2, EDGE);
            boolean lit = CommunityFx.reduced || age > 110 + i * 53L;
            for (int y = roof + 5; y < 59; y += 6) {
                g.fill(x + 3, y, x + 6, y + 3, lit && (i + y) % 4 != 0 ? ACCENT : EDGE);
                g.fill(x + 9, y, x + 12, y + 3, lit && (i + y) % 5 < 2 ? 0xff92bdc7 : EDGE);
            }
        }
        g.fill(446, 62, 600, 64, EDGE);
    }

    private void shortcut(GuiGraphics g, int index, SocialHubIcons.Icon icon, Component label, int count,
                          int accent, Runnable action) {
        var b = body();
        int w = (b.width() - 16) / 2;
        var r = new SocialHubLayout.Rect(b.x() + 4 + index * (w + 8), b.y() - scroll, w, 46);
        boolean over = confirmation == null && b.contains(mx, my) && r.contains(mx, my);
        float hover = shortcuts.amount(new WorldMapUiLayout.Rect(r.x(), r.y(), w, r.height()), over);
        card(g, r, accent);
        icon.draw(g, r.x() + 13, r.y() + 15, over || count > 0, hover);
        text(g, label, r.x() + 40, r.y() + 18, w - 117, TEXT);
        if (summary.contains("Tasks")) {
            var value = Component.literal(Integer.toString(count));
            int badge = Math.max(22, font.width(value) + 10);
            rounded(g, r.right() - 36 - badge, r.y() + 14, badge, 18, 5, count > 0 ? accent : EDGE);
            g.drawString(font, value, r.right() - 36 - (badge + font.width(value)) / 2, r.y() + 19,
                    count > 0 ? INSET : TEXT, false);
        }
        SocialHubIcons.Icon.CHEVRON.draw(g, r.right() - 26 + Math.round(3 * hover), r.y() + 15, over, hover);
        buttonArea(r, action);
    }
    @Override protected void draw(GuiGraphics g, float partial) {
        shortcuts.beginFrame();
        drawHeader(g);
        var tasks = tr("tasks").copy();
        int due = summary.getInt("TaskCount") + (DailyRewardsClient.available() ? 1 : 0);
        if (due > 0) tasks.append(" · " + due);
        boolean news = ReleaseNewsClient.available();
        boolean wall = WallScreen.available();
        int tabs = 2 + (news ? 1 : 0) + (wall ? 1 : 0);
        tabButton(g, 0, tabs, tasks, SocialHubIcons.Icon.HOME, () -> select(0), confirmation == null, tab == 0);
        tabButton(g, 1, tabs, tr("projects"), SocialHubIcons.Icon.PROJECTS, () -> select(1), confirmation == null, tab == 1);
        if (news) {
            int count=ReleaseNewsClient.unread();
            var label=tr("news").copy();
            if (count>0) label.append(" · "+count).withColor(ACCENT);
            tabButton(g,2,tabs,label,SocialHubIcons.Icon.RECEIPT,SocialHubScreen::openNewspaper,confirmation==null,false);
        }
        if (wall) tabButton(g, tabs - 1, tabs, tr("wall"), SocialHubIcons.Icon.EDIT,
                () -> WallScreen.open(this), confirmation == null, false);
        clip(g);
        if (tab == 0) drawTasks(g);
        else drawProjects(g);
        unclip(g);
        if (tab == 0) {
            button(g, layout.footer(0, 2), tr("refresh"), this::refresh, summaryRequest == null, false);
            hint(layout.footer(0, 2), tr(summaryRequest != null ? "loading" : result));
            button(g, layout.footer(1, 2), tr("my_city"), () -> CommunityScreen.openOwnCity(this), true, false);
        } else {
            drawProjectControls(g);
        }
        if (confirmation != null) {
            clearHits();
            g.fill(0, 0, 620, layout.height(), MODAL_SCRIM);
            hitsForModal(g);
        }
    }

    private void drawTasks(GuiGraphics g) {
        shortcut(g, 0, SocialHubIcons.Icon.MESSAGES, tr("dialogs"),
                summary.getInt("Unread") + summary.getInt("AllianceUnread"), 0xff77bdd2,
                () -> SocialScreen.openDialogs(this));
        shortcut(g, 1, SocialHubIcons.Icon.FRIENDS, Component.translatable("gui.createcityexpansioncore.social.incoming_requests"),
                summary.getInt("FriendRequests"), 0xff8cc7aa, () -> SocialScreen.openRequests(this));
        int y = 56;
        if (DailyRewardsClient.available()) {
            task(g, y, SocialHubIcons.Icon.GIFT, tr("daily"), tr("daily_hint"), tr("collect"),
                    SocialHubScreen::openDailyRewards, ACCENT);
            y += 68;
        }
        for (var raw : summary.getList("Tasks", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag)raw;
            var id = entry.getUUID("Id");
            var name = Component.literal(entry.getString("Name"));
            String kind = entry.getString("Kind");
            if (kind.equals("invite")) {
                var r = row(y, 84);
                card(g, r, ACCENT);
                SocialHubIcons.Icon.CITY.draw(g, r.x() + 13, r.y() + 15, false, 0);
                text(g, name, r.x() + 39, r.y() + 10, r.width() - 52, TEXT);
                text(g, tr("task.invite"), r.x() + 39, r.y() + 28, r.width() - 52, MUTED);
                button(g, new SocialHubLayout.Rect(r.x() + 13, r.y() + 47, 266, 26), tr("decline"),
                        () -> invite(entry, false), summaryRequest == null, false);
                var join = new SocialHubLayout.Rect(r.x() + 291, r.y() + 47, 280, 26);
                button(g, join, tr("join"), () -> invite(entry, true), entry.getBoolean("Allowed") && summaryRequest == null, true);
                if (!entry.getBoolean("Allowed")) hint(join, tr("invite_unavailable"));
                y += 92;
            } else {
                boolean project = kind.equals("project");
                Runnable action = project ? () -> ProjectWorkspaceScreen.open(this, id) : () -> AllianceScreen.openCouncil(this, id);
                task(g, y, project ? SocialHubIcons.Icon.PROJECTS : SocialHubIcons.Icon.ALLIANCE, name,
                        tr("task." + entry.getString("Action")), tr("view"), entry.getBoolean("Allowed") ? action : null,
                        project ? 0xff77bdd2 : ACCENT);
                y += 68;
            }
        }
        var boards = summary.getList("BoardProjects", Tag.TAG_COMPOUND);
        if (!boards.isEmpty()) drawBoardProjects(g, y, boards);
        if (!summary.contains("Tasks")) {
            var r = row(y, 44);
            text(g, tr(summaryRequest != null || result.equals("ok") ? "loading" : result), r.x() + 14, r.y() + 16, r.width() - 28, MUTED);
        } else if (y == 56 && boards.isEmpty()) {
            var r = row(y, 72);
            card(g, r, 0xff8cc7aa);
            SocialHubIcons.Icon.CHECK.draw(g, r.x() + 14, r.y() + 17, true, 0);
            text(g, tr("all_clear"), r.x() + 42, r.y() + 18, r.width() - 58, TEXT);
            text(g, tr("all_clear_hint"), r.x() + 42, r.y() + 40, r.width() - 58, MUTED);
        }
    }

    private void drawProjects(GuiGraphics g) {
        var entries = listing.getList("Rows", Tag.TAG_COMPOUND);
        if (entries.isEmpty()) {
            var r = row(0, 60);
            String key = listRequest != null ? "loading" : projectResult.equals("ok") ? "empty" : projectResult;
            text(g, tr(key), r.x() + 12, r.y() + 20, r.width() - 24, MUTED);
            return;
        }
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            var r = row(i * 70, 62);
            if (r.bottom() <= body().y() || r.y() >= body().bottom()) continue;
            var status = Project.Status.valueOf(entry.getString("Status"));
            card(g, r, ProjectMapStyle.color(Project.Scope.valueOf(entry.getString("Scope")), status));
            var title = Component.literal(entry.getString("Title"));
            text(g, title, r.x() + 14, r.y() + 10, r.width() - 176, TEXT);
            if (font.width(title) > r.width() - 176) hint(r, title);
            var state = Component.translatable("gui.createcityexpansioncore.projects.status." + status.name().toLowerCase(Locale.ROOT));
            var type = Component.translatable("gui.createcityexpansioncore.projects.category." + entry.getString("Category").toLowerCase(Locale.ROOT));
            text(g, state.append(" · ").append(type), r.x() + 14, r.y() + 26, r.width() - 176, MUTED);
            int total = entry.getInt("Stages");
            if (total > 0) {
                int done = Math.clamp(entry.getInt("Done"), 0, total);
                g.fill(r.x() + 14, r.y() + 46, r.x() + 201, r.y() + 50, EDGE);
                g.fill(r.x() + 14, r.y() + 46, r.x() + 14 + 187 * done / total, r.y() + 50, 0xff86cfa0);
                text(g, Component.literal(done + " / " + total), r.x() + 210, r.y() + 44, 120, MUTED);
            }
            var control = new SocialHubLayout.Rect(r.right() - 147, r.y() + 17, 134, 28);
            button(g, control, tr("view"), SocialHubIcons.Icon.CHEVRON,
                    () -> ProjectWorkspaceScreen.open(this, entry.getUUID("Id")), true, false);
        }
    }

    private void changeProjectPage(int next) {
        page = next;
        scroll = 0;
        changed = Util.getMillis();
        listing = new CompoundTag();
        clearHits();
        request(WorkspaceRequest.Action.DIRECTORY, 0);
    }

    private void drawProjectControls(GuiGraphics g) {
        boolean ready = listRequest == null;
        var filter = category == 6 ? tr("all_categories") : Component.translatable(
                "gui.createcityexpansioncore.projects.category." + Project.Category.values()[category].name().toLowerCase(Locale.ROOT));
        button(g, layout.footer(0, 4), filter, SocialHubIcons.Icon.PROJECTS, () -> {
            category = (category + 1) % 7;
            changeProjectPage(0);
        }, ready, category != 6);
        button(g, layout.footer(1, 4), tr("history"), () -> {
            history = !history;
            changeProjectPage(0);
        }, ready, history);
        int y = layout.footer(2, 4).y();
        int pages = Math.ceilDiv(listing.getInt("Total"), PROJECTS_PER_PAGE);
        button(g, new SocialHubLayout.Rect(310, y, 42, 23), Component.literal("‹"), () -> changeProjectPage(page - 1),
                ready && page > 0, false);
        if (pages > 0) g.drawCenteredString(font, (page + 1) + " / " + pages, 455, y + 7, MUTED);
        button(g, new SocialHubLayout.Rect(561, y, 42, 23), Component.literal("›"), () -> changeProjectPage(page + 1),
                ready && page + 1 < pages, false);
    }
    private void drawBoardProjects(GuiGraphics g,int y,ListTag boards){
        var heading=row(y,22);
        text(g,Component.translatable("board.ccec.community_projects"),heading.x()+12,heading.y()+6,heading.width()-24,ACCENT);
        y+=25;
        for(var raw:boards){
            var project=(CompoundTag)raw;
            var requests=project.getList("Requests",Tag.TAG_COMPOUND);
            boolean large=project.contains("Facility");
            int detail=large || project.getInt("Openings")>0?16:0;
            int height=32+detail+requests.size()*18;
            var r=row(y,height);
            card(g,r,project.getBoolean("Accepting")?ACCENT:MUTED);
            SocialHubIcons.Icon.PROJECTS.draw(g,r.x()+10,r.y()+7,false,0);
            var title=project.getString("Title");
            boolean share = project.hasUUID("ProjectId") && WallScreen.enhanced();
            var caption = title.isBlank() ? Component.translatable("block.createcityexpansioncore.project_board") : Component.literal(title);
            int titleWidth = r.width() - (share ? 291 : 185);
            text(g, caption, r.x()+34, r.y()+10, titleWidth, TEXT);
            if (font.width(caption) > titleWidth) hint(new SocialHubLayout.Rect(r.x()+34, r.y()+6, titleWidth, 18), caption);
            if (share) button(g, new SocialHubLayout.Rect(r.right()-249, r.y()+4, 100, 22), tr("wall.share"),
                    () -> WallScreen.share(this, WallRequestPayload.LinkKind.BOARD, project.getUUID("ProjectId"), title), true, false);
            var dim=net.minecraft.resources.ResourceLocation.tryParse(project.getString("Dimension"));
            if(detail!=0){
                var info=Component.empty();
                if(large){
                    var facility=com.example.examplemod.projectboard.BoardFacility.read(project.getString("Facility"));
                    info.append(Component.translatable(facility.label())).append(" "+project.getInt("Progress")+"%");
                }
                if(project.getInt("Openings")>0)info.append(large?" · ":"").append(Component.translatable("board.ccec.openings",project.getInt("Openings")));
                text(g,info,r.x()+14,r.y()+30,r.width()-28,ACCENT);
            }
            button(g,new SocialHubLayout.Rect(r.right()-143,r.y()+4,135,22),Component.translatable("board.ccec.show_map"),
                    ()->PolishedWorldMapScreen.showCommunityBoard(dim,net.minecraft.core.BlockPos.of(project.getLong("Pos"))),dim!=null,false);
            for(int i=0;i<requests.size();i++){
                var request=requests.getCompound(i);
                var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(request.getString("Item")));
                var line=Component.translatable("board.ccec.supply_line",item.getDescription(),request.getInt("Remaining"),request.getLong("Price"));
                if(request.getInt("Payable")<request.getInt("Remaining"))
                    line.append(Component.translatable("board.ccec.supply_funded",request.getInt("Payable")));
                text(g,line,r.x()+14,r.y()+30+detail+i*18,r.width()-28,MUTED);
                if(font.width(line)>r.width()-28)hint(new SocialHubLayout.Rect(r.x()+10,r.y()+26+detail+i*18,r.width()-20,17),line);
            }
            y+=height+6;
        }
    }
    private void task(GuiGraphics g,int y,SocialHubIcons.Icon icon,Component title,Component detail,Component action,Runnable run,int color){
        var r=row(y,60);
        card(g,r,color);
        boolean over = run != null && confirmation == null && body().contains(mx, my) && r.contains(mx, my);
        icon.draw(g,r.x()+13,r.y()+20,over,0);
        text(g,title,r.x()+39,r.y()+10,r.width()-190,TEXT);
        text(g,detail,r.x()+39,r.y()+31,r.width()-190,MUTED);
        var control=new SocialHubLayout.Rect(r.right()-140,r.y()+16,128,28);
        button(g,control,action,icon==SocialHubIcons.Icon.GIFT?SocialHubIcons.Icon.GIFT:SocialHubIcons.Icon.CHEVRON,
                run,run!=null,false);
        if (font.width(title) > r.width() - 190) hint(new SocialHubLayout.Rect(r.x()+39, r.y()+5, r.width()-190, 18), title);
        if (font.width(detail) > r.width() - 190) hint(new SocialHubLayout.Rect(r.x()+39, r.y()+26, r.width()-190, 22), detail);
    }
    private void invite(CompoundTag t,boolean accept){declining=!accept;confirmation=()->{if(summaryRequest!=null)return;summaryRequest=UUID.randomUUID();summarySent=net.minecraft.Util.getMillis();PacketDistributor.sendToServer(new CommunityRequestPayload(summaryRequest,accept?CommunityRequestPayload.Action.ACCEPT:CommunityRequestPayload.Action.DECLINE,t.getUUID("Id"),null,t.getUUID("Token"),0,0,""));};}
    private void hitsForModal(GuiGraphics g){int y=layout.height()/2-55;panel(g,100,y,420,116);g.drawWordWrap(font,tr(declining?"confirm_decline":"confirm_join"),116,y+15,388,TEXT);button(g,new SocialHubLayout.Rect(116,y+67,180,28),tr("cancel"),()->confirmation=null,true,false);button(g,new SocialHubLayout.Rect(312,y+67,192,28),tr(declining?"decline":"join"),()->{var run=confirmation;confirmation=null;run.run();},summaryRequest==null,true);}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){return confirmation!=null||super.mouseScrolled(x,y,dx,dy);}
    @Override public boolean keyPressed(int key,int scan,int mods){if(confirmation!=null){if(key==256)confirmation=null;return true;}return super.keyPressed(key,scan,mods);}
    @Override public boolean mouseClicked(double x,double y,int button){if(confirmation!=null){double lx=layout.localX(x),ly=layout.localY(y);int top=layout.height()/2-55;if(!new SocialHubLayout.Rect(100,top,420,116).contains(lx,ly))return true;}return super.mouseClicked(x,y,button);}
}
