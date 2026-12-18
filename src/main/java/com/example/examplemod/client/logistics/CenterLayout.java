package com.example.examplemod.client.logistics;

/** The same hit boxes drive layout, widget placement and scaled-window tests. */
public record CenterLayout(Rect previous, Rect next, Rect more, Rect actions) {
    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
        public boolean contains(double px, double py) { return px >= x && px < right() && py >= y && py < bottom(); }
        public boolean overlaps(Rect other) { return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y; }
    }
    public static CenterLayout of(int width,int height) {
        var grid=FreightDesk.grid(width,height,false);
        int x=grid.left(), w=grid.width(), end=x+w, bottom=height-39;
        int mainWidth=Math.min(226,(w-54)*2/3);
        int moreWidth=Math.min(112,w-mainWidth-66);
        return new CenterLayout(new Rect(x,bottom,24,22),new Rect(x+29,bottom,24,22),
                new Rect(end-mainWidth-moreWidth-6,bottom,moreWidth,22),new Rect(end-mainWidth,bottom,mainWidth,22));
    }
}
