package com.example.examplemod.projectboard;

import java.util.*;
import com.example.examplemod.city.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

public final class BoardMenu extends AbstractContainerMenu {
    public static final int WIDTH=300, HEIGHT=218, INVENTORY_X=70, INVENTORY_Y=138;
    public final BlockPos pos;
    public CompoundTag state;
    private final BoardEntity board;
    private final Player viewer;
    private List<CityInviteDirectory.Candidate> directory;
    private List<CityInviteDirectory.Candidate> visible = List.of();
    private String query="";
    private boolean roster;
    private int page, seenRevision;

    public BoardMenu(int id, Inventory inv, RegistryFriendlyByteBuf buffer) {
        this(id,inv,buffer.readBlockPos(),null,buffer.readNbt());
    }
    BoardMenu(int id, Inventory inv, BoardEntity board) {
        this(id,inv,board.getBlockPos(),board,board.snapshot(inv.player.getUUID()));
    }
    private BoardMenu(int id, Inventory inv, BlockPos pos, BoardEntity board, CompoundTag state) {
        super(ProjectBoards.MENU.get(),id);
        this.pos=pos;
        this.board=board;
        this.state=state;
        viewer=inv.player;
        if (board!=null) seenRevision=board.revision;
        for(int row=0;row<3;row++) for(int col=0;col<9;col++)
            addSlot(new Slot(inv,9+row*9+col,INVENTORY_X+18*col,INVENTORY_Y+18*row));
        for(int col=0;col<9;col++) addSlot(new Slot(inv,col,INVENTORY_X+18*col,INVENTORY_Y+58));
    }
    @Override public boolean stillValid(Player player) {
        return (board==null || player.level().getBlockEntity(pos)==board) && player.canInteractWithBlock(pos,4);
    }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        Slot slot=slots.get(index);
        ItemStack stack=slot.getItem(), before=stack.copy();
        if (stack.isEmpty() || !(index<27 ? moveItemStackTo(stack,27,36,false) : moveItemStackTo(stack,0,27,false))) return ItemStack.EMPTY;
        slot.setChanged();
        return before;
    }
    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if(board!=null && seenRevision!=board.revision && stillValid(viewer)) refresh();
    }
    void handle(BoardNetwork.Request request, ServerPlayer player) {
        if(!stillValid(player)) return;
        boolean owner=player.getUUID().equals(board.owner);
        switch(request.action()) {
            case SAVE -> { if(owner && !request.text().isBlank()) board.saveText(request.text(),request.description()); }
            case START_STAGE, FINISH_STAGE -> {
                if(owner && request.page()==board.revision){
                    boolean changed=request.action()==BoardNetwork.Action.START_STAGE
                            ? board.orders.startStage(request.text(),request.description()) : board.orders.finishStage();
                    if(changed){board.revision++; board.setChanged();}
                }
            }
            case SEARCH, ROSTER -> {
                if(!owner) return;
                query=request.text();
                roster=request.action()==BoardNetwork.Action.ROSTER;
                page=Math.max(0,request.page());
                if(directory==null) directory=CityInviteDirectory.knownProfiles(player.getServer(),CityManager.get(player.serverLevel().getServer().overworld()),player);
            }
            case INVITE -> {
                if(!owner) return;
                visible.stream().filter(p->p.id().equals(request.target())).findFirst().ifPresent(p->board.invite(player,p.id(),p.name()));
            }
            case ACCEPT, DECLINE -> board.respond(player.getUUID(),request.action()==BoardNetwork.Action.ACCEPT);
        }
        refresh();
    }

    void trade(BoardTrade.Request request, ServerPlayer player) {
        if(!stillValid(player)) return;
        if(request.revision()==board.revision && board.orders.apply(request,board,player)){
            board.revision++;
            board.setChanged();
        }else{
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("board.ccec.trade_failed"),true);
        }
        refresh();
    }

    private void refresh() {
        seenRevision=board.revision;
        state=board.snapshot(viewer.getUUID());
        if (state.getBoolean("Owner") && directory!=null) {
            var matched=directory.stream().filter(p->!p.id().equals(board.owner))
                    .filter(p->!roster || board.members.containsKey(p.id()) || board.invitations.containsKey(p.id()))
                    .filter(p->CityInviteDirectory.matches(query,p.name())).sorted(Comparator.comparing(CityInviteDirectory.Candidate::name,String.CASE_INSENSITIVE_ORDER)).toList();
            int last=Math.max(0,(matched.size()-1)/3);
            page=Math.min(page,last);
            visible=matched.subList(page*3,Math.min(matched.size(),page*3+3));
            var rows=new ListTag();
            for(var p:visible) {
                var row=new CompoundTag();
                row.putUUID("Id",p.id());
                row.putString("Name",p.name());
                row.putString("Role",board.members.containsKey(p.id())?"member":board.invitations.containsKey(p.id())?"pending":"invite");
                rows.add(row);
            }
            state.put("Rows",rows);
            state.putInt("Page",page);
            state.putBoolean("More",page<last);
        }
        PacketDistributor.sendToPlayer((ServerPlayer)viewer,new BoardNetwork.State(containerId,state));
    }
}
