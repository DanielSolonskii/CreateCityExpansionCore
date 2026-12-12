package com.example.examplemod.belt;

import com.example.examplemod.CreateCityExpansionCore;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.engine_room.flywheel.api.visual.*;
import dev.engine_room.flywheel.api.visualization.*;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.TransformedInstance;
import dev.engine_room.flywheel.lib.material.SimpleMaterial;
import dev.engine_room.flywheel.lib.model.part.ModelTrees;
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual;
import java.util.ArrayList;
import java.util.function.BiConsumer;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

/** One Flywheel effect per client level. Only the render thread reads belt and inventory state. */
@EventBusSubscriber(modid=CreateCityExpansionCore.MODID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class ShelfBatch implements Effect {
    private static final ResourceLocation STEEL=ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID,"textures/block/shelf_belt_plate.png");
    private static final ModelLayerLocation[] LAYERS={
            new ModelLayerLocation(STEEL,"tray"),new ModelLayerLocation(STEEL,"lip"),new ModelLayerLocation(STEEL,"folded")};

    @SubscribeEvent public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event){
        event.registerLayerDefinition(LAYERS[0],()->ShelfClient.layer(0,12,1,6));
        event.registerLayerDefinition(LAYERS[1],()->ShelfClient.layer(10,12,2,1));
        event.registerLayerDefinition(LAYERS[2],()->ShelfClient.layer(17,12,1,3));
    }

    static final class Load {
        final BlockPos pos;
        final Matrix4f matrix;
        final BiConsumer<PoseStack,MultiBufferSource> draw;
        Load(BlockPos pos,Matrix4f matrix,BiConsumer<PoseStack,MultiBufferSource> draw){
            this.pos=pos;this.matrix=matrix;this.draw=draw;
        }
    }

    private static final class Plate {
        final Matrix4f matrix=new Matrix4f();
        BlockPos pos;
        int light;
    }

    private static final class Group {
        final ArrayList<Plate> plates=new ArrayList<>();
        int count;
    }

    final VisualizationManager manager;
    private final ClientLevel world;
    private final Group[] groups={new Group(),new Group(),new Group()};
    final ArrayList<Load> loads=new ArrayList<>();
    BlockPos pos;
    volatile boolean ready;

    ShelfBatch(ClientLevel world,VisualizationManager manager){this.world=world;this.manager=manager;}
    @Override public ClientLevel level(){return world;}
    void reset(){
        loads.clear();
        for(var group:groups)group.count=0;
    }
    void add(int type,Matrix4f matrix,int light){
        var group=groups[type];
        if(group.count==group.plates.size())group.plates.add(new Plate());
        var plate=group.plates.get(group.count++);
        plate.pos=pos;plate.light=light;plate.matrix.set(matrix);
    }

    @Override public EffectVisual<?> visualize(VisualizationContext context,float partial){
        return new VisualBatch(context);
    }

    private final class VisualBatch implements EffectVisual<ShelfBatch>,SimpleDynamicVisual {
        private final VisualizationContext context;
        private final ArrayList<ArrayList<TransformedInstance>> instances=new ArrayList<>();
        private final dev.engine_room.flywheel.api.model.Model[] models=new dev.engine_room.flywheel.api.model.Model[3];

        VisualBatch(VisualizationContext context){
            this.context=context;
            var material=SimpleMaterial.builder().texture(STEEL).mipmap(false).build();
            for(int i=0;i<groups.length;i++){
                models[i]=ModelTrees.of(LAYERS[i],material).childOrThrow("plate").model();
                instances.add(new ArrayList<>());
            }
            update(0);
        }

        @Override public void beginFrame(DynamicVisual.Context ctx){update(ctx.partialTick());}

        @Override public void update(float partial){
            var origin=context.renderOrigin();
            for(int i=0;i<groups.length;i++){
                var group=groups[i];
                var pool=instances.get(i);
                while(pool.size()>group.count)pool.removeLast().delete();
                while(pool.size()<group.count)
                    pool.add(context.instancerProvider().instancer(InstanceTypes.TRANSFORMED,models[i]).createInstance());
                for(int n=0;n<group.count;n++){
                    var plate=group.plates.get(n);
                    var instance=pool.get(n);
                    instance.pose.translation(plate.pos.getX()-origin.getX()+.5f,plate.pos.getY()-origin.getY()+.5f,
                            plate.pos.getZ()-origin.getZ()+.5f).mul(plate.matrix);
                    instance.light(plate.light).setChanged();
                }
            }
            ready=true;
        }

        @Override public void delete(){
            ready=false;
            for(var pool:instances)for(var instance:pool)instance.delete();
        }
    }
}
