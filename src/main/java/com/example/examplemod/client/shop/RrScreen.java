package com.example.examplemod.client.shop;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.screen.CommunityButton;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import com.example.examplemod.shop.RrCatalog;
import com.example.examplemod.shop.RrNetwork;
import com.example.examplemod.shop.RrProduct;
import com.example.examplemod.shop.RrStore;
import com.example.examplemod.shop.RrStore.Action;
import com.example.examplemod.shop.RrStore.Result;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import static com.example.examplemod.client.shop.RrArt.*;
import static com.example.examplemod.shop.RrProduct.text;

/** Standalone storefront. Only a matching server reply can replace the displayed account. */
public final class RrScreen extends Screen {
    private static final int PAGE_SIZE = 6;
    private final Screen parent;
    private RrStore.Account account;
    private RrCatalog catalog = new RrCatalog(java.util.Map.of());
    private RrProduct selected = RrProduct.CATALOG.getFirst();
    private RrProduct.Category category;
    private List<RrProduct> items = List.of();
    private boolean purchases, confirming, timedOut, preview;
    private int x, y, w, h, left, top, grid, detail, side, bottom, page;
    private int pending;
    private long sentAt;
    private Component status = Component.empty();

    public RrScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
    }

    public static void entry(GuiGraphics g, int x, int y, int w, int h, boolean hover) {
        tile(g, x,y,w,h,hover ? GOLD : EDGE,hover ? RAISED : WELL);
        var font = Minecraft.getInstance().font;
        var title = text("title");
        int span = font.width(title)+21;
        if (w >= 120) {
            token(g,x+8,y+(h-16)/2);
            g.drawString(font,title,x+32,y+(h-9)/2,hover ? GOLD : SILVER,false);
        } else if (w >= span+6) {
            token(g,x+(w-span)/2,y+(h-16)/2);
            g.drawString(font,title,x+(w-span)/2+21,y+(h-9)/2,hover ? GOLD : SILVER,false);
        } else token(g,x+(w-16)/2,y+(h-16)/2);
    }

    @Override protected void init() {
        w = Math.min(510,width-12);
        h = Math.min(302,height-12);
        x = (width-w)/2;
        y = (height-h)/2;
        left = x+10;
        top = y+36;
        bottom = y+h-36;
        side = w*36/100;
        detail = x+w-10-side;
        grid = detail-left-9;
        if (account == null && pending == 0 && !timedOut) send(Action.VIEW);
        else controls();
    }

    private List<RrProduct> visibleProducts() {
        return RrProduct.CATALOG.stream()
                .filter(p -> category == null || p.category == category)
                .filter(p -> purchases ? account != null && account.count(p)>0 : catalog.offers().containsKey(p)).toList();
    }

    private void send(Action action) {
        if (pending != 0) return;
        confirming = false;
        timedOut = !RrClient.available();
        if (!timedOut) {
            pending = RrClient.request(action, selected, account == null ? 0 : account.revision(), catalog.offers().get(selected));
            sentAt = Util.getMillis();
        }
        controls();
    }

    void receive(RrNetwork.State response) {
        if (response.sequence() != 0 && response.sequence() != pending) return;
        if (response.sequence() != 0) pending = 0;
        account = response.account();
        catalog = response.catalog();
        confirming = timedOut = false;
        var result = response.result();
        status = switch (result) {
            case OK -> Component.empty();
            case PURCHASED -> text("purchased", selected.label());
            case USED -> text("used", account.count(selected));
            default -> text(result.name().toLowerCase(Locale.ROOT));
        };
        if (result == Result.PURCHASED) CommunityFx.sound("success");
        if (result == Result.USED) {
            // Let the player see the burst in the world.
            minecraft.setScreen(null);
            return;
        }
        controls();
    }

    @Override public void tick() {
        if (pending != 0 && Util.getMillis()-sentAt > 8000) {
            pending = 0;
            timedOut = true;
            controls();
        }
    }

    private void choose(RrProduct item) {
        selected = item;
        status = Component.empty();
        controls();
    }

    private void filter(boolean mine, RrProduct.Category type) {
        purchases = mine;
        category = type;
        page = 0;
        selected = visibleProducts().stream().findFirst().orElse(selected);
        status = Component.empty();
        controls();
    }

    private void turn(int by) {
        page += by;
        selected = items.get(page*PAGE_SIZE);
        status = Component.empty();
        controls();
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (!confirming && pending == 0 && !timedOut && mx>=left && mx<left+grid && my>=top && my<bottom) {
            int step = -(int)Math.signum(dy);
            if (step != 0 && page+step>=0 && (page+step)*PAGE_SIZE<items.size()) turn(step);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    private void controls() {
        clearWidgets();
        if (confirming) {
            int cx = x+w/2, cy = y+h/2;
            button(cx-111,cy+35,106,21,text("cancel"),false,true,() -> { confirming=false; controls(); });
            button(cx+5,cy+35,106,21,text("confirm"),true,true,() -> send(Action.BUY));
            return;
        }
        items = visibleProducts();
        int pages = Math.max(1, (items.size()+PAGE_SIZE-1)/PAGE_SIZE);
        page = Math.clamp(page,0,pages-1);
        if (!items.isEmpty()) {
            if (!items.contains(selected)) selected = items.getFirst();
            page = items.indexOf(selected)/PAGE_SIZE;
        }
        boolean ready = account != null && pending == 0 && !timedOut;
        int tab = Math.min(85,(w-196)/2);
        int middle = x+w/2;
        button(middle-tab-2,y+5,tab,21,text("store"),!purchases,ready,() -> filter(false,null));
        button(middle+2,y+5,tab,21,text("purchases"),purchases,ready,() -> filter(true,null));
        var categories = RrProduct.Category.values();
        int count = 1+categories.length;
        int free = grid-(count-1)*3;
        int labelSpace = font.width(text("all"));
        for (var type : categories) labelSpace += font.width(RrProduct.categoryName(type));
        int offset = 0;
        for (int i=0; i<count; i++) {
            var type = i == 0 ? null : categories[i-1];
            var label = type == null ? text("all") : RrProduct.categoryName(type);
            int space = font.width(label)+(i+1)*(free-labelSpace)/count-i*(free-labelSpace)/count;
            if (free < labelSpace+6*count) {
                space = (i+1)*free/count-i*free/count;
                var tabButton = addRenderableWidget(new CommunityButton(left+offset,top,space,19,label,
                        b -> filter(purchases,type)) {
                    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt) {
                        boolean lit = category == type || isHoveredOrFocused();
                        tile(g,getX(),getY(),getWidth(),19,lit ? GOLD : EDGE,lit ? 0xff493d2d : WELL);
                        int cx = getX()+getWidth()/2;
                        if (type == null) centered(g,label,cx,getY()+5,getWidth(),TEXT);
                        else icon(g,switch (type) {
                            case ORNAMENTS -> RrProduct.WINGS;
                            case COMPANIONS -> RrProduct.BEETLE;
                            case PARTY -> RrProduct.CONFETTI;
                            case TRAILS -> RrProduct.RAINBOW;
                            case AURAS -> RrProduct.ORBIT;
                        },cx,getY()+9,16);
                    }
                });
                tabButton.active = ready;
                tabButton.setTooltip(Tooltip.create(label));
            } else button(left+offset,top,space,19,label,category==type,ready,() -> filter(purchases,type));
            offset += space+3;
        }
        int rowY = top+25;
        for (int idx=0; idx<PAGE_SIZE && page*PAGE_SIZE+idx < items.size(); idx++) {
            var product = items.get(page*PAGE_SIZE+idx);
            int col = idx%3, row = idx/3;
            int cellX = left+col*(grid+5)/3, cellY = rowY+row*(bottom-rowY+5)/2;
            int cellW = left+(col+1)*(grid+5)/3-cellX-5;
            int cellH = rowY+(row+1)*(bottom-rowY+5)/2-cellY-5;
            var card = addRenderableWidget(new CommunityButton(cellX,cellY,cellW,cellH,product.label(),
                    b -> choose(product)) {
                @Override protected void renderWidget(GuiGraphics g, int mx, int my, float dt) {
                    drawCard(g,product,getX(),getY(),getWidth(),getHeight(),isHoveredOrFocused());
                }
            });
            card.active = ready;
            if (font.width(product.label()) > cellW-6) card.setTooltip(Tooltip.create(product.label()));
        }
        button(left,bottom+7,68,20,text("back"),false,true,this::onClose);
        if (pages>1) {
            button(detail-104,bottom+7,25,20,Component.literal("<"),false,ready && page>0,() -> turn(-1));
            button(detail-35,bottom+7,25,20,Component.literal(">"),false,ready && page+1<pages,() -> turn(1));
        }
        if (timedOut) {
            button(detail+7,bottom-28,side-14,21,text("retry"),true,true,() -> send(Action.VIEW));
        } else if (account != null && !items.isEmpty()) {
            int owned = account.count(selected);
            boolean active = account.wearing(selected);
            boolean buy = owned == 0 || selected.consumable() && !purchases;
            int cost = buy ? catalog.offers().get(selected).price() : 0;
            int missing = cost-account.balance();
            Component title = buy ? (missing>0 ? text("need",missing) : text("buy",cost))
                    : selected.consumable() ? text("use",owned) : text(active ? "remove" : "wear");
            button(detail+7,bottom-28,side-14,21,title,true,ready && (!buy || missing<=0),() -> {
                if (buy) { confirming = true; controls(); }
                else send(selected.consumable() ? Action.USE : active ? Action.REMOVE : Action.WEAR);
            });
        }
    }

    private void button(int bx,int by,int bw,int bh,Component label,boolean primary,boolean enabled,Runnable run) {
        var control = addRenderableWidget(new CommunityButton(bx,by,bw,bh,label,b -> run.run()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt) {
                boolean over = active && isHoveredOrFocused();
                int fill = !active ? WELL : primary ? (over ? 0xff755535 : 0xff493d2d) : over ? RAISED : WELL;
                tile(g,bx,by,bw,bh,over || primary && active ? GOLD : EDGE,fill);
                centered(g,label,bx+bw/2,by+(bh-9)/2,bw-4,!active ? MUTED : primary || over ? GOLD : TEXT);
            }
        });
        control.active = enabled;
        if (font.width(label)>bw-4) control.setTooltip(Tooltip.create(label));
    }

    private void centered(GuiGraphics g,Component label,int cx,int y,int width,int color) {
        String value = fit(label,width);
        g.drawString(font,value,cx-font.width(value)/2,y,color,false);
    }

    private String fit(Component label,int width) {
        String value = label.getString();
        return font.width(value)<=width ? value : font.plainSubstrByWidth(value,Math.max(1,width-font.width("…")))+"…";
    }

    private void drawCard(GuiGraphics g,RrProduct item,int x,int y,int w,int h,boolean over) {
        boolean focus = selected == item;
        int cx = x+w/2;
        tile(g,x,y,w,h,focus ? GOLD : over ? SILVER : EDGE,focus ? 0xff3e3931 : over ? 0xff363a40 : RAISED);
        int art = h-34;
        g.fillGradient(x+3,y+3,x+w-3,y+art,0xff1d2025,0xff292d32);
        g.fill(x+3,y+art-2,x+w-3,y+art,0x99000000 | (tint(item) & 0xffffff));
        int size = art>=54 && w>=60 ? 48 : art>=36 ? 32 : 24;
        icon(g,item,cx,y+art/2+(over && !CommunityFx.reduced ? -1 : 0),size);
        if (item.consumable() && !purchases) {
            String amount = "×"+catalog.offers().get(item).quantity();
            g.drawString(font,amount,x+w-6-font.width(amount),y+6,TEXT,true);
        }
        var label = item.label();
        if (font.width(label) > w-5 && item == RrProduct.WINGS) label = text("wings.short");
        centered(g,label,cx,y+h-29,w-5,focus ? GOLD : TEXT);
        int owned = account == null ? 0 : account.count(item);
        if (account != null && account.wearing(item)) {
            centered(g,text("active"),cx,y+h-15,w-5,0xffa4d3ae);
        } else if (owned > 0 && (!item.consumable() || purchases)) {
            centered(g,item.consumable() ? text("stock",owned) : text("owned"),cx,y+h-15,w-5,SILVER);
        } else {
            String price = catalog.offers().get(item).price()+" RR";
            int inset = font.width(price)+23 <= w ? 19 : 0;
            if (inset > 0) token(g,cx-(font.width(price)+inset)/2,y+h-19);
            centered(g,Component.literal(price),cx+(inset+1)/2,y+h-15,w-inset-2,SILVER);
        }
    }

    private void showDetails(GuiGraphics g,int mx,int my) {
        tile(g,detail,top,side,bottom-top,EDGE,WELL);
        int cx = detail+side/2;
        if (items.isEmpty()) {
            centered(g,text(pending != 0 ? "pending" : "empty"),cx,(top+bottom)/2,side-8,MUTED);
            return;
        }
        var description = text(selected.key+".desc");
        int lines = Math.min(3,font.split(description,side-18).size());
        int info = bottom-63-lines*10;
        int height = info-top-7;
        stage(g,detail+4,top+4,side-8,height,selected);
        if (selected.delivery == RrProduct.Delivery.TRAIL) {
            RrTrails.preview(g,selected,cx,top+height/2+3,side-8,height);
        } else if (!selected.consumable() && minecraft.player != null) {
            preview = true;
            try {
                ornamentPreview(g,cx,top+4,height,mx);
            } finally { preview = false; }
        } else {
            int size = Math.min(height-13,side-32);
            int bob = CommunityFx.reduced ? 0 : (int)(2*Math.sin(Util.getMillis()/320.0));
            icon(g,selected,cx,top+height/2+2+bob,Math.max(32,size/16*16));
        }
        g.drawString(font,fit(selected.label(),side-18),detail+9,info+2,TEXT,false);
        int line = info+16;
        for (var part : font.split(description,side-18)) {
            if (line >= bottom-48) break;
            g.drawString(font,part,detail+9,line,MUTED,false);
            line += 10;
        }
        int stock = account == null ? 0 : account.count(selected);
        var detailLine = !selected.consumable() ? text("permanent") : purchases ? text("stock",stock)
                : text("bundle",catalog.offers().get(selected).quantity(),stock);
        g.drawString(font,fit(detailLine,side-18),detail+9,bottom-43,tint(selected),false);
    }

    private void ornamentPreview(GuiGraphics g, int cx, int y, int height, int mx) {
        var player = minecraft.player;
        boolean wings = selected == RrProduct.WINGS;
        boolean fullBody = wings || selected.delivery.slot == null;
        float scale = fullBody ? Math.min((side-15)*.37f, height*.39f) : Math.min(side*.83f,height*.91f);
        float focus = switch (selected) {
            case HALO -> 1.75f;
            case STAR -> 1.32f;
            case GAUGE -> 1.12f;
            case CLOCK -> .85f;
            default -> 1.1f;
        };
        float turn = CommunityFx.reduced ? 0 : Math.clamp((mx-cx)*.23f,-16f,16f);
        float tilt = selected == RrProduct.HALO ? .32f : selected == RrProduct.CLOCK ? .46f : 0;
        var rotation = new org.joml.Quaternionf().rotateX(tilt).rotateZ((float)Math.PI)
                .rotateY((float)Math.toRadians((wings ? 180 : 0)+turn));
        float body = player.yBodyRot, head = player.yHeadRot, before = player.yHeadRotO, pitch = player.getXRot();
        g.enableScissor(detail+5,y,detail+side-5,y+height);
        try {
            player.yBodyRot = player.yHeadRot = player.yHeadRotO = 180;
            player.setXRot(0);
            InventoryScreen.renderEntityInInventory(g,cx,y+height/2f+focus*scale,scale/player.getScale(),
                    new org.joml.Vector3f(),rotation,null,player);
        } finally {
            player.yBodyRot=body;
            player.yHeadRot=head;
            player.yHeadRotO=before;
            player.setXRot(pitch);
            g.disableScissor();
        }
    }

    private void confirmation(GuiGraphics g) {
        int cx = x+w/2, cy = y+h/2;
        LogisticsCommunityChrome.panel(g,cx-124,cy-68,248,136,PANEL);
        g.fill(cx-115,cy-59,cx-113,cy-46,GOLD);
        g.drawString(font,text("confirm_title"),cx-106,cy-56,TEXT,false);
        icon(g,selected,cx-94,cy-20,32);
        var name = selected.label().copy();
        var offer = catalog.offers().get(selected);
        if (selected.consumable()) name.append(" ×"+offer.quantity());
        g.drawString(font,name,cx-68,cy-31,TEXT,false);
        token(g,cx-69,cy-19);
        g.drawString(font,offer.price()+" RR",cx-49,cy-15,GOLD,false);
        g.hLine(cx-110,cx+109,cy+3,EDGE);
        centered(g,text("after",account.balance(),account.balance()-offer.price()),cx,cy+15,224,SILVER);
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        super.renderBackground(g,mx,my,delta);
        if (confirming) {
            confirmation(g);
            return;
        }
        LogisticsCommunityChrome.panel(g,x,y,w,h,PANEL);
        g.fill(x+5,y+7,x+7,y+24,GOLD);
        g.drawString(font,title,x+13,y+12,TEXT,false);
        g.hLine(x+1,x+w-2,y+29,EDGE);
        String amount = account == null ? "— RR" : account.balance()+" RR";
        int wallet = x+w-13-font.width(amount);
        token(g,wallet-20,y+8);
        g.drawString(font,amount,wallet,y+12,SILVER,false);
        showDetails(g,mx,my);
        if (items.isEmpty() && account != null) {
            centered(g,text(purchases ? "empty_help" : "no_offers"),left+grid/2,(top+bottom)/2,grid-12,MUTED);
        }
        var note = timedOut ? text("timeout") : pending != 0 ? text("pending")
                : !status.getString().isBlank() ? status : text("trial");
        if (items.size()>PAGE_SIZE) {
            String pages = (page+1)+" / "+((items.size()+PAGE_SIZE-1)/PAGE_SIZE);
            g.drawString(font,pages,detail-57-font.width(pages)/2,bottom+13,SILVER,false);
            if (status.getString().isBlank() && pending == 0 && !timedOut) note = text("trial_short");
            centered(g,note,detail+side/2,bottom+13,side,timedOut ? GOLD : MUTED);
        } else g.drawString(font,fit(note,w-100),left+78,bottom+13,timedOut ? GOLD : MUTED,false);
        if (mx>=wallet-23 && mx<x+w-5 && my>=y+4 && my<y+27) {
            setTooltipForNextRenderPass(font.split(text("wallet_hint"),190));
        }
    }

    boolean previewing() { return preview; }
    RrProduct fittingProduct() { return selected; }
    RrProduct previewCompanion() { return selected.delivery == RrProduct.Delivery.COMPANION ? selected : null; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (confirming) { confirming = false; controls(); }
        else minecraft.setScreen(parent);
    }
}
