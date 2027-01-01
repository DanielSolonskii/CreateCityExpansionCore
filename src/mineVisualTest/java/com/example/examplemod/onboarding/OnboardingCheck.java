package com.example.examplemod.onboarding;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.OneTimeClientDefaults;
import com.example.examplemod.client.screen.OnboardingLayout;
import com.example.examplemod.network.*;
import com.example.examplemod.onboarding.FoundingPlan.Stage;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
public final class OnboardingCheck {
 private static int checks;private static void require(boolean yes,String message){checks++;if(!yes)throw new AssertionError(message);}
 private static void foundingSteps() {
  var start=new FoundingPlan(0,0,0,0,0,false,false,false);
  require(start.stage()==Stage.START,"empty inventory starts at the beginning");
  require(start.ironNeeded()==6 && start.dustNeeded()==10 && start.quartzNeeded()==1,"raw materials include rose quartz");
  var raw=new FoundingPlan(6,10,1,0,0,false,false,false);
  require(raw.stage()==Stage.MATERIALS && !raw.ready(),"raw materials still need processing");
  var pressed=new FoundingPlan(2,10,1,4,0,false,false,false);
  require(pressed.stage()==Stage.RECIPE && pressed.ironNeeded()==2,"each sheet replaces one raw ingot");
  var rose=new FoundingPlan(0,2,0,0,1,false,false,false);
  require(rose.stage()==Stage.RECIPE && rose.dustNeeded()==2 && rose.quartzNeeded()==0,"prepared rose quartz saves eight dust and one quartz");
  require(!new FoundingPlan(1,2,0,5,1,false,false,false).ready(),"an ingot cannot replace a finished sheet");
  require(!new FoundingPlan(0,1,0,6,1,false,false,false).ready(),"one missing redstone dust");
  require(!new FoundingPlan(0,10,1,6,0,false,false,false).ready(),"one missing rose quartz");
  var ready=new FoundingPlan(0,2,0,6,1,false,false,false);
  require(ready.stage()==Stage.RECIPE && ready.ready(),"exact crafting quantities");
  var spare=new FoundingPlan(0,3,0,7,2,true,false,false);
  require(spare.stage()==Stage.LAND && spare.ironNeeded()==0 && spare.ready(),"carried pylon takes priority over spare materials");
  require(new FoundingPlan(0,0,0,0,0,false,true,false).stage()==Stage.CITY,"placing the last pylon does not reset the guide");
  require(new FoundingPlan(0,0,0,0,0,true,true,false).stage()==Stage.CITY,"placed pylon takes priority over a spare");
  require(new FoundingPlan(0,0,0,0,0,false,false,true).stage()==Stage.CITY,"joining a city needs no pylon");
  require(new FoundingPlan(0,0,0,0,0,true,false,true).stage()==Stage.CITY,"membership takes priority over a carried pylon");
 }

 private static void plotExits() {
  var world=ResourceLocation.parse("minecraft:overworld");
  var here=CityPlot.at(world,49,10);
  require(FoundingPlan.nearestExit(here,49,10,Set.of(here)).equals(
    new FoundingPlan.Exit("east",1,50,10)),"one step past the last block of a plot");
  require(FoundingPlan.nearestExit(here,49,10,Set.of(here,here.offset(1,0))).equals(
    new FoundingPlan.Exit("north",11,49,-1)),"an adjacent eastern claim makes north closer");
  var cross=Set.of(here,here.offset(1,0),here.offset(-1,0),here.offset(0,1),here.offset(0,-1));
  require(FoundingPlan.nearestExit(here,49,10,cross).equals(
    new FoundingPlan.Exit("east",51,100,10)),"cross a full adjacent plot before leaving the holding");
  var negative=CityPlot.at(world,-49,-25);
  require(FoundingPlan.nearestExit(negative,-49,-25,Set.of(negative)).equals(
    new FoundingPlan.Exit("west",2,-51,-25)),"negative western border excludes the last claimed block");
  require(FoundingPlan.nearestExit(negative,-17,-1,Set.of(negative)).equals(
    new FoundingPlan.Exit("south",1,-17,0)),"exit across the zero axis");
 }

