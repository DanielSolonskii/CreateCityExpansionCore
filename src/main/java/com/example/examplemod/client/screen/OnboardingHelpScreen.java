package com.example.examplemod.client.screen;
import com.example.examplemod.client.*;
import com.example.examplemod.onboarding.OnboardingProgress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
/** A small optional reference book and the non-modal contextual card share existing atlas colours. */
public final class OnboardingHelpScreen extends Screen {
 private final Screen parent;private int page;
 public OnboardingHelpScreen(Screen parent){super(Component.translatable("gui.createcityexpansioncore.onboarding.title"));this.parent=parent;}
 private static Component tr(String key){return Component.translatable("gui.createcityexpansioncore.onboarding."+key);}
 @Override protected void init(){
  var r=OnboardingLayout.guide(width,height);int half=(r.width()-28)/2;
  CommunityFx.load();
  int bottom=r.y()+r.height();
  addRenderableWidget(new GuideButton(r.x()+12,bottom-79,36,20,Component.translatable("gui.recipebook.previous_page"),GuideButton.Symbol.BACK,()->page=Math.floorMod(page-1,OnboardingProgress.COUNT)));
  addRenderableWidget(new GuideButton(r.x()+r.width()-48,bottom-79,36,20,Component.translatable("gui.recipebook.next_page"),GuideButton.Symbol.NEXT,()->page=(page+1)%OnboardingProgress.COUNT));
  addRenderableWidget(new GuideButton(r.x()+12,bottom-54,half,20,tr("later"),GuideButton.Symbol.LATER,()->{OnboardingClient.later();onClose();}));
  var disable=addRenderableWidget(new GuideButton(r.x()+16+half,bottom-54,half,20,tr("disable"),GuideButton.Symbol.SKIP,()->{OnboardingClient.skip();onClose();}));
  disable.active=!OnboardingClient.skipped();
  addRenderableWidget(new GuideButton(r.x()+12,bottom-29,r.width()-24,20,tr("close"),GuideButton.Symbol.CLOSE,this::onClose));
 }
 @Override public void render(GuiGraphics g,int mx,int my,float partial){var r=OnboardingLayout.guide(width,height);WorldMapChrome.panel(g,r.x(),r.y(),r.width(),r.height());g.drawString(font,title,r.x()+14,r.y()+12,WorldMapChrome.ACCENT,false);
  g.renderItem(new ItemStack(icon(page)),r.x()+13,r.y()+32);g.drawString(font,OnboardingClient.title(page),r.x()+35,r.y()+36,WorldMapChrome.TEXT,false);int y=r.y()+55;for(var line:font.split(OnboardingClient.body(page),r.width()-28)){if(y>r.y()+r.height()-95)break;g.drawString(font,line,r.x()+14,y,WorldMapChrome.MUTED,false);y+=11;}
  g.drawCenteredString(font,Component.translatable("gui.createcityexpansioncore.onboarding.page",page+1,OnboardingProgress.COUNT),width/2,r.y()+r.height()-73,WorldMapChrome.ACCENT);for(var widget:renderables)widget.render(g,mx,my,partial);
 }
 @Override public void onClose(){minecraft.setScreen(parent);}
 @Override public boolean isPauseScreen(){return false;}
 private static OnboardingLayout.Rect bounds(int id,boolean screen){var mc=Minecraft.getInstance();return OnboardingLayout.card(mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight(),mc.font.split(OnboardingClient.body(id),Math.min(278,mc.getWindow().getGuiScaledWidth()-24)-24).size(),screen);}
 private static Item icon(int id){return switch(id){case 0,1->Items.COMPASS;case 2->Items.PLAYER_HEAD;case 3->com.example.examplemod.CreateCityExpansionCore.CITY_PYLON_ITEM.get();case 4->Items.NAME_TAG;case 5->Items.IRON_PICKAXE;default->Items.MAP;};}
 private static final SocialHubIcons.HoverMotion cardMotion=new SocialHubIcons.HoverMotion();
 private static int entranceShift(long elapsed){return Math.round((1-CommunityFx.ease(elapsed/250d))*5);}
 public static int cardAction(int id,long elapsed,double x,double y){var r=bounds(id,true);y-=entranceShift(elapsed);for(int i=0;i<3;i++)if(OnboardingLayout.action(r,i).contains(x,y))return i;return -1;}
 public static void renderCard(GuiGraphics g,int id,long elapsed,boolean screen){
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
  else g.drawString(mc.font,Component.translatable("gui.createcityexpansioncore.onboarding.help_key",OnboardingClient.key("key.createcityexpansioncore.first_steps")),r.x()+12,r.y()+r.height()-19,WorldMapChrome.MUTED,false);
  g.pose().popPose();
 }
}
