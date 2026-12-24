package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.menu.CityPylonMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import net.minecraft.world.level.ChunkPos;

import java.util.HashSet;
import java.util.Set;

import static com.example.examplemod.client.screen.CityPylonTheme.*;

/** Landing page for the city pylon. The atlas and management screens keep their existing state. */
public final class CityPylonOverviewScreen extends CityPylonPageScreen {
    private static final String[] LINKS={"home","button","territory","members","projects","chats","relations","map"};
    private static final SocialHubIcons.Icon[] ICONS={SocialHubIcons.Icon.HOME,SocialHubIcons.Icon.MEDAL,
            SocialHubIcons.Icon.CITY,SocialHubIcons.Icon.FRIENDS,SocialHubIcons.Icon.PROJECTS,
            SocialHubIcons.Icon.MESSAGES,SocialHubIcons.Icon.ALLIANCE,SocialHubIcons.Icon.SEARCH};
    private final CityPylonScreen root;
    private final CityPylonMenu menu;
    private final ReputationScreen rating;
    private final SocialHubIcons.HoverMotion motion=new SocialHubIcons.HoverMotion();
    private Set<CityPlot> countedPlots=Set.of();
    private int claimedChunks;
    private boolean centered;
    private long nextGrowthRefresh;

    public CityPylonOverviewScreen(CityPylonScreen root) {
        super(tr("title"));
        this.root=root;
        this.menu=root.getMenu();
        this.rating=new ReputationScreen(menu);
    }

