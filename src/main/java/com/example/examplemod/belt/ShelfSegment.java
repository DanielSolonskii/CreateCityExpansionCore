package com.example.examplemod.belt;

import com.simibubi.create.content.kinetics.belt.*;
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.IItemHandler;

/** One shelf per segment. The first drive direction defines the loaded run until disassembly. */
public final class ShelfSegment {
    // Create centers top-fed items 1/16 block before the receiving segment center.
    static final double LANDING_DISTANCE=1-1/16.0;
    public ItemStack cargo=ItemStack.EMPTY;
    public Direction intake, outlet;
    private float position;
    // Integer odometer reading at the start of the occupied carrier's local run.
    private long carrier;
    private boolean bound, waiting;
    // Every shelf on this loop uses the controller's odometer, including while cargo is stalled.
    private long driveTick;
    private double drivePhase;
    private float driveRate;

    private double travelAt(long tick, double fraction){
        return drivePhase+((tick-driveTick)+fraction)*driveRate;
    }

    private ShelfSegment drive(BeltBlockEntity belt){
        if(belt.isController())return this;
        return belt.getLevel().getBlockEntity(belt.getController()) instanceof BeltBlockEntity controller
                && vertical(controller) instanceof ShelfSegment motor ? motor : this;
    }

    double travel(BeltBlockEntity belt, double fraction){
        return drive(belt).travelAt(belt.getLevel().getGameTime(),fraction);
    }

    double cargoPitch(double travel, int pitches){
        return bound && !waiting ? travel-carrier : position*pitches;
    }

    private void board(BeltBlockEntity belt, boolean up){
        int count=pitches(belt);
        double travel=travel(belt,0);
        carrier=up?(long)Math.floor(travel):(long)Math.ceil(travel)-count;
        position=(float)((travel-carrier)/count);
        bound=true;
        waiting=false;
        received=belt.getLevel().getGameTime();
    }

    boolean isWaiting(){return waiting;}

    private static int pitches(BeltBlockEntity belt){
        return isEnd(belt,true)?2:1;
    }

