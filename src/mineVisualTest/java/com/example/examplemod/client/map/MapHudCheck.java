package com.example.examplemod.client.map;
import java.nio.file.*;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.hud.KnockdownLayout;
import com.example.examplemod.network.StateMapBoundariesPayload;
import java.util.List;
/** Coverage, clipping, scale and persistence checks; no Minecraft render context. */
public final class MapHudCheck {
 private static int checks;
 private static void require(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  verifyLifecycle();
  var origin = new CityPlot(net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld"),-2,3);
  var strip = new StateMapBoundariesPayload.Region(0x8aacbd,List.of(origin,origin.offset(1,0),origin.offset(2,0)));
  require(new MinimapStateBorders(origin,List.of(strip)).size()==4,"no national seams within a strip");
  var edge = new StateMapBoundariesPayload.Region(0x8aacbd,List.of(origin.offset(-StateMapBoundariesPayload.RADIUS,0)));
  require(new MinimapStateBorders(origin,List.of(edge)).size()==3,"sampling edge is not a national boundary");
  for (int weight : new int[]{1,2}) require(MinimapStateBorders.inset(false,weight)+weight
          < MinimapStateBorders.inset(true,weight),"neighbours visible on opposite sides");
  var b=new MapBorderGeometry.Bounds(-50,-20,75,90);
  require(b.contains(-50,-20),"inclusive minimum");require(!b.contains(75,90),"exclusive maximum");
  require(b.intersects(-100,0,-49,1),"crossing border tile");require(!b.intersects(-100,0,-50,1),"outside tile touching edge");
  require(b.covers(74,89,75,90),"last inside block remains available");
  require(!b.covers(75,89,76,90),"outside block is unavailable");
  require(CityMapPanel.visibleTerrain(0,-96,-64,-32,0,null).equals(new AtlasMapScale.Tiles(-3,-2,-2,-1)),
          "negative coordinates and zero exclude a touching tile on the far edge");
  require(CityMapPanel.visibleTerrain(0,-160,-160,160,160,b).equals(new AtlasMapScale.Tiles(-2,2,-1,2)),
          "only tiles covering the playable viewport affect terrain status");
  require(CityMapPanel.visibleTerrain(0,75,0,90,16,b).count()==0,
          "a viewport touching the border from outside cannot wait for terrain");
  require(CityMapPanel.visibleTerrain(1,63.9,63.9,64.1,64.1,b).count()==4,
          "a fractionally visible edge still loads at regional scale");
  require(CityMapPanel.visibleTerrain(0,0,0,640,512,null).count()==320,
          "a warm aligned viewport does not wait on a prefetched strip");
  // Every viewport pixel outside a border belongs to precisely one mask; inside belongs to none.
  for(int l:new int[]{-30,5,20,80})for(int t:new int[]{-20,7,25,70}){
   int r=l+30,bottom=t+25;var rects=MapBorderGeometry.outside(5,7,60,48,l,t,r,bottom);
   for(int y=7;y<55;y++)for(int x=5;x<65;x++){
    int count=0;for(var rect:rects)if(x>=rect.x()&&x<rect.x()+rect.width()&&y>=rect.y()&&y<rect.y()+rect.height())count++;
    require(count==((x>=l&&x<r&&y>=t&&y<bottom)?0:1),"mask gap/overlap");
   }
  }
  var crossing=MapLineClip.clip(Integer.MIN_VALUE,15,Integer.MAX_VALUE,15,10,10,30,30);
  require(crossing!=null&&crossing.x1()==10&&crossing.x2()==30,"long cross-map track clips safely");
  require(MapLineClip.clip(-100,-100,-10,-10,0,0,40,40)==null,"offscreen track rejected");
  var vertical=MapLineClip.clip(20,-100,20,100,10,10,30,30);
  require(vertical!=null&&vertical.y1()==10&&vertical.y2()==30,"vertical rail retains thickness bounds");
  for(int width:new int[]{320,427,480,640,960})for(int height:new int[]{180,240,360,540}){
   for(int corner=0;corner<2;corner++)for(int size:new int[]{96,124,160}){
    var view=MinimapLayout.view(width,height,size,corner);
    var injury=KnockdownLayout.at(width,height);
    var frame=new java.awt.Rectangle(view.frameX(),view.frameY(),view.frameWidth(),view.frameHeight());
    require(injury.overlaps(view)==frame.intersects(width/2-115,Math.max(4,height/2-86),232,70),
            "minimap avoids injury panel and shadow in both corners");
    if(height==240 && size==124)
     require(injury.overlaps(view)==(width<=480),"keep the map on wide screens only when it fits");
    require(view.x()>=0&&view.y()>=0&&view.x()+view.size()<width&&view.y()+view.size()+18<height,"HUD bounds");
    for (double zoom : new double[]{.125, .25, .5, 1, 2}) {
     int room = view.size()/2 - 34;
     int metres = MinimapInstrument.scaleMetres(zoom, room);
     require(metres * zoom <= room && metres * zoom >= room / 2.0, "scale bar fits its column");
    }
   }
   var settings=MinimapLayout.settings(width,height);
   require(settings.x()>=0&&settings.y()>=0&&settings.x()+settings.width()<=width&&settings.y()+settings.height()<=height,"settings adaptive bounds");
   for(int i=0;i<9;i++)require(settings.buttonX(i)>=settings.x()&&settings.buttonX(i)+settings.buttonWidth()<settings.x()+settings.width()&&settings.buttonY(i)+20<settings.y()+settings.height()-28,"settings button bounds");
  }
  Path dir=Files.createTempDirectory("ccec-map-hud-");Path file=dir.resolve("preferences.properties");
  try{
   var preferences=new MinimapPreferences(file);
   require(preferences.smoothMinimap && !preferences.smoothTerrain,"independent default filters");
   require(preferences.cityBorders && preferences.estateBorders && preferences.arrivalNotices,"political defaults");
   require(preferences.stateBorders,"national borders visible by default");
   preferences.cityBorders=false;preferences.arrivalNotices=false;preferences.stateBorders=false;
   preferences.smoothMinimap=false;preferences.smoothTerrain=true;
   preferences.enabled=false;preferences.zoom=2;preferences.size=156;preferences.corner=1;preferences.save();
   var loaded=new MinimapPreferences(file);require(!loaded.enabled&&loaded.zoom==2&&loaded.size==156&&loaded.corner==1,"settings survive restart");
   require(!loaded.smoothMinimap && loaded.smoothTerrain,"minimap and atlas filters persist separately");
   require(!loaded.cityBorders && loaded.estateBorders && !loaded.arrivalNotices,"independent political preferences survive restart");
   require(!loaded.stateBorders,"saved national border switch");
   loaded.cityBorders=true;loaded.estateBorders=false;loaded.stateBorders=true;loaded.save();
   loaded=new MinimapPreferences(file);
   require(loaded.cityBorders && !loaded.estateBorders && !loaded.arrivalNotices,"estate borders can be disabled independently");
   require(loaded.stateBorders,"state borders independent of estates");
   Files.writeString(file,"zoom=NaN\nsize=999999\nopacity=-100\ncorner=9\n");
   loaded=new MinimapPreferences(file);require(loaded.zoom==.5&&loaded.size==160&&loaded.opacity==40&&loaded.corner==1,"corrupt settings clamped");
   require(loaded.smoothMinimap,"legacy file enables smooth minimap");
   require(loaded.cityBorders && loaded.estateBorders && loaded.arrivalNotices,"legacy settings preserve notices");
   require(loaded.stateBorders,"legacy settings enable state borders");
  }finally{Files.deleteIfExists(file);Files.deleteIfExists(dir);}
  var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
  try{
   var dimension=net.minecraft.resources.ResourceLocation.parse("minecraft:overworld");
   var border=new com.example.examplemod.network.MapBorderPayload(dimension,-123.5,77.25,4096,2048,30000);
   com.example.examplemod.network.MapBorderPayload.STREAM_CODEC.encode(buffer,border);
   require(com.example.examplemod.network.MapBorderPayload.STREAM_CODEC.decode(buffer).equals(border),"border codec retains centre and lerp");
   buffer.clear();
   var request=new com.example.examplemod.network.RequestMinimapPayload(java.util.UUID.randomUUID(),32);
   com.example.examplemod.network.RequestMinimapPayload.STREAM_CODEC.encode(buffer,request);
   require(com.example.examplemod.network.RequestMinimapPayload.STREAM_CODEC.decode(buffer).equals(request),"minimap pagination token survives wire");
   buffer.clear();
   var page=new com.example.examplemod.network.CityDirectoryPayload(java.util.UUID.randomUUID(),net.minecraft.core.BlockPos.ZERO,dimension,0,0,java.util.List.of(dimension),java.util.List.of());
   var reply=new com.example.examplemod.network.MinimapDirectoryPayload(page);
   com.example.examplemod.network.MinimapDirectoryPayload.STREAM_CODEC.encode(buffer,reply);
   require(com.example.examplemod.network.MinimapDirectoryPayload.STREAM_CODEC.decode(buffer).equals(reply),"isolated HUD response reuses public directory codec");
   require(!com.example.examplemod.network.MinimapDirectoryPayload.TYPE.equals(com.example.examplemod.network.CityDirectoryPayload.TYPE),"late HUD response cannot enter full atlas handler");
  }finally{buffer.release();}
  System.out.println("Map HUD: "+checks+" checks passed");
 }
 private static void verifyLifecycle(){
  int[] releases={0}, resets={0};
  Object world=new Object(), panel=new Object(), otherWorld=new Object();
  var hud=new HudPanelLifecycle<Object>(owned -> releases[0]++, () -> resets[0]++);
  hud.update(world,true,true,0);
  hud.install(panel);
  for(int i=1;i<=50;i++){
   hud.update(world,true,false,i*100);
   require(!hud.visibleFor(world),"hidden HUD cannot draw or request");
   hud.update(world,true,true,i*100+50);
   require(hud.visibleFor(world)&&hud.panel()==panel,"short hide preserves panel identity");
  }
  hud.update(world,true,false,6000);
  hud.update(world,true,false,6000+HudPanelLifecycle.IDLE_MILLIS);
  require(hud.panel()==null && releases[0]==1 && resets[0]==0,"idle releases only the HUD panel");
  hud.update(world,true,true,40000);hud.install(new Object());
  hud.update(world,true,false,40100);hud.update(otherWorld,true,false,40200);
  require(hud.panel()==null && releases[0]==2 && resets[0]==1,"hidden world replacement discards old scope");
  hud.update(otherWorld,true,true,40300);hud.install(new Object());
  hud.update(otherWorld,false,false,40400);hud.close();
  require(hud.panel()==null && releases[0]==3 && resets[0]==2,"disable and repeated close release once");
  hud.update(world,true,true,40500);hud.install(new Object());hud.update(null,true,false,40600);hud.close();
  require(releases[0]==4 && resets[0]==3,"logout releases the last panel once");
 }
}
