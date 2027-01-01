package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.*;
import com.example.examplemod.client.journey.JourneyClient;
import com.example.examplemod.onboarding.FoundingPlan;
import com.example.examplemod.onboarding.FoundingPlan.Stage;
import com.example.examplemod.onboarding.OnboardingProgress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

import static com.example.examplemod.client.screen.WorldMapChrome.*;

/** The suggested step follows the player. Browsing ahead never completes a step. */
public final class OnboardingHelpScreen extends Screen {
    private final Screen parent;
    private OnboardingLayout.Rect frame;
    private FoundingPlan plan;
    private Stage stage;
    private boolean reference, press, browsing;
    private int page, scroll, maxScroll;
    private Item hovered;
    private long pageOpened;

    public OnboardingHelpScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }

    public static OnboardingHelpScreen recipe(Screen parent) {
        var guide = new OnboardingHelpScreen(parent);
        guide.stage = Stage.RECIPE;
        guide.browsing = true;
        return guide;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.onboarding." + key, args);
    }

    private static Component label(Stage step) {
        return tr("step." + step.name().toLowerCase(Locale.ROOT));
    }

    private void select(Stage next) {
        browsing = true;
        press = false;
        reference = next == null;
        if (!reference) stage = next;
        scroll = 0;
        rebuildWidgets();
    }

    @Override protected void init() {
        CommunityFx.load();
        pageOpened = net.minecraft.Util.getMillis();
        frame = OnboardingLayout.guide(width, height);
        plan = FoundingInventory.read(minecraft);
        if (!browsing) stage = plan.stage();
        int x = frame.x() + 10, y = frame.y() + 7, w = frame.width() - 20;
        action(x + w - 98, y, 72, tr("reference"), reference, () -> select(null));
        addRenderableWidget(new GuideButton(x + w - 22, y, 22, 20, tr("close"), GuideButton.Symbol.CLOSE, this::onClose));

        Stage[] steps = Stage.values();
        for (Stage step : steps) {
            int left = (w + 3) * step.ordinal() / steps.length;
            int right = (w + 3) * (step.ordinal() + 1) / steps.length;
            action(x + left, y + 25, right - left - 3, label(step), !reference && stage == step, () -> select(step));
        }

        int bottom = frame.y() + frame.height() - 30;
        if (reference) {
            int half = (w - 4) / 2;
            action(x, bottom, half, tr("later"), false, () -> { OnboardingClient.later(); onClose(); });
            action(x + half + 4, bottom, w - half - 4, tr("disable"), false,
                    () -> { OnboardingClient.skip(); onClose(); }).active = !OnboardingClient.skipped();
            addRenderableWidget(new GuideButton(x, bottom - 26, 32, 20,
                    Component.translatable("gui.recipebook.previous_page"), GuideButton.Symbol.BACK, () -> turn(-1)));
            addRenderableWidget(new GuideButton(x + w - 32, bottom - 26, 32, 20,
                    Component.translatable("gui.recipebook.next_page"), GuideButton.Symbol.NEXT, () -> turn(1)));
        } else {
            int third = (w - 8) / 3;
            action(x, bottom, third, tr("map"), false, this::openMap);
            if (stage == Stage.MATERIALS) {
                action(x + third + 4, bottom, third, press ? label(Stage.MATERIALS) : tr("press"), false, () -> {
                    press = !press;
                    scroll = 0;
                    rebuildWidgets();
                });
            } else {
                action(x + third + 4, bottom, third, tr("my_city"), false, () -> CommunityScreen.openOwnCity(this));
            }
            int last = x + 2 * third + 8;
            Stage next = switch (stage) {
                case START -> Stage.MATERIALS;
                case MATERIALS -> Stage.RECIPE;
                case RECIPE -> Stage.LAND;
                case LAND -> Stage.CITY;
                case CITY -> null;
            };
            action(last, bottom, x + w - last, next == null ? tr("back") : tr("next", label(next)),
                    true, () -> { if (next == null) onClose(); else select(next); });
        }
    }

    private void openMap() {
        CityPublicDirectory.open(null);
        var map = new PolishedWorldMapScreen(CityWorldMapSession.INSTANCE);
        map.returnToCommunity(this);
        minecraft.setScreen(map);
    }

    private void turn(int by) {
        pageOpened = net.minecraft.Util.getMillis();
        page = Math.floorMod(page + by, OnboardingProgress.COUNT);
        scroll = 0;
    }

    private Button action(int x, int y, int w, Component message, boolean selected, Runnable click) {
        return addRenderableWidget(new Button(x, y, w, 20, message, b -> click.run(), messageSupplier -> messageSupplier.get()) {
            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
                WorldMapChrome.control(g, new WorldMapUiLayout.Rect(getX(),getY(),getWidth(),getHeight()),
                        selected, isHoveredOrFocused(), active, selected);
                g.drawCenteredString(font, fit(font, getMessage(), getWidth() - 4), getX() + getWidth()/2,
                        getY()+6, selected ? ACCENT : active ? TEXT : MUTED);
            }
        });
    }

    @Override public void tick() {
        if (minecraft.player == null || minecraft.level == null) {
            minecraft.setScreen(null);
            return;
        }
        // Follow late inventory and membership updates until the reader chooses a page.
        if (minecraft.player.tickCount % 5 == 0) {
            plan = FoundingInventory.read(minecraft);
            if (!browsing && plan.stage() != stage) {
                scroll = 0;
                rebuildWidgets();
            }
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        int x = frame.x() + 10, y = frame.y(), w = frame.width() - 20;
        int top = y + 60, bottom = y + frame.height() - (reference ? 61 : 36);
        g.fill(0, 0, width, height, CommunityPalette.SCRIM);
        panel(g, frame.x(), y, frame.width(), frame.height());
        g.drawString(font, fit(font, title, w - 106), x + 2, y + 13, ACCENT, false);
        var suggested = tr("now", label(plan.stage()));
        if (font.width(title) + font.width(suggested) < w - 120)
            g.drawString(font, suggested, x + w - 108 - font.width(suggested), y + 13, POSITIVE, false);
        int i = plan.stage().ordinal();
        int start = x + (w + 3) * i / Stage.values().length;
        int end = x + (w + 3) * (i + 1) / Stage.values().length - 3;
        g.fill(start + 5, y + 54, end - 5, y + 56, POSITIVE);

        hovered = null;
        g.enableScissor(x, top, x+w, bottom);
        float progress = CommunityFx.ease((net.minecraft.Util.getMillis() - pageOpened) / 210d);
        int lift = Math.round(9 * (1 - progress));
        g.pose().pushPose();
        g.pose().translate(0, lift, 0);
        int contentEnd = content(g, x + 3, top + 2 - scroll, w - 11, mx, my - lift);
        g.pose().popPose();
        g.disableScissor();
        maxScroll = Math.max(0, contentEnd + scroll - bottom);
        scroll = Math.min(scroll, maxScroll);
        if (maxScroll > 0) {
            int track = bottom - top, thumb = Math.max(8, track * track / (track + maxScroll));
            int bar = top + (track - thumb) * scroll / maxScroll;
            g.fill(x+w-3, top, x+w, bottom, EDGE);
            g.fill(x+w-3, bar, x+w, bar+thumb, ACCENT);
        }
        if (reference) g.drawCenteredString(font, tr("page", page+1, OnboardingProgress.COUNT),
                width / 2, bottom + 11, MUTED);
        for (var widget : renderables) widget.render(g, mx, my, delta);
        if (hovered != null && my >= top && my < bottom) g.renderTooltip(font, hovered.getDescription(), mx, my);
    }

    private int content(GuiGraphics g, int x, int y, int w, int mx, int my) {
        if (reference) {
            y = heading(g, x, y, w, icon(page), OnboardingClient.title(page));
            return paragraph(g, x, y, w, OnboardingClient.body(page), TEXT);
        }
        var borders = OnboardingClient.key("key.createcityexpansioncore.city_boundaries");
        switch (stage) {
            case START -> {
                y = heading(g, x, y, w, Items.COMPASS, tr("start.title"));
                boolean routes = !JourneyClient.chains.isEmpty() || !JourneyClient.markers.isEmpty();
                y = row(g, x, y, w, Items.MAP, routes
                        ? tr("start.route", JourneyClient.JOURNAL.isUnbound() ? Component.literal("/ccec quests")
                                : JourneyClient.JOURNAL.getTranslatedKeyMessage())
                        : tr("start.explore", borders));
                y = row(g, x, y, w, icon(3), tr("start.found"));
                return row(g, x, y, w, Items.PLAYER_HEAD, tr("start.join"));
            }
            case MATERIALS -> {
                if (press) {
                    y = heading(g, x, y, w, create("mechanical_press"), tr("press.title"));
                    y = row(g, x, y, w, create("andesite_alloy"), tr("press.alloy"));
                    y = row(g, x, y, w, create("shaft"), tr("press.shaft"));
                    y = row(g, x, y, w, create("andesite_casing"), tr("materials.press"));
                    return row(g, x, y, w, create("water_wheel"), tr("materials.power"));
                }
                y = heading(g, x, y, w, Items.IRON_PICKAXE, tr("materials.title"));
                int line = frame.height() > 240 ? 24 : 20;
                ingredient(g, x, y, w, line, Items.IRON_INGOT, plan.iron(), plan.ironNeeded());
                ingredient(g, x, y+line, w, line, Items.QUARTZ, plan.quartz(), plan.quartzNeeded());
                ingredient(g, x, y+2*line, w, line, Items.REDSTONE, plan.dust(), plan.dustNeeded());
                return paragraph(g, x, y+3*line+6, w, tr(plan.rose() > 0 ? "materials.done" : "materials.quartz"), TEXT);
            }
            case RECIPE -> {
                y = heading(g, x, y, w, icon(3), tr("recipe.title"));
                int cell = w < 320 ? 21 : 24;
                for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) {
                    var item = FoundingInventory.ingredient(FoundingPlan.PATTERN.get(r).charAt(c));
                    int left = x + c*cell, top = y + r*cell;
                    boolean hover = mx >= left && mx < left+cell && my >= top && my < top+cell;
                    rounded(g, left, top, cell-1, cell-1, 3, hover ? PRIMARY : INSET);
                    g.renderItem(new ItemStack(item), left+(cell-16)/2, top+(cell-16)/2);
                    if (hover) hovered = item;
                }
                int left = x + 3*cell + 10, space = x + w - left;
                ingredient(g, left, y, space, cell, FoundingInventory.ingredient('I'), plan.sheets(), 6);
                ingredient(g, left, y+cell, space, cell, Items.REDSTONE, plan.dust(), 2);
                ingredient(g, left, y+2*cell, space, cell, FoundingInventory.ingredient('Q'), plan.rose(), 1);
                y += 3*cell + 6;
                if (plan.member() || plan.placed() || plan.carried())
                    return paragraph(g, x, y, w, tr("recipe.have", label(plan.stage())), POSITIVE);
                return paragraph(g, x, y, w, tr(plan.ready() ? "recipe.ready" : "recipe.missing"), plan.ready() ? POSITIVE : MUTED);
            }
            case LAND -> {
                y = heading(g, x, y, w, Items.FILLED_MAP, tr("land.title"));
                var pos = minecraft.player.blockPosition();
                var plot = CityPlot.at(minecraft.level.dimension().location(), pos);
                var local = CityBoundaryRenderer.officeAt(pos);
                if (local != null) {
                    var exit = FoundingPlan.nearestExit(plot, pos.getX(), pos.getZ(), local.plots());
                    y = paragraph(g, x, y, w, tr("land.exit", local.name(), tr("land."+exit.direction()),
                            exit.blocks(), exit.x(), exit.z()), ACCENT);
                } else {
                    y = paragraph(g, x, y, w, tr("land.here", plot.minX(), plot.maxX(), plot.minZ(), plot.maxZ()), ACCENT);
                }
                y = row(g, x, y + 4, w, Items.MAP, tr("land.check", borders));
                return row(g, x, y, w, icon(3), tr("land.place"));
            }
            case CITY -> {
                y = heading(g, x, y, w, icon(3), tr(plan.member() ? "city.joined" : "city.title"));
                if (plan.member()) {
                    y = paragraph(g, x, y, w, OnboardingClient.body(4), POSITIVE);
                    y = row(g, x, y+4, w, Items.MAP, tr(OnboardingClient.ownsCity() ? "city.owner" : "city.member", borders));
                    return row(g, x, y, w, Items.CHEST, tr("city.work"));
                }
                y = row(g, x, y, w, Items.NAME_TAG, tr("city.form", OnboardingClient.key("key.use")));
                y = row(g, x, y, w, Items.OAK_FENCE, tr("city.blocked"));
                return row(g, x, y, w, Items.CHEST, tr("city.first"));
            }
        }
        return y;
    }

    private static Item create(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", name));
    }

    private void ingredient(GuiGraphics g, int x, int y, int w, int h, Item item, int count, int needed) {
        var amount = needed == 0 ? "✓" : count + " / " + needed;
        int right = x+w-font.width(amount), baseline = y+(h-9)/2;
        g.renderItem(new ItemStack(item), x, y+(h-16)/2);
        g.drawString(font, fit(font, item.getDescription(), right-x-26), x+21, baseline, TEXT, false);
        g.drawString(font, amount, right, baseline, count >= needed ? POSITIVE : ACCENT, false);
    }

    private int heading(GuiGraphics g, int x, int y, int w, Item item, Component name) {
        g.renderItem(new ItemStack(item), x, y);
        g.drawString(font, fit(font, name, w-24), x+23, y+4, ACCENT, false);
        int line = y + (frame.height() > 240 ? 23 : 19);
        g.fill(x, line, x+w, line+1, EDGE);
        return line + (frame.height() > 240 ? 9 : 5);
    }

    private int row(GuiGraphics g, int x, int y, int w, Item icon, Component text) {
        g.renderItem(new ItemStack(icon), x, y+1);
        return Math.max(y + 18, paragraph(g, x+23, y+2, w-23, text, TEXT)) + (frame.height() > 240 ? 9 : 4);
    }

    private int paragraph(GuiGraphics g, int x, int y, int w, Component text, int color) {
        for (var line : font.split(text, w)) {
            g.drawString(font, line, x, y, color, false);
            y += 11;
        }
        return y;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.clamp(scroll - (int)Math.round(dy * 22), 0, maxScroll);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (!OnboardingKeys.HELP.isUnbound() && OnboardingKeys.HELP.matches(key, scan)) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            scroll = Math.clamp(scroll + (key == GLFW.GLFW_KEY_PAGE_UP ? -55 : 55), 0, maxScroll);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
 private static OnboardingLayout.Rect bounds(int id,boolean screen){var mc=Minecraft.getInstance();return OnboardingLayout.card(mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight(),mc.font.split(OnboardingClient.body(id),Math.min(278,mc.getWindow().getGuiScaledWidth()-24)-24).size(),screen);}
 private static Item icon(int id){return switch(id){case 0,1->Items.COMPASS;case 2->Items.PLAYER_HEAD;case 3->com.example.examplemod.CreateCityExpansionCore.CITY_PYLON_ITEM.get();case 4->Items.NAME_TAG;case 5->Items.IRON_PICKAXE;default->Items.MAP;};}
 private static final SocialHubIcons.HoverMotion cardMotion=new SocialHubIcons.HoverMotion();
 private static int entranceShift(long elapsed){return Math.round((1-CommunityFx.ease(elapsed/250d))*5);}
 public static int cardAction(int id,long elapsed,double x,double y){var r=bounds(id,true);y-=entranceShift(elapsed);for(int i=0;i<3;i++)if(OnboardingLayout.action(r,i).contains(x,y))return i;return -1;}
    private static void invitation(GuiGraphics g, long elapsed) {
        var font = Minecraft.getInstance().font;
        var key = OnboardingClient.guideKey();
        var title = tr("invite.title");
        var call = tr(OnboardingKeys.HELP.isUnbound() ? "invite.command" : "invite.open");
        int keyWidth = Math.max(30, font.width(key) + 12);
        int w = Math.min(g.guiWidth() - 16, Math.max(220, Math.max(font.width(title), font.width(call)) + keyWidth + 58));
        int x = (g.guiWidth() - w) / 2;
        long remaining = OnboardingClient.TIP_DURATION_MS - elapsed;
        float reveal = CommunityFx.ease(Math.min(elapsed / 360d, remaining / 280d));
        int y = Math.round(16 - 64 * (1 - reveal));
        int right = x+w-9-keyWidth;
        int bounce = CommunityFx.reduced ? 0 : Math.round(3 * (float)Math.sin(Math.PI * Math.clamp((elapsed-320)/460d,0,1)));
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        panel(g,x,y,w,42);
        rounded(g,x+7,y+7,27,27,4,INSET);
        g.renderItem(new ItemStack(icon(3)),x+13,y+12-bounce);
        g.drawString(font,fit(font,title,right-x-45),x+40,y+10,ACCENT,false);
        g.drawString(font,fit(font,call,right-x-45),x+40,y+23,TEXT,false);
        rounded(g,right,y+10,keyWidth,22,4,PRIMARY);
        rounded(g,right,y+9-bounce,keyWidth,20,4,ACCENT);
        g.drawString(font,key,right+(keyWidth-font.width(key))/2,y+15-bounce,INSET,false);
        if (!CommunityFx.reduced) {
            int length = (int)((w-18)*remaining/OnboardingClient.TIP_DURATION_MS);
            g.fill(x+9,y+38,x+9+length,y+39,ACCENT);
        }
        g.pose().popPose();
    }

 public static void renderCard(GuiGraphics g,int id,long elapsed,boolean screen){
  if(id==0&&!screen){invitation(g,elapsed);return;}
  var mc=Minecraft.getInstance();var r=bounds(id,screen);int shift=entranceShift(elapsed);
  var front=com.example.examplemod.client.WarHud.current();
  if (!screen && front!=null && front.target()!=null) {
   var map=com.example.examplemod.client.map.MinimapClient.settings();
   int x=map.enabled && map.corner!=0 ? g.guiWidth()-r.width()-12 : r.x();
   r=new OnboardingLayout.Rect(x,108,r.width(),r.height());
  }
  g.pose().pushPose();g.pose().translate(0,shift,400);WorldMapChrome.panel(g,r.x(),r.y(),r.width(),r.height());
  g.fill(r.x()+1,r.y()+9,r.x()+3,r.y()+r.height()-9,WorldMapChrome.ACCENT);
  Item icon=icon(id);g.renderItem(new ItemStack(icon),r.x()+11,r.y()+8);
  g.drawString(mc.font,WorldMapChrome.fit(mc.font,OnboardingClient.title(id),r.width()-45),r.x()+34,r.y()+11,WorldMapChrome.ACCENT,false);
  int y=r.y()+31;for(var line:mc.font.split(OnboardingClient.body(id),r.width()-24)){if(y>r.y()+r.height()-31)break;g.drawString(mc.font,line,r.x()+12,y,WorldMapChrome.TEXT,false);y+=10;}
  g.fill(r.x()+10,r.y()+r.height()-29,r.x()+r.width()-10,r.y()+r.height()-28,CommunityPalette.EDGE);
  if(screen){
   var window=mc.getWindow();
   double mx=mc.mouseHandler.xpos()*window.getGuiScaledWidth()/window.getScreenWidth();
   double my=mc.mouseHandler.ypos()*window.getGuiScaledHeight()/window.getScreenHeight()-shift;
   cardMotion.beginFrame();
   String[] names={"understood","later","skip"};
   var icons=new SocialHubIcons.Icon[]{SocialHubIcons.Icon.CHECK,SocialHubIcons.Icon.HOME,SocialHubIcons.Icon.SETTINGS};
   for(int i=0;i<3;i++){
    var a=OnboardingLayout.action(r,i);
    SocialHubIcons.paintButton(g,mc.font,new WorldMapUiLayout.Rect(a.x(),a.y(),a.width(),a.height()),
      tr(names[i]),icons[i],cardMotion,a.contains(mx,my),true,false,false);
   }
  }
  else g.drawString(mc.font,fit(mc.font,tr("help_key",OnboardingClient.guideKey()),r.width()-24),r.x()+12,r.y()+r.height()-19,WorldMapChrome.MUTED,false);
  g.pose().popPose();
 }
}