    private static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.workspace.center."+key,values);
    }

    private Rect control(String name,Rect r) {
        return CityPylonWorkspace.pageControl(this,"center."+name,r.x(),r.y(),r.width(),r.height(),Rect::new);
    }

    boolean detailsOpen() { return rating.details; }

    @Override public void render(GuiGraphics g,int mx,int my,float pt) {
        motion.beginFrame();
        root.workspaceSyncMapData();
        var l=new CityCenterLayout(width,height);
        g.fill(l.side(),1,l.side()+1,height-1,LINE);
        drawStatistics(g,l);
        for (int i=0;i<LINKS.length;i++) {
            var r=control("quick."+LINKS[i],l.nav(i));
            boolean active=i==(rating.details?1:0), hover=r.contains(mx,my);
            rounded(g,r.x(),r.y(),r.width(),r.height(),5,active?CommunityPalette.SELECTED:hover?METAL:DEEP);
            if (active) rounded(g,r.x(),r.y()+4,3,r.height()-8,1,BRASS_TEXT);
            ICONS[i].draw(g,r.x()+9,r.y()+(r.height()-16)/2,active||hover,motion.amount(r,hover));
            Component label=i<2||i>=6?ReputationScreen.tr(LINKS[i]):tr("quick."+LINKS[i]);
            line(g,label,r.x()+32,r.y()+(r.height()-8)/2,r.width()-36,active?BRASS_TEXT:TEXT);
        }
        var profile=control("profile",l.profile());
        SocialHubIcons.paintButton(g,font,profile,Component.translatable("gui.createcityexpansioncore.profile.my_profile"),
                SocialHubIcons.Icon.PROFILE,motion,profile.contains(mx,my),true,false,false,true);
        rating.render(g,font,l,mx,my,motion);
        if (!rating.details) {
            drawDevelopment(g,control("development",l.development()),mx,my);
            drawMinimap(g,control("map",l.map()),mx,my);
        }
    }

    private void drawStatistics(GuiGraphics g,CityCenterLayout l) {
        int w=l.side()-10;
        rounded(g,1,0,w,88,6,METAL);
        rounded(g,8,7,32,32,4,DEEP);
        AllianceScreen.drawEmblem(g,10,9,28,menu.getColorRgb(),0);
        line(g,Component.literal(menu.getCityName()),46,11,w-51,TEXT);
        line(g,ReputationScreen.tr("level",menu.getCityLevel()),46,26,w-51,BRASS_TEXT);
        var plots=root.ownTerritoryPlots();
        if (!countedPlots.equals(plots)) {
            countedPlots=plots;
            claimedChunks=countChunks(plots);
        }
        statistic(g,w,49,tr("players"),Integer.toString(menu.getMemberCount()));
        statistic(g,w,67,ReputationScreen.tr("chunks"),plots.size()<menu.getPlotCount()?"…":Integer.toString(claimedChunks));
    }

    private void statistic(GuiGraphics g,int w,int y,Component name,String value) {
        line(g,name,10,y,w-24-font.width(value),MUTED);
        g.drawString(font,value,w-9-font.width(value),y,TEXT,false);
    }

    static int countChunks(Set<CityPlot> plots) {
        var chunks = new HashSet<Long>();
        for (var plot : plots) {
            for (int x = plot.minChunkX(); x <= plot.maxChunkX(); x++) {
                for (int z = plot.minChunkZ(); z <= plot.maxChunkZ(); z++) {
                    chunks.add(ChunkPos.asLong(x,z));
                }
            }
        }
        return chunks.size();
    }

    private void drawDevelopment(GuiGraphics g, WorldMapUiLayout.Rect rect,int mx,int my) {
        drawCard(g,rect,BRASS_TEXT,rect.contains(mx,my));
        heading(g,rect,"development",SocialHubIcons.Icon.CHECK);
        int x = rect.x()+11;
        int y = rect.y()+35;
        int width = Math.max(1,rect.width()-22);
        int level=menu.getCityLevel();
        line(g,tr("growth.summary",level,menu.getPlotCount(),menu.getProjectCapacity()),x,y,width,BRASS_TEXT);
        if(level<3 && net.minecraft.Util.getMillis()>=nextGrowthRefresh){
            nextGrowthRefresh=net.minecraft.Util.getMillis()+4000;
            com.example.examplemod.personnel.GrowthNetwork.request(menu,"view","");
        }
        var state=menu.growth;
        Component status=level==3?tr("growth.max"):state.getInt("level")!=level?tr("growth.loading"):
                state.getBoolean("ready")?tr("growth.ready"):
                tr("growth.count",state.getInt("count"),state.getInt("need"));
        line(g,status,x,y+18,width,MUTED);
        int row=y+38;
        if (level<3 && state.getInt("level")==level && state.getInt("count")==0) {
            int panelHeight=rect.bottom()-42-row;
            rounded(g,x,row,width,panelHeight,5,PANEL);
            SocialHubIcons.Icon.PROJECTS.draw(g,x+9,row+9,true,0);
            line(g,ReputationScreen.tr("next"),x+31,row+13,width-40,BRASS_TEXT);
            int baseline=row+34;
            for (var part:font.split(ReputationScreen.tr("choose"),width-20)) {
                if (baseline+9>row+panelHeight-4) break;
                g.drawString(font,part,x+10,baseline,MUTED,false);
                baseline+=12;
            }
        }
        if(level<3 && state.getInt("level")==level)for(var entry:state.getList("cards",10)){
            var card=(net.minecraft.nbt.CompoundTag)entry;
            if(!card.getBoolean("active") || row+17>rect.bottom()-34)continue;
            int progress=card.getInt("progress");
            line(g,Component.literal(card.getString("title")),x,row,width-34,TEXT);
            String amount=progress+"%";
            line(g,Component.literal(amount),x+width-font.width(amount),row,34,BRASS_TEXT);
            g.fill(x,row+12,x+width,row+15,LINE);
            g.fill(x,row+12,x+width*progress/100,row+15,GREEN);
            row+=24;
        }
        var open=new Rect(x,rect.bottom()-32,width,22);
        SocialHubIcons.paintButton(g,font,open,tr("growth.open"),SocialHubIcons.Icon.NEXT,motion,
                rect.contains(mx,my),true,false,false,true);
    }

    private void drawMinimap(GuiGraphics g, WorldMapUiLayout.Rect rect, int mx, int my) {
        boolean hovered = rect.contains(mx,my);
        float hover = motion.amount(rect,hovered);
        var map = root.getMapPanel();
        map.setDrawInternalControls(false);
        map.setGuiScale(1);
        if (!centered) {
            map.centerOn(menu.getPylonPos());
            centered = true;
        }
        g.pose().pushPose();
        try {
            SocialHubIcons.scaleButton(g,rect,hover);
            drawCard(g,rect,0xff84c3cc,hovered);
            heading(g,rect,"quick.territory",SocialHubIcons.Icon.CITY);
            map.render(g,rect.x()+7,rect.y()+30,Math.max(1,rect.width()-14),Math.max(1,rect.height()-37),-10000,-10000);
        } finally {
            g.pose().popPose();
        }
    }

    private void drawCard(GuiGraphics g, WorldMapUiLayout.Rect rect, int accent, boolean hovered) {
        rounded(g,rect.x(),rect.y(),rect.width(),rect.height(),5,hovered?METAL:DEEP);
        g.fill(rect.x()+1,rect.y()+8,rect.x()+3,rect.bottom()-8,accent);
    }

    private void heading(GuiGraphics g, WorldMapUiLayout.Rect rect, String key, SocialHubIcons.Icon icon) {
        icon.draw(g,rect.x()+11,rect.y()+8,false,0);
        line(g,tr(key),rect.x()+34,rect.y()+12,rect.width()-41,TEXT);
    }

    private void line(GuiGraphics g, Component text, int x, int y, int w, int color) {
        g.drawString(font,fit(font,text,Math.max(1,w)),x,y,color,false);
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        if (button!=0) return false;
        var l=new CityCenterLayout(width,height);
        for (int i=0;i<LINKS.length;i++) {
            if (!control("quick."+LINKS[i],l.nav(i)).contains(x,y)) continue;
            switch (i) {
                case 0,1 -> rating.show(i==1);
                case 2 -> openManagement(1);
                case 3 -> openManagement(2);
                case 4 -> openManagement(3);
                case 5 -> SocialScreen.openDialogs(minecraft.screen);
                case 6 -> CommunityScreen.openRelations(minecraft.screen);
                case 7 -> minecraft.setScreen(new PolishedWorldMapScreen(root));
            }
            return true;
        }
        if (control("profile",l.profile()).contains(x,y)) {
            PlayerProfileScreen.open(minecraft.screen,minecraft.player.getUUID());
        } else if (rating.mouseClicked(l,x,y)) return true;
        else if (rating.details) return false;
        else if (control("development",l.development()).contains(x,y)) openManagement(5);
        else if (control("map",l.map()).contains(x,y)) minecraft.setScreen(new PolishedWorldMapScreen(root));
        else return false;
        return true;
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        return rating.mouseScrolled(new CityCenterLayout(width,height),x,y,dy);
    }

    private void openManagement(int tab) {
        root.workspaceSelect(tab);
        minecraft.setScreen(root);
    }

    @Override public void onClose() {
        if (rating.details) rating.show(false);
        else root.onClose();
    }
}