    private long received=Long.MIN_VALUE;
    public static ShelfSegment vertical(BeltBlockEntity belt){
        return belt.getBlockState().getValue(BeltBlock.SLOPE)==BeltSlope.VERTICAL?((ShelfCarrier)belt).ccec$shelf():null;
    }
    public void save(CompoundTag tag,HolderLookup.Provider lookup){
        if(!cargo.isEmpty())tag.put("Cargo",cargo.save(lookup));
        if(intake!=null)tag.putString("Face",intake.getName());
        if(outlet!=null)tag.putString("Outlet",outlet.getName());
        tag.putFloat("Travel",position);
        if(bound)tag.putLong("Carrier",carrier);
        tag.putBoolean("Waiting",waiting);
        tag.putLong("DriveTick",driveTick);
        tag.putDouble("DrivePhase",drivePhase);
        tag.putFloat("DriveRate",driveRate);
    }
    public void load(CompoundTag tag,HolderLookup.Provider lookup){
        driveTick=tag.getLong("DriveTick");
        drivePhase=tag.getDouble("DrivePhase");
        driveRate=tag.getFloat("DriveRate");
        cargo=ItemStack.parseOptional(lookup,tag.getCompound("Cargo"));
        intake=Direction.byName(tag.getString("Face"));
        outlet=Direction.byName(tag.getString("Outlet"));
        carrier=tag.getLong("Carrier");
        bound=tag.contains("Carrier");
        waiting=tag.getBoolean("Waiting");
        position=Math.clamp(tag.getFloat("Travel"),0,1);
    }
    private static void sync(BeltBlockEntity belt){belt.setChanged();belt.sendData();}
    public boolean runningUp(BeltBlockEntity belt){return belt.getSpeed()!=0 && intake==belt.getMovementFacing().getOpposite();}
    public boolean accepts(BeltBlockEntity belt,Direction travel){
        return runningUp(belt) && (travel==Direction.DOWN || travel==Direction.UP || travel==intake.getOpposite());
    }
    public ItemStack insert(BeltBlockEntity belt,ItemStack stack,boolean simulate){
        if(!cargo.isEmpty() || !runningUp(belt) || stack.isEmpty())return stack;
        int n=Math.min(stack.getCount(),stack.getMaxStackSize());
        if(!simulate){
            cargo=stack.copyWithCount(n);
            board(belt,true);
            sync(belt);
        }
        return stack.copyWithCount(stack.getCount()-n);
    }
    public IItemHandler handler(BeltBlockEntity belt,Direction face){
        return new IItemHandler(){
            public int getSlots(){return 1;}
            public ItemStack getStackInSlot(int slot){return slot==0?cargo.copy():ItemStack.EMPTY;}
            public int getSlotLimit(int slot){return 64;}
            public boolean isItemValid(int slot,ItemStack stack){return slot==0 && (face==null || face.getAxis().isVertical() || face==intake);}
            public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){return isItemValid(slot,stack)?insert(belt,stack,simulate):stack;}
            public ItemStack extractItem(int slot,int amount,boolean simulate){return ItemStack.EMPTY;}
        };
    }
    public static boolean isEnd(BeltBlockEntity belt,boolean upper){
        var state=belt.getBlockState();
        boolean forward=upper==(state.getValue(BeltBlock.HORIZONTAL_FACING).getAxisDirection()==Direction.AxisDirection.POSITIVE);
        return BeltBlock.nextSegmentPosition(state,belt.getBlockPos(),forward)==null;
    }
    Direction output(BeltBlockEntity belt){
        if(outlet!=null)return outlet;
        var preferred=intake.getOpposite();
        var level=belt.getLevel();
        for(int i=0;i<4;i++){
            var dest=belt.getBlockPos().relative(preferred);
            if(level.hasChunkAt(dest) && level.getBlockEntity(dest) instanceof BeltBlockEntity other
                    && BeltBlock.canTransportObjects(other.getBlockState()) && other.getMovementFacing()==preferred)return preferred;
            preferred=preferred.getClockWise();
        }
        return intake.getOpposite();
    }
    private static void switchEmptyRun(BeltBlockEntity controller){
        var level=controller.getLevel();
        var segments=new java.util.ArrayList<BeltBlockEntity>();
        var p=controller.getBlockPos();
        while(p!=null && segments.size()<controller.beltLength){
            if(!(level.getBlockEntity(p) instanceof BeltBlockEntity part))return;
            var shelf=vertical(part);
            if(shelf==null || !shelf.cargo.isEmpty())return;
            segments.add(part);
            p=BeltBlock.nextSegmentPosition(part.getBlockState(),p,true);
        }
        if(p!=null || segments.size()!=controller.beltLength)return;
        var face=controller.getMovementFacing().getOpposite();
        for(var part:segments){
            vertical(part).intake=face;
            sync(part);
        }
    }
    public void tick(BeltBlockEntity belt){
        var level=belt.getLevel();
        if(level.isClientSide){ShelfClient.track(belt);return;}
        if(belt.beltLength<2)return;
        float speed=Math.min(1,Math.abs(belt.getBeltMovementSpeed()));
        if(intake==null){
            if(belt.getSpeed()==0)return;
            intake=belt.getMovementFacing().getOpposite();
            sync(belt);
        }
        if(belt.isController() && speed!=0 && !runningUp(belt) && level.getGameTime()%8==0)
            switchEmptyRun(belt);
        boolean up=runningUp(belt);
        if(belt.isController()){
            float rate=up?speed:-speed;
            if(rate!=driveRate){
                long now=level.getGameTime();
                drivePhase=travelAt(now,0);
                driveTick=now;
                driveRate=rate;
                sync(belt);
            }
        }
        if(speed==0 || cargo.isEmpty())return;
        if(!bound){
            carrier=Math.round(travel(belt,0)-position*pitches(belt));
            bound=true;
            sync(belt);
        }
        if(waiting && (up?position==0:position==1)){
            if(!crossedSeam(belt,up))return;
            board(belt,up);
            sync(belt);
        }
        int count=pitches(belt);
        if(received==level.getGameTime())return;
        position=(float)Math.clamp(cargoPitch(travel(belt,0),count)/count,0,1);
        belt.setChanged();
        if(up?position<1:position>0)return;
        if(!handoff(belt,up) && !waiting){
            waiting=true;
            sync(belt);
        }
    }

    private boolean crossedSeam(BeltBlockEntity belt,boolean up){
        double now=travel(belt,0), before=travel(belt,-1);
        return up?Math.floor(now)>Math.floor(before):Math.ceil(now)<Math.ceil(before);
    }

    private boolean handoff(BeltBlockEntity belt,boolean up){
        var level=belt.getLevel();
        var pos=belt.getBlockPos();
        var next=up?pos.above():pos.below();
        if(!level.hasChunkAt(next))return false;
        boolean end=isEnd(belt,up);
        if(!end){
            if(level.getBlockEntity(next) instanceof BeltBlockEntity other && vertical(other) instanceof ShelfSegment target
                    && target.cargo.isEmpty() && (!waiting || crossedSeam(belt,up))){
                target.cargo=cargo;cargo=ItemStack.EMPTY;
                target.board(other,up);
                sync(other);sync(belt);return true;
            }
            return false;
        }
        if(up && level.getBlockState(next).getCollisionShape(level,next).toAabbs().stream()
                .anyMatch(shape->shape.intersects(new AABB(.25,0,.25,.75,1,.75))))return false;
        Direction dir=up?output(belt):intake;
        var dest=pos.relative(dir);
        if(!level.hasChunkAt(dest))return false;
        if(level.getBlockEntity(dest) instanceof BeltBlockEntity output && BeltBlock.canTransportObjects(output.getBlockState())){
            if(output.getSpeed()==0)return false;
            if(output.getMovementFacing()==dir){
                var input=output.getBehaviour(DirectBeltInputBehaviour.TYPE);
                if(input!=null && input.canInsertFromSide(dir)){
                    // Use the same centered entry pose on both sides of the handoff.
                    var carried=new com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack(cargo);
                    carried.angle=180;
                    carried.sideOffset=carried.prevSideOffset=0;
                    var rest=input.handleInsertion(carried,up?Direction.UP:dir,false);
                    if(rest.getCount()!=cargo.getCount()){cargo=rest;sync(belt);return rest.isEmpty();}
                }
                return false;
            }
            if(up)return false;
        }
        var entity=new ItemEntity(level,dest.getX()+.5,pos.getY()+(up?.85:.25),dest.getZ()+.5,cargo);
        entity.setDeltaMovement(dir.getStepX()*.13,.04,dir.getStepZ()*.13);
        if(level.addFreshEntity(entity)){cargo=ItemStack.EMPTY;sync(belt);return true;}
        return false;
    }
    public void spill(BeltBlockEntity belt){
        if(cargo.isEmpty() || belt.getLevel().isClientSide)return;
        Block.popResource(belt.getLevel(),belt.getBlockPos(),cargo);cargo=ItemStack.EMPTY;
    }
}
