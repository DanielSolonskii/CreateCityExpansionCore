package com.example.examplemod.personnel;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

final class CabinetMenu extends ChestMenu {
    static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,Personnel.ID);
    static final Supplier<MenuType<ChestMenu>> TYPE=MENUS.register("sample_cabinet",()->
            new MenuType<>((id,inventory)->new CabinetMenu(id,inventory,new SimpleContainer(54)),FeatureFlags.DEFAULT_FLAGS));
    private final DataSlot mode;
    private final Player viewer;
    net.minecraft.nbt.CompoundTag research=new net.minecraft.nbt.CompoundTag();

    CabinetMenu(int id, Inventory inventory, Container storage) {
        super(TYPE.get(),id,inventory,storage,6);
        viewer=inventory.player;
        mode=addDataSlot(new DataSlot() {
            private int received;
            @Override public int get() {
                return storage instanceof CabinetPlate cabinet ? (cabinet.showsInstruments()?1:0) : received;
            }
            @Override public void set(int value) { received=value; }
        });
    }

    @Override public void broadcastChanges(){
        super.broadcastChanges();
        if (!(viewer instanceof net.minecraft.server.level.ServerPlayer sp) || !(getContainer() instanceof CabinetPlate cabinet)
                || sp.tickCount%5!=0)return;
        var data=CityResearch.panel(sp.serverLevel(),cabinet);
        var programs=CityGrowth.get(sp.serverLevel()).cabinet(sp.serverLevel(),cabinet,sp,0);
        if(!programs.isEmpty())data.put("programs",programs);
        if(!data.equals(research)){
            research=data;
            var packet=new net.minecraft.nbt.CompoundTag();
            packet.putInt("menu",containerId);packet.put("research",data);
            StaffNetwork.send(sp,"research_panel",packet);
        }
    }
    boolean showsInstruments() { return mode.get()==1; }

    @Override public boolean clickMenuButton(Player player,int id) {
        if(id>=2 && player==viewer && !player.isSpectator() && stillValid(player)
                && player instanceof net.minecraft.server.level.ServerPlayer sp && getContainer() instanceof CabinetPlate plate){
            CityGrowth.get(sp.serverLevel()).cabinet(sp.serverLevel(),plate,sp,id);return true;
        }
        if ((id!=0 && id!=1) || player.isSpectator() || !stillValid(player)
                || !(getContainer() instanceof CabinetPlate cabinet)) return false;
        cabinet.showInstruments(id==1);
        return true;
    }
}
