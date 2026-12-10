package com.example.examplemod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.engine_room.flywheel.api.instance.Instance;
import dev.engine_room.flywheel.api.visual.DynamicVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.TransformedInstance;
import dev.engine_room.flywheel.lib.model.Models;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.engine_room.flywheel.lib.visual.AbstractBlockEntityVisual;
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import java.util.function.Consumer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** The same transform callbacks drive the instanced and regular render paths. */
public final class MovingModels<T extends BlockEntity> extends AbstractBlockEntityVisual<T> implements SimpleDynamicVisual {
    @FunctionalInterface public interface Motion<T> {
        boolean apply(T entity, int index, float partial, PoseStack pose);
    }
    private final Motion<T> motion;
    private final TransformedInstance[] parts;
    private final PoseStack pose=new PoseStack();

    public static <T extends BlockEntity> void register(BlockEntityType<T> type,Motion<T> motion,ModelResourceLocation... ids){
        PartialModel[] models=new PartialModel[ids.length];
        for(int i=0;i<ids.length;i++)models[i]=PartialModel.of(ids[i].id());
        SimpleBlockEntityVisualizer.builder(type)
                .factory((ctx,entity,partial)->new MovingModels<>(ctx,entity,partial,motion,models))
                .neverSkipVanillaRender().apply();
    }

    public static boolean enabled(BlockEntity entity){
        return VisualizationManager.supportsVisualization(entity.getLevel());
    }

    private MovingModels(VisualizationContext ctx,T entity,float partial,Motion<T> motion,PartialModel[] models){
        super(ctx,entity,partial);
        this.motion=motion;
        parts=new TransformedInstance[models.length];
        for(int i=0;i<parts.length;i++)
            parts[i]=instancerProvider().instancer(InstanceTypes.TRANSFORMED,Models.partial(models[i])).createInstance();
        updateLight(partial);
        update(partial);
    }

    @Override public void beginFrame(DynamicVisual.Context ctx){update(ctx.partialTick());}
    @Override public void update(float partial){
        for(int i=0;i<parts.length;i++){
            pose.pushPose();
            pose.translate(visualPos.getX(),visualPos.getY(),visualPos.getZ());
            boolean visible=motion.apply(blockEntity,i,partial,pose);
            parts[i].setVisible(visible);
            if(visible)parts[i].setTransform(pose).setChanged();
            pose.popPose();
        }
    }
    @Override public void updateLight(float partial){relight(parts);}
    @Override public void collectCrumblingInstances(Consumer<Instance> consumer){
        for(var part:parts)consumer.accept(part);
    }
    @Override protected void _delete(){for(var part:parts)part.delete();}
}
