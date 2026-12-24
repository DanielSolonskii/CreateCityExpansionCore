package com.example.examplemod.client.screen;

import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;

/** Local coordinates in the pylon's scaled viewport, including the newspaper inset. */
record CityCenterLayout(int width,int height) {
    int side() { return Math.clamp(width/4,132,152); }
    int body() { return side()+13; }
    int span() { return width-body(); }
    int pitch() { return Math.min(37,(height-144)/8); }
    Rect nav(int index) { return new Rect(1,99+index*pitch(),side()-10,pitch()-5); }
    Rect profile() { return new Rect(1,height-29,side()-10,27); }
    Rect details() { return new Rect(width-99,13,87,24); }
    Rect rating() { return new Rect(body(),0,span(),176); }
    Rect development() { return new Rect(body(),187,span()/2-5,height-187); }
    Rect map() { return new Rect(development().right()+10,187,width-development().right()-10,height-187); }
}
