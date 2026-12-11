package com.example.examplemod.livestock;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.*;
import com.example.examplemod.machine.*;
import com.example.examplemod.mine.MineGatewayBlockEntity;
import com.example.examplemod.multiblock.*;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import java.util.UUID;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*;

public final class FishFarm extends BlockEntity implements MachineDisplaySource, com.example.examplemod.multiblock.StructureInspection {
    enum Fish {
        COD(Items.COD,Items.COD_BUCKET,32), SALMON(Items.SALMON,Items.SALMON_BUCKET,24),
        TROPICAL(Items.TROPICAL_FISH,Items.TROPICAL_FISH_BUCKET,12), PUFFER(Items.PUFFERFISH,Items.PUFFERFISH_BUCKET,8), HEN(Items.EGG,Items.AIR,12),
        COW(Items.BEEF,Items.AIR,8), SHEEP(Items.MUTTON,Items.AIR,8), PIG(Items.PORKCHOP,Items.AIR,8);
        final Item product,bucket;
        final int rate;
        Fish(Item product,Item bucket,int rate){this.product=product;this.bucket=bucket;this.rate=rate;}
        ResourceLocation id(){return BuiltInRegistries.ITEM.getKey(product);}
    }
    final BreedingStock stock=new BreedingStock(2,10,36000);
    final boolean birds,barn;
    boolean land(){return birds || barn;}
    private final com.example.examplemod.multiblock.StructureWatch watch = new com.example.examplemod.multiblock.StructureWatch();
    private int milk;
    net.minecraft.world.item.DyeColor wool=DyeColor.WHITE;
    public String herdName(){
        if(!barn || fish()==null)return "";
        return "entity.minecraft."+fish().name().toLowerCase(java.util.Locale.ROOT);
    }
    private int batch;
    private final net.minecraft.nbt.ListTag hens=new net.minecraft.nbt.ListTag();
    private FishPlan plan(){return barn?FishPlan.barn():birds?FishPlan.poultry():FishPlan.current();}
    private void release(){
        if(!land() || !(level instanceof net.minecraft.server.level.ServerLevel server))return;
        while(!hens.isEmpty()){
            var hen=EntityType.create(hens.getCompound(0),server).orElse(null);
            if(hen==null)return;

            var p=worldPosition.relative(face()).above();
            hen.moveTo(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
            if(!server.addFreshEntity(hen))return;
            hens.remove(0);
            setChanged();
        }
    }
    static final int HALF_WIDTH=2, DEPTH=4;
    public boolean awaitingPair(){return land() && !stock.ready();}
    public int population(){return stock.size();}
    public int populationLimit(){return stock.capacity();}
    private int feedCount;
    public int feedCount(){return feedCount;}
    public String intakeHint(){return birds?"poultry":"barn";}
    private net.minecraft.world.phys.AABB intake(){
        var left=face().getCounterClockWise();
        var a=worldPosition.relative(face()).relative(left,HALF_WIDTH);
        var b=worldPosition.relative(face(),DEPTH).relative(left.getOpposite(),HALF_WIDTH);
        return new net.minecraft.world.phys.AABB(a.below(2)).minmax(new net.minecraft.world.phys.AABB(b.above()));
    }
    private void admitPair(ServerPlayer player,ItemStack held){
        if(stock.ready()){tell(player,"Пара уже заселена");return;}
        var box=intake();
        var nearby=level.getEntitiesOfClass(Animal.class,box,h->box.contains(h.position()) &&
                (birds?h.getType()==EntityType.CHICKEN:
                (h.getType()==EntityType.PIG && !held.is(Items.WHEAT)) ||
                ((h.getType()==EntityType.COW || h.getType()==EntityType.SHEEP) && !held.is(Items.CARROT)))
                && h.isAlive() && !h.isBaby() && !h.isPassenger() && !h.isVehicle()
                && (!h.isLeashed() || h.getLeashHolder()==player)
                && (!held.isEmpty() || h.getLeashHolder()==player)
                && CityProtectionManager.canModify(player.serverLevel(),player,h.blockPosition()));
        nearby.sort(java.util.Comparator.<Animal>comparingInt(h->h.getLeashHolder()==player?0:1)
                .thenComparingDouble(h->h.distanceToSqr(player)));
        int before=stock.size();
        for(var animal:nearby){
            if(stock.ready())break;
            if(stock.species()!=null && !speciesOf(animal).id().equals(stock.species()))continue;
            var data=new CompoundTag();
            if(!animal.save(data) || !stock.admit(speciesOf(animal).id()))continue;
            if(stock.size()==1 && animal instanceof Sheep sheep)wool=sheep.getColor();
            if(animal.isLeashed())animal.dropLeash(true,true);
            data.remove("leash");data.remove("Leash");
            hens.add(data);
            animal.discard();
        }
        if(stock.size()!=before)sync();
        String key=stock.ready()?"ready":stock.size()==1?"second":intakeHint();
        player.displayClientMessage(Component.translatable("gui.createcityexpansioncore.machine.intake."+key),true);
    }
    private static Fish speciesOf(Animal animal){
        if(animal.getType()==EntityType.COW)return Fish.COW;
        if(animal.getType()==EntityType.SHEEP)return Fish.SHEEP;
        if(animal.getType()==EntityType.PIG)return Fish.PIG;
        return Fish.HEN;
    }
    private Item barnOutput(Fish kind){
        if(batch==3 || batch==7)return Fishery.MANURE.get();
        if(kind==Fish.COW && (batch==1 || batch==5))return Items.LEATHER;
        if(kind==Fish.SHEEP && batch!=2 && batch!=6)
            return BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(wool.getName()+"_wool"));
        return kind.product;
    }
    private UUID city;
    private FishPlan layout, checkedPlan;
    private boolean assembled;
    private int ration,waterDebt,progress;
    private boolean rich;
    private MachineTelemetry meter=MachineTelemetry.EMPTY;
    private static final int CYCLE=1200*64*10*2;
    private final ItemStackHandler founders=new Inventory(2);
    private class Inventory extends ItemStackHandler {
        Inventory(int slots){super(slots);}
        protected void onContentsChanged(int slot){setChanged();}
    }
    final com.example.examplemod.mine.GatewayInventory feed=new com.example.examplemod.mine.GatewayInventory(this::setChanged){
        public boolean isItemValid(int slot,ItemStack item){return barn?item.is(Fishery.FODDER.get()) || item.is(Fishery.SILAGE.get()) || item.is(Items.WHEAT) || item.is(Items.CARROT) || item.is(Items.BUCKET):birds?item.is(Fishery.GRAIN.get()) || item.is(Fishery.MASH.get()) || item.is(Items.WHEAT_SEEDS):item.is(Fishery.FEED.get()) || item.is(Fishery.RICH.get());}
    };
    final ItemStackHandler buckets=new Inventory(2){
        public boolean isItemValid(int slot,ItemStack item){return slot==0 && item.is(Items.BUCKET);}
    };
    FishFarm(BlockPos p,BlockState s){super(Fishery.TYPE.get(),p,s);birds=s.is(Fishery.COOP.get());barn=s.is(Fishery.BARN.get());}
    Direction face(){return getBlockState().getValue(Fishery.Station.FACING);}
    BlockPos world(BlockPos p){return plan().plan.worldPosition(p,worldPosition,face());}
    Fish fish(){
        for(var f:Fish.values()) if(f.id().equals(stock.species()))return f;
        return null;
    }
    boolean authorize(ServerPlayer user){
        if(user.isSpectator() || !CityProtectionManager.canModify(user.serverLevel(),user,worldPosition))return false;
        var owner=CityManager.get(user.serverLevel().getServer().overworld()).getMemberCity(user.getUUID());
        if(owner==null)return false;
        if(city==null){city=owner.getId();setChanged();}
        return city.equals(owner.getId());
    }
    private boolean researched(){
        var data=city==null?null:CityManager.get(level.getServer().overworld()).getCity(city);
        return data!=null && data.getUnlockedBlueprintTier(barn?BlueprintCatalog.Structure.BARN:birds?BlueprintCatalog.Structure.POULTRY:BlueprintCatalog.Structure.FISHERY)>0;
    }
    private FishPlan assemblyPlan() {
        var selected = plan();
        var window = world(new BlockPos(6,1,2));
        if (birds && FishPlan.originalAvailable() && level.hasChunkAt(window)
                && level.getBlockState(window).is(Blocks.WHITE_TERRACOTTA)) selected = FishPlan.originalCoop();
        var lowerInput = world(FishPlan.INPUT.below());
        if (!level.hasChunkAt(lowerInput)) return null;
        return selected.withPortHeight(level.getBlockState(lowerInput).is(CreateCityExpansionCore.MINE_GATEWAY.get()));
    }

