package com.example.examplemod.client.wardrobe;

import static com.example.examplemod.wardrobe.WardrobeItem.text;
import com.example.examplemod.wardrobe.WardrobeItem;
import com.example.examplemod.wardrobe.WardrobeNetwork;
import com.example.examplemod.wardrobe.WardrobeStyle;
import com.example.examplemod.wardrobe.WardrobeItem.Section;
import com.example.examplemod.client.screen.CommunityButton;
import com.example.examplemod.client.screen.LogisticsCommunityChrome;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class WardrobeScreen extends Screen {
    private static final int PANEL = LogisticsCommunityChrome.PANEL, EDGE = LogisticsCommunityChrome.EDGE;
    private static final int INK = LogisticsCommunityChrome.TEXT, MUTED = LogisticsCommunityChrome.MUTED;
    private static final int BRASS = LogisticsCommunityChrome.ACCENT;
    private final Screen inventory;
    private Button toggle, save, next;
    private Button category;
    private final StylePicker picker = new StylePicker();
    private boolean collection = WardrobeClient.supportsStyles();
    private WardrobeStyle style = WardrobeStyle.EMPTY, savedStyle = WardrobeStyle.EMPTY;
    private Section section = Section.ALL;
    private List<WardrobeItem> items = section.items();
    private int selection;
    private boolean closeUp;
    private float focusHeight = 1.52f;
    private int x, y, w, h, divider, pending;
    private int scroll, maxScroll;
    private long sentAt;
    private int owned, equipped, draft, minutes, flowers;
    private boolean ready, saving, timedOut, drawingPreview, turning;
    private float rotation = -18;

    public WardrobeScreen(Screen inventory) {
        super(text("title"));
        this.inventory = inventory;
    }

    @Override protected void init() {
        w = Math.min(476, width - 12);
        h = Math.min(288, height - 12);
        x = (width - w) / 2;
        y = (height - h) / 2;
        divider = x + w * 42 / 100;
        if (WardrobeClient.supportsStyles()) {
            addRenderableWidget(Button.builder(text(collection ? "style.rewards" : "style.sets"), b -> {
                collection = !collection;
                rebuildWidgets();
            }).bounds(x+w/2-41,y+5,82,17).build(CommunityButton::new));
        }
        if (collection) {
            int space = w-18, part = space/3;
            category = addRenderableWidget(Button.builder(picker.category().copy().append(" ▾"), b -> picker.categories())
                    .bounds(x+7,y+29,part,19).build(CommunityButton::new));
            addRenderableWidget(Button.builder(picker.tier(), b -> {
                picker.nextRarity();
                b.setMessage(picker.tier());
            }).bounds(x+9+part,y+29,part,19).build(CommunityButton::new));
            addRenderableWidget(Button.builder(text("style.clear"), b -> {
                if (ready && !saving) { style = WardrobeStyle.EMPTY; updateButtons(); }
            }).bounds(x+11+part*2,y+29,space-part*2,19).build(CommunityButton::new));
        } else {
            addRewardTabs();
        }
        addControls();
    }

    private void addRewardTabs() {
        int tabX = x + 7;
        int labelWidth = 0;
        for (var option : Section.values()) labelWidth += font.width(option.label());
        int spare = w - 14 - labelWidth;
        for (var option : Section.values()) {
            int i = option.ordinal(), count = Section.values().length;
            int tabW = font.width(option.label()) + (i+1)*spare/count - i*spare/count;
            addRenderableWidget(new CommunityButton(tabX,y+29,tabW-1,19,option.label(),b -> select(option)) {
                @Override protected void renderWidget(GuiGraphics g, int mx, int my, float dt) {
                    drawControl(g, section == option, BRASS, net.minecraft.world.item.ItemStack.EMPTY);
                }
            });
            tabX += tabW;
        }
    }

    private void addControls() {
        if (com.example.examplemod.client.shop.RrClient.available()) {
            var label = com.example.examplemod.shop.RrProduct.text("title");
            int space = Math.min(92, w/2-115);
            var shop = addRenderableWidget(new CommunityButton(x+69,y+5,space,17,label,
                    button -> { if (!saving) minecraft.setScreen(new com.example.examplemod.client.shop.RrScreen(this)); }) {
                @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
                    com.example.examplemod.client.shop.RrScreen.entry(g, getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused());
                }
            });
            shop.setTooltip(net.minecraft.client.gui.components.Tooltip.create(label));
        }
        int bottom = y + h - 25;
        int buttonWidth = Math.min(90, (w - 30) / 3);
        addRenderableWidget(Button.builder(text("back"), b -> onClose()).bounds(x+7,bottom,buttonWidth,19).build(CommunityButton::new));
        addRenderableWidget(Button.builder(text(closeUp ? "full_body" : "zoom"), b -> {
            closeUp = !closeUp;
            b.setMessage(text(closeUp ? "full_body" : "zoom"));
        }).bounds(x+10,y+h-52,divider-x-20,17).build(CommunityButton::new));
        next = addRenderableWidget(Button.builder(text("next"), b -> {
            selection = (selection + 1) % items.size();
            scroll = 0;
            updateButtons();
        }).bounds(x+w-85,y+54,75,16).build(CommunityButton::new));
        toggle = addRenderableWidget(Button.builder(text("wear"), b -> {
            draft ^= items.get(selection).bit;
            updateButtons();
        }).bounds(x+w-14-buttonWidth*2,bottom,buttonWidth,19).build(CommunityButton::new));
        if (collection) {
            int pos = x+w-14-buttonWidth*2;
            addRenderableWidget(Button.builder(Component.literal("▲"), b -> picker.scroll(-3))
                    .bounds(pos,bottom,buttonWidth/2-1,19).build(CommunityButton::new));
            addRenderableWidget(Button.builder(Component.literal("▼"), b -> picker.scroll(3))
                    .bounds(pos+buttonWidth/2+1,bottom,buttonWidth/2-1,19).build(CommunityButton::new));
        }
        save = addRenderableWidget(Button.builder(text("save"), b -> {
            if (timedOut) request(WardrobeNetwork.Action.INSPECT);
            else request(WardrobeNetwork.Action.SAVE);
        }).bounds(x+w-7-buttonWidth,bottom,buttonWidth,19).build(CommunityButton::new));
        if (!ready && pending == 0 && !timedOut) request(WardrobeNetwork.Action.INSPECT);
        updateButtons();
    }

    private void select(Section option) {
        section = option;
        items = section.items();
        selection = 0;
        scroll = maxScroll = 0;
        updateButtons();
    }

    private void request(WardrobeNetwork.Action action) {
        if (!WardrobeClient.available()) { timedOut = true; updateButtons(); return; }
        saving = action != WardrobeNetwork.Action.INSPECT;
        timedOut = false;
        pending = WardrobeClient.request(action, draft, style);
        sentAt = Util.getMillis();
        updateButtons();
    }

    void receive(WardrobeNetwork.State state, WardrobeStyle incoming) {
        if (state.sequence() != 0 && state.sequence() != pending) return;
        boolean reply = pending != 0 && state.sequence() == pending;
        boolean dirty = ready && changed();
        owned = state.unlocked();
        minutes = state.minutes();
        flowers = state.flowers();
        equipped = state.equipped();
        savedStyle = incoming;
        if (!dirty) {
            draft = equipped;
            style = incoming;
        }
        ready = true;
        if (reply) {
            pending = 0;
            timedOut = false;
            if (saving && !changed()) { onClose(); return; }
            saving = false;
        }
        updateButtons();
    }

    @Override public void tick() {
        if (ready && !timedOut && pending == 0 && Util.getMillis() - sentAt > 3000) {
            request(WardrobeNetwork.Action.INSPECT);
        }
        if (pending != 0 && Util.getMillis() - sentAt > 8000) {
            pending = 0;
            saving = false;
            timedOut = true;
            updateButtons();
        }
    }

    private void updateButtons() {
        int bit = items.isEmpty() ? 0 : items.get(selection).bit;
        toggle.setMessage(text((draft & bit) != 0 ? "remove" : "wear"));
        toggle.visible = !collection && !items.isEmpty();
        toggle.active = toggle.visible && ready && pending == 0 && !timedOut;
        next.visible = !collection && items.size() > 1;
        save.setMessage(text(timedOut ? "retry" : saving ? "saving" : "save"));
        save.active = pending == 0 && (timedOut || ready && changed() && (draft & ~owned) == 0);
    }

    private boolean changed() { return draft != equipped || !style.equals(savedStyle); }
    WardrobeStyle previewStyle() { return style; }
    boolean drawingPreview() { return drawingPreview; }
    int previewEquipped() { return draft; }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        renderBackground(g, mx, my, delta);
        LogisticsCommunityChrome.panel(g, x, y, w, h, PANEL);
        g.fill(x+4,y+6,x+6,y+22,BRASS);
        g.drawString(font,title,x+11,y+10,INK,false);
        var status = text(timedOut ? "unavailable" : !ready ? "loading" : changed() ? "dirty" : "equipped");
        if (timedOut || !ready || changed() || equipped != 0 || !style.equals(WardrobeStyle.EMPTY)) {
            String fit = font.plainSubstrByWidth(status.getString(),w/2-56);
            g.drawString(font,fit,x+w-10-font.width(fit),y+10,changed() ? BRASS : MUTED,false);
        }
        g.hLine(x+1,x+w-2,y+26,EDGE);
        int top = y+53, bottom = y+h-32;
        int left = x+7, right = divider-3;
        int floor = bottom-23;
        g.fillGradient(left,top,right,bottom,LogisticsCommunityChrome.RAISED,LogisticsCommunityChrome.SIDEBAR);
        g.renderOutline(left,top,right-left,bottom-top,EDGE);
        if (minecraft.player != null) {
            var player = minecraft.player;
            boolean extended = collection || !style.equals(WardrobeStyle.EMPTY);
            float scale = extended ? Math.min((right-left-12)*.42f, (floor-top-6)*.34f)
                    : Math.min((right-left-12)*.77f, (floor-top-6)*.50f);
            float baseY = floor-2;
            if (closeUp) {
                scale = collection ? Math.min((right-left)*.9f,(floor-top)*.76f)
                        : Math.min((right-left)*1.35f,(floor-top)*1.52f);
                boolean face = items.isEmpty() || items.get(selection) == WardrobeItem.ALPHA_SUNGLASSES;
                baseY = (top+floor)/2f + scale*(collection ? focusHeight : face ? 1.52f : .91f);
            }
            float oldBody = player.yBodyRot, oldHead = player.yHeadRot, oldPrevious = player.yHeadRotO;
            float oldPitch = player.getXRot();
            drawingPreview = true;
            g.enableScissor(left+1,top+1,right-1,floor);
            try {
                player.yBodyRot = player.yHeadRot = player.yHeadRotO = 180;
                player.setXRot(0);
                var pose = new Quaternionf().rotateZ((float)Math.PI).rotateY((float)Math.toRadians(rotation));
                InventoryScreen.renderEntityInInventory(g, (left+right)/2f, baseY, scale/player.getScale(),
                        new Vector3f(), pose, null, player);
            } finally {
                player.yBodyRot = oldBody;
                player.yHeadRot = oldHead;
                player.yHeadRotO = oldPrevious;
                player.setXRot(oldPitch);
                drawingPreview = false;
                g.disableScissor();
            }
        }
        if (mx > left && mx < right && my > top && my < floor && !turning) {
            var hint = text("rotate");
            if (font.width(hint) < right-left-8) g.drawCenteredString(font,hint,(left+right)/2,floor-12,MUTED);
        }
        if (collection) picker.draw(g, font, style, divider+5, top, x+w-8, bottom, mx, my);
        else renderCatalog(g, top, bottom);
        super.render(g,mx,my,delta);
    }

    private void renderCatalog(GuiGraphics g, int top, int bottom) {
        int cx = divider+6, cw = x+w-10-cx;
        if (items.isEmpty()) {
            g.drawString(font,section.label(),cx,top+5,BRASS,false);
            g.hLine(cx,cx+cw-1,top+19,EDGE);
            paragraph(g,text("empty"),cx,top+29,cw,MUTED);
            return;
        }
        var item = items.get(selection);
        g.drawString(font,item.slot(),cx,top+5,MUTED,false);
        int cy = top+21;
        LogisticsCommunityChrome.badge(g,cx,cy,cw,34,LogisticsCommunityChrome.SIDEBAR);
        g.fill(cx,cy+3,cx+2,cy+31,0xFF000000 | item.rarity.color);
        g.fill(cx+3,cy+1,cx+47,cy+33,0xFFD3C5A8);
        g.blit(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","textures/gui/wardrobe/" + item.id + ".png"),cx+3,cy+3,44,28,0,0,96,60,96,60);
        int titleX = cx+52;
        g.drawString(font,font.plainSubstrByWidth(item.name().getString(),cw-54),titleX,cy+6,INK,false);
        g.drawString(font,item.rarity.label(),titleX,cy+19,INK,false);
        int clip = cy+43;
        g.enableScissor(cx,clip,cx+cw,bottom);
        int line = clip-scroll;
        line = paragraph(g,item.description(),cx,line,cw,INK)+9;
        g.hLine(cx,cx+cw-1,line-4,EDGE);
        boolean unlocked = (owned & item.bit) != 0;
        var availability = text(timedOut ? "unavailable" : !ready ? "loading" : unlocked ? "owned" : "locked");
        line = paragraph(g,availability,cx,line,cw,unlocked && !timedOut ? 0xFFA8D3A5 : MUTED)+3;
        line = paragraph(g,item.unlockCondition(),cx,line,cw,MUTED);
        if (ready && item != WardrobeItem.ALPHA_SUNGLASSES) {
            var progress = item == WardrobeItem.WATCH
                    ? Component.translatable("gui.createcityexpansioncore.wardrobe.time_progress", unlocked ? 10 : minutes/60, unlocked ? 0 : minutes%60)
                    : Component.translatable("gui.createcityexpansioncore.wardrobe.flower_progress", unlocked ? 3 : flowers);
            line = paragraph(g, progress, cx, line+5, cw, BRASS);
        }
        g.disableScissor();
        maxScroll = Math.max(0,line+scroll-bottom+2);
        scroll = Math.min(scroll,maxScroll);
        if (maxScroll > 0) {
            int track = bottom-clip, thumb = Math.max(8,track*track/(track+maxScroll));
            int start = clip+(track-thumb)*scroll/maxScroll;
            g.fill(x+w-5,start,x+w-3,start+thumb,EDGE);
        }
    }

    private int paragraph(GuiGraphics g, Component message, int left, int top, int width, int color) {
        for (var line : font.split(message, width)) {
            g.drawString(font,line,left,top,color,false);
            top += font.lineHeight+1;
        }
        return top;
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (collection && button == 0 && mx > divider && my >= y+53 && my < y+h-32) {
            var entry = picker.click(mx, my);
            category.setMessage(picker.category().copy().append(" ▾"));
            if (entry != null && ready && !saving && !timedOut) {
                style = style.toggle(entry);
                var slot = entry.slot();
                if (slot == null) {
                    // The moth, mechanical wings and postal balloon are identified by their backs.
                    rotation = switch (entry.number()) {
                        case 8, 12, 15 -> 153;
                        case 1, 4, 5, 10 -> 33;
                        default -> -23;
                    };
                    focusHeight = 1.52f;
                } else {
                    rotation = switch (slot) {
                        case BACK, WINGS, TAIL -> 158;
                        default -> -23;
                    };
                    focusHeight = switch (slot) {
                        case HAT, EARS -> 1.96f;
                        case MASK, SKIN -> 1.72f;
                        case FEET -> .28f;
                        case LEGS -> .5f;
                        case WAIST, TAIL -> .85f;
                        case BACK -> entry.number() == 15 ? 1.82f : 1.14f;
                        default -> 1.24f;
                    };
                }
                updateButtons();
            }
            return true;
        }
        if (button == 0 && mx >= x+7 && mx < divider-3 && my >= y+53 && my < y+h-55) {
            turning = true;
            return true;
        }
        return super.mouseClicked(mx,my,button);
    }

    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy) {
        if (button == 0 && turning) { rotation = (rotation + (float)dx*1.6f) % 360; return true; }
        return super.mouseDragged(mx,my,button,dx,dy);
    }

    @Override public boolean mouseReleased(double mx,double my,int button) {
        turning = false;
        return super.mouseReleased(mx,my,button);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (collection && mx > divider && my >= y+29 && my < y+h-32) {
            picker.scroll(-(int)Math.signum(dy));
            return true;
        }
        if (mx > divider && mx < x+w && my >= y+32 && my < y+h-32 && maxScroll > 0) {
            scroll = Math.clamp(scroll-(int)Math.signum(dy)*12,0,maxScroll);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(inventory); }
}
