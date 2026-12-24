package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityGazette.Article;
import com.example.examplemod.city.CityGazette.Kind;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.client.screen.SocialHubLayout.Rect;
import com.example.examplemod.network.NewsNetwork.Issue;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** An immutable edition. Arrivals during reading are left for the next visit. */
final class CommunityNewsScreen extends CommunityPage {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy  ·  HH:mm")
            .withZone(ZoneId.systemDefault());
    private static final int COPPER = 0xfff0a27d, MINT = 0xff90d4b8;
    private static final String PAPER = "gui.createcityexpansioncore.workspace.center.newspaper.";
    private final Issue issue;
    private final ReleaseNews release;
    private final boolean newRelease;
    private final int[] offsets = new int[3];
    private final List<Card> cards = new ArrayList<>();
    private boolean readRelease, shown;
    private int tab;

    private record Card(Component title, Component date, List<FormattedCharSequence> body,
                        List<FormattedCharSequence> quote, Component signature,
                        boolean fresh, WarMotion.Mark mark, int height) {}

    CommunityNewsScreen(Screen parent, Issue issue, ReleaseNews release, boolean newRelease) {
        super(parent,"news");
        this.issue=issue;
        this.release=release;
        this.newRelease=newRelease;
    }

    @Override protected void init() {
        super.init();
        rebuild();
    }

    private void select(int next) {
        offsets[tab]=scroll;
        tab=next;
        transition();
        scroll=offsets[tab];
        clearHits();
        rebuild();
    }

    private void rebuild() {
        cards.clear();
        if (tab==2 && release!=null) {
            boolean ru=minecraft.getLanguageManager().getSelected().equals("ru_ru");
            for (var section:release.sections()) {
                card(Component.literal(section.heading().forLanguage(ru)),Component.literal(release.title().forLanguage(ru)),
                        Component.literal(section.body().forLanguage(ru)),null,null,false,WarMotion.Mark.LINK);
            }
            return;
        }
        for (var article:issue.articles()) {
            if (tab==1 && article.seal()==null) continue;
            article(article);
        }
    }

    private void article(Article article) {
        var story=article.story();
        var seal=article.seal();
        boolean fresh=article.number()>issue.read();
        var date=story.kind()==Kind.CITY_REGISTER ? Component.translatable(PAPER+"register_label")
                : Component.literal(DATE.format(Instant.ofEpochMilli(story.time())));
        if (seal!=null) {
            var goal=tr(seal.reparations()?"news.cash":"news.land");
            var body=tr(seal.forced()?"news.forced":"news.offer",story.subject(),story.place(),goal);
            card(tr("news.manifest"),date,body,story.detail().isBlank()?null:WarScreen.tr("manifest.quote",story.detail()),
                    tr("news.signed",seal.signer()),fresh,WarMotion.Mark.SWORDS);
        } else {
            var key=PAPER+story.kind().name().toLowerCase(Locale.ROOT);
            var icon=switch(story.kind()) {
                case ALLY, ALLIANCE, FIRST_SERVICE -> WarMotion.Mark.LINK;
                case FOUNDED, ANNOUNCE -> WarMotion.Mark.FLAG;
                case LEADER, LEVEL -> WarMotion.Mark.MEDAL;
                default -> WarMotion.Mark.SHIELD;
            };
            card(Component.translatable(key+".title"),date,
                    Component.translatable(key+".body",story.subject(),story.place(),story.detail()),null,null,fresh,icon);
        }
    }

    private void card(Component title, Component date, Component body, Component quote,
                      Component signature, boolean fresh, WarMotion.Mark mark) {
        int span=body().width()-72;
        var lines=font.split(body,span);
        List<FormattedCharSequence> address=quote==null ? List.of() : font.split(quote,span-16);
        int height=39+lines.size()*12+(address.isEmpty()?0:12+address.size()*12)+(signature==null?0:21);
        cards.add(new Card(title.copy().withStyle(ChatFormatting.BOLD),date,lines,address,signature,fresh,mark,height));
    }

