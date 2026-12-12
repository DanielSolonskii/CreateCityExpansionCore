package com.example.examplemod.personnel;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public final class Terminal extends Item {
    Terminal(Properties properties) { super(properties); }
    static String profession(ItemStack stack) {
        String selected = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("profession");
        return StaffCatalog.profession(selected) ? selected : "Инженер";
    }
    static String model(ItemStack stack){
        return StaffCatalog.currentModel(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getString("model"));
    }
    static boolean select(ItemStack stack,String job,String model){
        if(!StaffCatalog.profession(job) || model.length()>160 || !model.isEmpty() && !StaffCatalog.allowed(job,model))return false;
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{
            tag.putString("profession",job);
            if(model.isEmpty())tag.remove("model");else tag.putString("model",model);
        });
        return true;
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if(player instanceof ServerPlayer sp && !sp.isCreative() && !sp.hasPermissions(2) && CityStaff.city(sp.serverLevel(),sp)==null){
            sp.displayClientMessage(Component.literal("Для работы с персоналом вступите в город"),true);
            return InteractionResultHolder.fail(player.getItemInHand(hand));
        }
        if (player instanceof ServerPlayer sp) StaffNetwork.open(sp, -1, hand);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || context.getClickedFace() != Direction.UP) return InteractionResult.PASS;
        String job = profession(context.getItemInHand());
        boolean merchant = Merchant.JOB.equals(job);
        var level = context.getLevel();
        var pos = context.getClickedPos().above();
        if (level instanceof ServerLevel serverLevel) {
            if (merchant && (!(player instanceof ServerPlayer) || !player.hasPermissions(2))) return InteractionResult.FAIL;
            if (level.getBlockState(context.getClickedPos()).getBlock() instanceof TradeCounter) return InteractionResult.PASS;
            var city=merchant ? null : CityStaff.city(serverLevel,player);
            if(!merchant && city==null && !player.isCreative()){
                player.displayClientMessage(Component.literal("Для размещения NPC вступите в город"),true);
                return InteractionResult.FAIL;
            }
            var npc = Personnel.NPC.get().create(level);
            if (npc == null) return InteractionResult.FAIL;
            double x=pos.getX()+0.5, z=pos.getZ()+0.5;
            float facing=(float)Math.toDegrees(Math.atan2(x-player.getX(),player.getZ()-z));
            npc.moveTo(x,pos.getY(),z,facing,0);
            if (!level.noCollision(npc) || !level.getEntitiesOfClass(StaffNpc.class, npc.getBoundingBox()).isEmpty()) return InteractionResult.FAIL;
            var settings = new CompoundTag();
            TradeCounterData counter = merchant ? Merchant.placement((ServerPlayer) player, context.getItemInHand(), pos, settings) : null;
            if (merchant && counter == null) return InteractionResult.FAIL;
            String selected=model(context.getItemInHand());
            if(!selected.isEmpty()){
                if(StaffCatalog.allowed(job,selected))settings.putString("model",selected);
                else {
                    player.displayClientMessage(Component.literal("Модель больше недоступна. Выберите другую модель в терминале"),true);
                    return InteractionResult.FAIL;
                }
            }
            settings.putString("profession",job);
            if(city!=null)settings.putUUID("city",city.getId());
            settings.putBoolean("tracking", true);
            npc.configure(settings);
            var roster=CityStaff.get(serverLevel);
            boolean usesQuota = city != null && !player.isCreative();
            if(usesQuota && !roster.reserve(city.getId(),job,npc.getUUID())){
                player.displayClientMessage(Component.literal("Лимит города для профессии «"+job+"» — "+CityStaff.limit(job)),true);
                return InteractionResult.FAIL;
            }
            boolean added=false;
            try {
                if(!merchant && !job.equals("Горожанин")){
                    String failure=StaffComputers.get(serverLevel).claim(serverLevel,pos,job,npc.getUUID());
                    if(failure!=null && !player.isCreative()){
                        player.displayClientMessage(Component.literal(failure),true);
                        return InteractionResult.FAIL;
                    }
                }
                npc.beginArrival();
                added=level.addFreshEntity(npc);
                if(!added)return InteractionResult.FAIL;
                if (player instanceof ServerPlayer sp) {
                    var effect = new CompoundTag();
                    effect.putBoolean("off", context.getHand() == InteractionHand.OFF_HAND);
                    StaffNetwork.send(sp, "placed", effect);
                }
                if (counter != null) counter.configure(npc.getUUID(), new CompoundTag());
            } finally {
                if(!added){
                    if(!merchant && !job.equals("Горожанин")) StaffComputers.get(serverLevel).release(serverLevel, npc.getUUID());
                    if(usesQuota)roster.release(city.getId(),job,npc.getUUID());
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
