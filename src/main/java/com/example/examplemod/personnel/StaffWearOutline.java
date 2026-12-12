package com.example.examplemod.personnel;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Vector3f;
import java.util.*;

/** Visible accessory at each GUI pixel. The host writes depth too, including its cutout textures. */
final class StaffWearOutline {
    static final int HOVER=0xff68e6eb, SELECTED=0xffffba59;
    private final boolean silhouetteOnly;
    StaffWearOutline(){this(false);}
    StaffWearOutline(boolean silhouetteOnly){this.silhouetteOnly=silhouetteOnly;}
    private int left,top,width,height;
    private float[] depths=new float[0];
    private StaffScene.Worn[] owners=new StaffScene.Worn[0];
    private int minX,minY,maxX,maxY;
    private int cursorX,cursorY;
    private boolean probe;
    private String throughKey;
    private final BitSet silhouette=new BitSet();
    private record Layer(StaffScene.Worn owner,float depth){}
    private final Map<String,Layer> layers=new HashMap<>();

    void begin(int left,int top,int right,int bottom,int mx,int my,boolean probe,String throughKey){
        cursorX=mx;cursorY=my;this.probe=probe;this.throughKey=throughKey;
        layers.clear();silhouette.clear();
        this.left=left;this.top=top;width=Math.max(0,right-left);height=Math.max(0,bottom-top);
        int size=width*height;
        if(depths.length!=size){depths=new float[size];owners=new StaffScene.Worn[size];}
        Arrays.fill(depths,Float.NEGATIVE_INFINITY);Arrays.fill(owners,null);
        minX=width;minY=height;maxX=-1;maxY=-1;
    }
    void triangle(Vector3f a,Vector3f b,Vector3f c,float det,StaffModel.Face face,StaffScene.Worn owner,
                  NativeImage image,float[] resolution,long offset,int minAlpha){
        int x0=Math.max(left,(int)Math.ceil(Math.min(a.x,Math.min(b.x,c.x))));
        int x1=Math.min(left+width-1,(int)Math.floor(Math.max(a.x,Math.max(b.x,c.x))));
        int y0=Math.max(top,(int)Math.ceil(Math.min(a.y,Math.min(b.y,c.y))));
        int y1=Math.min(top+height-1,(int)Math.floor(Math.max(a.y,Math.max(b.y,c.y))));
        if(x1<x0 || y1<y0)return;
        if(owner!=null || silhouetteOnly){
            minX=Math.min(minX,x0-left);maxX=Math.max(maxX,x1-left);
            minY=Math.min(minY,y0-top);maxY=Math.max(maxY,y1-top);
            if(owner!=null && probe && cursorX>=x0 && cursorX<=x1 && cursorY>=y0 && cursorY<=y1){
                float u=((b.y-c.y)*(cursorX-c.x)+(c.x-b.x)*(cursorY-c.y))/det;
                float v=((c.y-a.y)*(cursorX-c.x)+(a.x-c.x)*(cursorY-c.y))/det;
                if(u>=0 && v>=0 && u+v<=1 && StaffScene.Picker.visibleTexel(face,image,resolution,offset,minAlpha,u,v)){
                    float z=a.z*u+b.z*v+c.z*(1-u-v);
                    var old=layers.get(owner.fitKey());
                    if(Float.isFinite(z) && (old==null || z>old.depth()))layers.put(owner.fitKey(),new Layer(owner,z));
                }
            }
        }
        boolean trace=silhouetteOnly || owner!=null && owner.fitKey().equals(throughKey);
        for(int y=y0;y<=y1;y++){
            int index=(y-top)*width+x0-left;
            for(int x=x0;x<=x1;x++,index++){
                float u=((b.y-c.y)*(x-c.x)+(c.x-b.x)*(y-c.y))/det;
                float v=((c.y-a.y)*(x-c.x)+(a.x-c.x)*(y-c.y))/det;
                if(u<0 || v<0 || u+v>1)continue;
                float z=a.z*u+b.z*v+c.z*(1-u-v);
                if((trace || z>=depths[index]) && StaffScene.Picker.visibleTexel(face,image,resolution,offset,minAlpha,u,v)){
                    if(trace)silhouette.set(index);
                    if(!silhouetteOnly && z>=depths[index]){depths[index]=z;owners[index]=owner;}
                }
            }
        }
    }
    StaffScene.Worn at(int x,int y){
        if(x<left || y<top || x>=left+width || y>=top+height)return null;
        return owners[(y-top)*width+x-left];
    }
    StaffScene.Worn layer(String key){
        var layer=layers.get(key);return layer==null?null:layer.owner();
    }
    boolean hasOverlap(){return layers.size()>1 || !layers.isEmpty() && at(cursorX,cursorY)==null;}
    List<StaffScene.Worn> candidates(){return ordered().stream().map(Layer::owner).toList();}
    private List<Layer> ordered(){
        return layers.values().stream().sorted(Comparator.comparingDouble(Layer::depth).reversed()
                .thenComparing(l->l.owner().fitKey())).toList();
    }
    StaffScene.Worn step(String current,int direction){
        if(layers.isEmpty())return null;
        var sorted=ordered();
        for(int i=0;i<sorted.size();i++)if(sorted.get(i).owner().fitKey().equals(current))
            return sorted.get(Math.floorMod(i+direction,sorted.size())).owner();
        return sorted.get(direction>0?0:sorted.size()-1).owner();
    }
    String position(String key){
        var sorted=ordered();
        for(int i=0;i<sorted.size();i++)if(sorted.get(i).owner().fitKey().equals(key))return (i+1)+"/"+sorted.size();
        return "";
    }
    private boolean matches(int index,String key){return owners[index]!=null && owners[index].fitKey().equals(key);}
    private int edge(int x,int y,String selected,String hovered){
        int i=y*width+x;
        if(throughKey!=null && throughKey.equals(hovered) && silhouette.get(i)
                && (x==0 || x==width-1 || y==0 || y==height-1 || !silhouette.get(i-1) || !silhouette.get(i+1)
                || !silhouette.get(i-width) || !silhouette.get(i+width)))return throughKey.equals(selected)?SELECTED:HOVER;
        var owner=owners[i];
        if(owner==null)return 0;
        String key=owner.fitKey();
        int color=key.equals(selected)?SELECTED:key.equals(hovered)?HOVER:0;
        if(color==0)return 0;
        if(x==0 || x==width-1 || y==0 || y==height-1 || !matches(i-1,key) || !matches(i+1,key)
                || !matches(i-width,key) || !matches(i+width,key))return color;
        return 0;
    }
    void draw(GuiGraphics g,String selected,StaffScene.Worn hover){
        drawEdges(g,selected,hover==null?null:hover.fitKey());
    }
    void drawSilhouette(GuiGraphics g){drawEdges(g,null,throughKey);}
    private void drawEdges(GuiGraphics g,String selected,String hovered){
        if(selected==null && hovered==null)return;
        g.pose().pushPose();g.pose().translate(0,0,220);
        for(int y=minY;y<=maxY;y++){
            int start=minX,last=0;
            for(int x=minX;x<=maxX+1;x++){
                int color=x<=maxX?edge(x,y,selected,hovered):0;
                if(color==last)continue;
                if(last!=0)g.fill(left+start,top+y,left+x,top+y+1,last);
                last=color;start=x;
            }
        }
        g.pose().popPose();
    }
}
