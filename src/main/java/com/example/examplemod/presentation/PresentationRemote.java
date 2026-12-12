package com.example.examplemod.presentation;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

final class PresentationRemote extends Item {
    private static final String LINK = "CityDisplay";
    private static final int RANGE = 64;

    PresentationRemote() {
        super(new Properties().stacksTo(1));
    }

    private static CompoundTag link(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(LINK);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        CompoundTag target = link(stack);
        if (target.hasUUID("Id")) {
            BlockPos pos = BlockPos.of(target.getLong("Pos"));
            lines.add(Component.translatable("presentation.linked", pos.getX(), pos.getY(), pos.getZ())
                    .withStyle(ChatFormatting.AQUA));
        }
        lines.add(Component.translatable("presentation.bind").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("presentation.controls", RANGE).withStyle(ChatFormatting.GOLD));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        var display = DisplayPanelBlock.find(level, context.getClickedPos());
        if (display == null) return InteractionResult.PASS;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        ItemStack stack = context.getItemInHand();
        if (display.isPoster()) {
            player.displayClientMessage(Component.translatable("presentation.bind"), true);
        } else if (!display.canControl(player)) {
            player.displayClientMessage(Component.translatable("presentation.denied"), true);
        } else if (linkedTo(link(stack), display)) {
            display.advance(player);
        } else {
            var target = new CompoundTag();
            BlockPos pos = display.getBlockPos();
            target.putLong("Pos", pos.asLong());
            target.putString("Dimension", level.dimension().location().toString());
            target.putUUID("Id", display.identity());
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(LINK, target));
            player.displayClientMessage(Component.translatable("presentation.linked", pos.getX(), pos.getY(), pos.getZ()), true);
        }
        return InteractionResult.CONSUME;
    }

    private static boolean linkedTo(CompoundTag target, PresentationDisplay display) {
        return target.hasUUID("Id") && target.getUUID("Id").equals(display.identity())
                && target.getLong("Pos") == display.getBlockPos().asLong()
                && target.getString("Dimension").equals(display.getLevel().dimension().location().toString());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer) {
            CompoundTag target = link(stack);
            BlockPos pos = BlockPos.of(target.getLong("Pos"));
            if (!target.hasUUID("Id")) {
                player.displayClientMessage(Component.translatable("presentation.bind"), true);
            } else if (!target.getString("Dimension").equals(level.dimension().location().toString())
                    || !pos.closerToCenterThan(player.position(), RANGE) || !level.hasChunkAt(pos)) {
                player.displayClientMessage(Component.translatable("presentation.range", RANGE), true);
            } else if (level.getBlockEntity(pos) instanceof PresentationDisplay display && linkedTo(target, display)) {
                display.advance(serverPlayer);
            } else {
                player.displayClientMessage(Component.translatable("presentation.rebind"), true);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
