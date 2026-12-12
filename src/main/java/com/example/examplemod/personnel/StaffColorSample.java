package com.example.examplemod.personnel;

import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;

/** A pixel in the preview framebuffer, in OpenGL's bottom-left coordinate system. */
record StaffColorSample(int rgb,float depth) {
    static StaffColorSample read(int x,int y){
        try(var stack=MemoryStack.stackPush()){
            var rgba=stack.malloc(4);
            var depth=stack.mallocFloat(1);
            GL11.glReadPixels(x,y,1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,rgba);
            GL11.glReadPixels(x,y,1,1,GL11.GL_DEPTH_COMPONENT,GL11.GL_FLOAT,depth);
            int rgb=(rgba.get(0)&255)<<16 | (rgba.get(1)&255)<<8 | (rgba.get(2)&255);
            return new StaffColorSample(rgb,depth.get(0));
        }
    }
}