 private static void pylonRecipe() throws Exception {
  String path="/data/createcityexpansioncore/recipe/mechanical_crafting/city_pylon.json";
  try(var stream=OnboardingCheck.class.getResourceAsStream(path)) {
   require(stream!=null,"missing pylon recipe "+path);
   var recipe=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
   require(recipe.get("type").getAsString().equals("minecraft:crafting_shaped"),"pylon uses a crafting table");
   var result=recipe.getAsJsonObject("result");
   require(result.get("id").getAsString().equals("createcityexpansioncore:city_pylon") && result.get("count").getAsInt()==1,"one city pylon");
   var rows=new ArrayList<String>();
   recipe.getAsJsonArray("pattern").forEach(row->rows.add(row.getAsString()));
   require(rows.equals(FoundingPlan.PATTERN),"guide rows match the crafting grid");
   var key=recipe.getAsJsonObject("key");
   require(key.size()==FoundingPlan.INGREDIENTS.size(),"all ingredients are shown");
   FoundingPlan.INGREDIENTS.forEach((symbol,item)->require(
     key.getAsJsonObject(symbol.toString()).get("item").getAsString().equals(item),"guide ingredient "+symbol));
  }
 }

 public static void main(String[] args)throws Exception{
  foundingSteps();
  plotExits();
  pylonRecipe();
  UUID id=UUID.randomUUID();var data=new OnboardingSavedData();require(data.progress(id).eligible(0),"new and existing unrecorded players enter v1");
  var p=data.progress(id).seen(0).completed(1);data.put(id,p);var loaded=OnboardingSavedData.load(data.save(new CompoundTag(),null),null);
  require(!loaded.progress(id).eligible(0)&&!loaded.progress(id).eligible(1)&&loaded.progress(id).eligible(2),"seen/completed survive reconnect and reload");
  data.put(id,p.skip());require(OnboardingSavedData.load(data.save(new CompoundTag(),null),null).progress(id).skipped(),"skip persists");
  require(p.seen(-1).equals(p)&&p.completed(999).equals(p),"invalid hint indices do not alter flags");
  require(new OnboardingProgress(-1,-1,false).seen()==OnboardingProgress.MASK,"unknown bits masked");
  require(loaded.progress(UUID.randomUUID()).eligible(0),"players isolated by UUID");
  for(int w:new int[]{320,426,640,960})for(int h:new int[]{180,240,360,540}){
   var guide=OnboardingLayout.guide(w,h);
   require(guide.width()>0&&guide.height()>0&&guide.x()>=0&&guide.y()>=0&&guide.x()+guide.width()<=w&&guide.y()+guide.height()<=h,"guide stays on screen");
   for(boolean screen:new boolean[]{false,true}){
    var r=OnboardingLayout.card(w,h,5,screen);require(r.x()>=0&&r.y()>=0&&r.x()+r.width()<=w&&r.y()+r.height()<=h,"card stays on screen");
    for(int i=0;i<3;i++){var a=OnboardingLayout.action(r,i);require(a.x()>=r.x()&&a.y()>=r.y()&&a.x()+a.width()<=r.x()+r.width()&&a.y()+a.height()<=r.y()+r.height(),"action in card");require(a.contains(a.x()+1,a.y()+1),"shared hit box");}
   }
  }
  var root=Files.createTempDirectory("ccec-client-defaults");var options=root.resolve("options.txt");String original="guiScale:4\nmenuBackgroundBlurriness:5\nkey_key.attack:key.mouse.left\nmusic:0.4\n";Files.writeString(options,original);
  int[] invoked={0};require(OneTimeClientDefaults.apply(root,()->{invoked[0]++;try{Files.writeString(options,original.replace("guiScale:4","guiScale:2").replace("menuBackgroundBlurriness:5","menuBackgroundBlurriness:0"));}catch(Exception e){throw new RuntimeException(e);}}),"existing client receives defaults");
  require(Files.readString(root.resolve("config/ccec-options-before-defaults-v1.txt")).equals(original),"original options backed up");
  Files.writeString(options,"guiScale:3\nmenuBackgroundBlurriness:2\n");require(!OneTimeClientDefaults.apply(root,()->invoked[0]++)&&invoked[0]==1,"later manual settings not overwritten");
  for(var file:List.of(root.resolve("config/ccec-client-defaults-v1.done"),root.resolve("config/ccec-options-before-defaults-v1.txt"),options))Files.delete(file);Files.delete(root.resolve("config"));Files.delete(root);
  var buffer=new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),RegistryAccess.EMPTY);try{
   var state=new OnboardingStatePayload(1,3,4,false,"City","BUILDER",true);OnboardingStatePayload.STREAM_CODEC.encode(buffer,state);require(OnboardingStatePayload.STREAM_CODEC.decode(buffer).equals(state),"bounded state codec");
   buffer.clear();var request=new OnboardingRequestPayload(OnboardingRequestPayload.Action.COMPLETE,2);OnboardingRequestPayload.STREAM_CODEC.encode(buffer,request);require(OnboardingRequestPayload.STREAM_CODEC.decode(buffer).equals(request),"request contains no target UUID");
  }finally{buffer.release();}
  System.out.println("PASS: "+checks+" onboarding, founding, recipe, persistence, defaults and layout checks");
 }
}
