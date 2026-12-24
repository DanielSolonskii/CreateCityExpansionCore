package com.example.examplemod.client;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.network.CityBoundariesPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.util.*;
public final class BoundaryPresentationCheck {
 private static int checks;
 private static void require(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  var dim=Level.OVERWORLD.location();var single=new BoundaryGeometry(Set.of(new CityPlot(dim,0,0)));
  require(single.edgeCount()==4&&single.cornerCount()==4,"one plot has four real corners");
  var joined=new BoundaryGeometry(Set.of(new CityPlot(dim,0,0),new CityPlot(dim,1,0)));
  require(joined.edgeCount()==6&&joined.cornerCount()==4,"no internal edge or straight seam beacon");
  for(var m:joined.nearby(50,25,96))require(!(m.x()==50&&m.z()>0&&m.z()<50),"no internal boundary");
  require(joined.nearby(10000,10000,96).isEmpty(),"far geometry culled");
  require(joined.nearby(50,25,96).size()<=BoundaryGeometry.MAX_MARKS,"bounded sample budget");
  require(BoundaryGeometry.fade(96,96)==0&&BoundaryGeometry.fade(0,96)==1,"distance fades bounded");
  var negative=new BoundaryGeometry(Set.of(new CityPlot(dim,-1,-1)));
  require(negative.nearby(-25,-25,96).stream().allMatch(m->m.x()<=0&&m.z()<=0),"negative coordinates remain correct");
  var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
  try{
   var view=new com.example.examplemod.network.CityBoundariesPayload.CityView(UUID.randomUUID(),"City",0x97A95A,true,Set.of(new CityPlot(dim,-1,0)));
   var payload=new com.example.examplemod.network.CityBoundariesPayload(dim,new net.minecraft.core.BlockPos(-12,64,5),List.of(view));
   com.example.examplemod.network.CityBoundariesPayload.STREAM_CODEC.encode(buffer,payload);
   require(com.example.examplemod.network.CityBoundariesPayload.STREAM_CODEC.decode(buffer).equals(payload),"wire preserves dimension, colour, permission and plots");
   buffer.clear();buffer.writeResourceLocation(dim);buffer.writeBlockPos(net.minecraft.core.BlockPos.ZERO);buffer.writeVarInt(33);
   boolean refused=false;try{com.example.examplemod.network.CityBoundariesPayload.STREAM_CODEC.decode(buffer);}catch(IllegalArgumentException expected){refused=true;}
   require(refused,"oversized city count rejected");
  }finally{buffer.release();}
  checkBoundaryArrival();
  checkOfficeWire();
  System.out.println("PASS: "+checks+" boundary geometry, arrival and packet checks");
 }

 private static void checkBoundaryArrival(){
  var a=new TerritoryArrival();
  UUID city=UUID.randomUUID(), port=UUID.randomUUID();
  require(!a.observe(city,10)&&a.visible(510)==0,"login does not create an arrival");
  require(!a.observe(city,520),"walking within a city is silent");
  require(!a.observe(port,600)&&!a.observe(city,750),"brief edge jitter stays silent");
  require(!a.observe(port,900)&&a.observe(port,1100),"capital and estate have distinct identities");
  require(a.visible(1170)>0&&a.visible(1170)<1&&a.visible(1300)==1,"entrance eases into view");
  require(!a.observe(port,1320)&&!a.observe(port,2800),"snapshot refresh cannot replay entrance");
  require(a.visible(3600)>0&&a.visible(3700)==0,"banner leaves after 2.6 seconds");
  require(!a.observe(null,4000)&&a.observe(null,4250),"entering wilderness");
  require(!a.observe(port,4350)&&!a.observe(port,4600)&&a.visible(4700)==0,"no flicker at a contested edge");
  require(a.observe(port,5300),"settled re-entry after cooldown");
  a.reset();
  require(a.visible(5500)==0&&!a.observe(null,6200)&&!a.observe(null,6500),"logout clears all arrival state");
  UUID state=UUID.randomUUID(), neighbour=UUID.randomUUID();
  require(!a.observe(state,6600)&&a.observe(state,6800),"wilderness to state");
  require(!a.observe(state,8100)&&!a.observe(state,9700),"same state across plot seams");
  require(!a.observe(city,9900)&&a.observe(city,10100),"marked land to city");
  require(!a.observe(state,11200)&&a.observe(state,11400),"leaving city into state");
  require(!a.observe(neighbour,12600)&&a.observe(neighbour,12800),"crossing a national border");
  require(!a.observe(null,13900)&&a.observe(null,14100),"leaving marked land for wilderness");
 }

 private static void checkOfficeWire(){
  var dim=Level.NETHER.location();
  var pos=new BlockPos(-47,82,8);
  var plots=Set.of(CityPlot.at(dim,pos));
  var estate=new CityBoundariesPayload.CityView(UUID.randomUUID(),"Порт · 𐐀",0x849663,false,plots,
          new CityBoundariesPayload.EstateInfo("𐐀".repeat(64),3,pos));
  var remote=new CityBoundariesPayload.CityView(UUID.randomUUID(),"𐐀".repeat(48),0x849663,true,
          Set.of(CityPlot.at(dim,pos.east(98))),new CityBoundariesPayload.EstateInfo("Литейск",2,null));
  var packet=new CityBoundariesPayload(dim,pos.east(),List.of(estate,remote));
  var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
  try{
   CityBoundariesPayload.STREAM_CODEC.encode(buf,packet);
   require(packet.equals(CityBoundariesPayload.STREAM_CODEC.decode(buf))&&!buf.isReadable(),
           "city and estate names are separate, UTF-16 safe, with optional local desk only");
  }finally{buf.release();}
  boolean rejected=false;
  try{new CityBoundariesPayload(dim,pos.east(80),List.of(estate));}catch(IllegalArgumentException ex){rejected=true;}
  require(rejected,"out-of-range desks cannot be published");
 }
}
