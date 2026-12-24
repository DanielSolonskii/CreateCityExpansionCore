package com.example.examplemod.client.screen;

import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;

/** Shared rectangles for drawing and hit testing, measured in GUI pixels. */
record StateLandLayout(int split, Rect map, Rect list, Rect apply, int actionsTop, boolean compact) {
    static StateLandLayout at(int width,int height,boolean editor) {
        int split=width-Math.clamp(width/3,Math.min(171,width/2),249);
        int x=split+7,w=width-x-10;
        int y=height-(editor?112:66);
        boolean compact=height<210;
        int listY=compact ? 43 : height<250 ? 71 : 84;
        return new StateLandLayout(split,new Rect(4,26,split-9,height-51),
                new Rect(x,listY,w,Math.max(0,y-4-listY)),
                new Rect(x,height-34,editor?w-25:w,23),y,compact);
    }

    record Entries(Rect estates, Rect borders, int reserved) {}
    record Front(Rect aim, Rect center, Rect hint, Rect publicControl, int targetLine, boolean details) {}
    static Front front(int width,int height) {
        var side=at(width,height,false).list();
        int x=side.x(), w=side.width(), bottom=height-34;
        boolean details=height>=227;
        int target=details ? 116 : 92;
        var hint=new Rect(x,target+15,w,bottom-target-19);
        return new Front(new Rect(x,bottom,w-27,23),new Rect(x+w-23,bottom,23,23),hint,
                new Rect(x,6,w-46,20),target,details);
    }

    static Entries entries(Rect base) {
        // Compact shortcuts leave the inspector enough room for the first actions.
        boolean stack=base.height()>=246;
        int right=stack ? base.width() : base.width()/2;
        return new Entries(new Rect(base.x(),base.y(),stack ? base.width() : base.width()-right-3,22),
                new Rect(base.right()-right,base.y()+(stack?25:0),right,22),stack ? 51 : 26);
    }
}
