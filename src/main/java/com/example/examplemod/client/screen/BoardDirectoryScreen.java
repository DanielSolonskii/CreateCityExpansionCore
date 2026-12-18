package com.example.examplemod.client.screen;

import com.example.examplemod.projectboard.BoardMapIndex.Pin;
import com.example.examplemod.projectboard.BoardMapNetwork;
import com.example.examplemod.projectboard.BoardScope;
import com.example.examplemod.projectboard.BoardFacility;
import net.minecraft.world.item.ItemStack;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import static com.example.examplemod.client.screen.WorldMapChrome.*;
import static com.example.examplemod.client.screen.ProjectChrome.*;

/** Reads the atlas snapshot even when the construction site is unloaded. */
final class BoardDirectoryScreen extends Screen {
    private final PolishedWorldMapScreen atlas;
    private final ResourceLocation dimension;
    private final Consumer<BlockPos> locate;
    private List<Pin> snapshot, rows = List.of();
    private BoardScope filter;
    private boolean archive,largeOnly;
    private int page, capacity, left, top, span, bottom;

    BoardDirectoryScreen(PolishedWorldMapScreen atlas, ResourceLocation dimension, Consumer<BlockPos> locate) {
        super(text("directory"));
        this.atlas = atlas;
        this.dimension = dimension;
        this.locate = locate;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("board.ccec." + key, args);
    }

    private void button(int x, int y, int w, Component label, Runnable action, boolean active) {
        addRenderableWidget(new ProjectChrome.Control(x,y,w,label,action,label.equals(text("locate")),y==top+39 && !active)).active=active;
    }

    @Override protected void init() {
        atlas.boardPins.update(dimension);
        snapshot = atlas.boardPins.projects();
        rows = snapshot.stream().filter(p -> p.completed() == archive && (filter == null || p.scope() == filter))
                .filter(p->!largeOnly || p.facility().large())
                .sorted(Comparator.comparing((Pin p)->archive?p.facility()!=BoardFacility.NONE:p.openings()>0 || p.accepting()).reversed().thenComparing(Pin::title, String.CASE_INSENSITIVE_ORDER))
                .toList();
        capacity = Math.min(Math.max(1,rows.size()),Math.clamp((height - 141) / 46, 1, 8));
        span = Math.min(620, width - 28);
        left = (width - span) / 2;
        top = (height - 117 - capacity * 46) / 2;
        bottom = top + 65 + capacity * 46;
        int last = Math.max(0, (rows.size()-1)/capacity);
        page = Math.clamp(page, 0, last);
        button(left+span-110,bottom,110,text("to_map"),this::onClose,true);
        addRenderableWidget(new ProjectChrome.Control(left+span-115,top+7,111,text("large"),
                ()->{largeOnly=!largeOnly;page=0;rebuildWidgets();},false,largeOnly));
        int step = (span - 4) / 4;
        for (int i=0; i<4; i++) {
            BoardScope scope = i==0 ? null : BoardScope.values()[i-1];
            Component label = scope==null ? text("all") : Component.translatable(scope.label());
            button(left+i*step,top+39,step-2,label,()->{filter=scope;page=0;rebuildWidgets();},filter!=scope);
        }
        for(int i=0; i<capacity && page*capacity+i<rows.size(); i++){
            var pin=rows.get(page*capacity+i);
            int x=left+span-116,y=top+64+i*46;
            button(x,y,54,text("locate"),()->locate.accept(pin.pos()),true);
            button(x+56,y,54,text("plan.title"),()->atlas.openBoardPlan(pin),pin.plan()!=null);
            if(pin.author()!=null){
                var author=new ProjectChrome.Control(x,y+20,110,text("author"),
                        ()->PlayerProfileScreen.open(atlas,pin.author()),false,false);
                addRenderableWidget(author);
            }
        }
        button(left,bottom,104,text(archive?"active":"archive"),()->{archive=!archive;page=0;rebuildWidgets();},true);
        button(left+span/2-39,bottom,20,text("previous"),()->{page--;rebuildWidgets();},page>0);
        button(left+span/2+15,bottom,20,text("next"),()->{page++;rebuildWidgets();},page<last);
    }