    @Override public void findErrors(java.util.List<BlockPos> errors) {
        var selected = assemblyPlan();
        if (selected != null) checkParts(selected, errors);
    }

    private boolean checkParts(FishPlan selected, java.util.List<BlockPos> errors) {
        for (var part : selected.plan.parts()) {
            var pos = world(part.position());
            if (!level.hasChunkAt(pos)) return false;
            var actual = level.getBlockState(pos);
            if (!BlueprintMaterials.matches(part.state(), actual)
                    || part.state().is(Blocks.WATER) && !actual.getFluidState().isSource()) {
                if (errors == null) return false;
                errors.add(pos);
            }
        }
        return errors == null || errors.isEmpty();
    }

    private boolean check(){
        checkedPlan = plan();
        var selected = assemblyPlan();
        if (selected == null) return false;
        layout = selected;
        if (!checkParts(layout, null)) return false;
        for(var p:layout.screens)if(level.getBlockEntity(world(p)) instanceof MachineDisplayBlockEntity screen)screen.bind(worldPosition);
        return true;
    }
    private void giveBack(ServerPlayer user){
        for(int i=0;i<2;i++)user.getInventory().placeItemBackInInventory(founders.extractItem(i,1,false));
        stock.clear();
        batch=milk=0;
        progress=ration=waterDebt=0;
        sync();
    }
    void dropContents(){
        release();
        for(var inventory:new ItemStackHandler[]{founders,feed,buckets})
            for(int i=0;i<inventory.getSlots();i++)Block.popResource(level,worldPosition,inventory.extractItem(i,64,false));
    }
    private static void tell(ServerPlayer user,String text){user.displayClientMessage(Component.literal(text),true);}
    void interact(ServerPlayer user,ItemStack held,boolean hatch){
        if(land() && held.is(Items.LEAD) && user.isShiftKeyDown()){

            release();
            if(hens.isEmpty()){giveBack(user);tell(user,barn?"Скотный двор освобождён":"Птицеферма освобождена");}
            return;
        }
        if(user.isShiftKeyDown() && held.isEmpty()){
            if(hatch && !birds){
                giveBack(user);
                tell(user,"Рыбная ферма освобождена");
            } else {
                stock.toggle();sync();
                tell(user,stock.paused()?"На паузе":"Пауза снята");
            }
            return;
        }
        if(held.isEmpty() && awaitingPair() && researched() && (assembled=check())){
            admitPair(user,held);
            return;
        }
        if(held.isEmpty()){
            if(hatch && !buckets.getStackInSlot(1).isEmpty())user.getInventory().placeItemBackInInventory(buckets.extractItem(1,1,false));
            else tell(user,(barn && fish()==Fish.COW?"Молоко: "+milk+"/16 · ":"")+meter.message()+" · "+stock.size()+"/10 · "+(hatch?"Shift + ПКМ: выселить":"Shift + ПКМ: пауза"));
            return;
        }
        if(!researched() || !(assembled=check())){tell(user,"Проверьте исследование и сборку");return;}
        if(barn && held.is(Items.BUCKET)){
            if(milk<1){tell(user,"Нет молока");return;}
            milk--;
            held.shrink(1);
            user.getInventory().placeItemBackInInventory(new ItemStack(Items.MILK_BUCKET));
            setChanged();
            return;
        }
        if(land()){
            admitPair(user,held);
            return;
        }
        if(hatch && held.is(Items.BUCKET)){
            var result=catchFish();
            if(result.isEmpty())tell(user,"Нужны рыба в выходном шлюзе и ведро воды в баке");
            else {held.shrink(1);user.getInventory().placeItemBackInInventory(result);}
            return;
        }
        for(var f:Fish.values())if(held.is(f.bucket)){
            if(!stock.admit(f.id())){tell(user,"Для смены вида сначала выселите рыб");return;}
            founders.setStackInSlot(stock.size()-1,held.split(1));
            sync();
            tell(user,stock.ready()?"Пара заселена":"Нужно ещё одно ведро с такой же рыбой");
            return;
        }
        tell(user,"Заселите две рыбы одного вида в вёдрах");
    }
    private IFluidHandler tank(){
        var p=world(layout.tank);
        return level.hasChunkAt(p)?level.getCapability(Capabilities.FluidHandler.BLOCK,p,Direction.DOWN):null;
    }
    private MineGatewayBlockEntity output(){
        var p=gatewayPosition(false);
        return level.hasChunkAt(p) && level.getBlockEntity(p) instanceof MineGatewayBlockEntity gate?gate:null;
    }
    private ItemStack catchFish(){
        var f=fish();var out=output();var water=tank();
        if(!stock.ready() || f==null || out==null || water==null)return ItemStack.EMPTY;
        var items=out.output().handler();
        for(int i=0;i<items.getSlots();i++)if(items.getStackInSlot(i).is(f.product)){
            var dose=new FluidStack(Fluids.WATER,1000);
            if(water.drain(dose,SIMULATE).getAmount()!=1000)return ItemStack.EMPTY;
            water.drain(dose,EXECUTE);
            items.extractItem(i,1,false);
            return new ItemStack(f.bucket);
        }
        return ItemStack.EMPTY;
    }
    void aerate(){
        if(land() || !meter.state().equals("RUNNING") || level.getGameTime()%3!=0)return;
        for(var nozzle:FishPlan.current().nozzles){
            var p=world(nozzle);
            double x=p.getX()+.5+level.random.nextGaussian()*.08;
            double z=p.getZ()+.5+level.random.nextGaussian()*.08;
            level.addParticle(net.minecraft.core.particles.ParticleTypes.BUBBLE,x,p.getY()-.45,z,0,.08,0);
            level.addParticle(net.minecraft.core.particles.ParticleTypes.SPLASH,x,p.getY(),z,0,.05,0);
        }
    }

