package com.example.examplemod.projectboard;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.citymap.CityMapFeature;
import com.example.examplemod.citymap.CityMapService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/** One flat public outline per site. Geometry never grants control of the board or land. */
public record BoardPlan(UUID project,UUID city,long version,boolean area,List<BlockPos> points) {
    public static final int MAX=CityMapFeature.MAX_VERTICES;
    public BoardPlan {
        if(version<0 || points.size()>MAX)throw new IllegalArgumentException("Invalid plan");
        points=List.copyOf(points);
    }

    static BoardPlan blank(BoardEntity board){
        return new BoardPlan(board.accountId,board.cityId,0,false,List.of());
    }
    public BoardPlan draft(boolean polygon,List<BlockPos> vertices){
        return new BoardPlan(project,city,version,polygon,vertices);
    }
    BoardPlan next(){
        return new BoardPlan(project,city,Math.incrementExact(version),area,points);
    }
    static boolean editable(BoardMapIndex.Pin pin,ServerPlayer actor,CityManager cities){
        if(pin.completed() || pin.plan()==null)return false;
        return switch(pin.scope()){
            case SERVER -> actor.hasPermissions(2);
            case PRIVATE -> actor.getUUID().equals(pin.author());
            case CITY -> {
                var city=cities.getCity(pin.plan().city());
                var dim=actor.serverLevel().dimension().location();
                yield city!=null && city.hasMember(actor.getUUID()) && city.ownsBlock(dim,pin.pos().getX(),pin.pos().getZ());
            }
        };
    }
    String validate(BoardMapIndex.Pin pin,ServerPlayer actor,CityManager cities){
        if(points.isEmpty())return "ok";
        var level=actor.serverLevel();
        var dim=level.dimension().location();
        if(points.stream().anyMatch(p->p.getY()!=pin.pos().getY() || !level.getWorldBorder().isWithinBounds(p)))return "border";
        try{
            var geometry=new CityMapFeature(project,city==null?project:city,0,dim,CityMapFeature.Kind.BUILDING,
                    area?CityMapFeature.Shape.POLYGON:CityMapFeature.Shape.LINE,"Site","","",points,List.of());
            var plots=geometry.footprint();
            if(pin.scope()==BoardScope.CITY){
                var allowed=CityMapService.drawingLand(cities);
                if(plots.stream().anyMatch(plot->!allowed.test(city,plot)))return "territory";
            }else if(pin.scope()==BoardScope.PRIVATE){
                for(CityPlot plot:plots){
                    var land=cities.territoryAt(plot);
                    if(!land.isWilderness() && (land.city()==null || !land.city().hasMember(actor.getUUID())))return "territory";
                }
            }
            return "ok";
        }catch(IllegalArgumentException ex){
            return "limit".equals(ex.getMessage())?"limit":"invalid";
        }
    }
    CompoundTag save(){
        var tag=new CompoundTag();
        tag.putUUID("Id",project);
        if(city!=null)tag.putUUID("City",city);
        tag.putLong("Version",version);
        tag.putBoolean("Area",area);
        tag.putLongArray("Points",points.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }
    static BoardPlan load(CompoundTag tag){
        if(!tag.hasUUID("Id"))return null;
        long[] raw=tag.getLongArray("Points");
        if(raw.length>MAX || tag.getLong("Version")<0)return null;
        return new BoardPlan(tag.getUUID("Id"),tag.hasUUID("City")?tag.getUUID("City"):null,tag.getLong("Version"),
                tag.getBoolean("Area"),java.util.Arrays.stream(raw).mapToObj(BlockPos::of).toList());
    }
    static void write(RegistryFriendlyByteBuf b,BoardPlan plan){
        b.writeUUID(plan.project);b.writeNullable(plan.city,(buf,id)->buf.writeUUID(id));
        b.writeVarLong(plan.version);b.writeBoolean(plan.area);b.writeVarInt(plan.points.size());
        for(var p:plan.points)b.writeBlockPos(p);
    }
    static BoardPlan read(RegistryFriendlyByteBuf b){
        var project=b.readUUID();var city=b.readNullable(buf->buf.readUUID());
        long version=b.readVarLong();boolean area=b.readBoolean();int count=b.readVarInt();
        if(count<0 || count>MAX)throw new IllegalArgumentException("Invalid vertex count");
        var points=new ArrayList<BlockPos>(count);
        for(int i=0;i<count;i++)points.add(b.readBlockPos());
        return new BoardPlan(project,city,version,area,points);
    }
}