    @Override public void tick() {
        atlas.boardPins.update(dimension);
        if(snapshot!=atlas.boardPins.projects())rebuildWidgets();
    }

    @Override public void onClose(){atlas.closeAtlasTool();}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0xdb000000 | (DARK & 0xffffff));
        frame(g,left-7,top-7,span+14,bottom-top+61);
        rounded(g,left,top,span,32,4,DARK);
        int headingWidth = span - 128;
        if (headingWidth >= 310) {
            skyline(g,left,top,span-122);
            headingWidth -= 150;
        }
        g.drawString(font,fit(font,text(archive?"archive_title":"directory_count",rows.size()),headingWidth),left+8,top+6,PAPER,false);
        g.drawString(font,fit(font,text(archive?"directory_services":"directory_work"),headingWidth),left+8,top+19,GOLD,false);
        for(int i=0;i<capacity && page*capacity+i<rows.size();i++){
            var p=rows.get(page*capacity+i);
            int y=top+62+46*i;
            rounded(g,left,y,span,42,3,my>=y && my<y+42 && mx>=left && mx<left+span?CommunityStyle.RAISED:DARK);
            int accent=BoardMapOverlay.color(p);
            g.fill(left,y+3,left+2,y+39,accent);
            rounded(g,left+7,y+7,27,27,3,PANEL);
            g.renderItem(new ItemStack(p.facility().material),left+13,y+13);
            String name=p.title().isBlank()?text("board").getString():p.title();
            String kind=p.scope()==BoardScope.CITY && !p.city().isBlank()?p.city():Component.translatable(p.scope().label()).getString();
            g.drawString(font,fit(font,Component.literal(name+" · "+kind),span-161),left+40,y+5,PAPER,false);
            String status=p.completed() || p.stage().isBlank() && p.finished()>0
                    ? text("finished",p.finished()).getString()
                    : p.stage().isBlank()?text("stage.none").getString():(p.finished()+1)+". "+p.stage();
            String function=Component.translatable(p.facility().label()).getString();
            if(p.facility().large()){
                function=p.progress()+"% · "+function;
                meter(g,left+7,y+35,27,p.progress(),100);
            }
            if(p.completed() && p.facility()!=BoardFacility.NONE)status=Component.translatable(p.facility().effectKey()).getString();
            String summary=(p.openings()>0?text("openings",p.openings()).getString()+" · ":"")
                    +(p.accepting()?text("buying").getString()+" · ":"")+p.pos().toShortString();
            if(p.plan()!=null && !p.plan().points().isEmpty())summary=text(p.plan().area()?"plan.area":"plan.line").getString()+" · "+summary;
            g.drawString(font,fit(font,Component.literal(function+" · "+status),span-161),left+40,y+17,accent,false);
            g.drawString(font,fit(font,Component.literal(summary),span-161),left+40,y+29,p.accepting() || p.openings()>0?GOLD:SOFT,false);
        }
        if(rows.isEmpty()){
            boolean available=minecraft.getConnection()!=null && minecraft.getConnection().hasChannel(BoardMapNetwork.Query.TYPE);
            var hint=text(!available?"unavailable":!atlas.boardPins.ready()?"loading":archive?"archive_empty":"empty_directory");
            int y=top+76;
            for(var line:font.split(hint,span-14)){g.drawString(font,line,left+6,y,MUTED,false);y+=10;}
        }
        g.drawCenteredString(font,(page+1)+"/"+Math.max(1,(rows.size()+capacity-1)/capacity),left+span/2-2,bottom+5,SOFT);
        int y=bottom+25;
        for(var line:font.split(text("how_to"),span)){g.drawString(font,line,left,y,MUTED,false);y+=10;}
        super.render(g,mx,my,partial);
    }
}