    @Override protected void draw(GuiGraphics g,float partial) {
        rounded(g,12,12,596,60,6,RAISED);
        rounded(g,22,20,44,44,5,INSET);
        WarMotion.banner(g,32,29,MINT,false);
        text(g,Component.translatable(PAPER+"button").withStyle(ChatFormatting.BOLD),78,26,394,TEXT);
        text(g,issue.unread()>0 ? tr("news.fresh",issue.unread()) : tr("news.archive"),78,47,422,ACCENT);
        button(g,new Rect(563,29,30,26),Component.empty(),Icon.CLOSE,this::onClose,true,false);
        int tabs=release==null?2:3;
        tabButton(g,0,tabs,tr("news.all"),Icon.RECEIPT,()->select(0),true,tab==0);
        tabButton(g,1,tabs,tr("news.wars"),Icon.ALLIANCE,()->select(1),true,tab==1);
        if (release!=null) tabButton(g,2,tabs,tr(newRelease&&!readRelease?"news.update_new":"news.update"),
                Icon.GIFT,()->select(2),true,tab==2);

        clip(g);
        if (cards.isEmpty()) {
            var r=row(0,56);
            card(g,r,EDGE);
            text(g,tab==1 ? tr("news.peace") : Component.translatable(PAPER+"empty"),r.x()+18,r.y()+22,r.width()-36,MUTED);
        }
        int y=0;
        for (var item:cards) {
            var r=row(y,item.height);
            if (r.bottom()>body().y() && r.y()<body().bottom()) drawCard(g,r,item);
            y+=r.height()+8;
        }
        unclip(g);
        if (tab==2) readRelease=true;
        if (tab==0) shown=true;
        button(g,layout.footer(0,2),WarScreen.tr("title"),Icon.ALLIANCE,()->minecraft.setScreen(new WarScreen(this)),true,false);
        button(g,layout.footer(1,2),parent==null ? tr("news.play") : tr("news.back"),
                parent==null ? Icon.CHECK : Icon.CHAT_BACK,this::onClose,true,true);
    }

    private void drawCard(GuiGraphics g,Rect r,Card card) {
        boolean war=card.signature!=null;
        int accent=war?COPPER:card.fresh?MINT:ACCENT;
        rounded(g,r.x(),r.y(),r.width(),r.height(),5,war?0xff382723:INSET);
        g.fill(r.x()+1,r.y()+7,r.x()+4,r.bottom()-7,accent);
        WarMotion.draw(g,card.mark,r.x()+23,r.y()+17);
        int x=r.x()+44, right=r.right()-14;
        text(g,card.title,x,r.y()+13,r.width()-284,accent);
        if (card.fresh) {
            rounded(g,right-194,r.y()+8,66,17,4,war?0xff62372a:0xff25473a);
            text(g,tr("news.new"),right-185,r.y()+13,53,accent);
        }
        int w=Math.min(font.width(card.date),124);
        text(g,card.date,right-w,r.y()+13,w,MUTED);
        int y=r.y()+31;
        for (var line:card.body) {
            g.drawString(font,line,x,y,TEXT,false);
            y+=12;
        }
        if (!card.quote.isEmpty()) {
            y+=6;
            g.fill(x,y-2,x+2,y+card.quote.size()*12,accent);
            for (var line:card.quote) {
                g.drawString(font,line,x+10,y,CommunityPalette.PRIMARY_TEXT,false);
                y+=12;
            }
        }
        if (war) {
            g.hLine(x,right,r.bottom()-29,EDGE);
            text(g,card.signature,x,r.bottom()-18,r.width()-66,COPPER);
        }
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        int page=Math.max(24,body().height()-28);
        switch (key) {
            case 264 -> scroll+=24;
            case 265 -> scroll-=24;
            case 266 -> scroll-=page;
            case 267 -> scroll+=page;
            case 268 -> scroll=0;
            case 269 -> scroll=content;
            default -> { return super.keyPressed(key,scan,mods); }
        }
        scroll=Math.clamp(scroll,0,Math.max(0,content-body().height()));
        return true;
    }

    @Override public void tick() {
        if (minecraft.player==null || minecraft.getConnection()==null || minecraft.player.isDeadOrDying()
                || parent==null && ReleaseNewsClient.unsafe(minecraft)) minecraft.setScreen(null);
    }

    @Override public void onClose() {
        if (shown) ReleaseNewsClient.read(issue,readRelease);
        minecraft.setScreen(parent);
    }
}