    void work(){
        long t=level.getGameTime()+worldPosition.asLong();
        if(t%5!=0)return;
        if(checkedPlan!=plan() || (assembled ? !watch.fresh(level,layout.plan,worldPosition,face()) : t%20==0)){
            assembled=check();
            if(assembled)watch.remember(level,layout.plan,worldPosition,face());
        }
        if(!assembled){show("UNFORMED","Проверьте сборку",0);return;}
        if(!researched()){show("RESEARCH_REQUIRED","Нужно исследование",0);return;}
        var f=fish();
        if(!stock.ready() || f==null){
            boolean single=stock.size()==1;
            String message=single?(land()?"Нужно второе животное того же вида":"Нужно ещё одно ведро той же рыбы")
                    :barn?"Приведите пару":birds?"Приведите двух куриц":"Заселите пару рыб";
            show(single?"WAITING_PAIR":"EMPTY",message,0);
            return;
        }
        if(stock.paused()){show("PAUSED","Пауза",0);return;}
        var drive=world(layout.drive);
        int rpm=level.hasChunkAt(drive) && level.getBlockEntity(drive) instanceof KineticBlockEntity shaft?
                Math.min(128,(int)Math.abs(shaft.getSpeed())):0;
        if(rpm<16){show("NO_POWER","Нужно от 16 RPM",0);return;}
        if(!buckets.getStackInSlot(0).isEmpty() && buckets.getStackInSlot(1).isEmpty()){
            var result=catchFish();
            if(!result.isEmpty()){buckets.extractItem(0,1,false);buckets.setStackInSlot(1,result);}
        }
        var out=output();
        if(barn && milk>0 && out!=null && out.output().canInsert(new ItemStack(Items.MILK_BUCKET))){
            for(int i=0;i<feed.getSlots();i++)if(feed.getStackInSlot(i).is(Items.BUCKET)){
                feed.extractItem(i,1,false);
                out.output().insertExact(new ItemStack(Items.MILK_BUCKET));
                milk--;
                setChanged();
                break;
            }
        }
        var product=new ItemStack(barn?barnOutput(f):birds?switch(batch){
            case 3,9 -> Items.FEATHER;
            case 5 -> Fishery.MANURE.get();
            case 11 -> Items.CHICKEN;
            default -> Items.EGG;
        }:f.product);
        if(out==null || !out.output().canInsert(product)){show("OUTPUT_BLOCKED","Шлюз заполнен",0);return;}
        var water=tank();
        int debt=waterDebt+rpm*5*2000;
        int amount=debt/(64*1200);
        var dose=new FluidStack(Fluids.WATER,amount);
        if(water==null || water.drain(dose,SIMULATE).getAmount()!=amount){show("NO_WATER","Нужна вода",0);return;}
        if(ration==0){
            for(int i=0;i<feed.getSlots();i++)if(!feed.getStackInSlot(i).isEmpty()){
                var candidate=feed.getStackInSlot(i);
                if(barn && !candidate.is(Fishery.FODDER.get()) && !candidate.is(Fishery.SILAGE.get())
                        && !candidate.is(f==Fish.PIG?Items.CARROT:Items.WHEAT))continue;
                var food=feed.extractItem(i,1,false);
                rich=food.is(barn?Fishery.SILAGE.get():birds?Fishery.MASH.get():Fishery.RICH.get());
                ration=food.is(Items.WHEAT_SEEDS) || food.is(Items.WHEAT) || food.is(Items.CARROT)?2:8;
                break;
            }
            if(ration==0){show("MISSING_MATERIALS","Нужен корм",0);return;}
        }
        int next=progress+rpm*5*f.rate*stock.size()*(rich?3:2);
        if(next>=CYCLE && !(assembled=check())){show("UNFORMED","Проверьте сборку",0);return;}
        water.drain(dose,EXECUTE);
        waterDebt=debt%(64*1200);
        progress=next;
        if(progress>=CYCLE){
            out.output().insertExact(product);
            com.example.examplemod.personnel.CityGrowth.produced((net.minecraft.server.level.ServerLevel)level,this,city,barn?"BARN":birds?"POULTRY":"FISHERY",1,f.product,f.rate);
            if(barn){
                if(f==Fish.COW && batch%2==0)milk=Math.min(16,milk+1);
                batch=(batch+1)%8;
            }else if(birds)batch=(batch+1)%12;
            progress-=CYCLE;
            ration--;
        }
        stock.advance(5);
        setChanged();
        show("RUNNING",rpm+" RPM · "+progress*100/CYCLE+"%",rpm);
    }
    private final com.example.examplemod.machine.ProgressSync updates = new com.example.examplemod.machine.ProgressSync();
    private void show(String state,String msg,int rpm){
        var f=fish();
        double rate=f==null?0:f.rate*rpm/64d*stock.size()/stock.capacity()*(rich?1.5:1);
        var gateway=output();
        int oldFeed=feedCount;
        feedCount=feed.count();
        var next=new MachineTelemetry(assembled,1,stock.species(),state,msg,
                rpm>0?MachineTelemetry.Status.READY:MachineTelemetry.Status.WARNING,MachineTelemetry.EMPTY.power(),
                new MachineTelemetry.Production((double)progress/CYCLE,rate>0?60/rate:0,rate,gateway==null?0:gateway.output().itemCount(),com.example.examplemod.mine.GatewayInventory.CAPACITY));
        boolean notify=updates.send(level.getGameTime(),meter,next,oldFeed!=feedCount);
        meter=next;
        if(notify)sync();
    }
    private void sync(){setChanged();level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    public boolean isPoultry(){return birds;}
    BlockPos gatewayPosition(boolean inputSide){
        var port=world(inputSide?FishPlan.INPUT:FishPlan.OUTPUT);
        if(level!=null && level.hasChunkAt(port) && level.getBlockState(port.below()).is(CreateCityExpansionCore.MINE_GATEWAY.get()))
            return port.below();
        return port;
    }
    public boolean inputScreen(BlockPos p){return p.equals(gatewayPosition(true).above());}
    public Role displayRole(){return Role.CONTROLLER;}
    public MachineTelemetry telemetry(){return meter;}
    public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    public CompoundTag getUpdateTag(HolderLookup.Provider r){
        var t=new CompoundTag();
        t.put("Stock",stock.save());t.put("Meter",meter.save());t.putInt("FeedCount",feedCount);
        if(barn)t.putInt("Wool",wool.getId());
        return t;
    }
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){
        super.saveAdditional(t,r);
        if(barn){t.putInt("Milk",milk);t.putInt("Wool",wool.getId());}
        if(land()){t.put(barn?"Herd":"Hens",hens.copy());t.putInt("Batch",batch);}
        if(city!=null)t.putUUID("City",city);
        t.put("Stock",stock.save());
        t.put("Founders",founders.serializeNBT(r));t.put("Feed",feed.serializeNBT(r));t.put("Buckets",buckets.serializeNBT(r));
        t.putInt("Progress",progress);t.putInt("Debt",waterDebt);t.putInt("Ration",ration);t.putBoolean("Rich",rich);
    }
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
        super.loadAdditional(t,r);
        stock.load(t.getCompound("Stock"));
        if(barn)wool=DyeColor.byId(t.getInt("Wool"));
        if(t.contains("Meter")){feedCount=t.getInt("FeedCount");meter=MachineTelemetry.read(t.getCompound("Meter"));return;}
        if(barn)milk=t.getInt("Milk");
        if(land()){hens.clear();hens.addAll(t.getList(barn?"Herd":"Hens",10));batch=t.getInt("Batch");}
        if(t.hasUUID("City"))city=t.getUUID("City");
        founders.deserializeNBT(r,t.getCompound("Founders"));feed.deserializeNBT(r,t.getCompound("Feed"));buckets.deserializeNBT(r,t.getCompound("Buckets"));
        progress=t.getInt("Progress");waterDebt=t.getInt("Debt");ration=t.getInt("Ration");rich=t.getBoolean("Rich");
    }
}
