package com.example.examplemod.sawmill;
import com.example.examplemod.block.SimulatedCompat;
import com.example.examplemod.city.CityProtectionManager;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

public final class Grafter extends Item {
    record Selection(BlockPos pos,Direction face,int socket,int pattern){}
    Grafter(Properties p){super(p);}
    static Selection selected(ItemStack stack,Level level,java.util.UUID user){
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound("Graft");
        if(!tag.hasUUID("Player")||!tag.getUUID("Player").equals(user)||!tag.getString("World").equals(level.dimension().location().toString()))return null;
        return new Selection(BlockPos.of(tag.getLong("Pos")),Direction.from3DDataValue(tag.getInt("Face")),tag.contains("Socket") ? tag.getInt("Socket") : tag.getInt("Face")*4,tag.getInt("Pattern"));
    }
    private static void clear(ItemStack stack){CustomData.update(DataComponents.CUSTOM_DATA,stack,t->t.remove("Graft"));}
    private static boolean allowed(ServerPlayer player,BlockPos pos,Direction face,ItemStack tool){
        var world=player.serverLevel();
        return player.mayBuild()&&world.getWorldBorder().isWithinBounds(pos)&&world.mayInteract(player,pos)
                &&player.mayUseItemAt(pos,face,tool)&&CityProtectionManager.canModify(world,player,pos)&&SimulatedCompat.canModifySubLevelBlock(player,world,pos);
    }
    private static InteractionResult message(ServerPlayer p,String key){
        p.displayClientMessage(Component.translatable("message.createcityexpansioncore.graft."+key),true);
        return InteractionResult.CONSUME;
    }
    @Override public void appendHoverText(ItemStack stack,TooltipContext context,java.util.List<Component> text,TooltipFlag flag){
        text.add(Component.translatable(compositionMode(stack) ? "message.createcityexpansioncore.graft.composition" : "message.createcityexpansioncore.graft.vines"));
        text.add(Component.translatable("message.createcityexpansioncore.graft.length",lengthText(steps(stack))));
        text.add(Component.translatable("message.createcityexpansioncore.graft.help"));
    }
    private static boolean compositionMode(ItemStack tool) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean("CompositionMode");
    }

    @Override public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, net.minecraft.world.entity.player.Player player,
                                                                              net.minecraft.world.InteractionHand hand) {
        var tool = player.getItemInHand(hand);
        var selection = selected(tool,level,player.getUUID());
        if (compositionMode(tool) && !player.isShiftKeyDown()) return net.minecraft.world.InteractionResultHolder.pass(tool);
        if (player instanceof ServerPlayer serverPlayer) {
            if (!player.isShiftKeyDown() && selection != null) {
                finishAir(serverPlayer,tool,selection);
                return net.minecraft.world.InteractionResultHolder.consume(tool);
            }
            if (!player.isShiftKeyDown() || selection != null) {
                int next = steps(tool) % 3 + 1;
                CustomData.update(DataComponents.CUSTOM_DATA,tool,t -> t.putInt("VineSteps",next));
                serverPlayer.displayClientMessage(Component.translatable("message.createcityexpansioncore.graft.length",lengthText(next)),true);
                return net.minecraft.world.InteractionResultHolder.consume(tool);
            }
            boolean enable = !compositionMode(tool);
            CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> {
                tag.remove("Graft");
                tag.putBoolean("CompositionMode", enable);
            });
            message(serverPlayer, enable ? "composition" : "vines");
        }
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(tool, level.isClientSide);
    }

    static int steps(ItemStack stack) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return tag.contains("VineSteps") ? Math.clamp(tag.getInt("VineSteps"),1,3) : 2;
    }
    private static String lengthText(int steps) { return switch (steps) {case 1 -> "½"; case 3 -> "1½"; default -> "1";}; }

    private static InteractionResult finishAir(ServerPlayer p, ItemStack tool, Selection selection) {
        var level = p.serverLevel();
        if (!level.hasChunkAt(selection.pos()) || !level.getBlockState(selection.pos()).is(Sawmill.TRESTLE.get())) {
            clear(tool);
            return message(p,"cancel");
        }
        if (!p.canInteractWithBlock(selection.pos(),1) || !allowed(p,selection.pos(),selection.face(),tool)) return message(p,"denied");
        var link = VineLink.airborne(level,selection.pos(),selection.socket(),p.getEyePosition(),p.getLookAngle(),steps(tool));
        if (link == null) return message(p,"blocked");
        var tip = Vec3.atLowerCornerOf(selection.pos()).add(link.start()).add(link.direction().scale(.5*link.steps()));
        if (!allowed(p,BlockPos.containing(tip),selection.face(),tool)) return message(p,"denied");
        if (!VineGarden.get(level).attach(level,selection.pos(),link.withPattern(selection.pattern()))) return message(p,"used");
        clear(tool);
        return message(p,"added");
    }
    private static InteractionResult cyclePlanting(ServerPlayer player, BlockPos pos, Direction face, ItemStack tool) {
        var level = player.serverLevel();
        var casing = Sawmill.TRESTLE.get();
        if (!level.getBlockState(pos).is(casing)) return message(player, "select_casing");
        var base = pos;
        while (level.getBlockState(base.below()).is(casing)) base = base.below();
        var nodes = new java.util.ArrayList<VineNode>();
        for (var part = base; level.getBlockState(part).is(casing); part = part.above()) {
            if (!allowed(player, part, face, tool) || !(level.getBlockEntity(part) instanceof VineNode node))
                return message(player, "denied");
            nodes.add(node);
        }
        int next = (level.getBlockState(base).getValue(BiotechBlock.PLANTING) + 1) % 3;
        for (var node : nodes) {
            node.setPlanting(next);
            level.setBlock(node.getBlockPos(), node.getBlockState().setValue(BiotechBlock.PLANTING, next),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
        }
        player.displayClientMessage(Component.translatable("message.createcityexpansioncore.graft.planting", next+1), true);
        return InteractionResult.CONSUME;
    }
    public InteractionResult onItemUseFirst(ItemStack stack,UseOnContext ctx){return useOn(ctx);}
    public InteractionResult useOn(UseOnContext ctx){
        if(ctx.getLevel().isClientSide)return InteractionResult.SUCCESS;
        if(!(ctx.getPlayer() instanceof ServerPlayer p))return InteractionResult.PASS;
        var level=p.serverLevel();var pos=ctx.getClickedPos();var face=ctx.getClickedFace();var tool=ctx.getItemInHand();
        var pending = selected(tool,level,p.getUUID());
        if (!p.isShiftKeyDown() && pending != null && pending.pos().distSqr(pos)>9)
            return finishAir(p,tool,pending);
        if(!allowed(p,pos,face,tool))return message(p,"denied");
        var garden=VineGarden.get(level);
        var local = ctx.getClickLocation().subtract(Vec3.atLowerCornerOf(pos));
        var fitting = garden.links(pos).stream().filter(v -> VineLink.fitting(v.socket()).inflate(.004).contains(local)).findFirst();
        if (compositionMode(tool)) {
            if (fitting.isEmpty()) return cyclePlanting(p,pos,face,tool);
            var vine = fitting.get();
            if (!allowed(p,pos.offset(vine.offset()),vine.face(),tool)) return message(p,"denied");
            garden.cyclePattern(level,pos,vine);
            return message(p,"pattern_changed");
        }
        if(p.isShiftKeyDown()){
            var contact=ctx.getClickLocation().subtract(Vec3.atLowerCornerOf(pos));
            for(var vine:java.util.List.copyOf(garden.links(pos))){
                if(!VineLink.fitting(vine.socket()).inflate(.004).contains(contact))continue;
                if(!allowed(p,pos.offset(vine.offset()),vine.face(),tool))return message(p,"denied");
                garden.remove(level,pos,vine.socket());return message(p,"removed_one");
            }
            var sources=garden.sources(pos);
            if(sources.isEmpty())return message(p,"empty");
            for(var source:sources)if(!allowed(p,source,face,tool))return message(p,"denied");
            garden.clearTarget(level,pos);return message(p,"removed_all");
        }
        var source=selected(tool,level,p.getUUID());
        if(source!=null && (!level.hasChunkAt(source.pos())||!level.getBlockState(source.pos()).is(Sawmill.TRESTLE.get()))){clear(tool);source=null;}
        if(source==null){
            if(!level.getBlockState(pos).is(Sawmill.TRESTLE.get()))return message(p,"first");
            var tag=new CompoundTag();tag.putUUID("Player",p.getUUID());tag.putString("World",level.dimension().location().toString());
            if (fitting.isPresent()) face = VineLink.side(fitting.get().socket());
            int first = face.get3DDataValue()*4;
            int socket = -1;
            for (int i=first;i<first+4;i++) {
                final int candidate = i;
                if (garden.links(pos).stream().anyMatch(v -> v.socket()==candidate)) continue;
                if (socket<0 || VineLink.port(i).distanceToSqr(local)<VineLink.port(socket).distanceToSqr(local)) socket=i;
            }
            if (socket<0) return message(p,"full_face");
            tag.putInt("Socket",socket);
            tag.putInt("Pattern",level.random.nextInt(VineLink.PATTERNS));
            tag.putLong("Pos",pos.asLong());tag.putInt("Face",face.get3DDataValue());
            CustomData.update(DataComponents.CUSTOM_DATA,tool,t->t.put("Graft",tag));return message(p,"target");
        }
        if(source.pos().equals(pos)){clear(tool);return message(p,"cancel");}
        if(!allowed(p,source.pos(),source.face(),tool))return message(p,"denied");
        var link=VineLink.propose(level,source.pos(),source.socket(),new BlockHitResult(ctx.getClickLocation(),face,pos,false),steps(tool),garden.links(source.pos()));
        if(link==null)return message(p,"blocked");
        if(!garden.attach(level,source.pos(),link.withPattern(source.pattern())))return message(p,"used");
        clear(tool);return message(p,"added");
    }
}
