package com.pfg.client.render.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.pfg.client.render.gl.GlPostCore;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

public final class GlTarget {
    private int fbo;
    private int colorTex;
    private int depthTex;
    private int width;
    private int height;
    private final boolean hasDepth;
    private final String label;

    public GlTarget(String label, int width, int height, boolean hasDepth) {
        this.label = label;
        this.hasDepth = hasDepth;
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.create();
    }

    private void create() {
        this.fbo = GL30.glGenFramebuffers();
        this.colorTex = GlPostCore.createColorTexture(this.width, this.height, true);
        GlStateManager._glBindFramebuffer((int)36160, (int)this.fbo);
        GL30.glFramebufferTexture2D((int)36160, (int)36064, (int)3553, (int)this.colorTex, (int)0);
        if (this.hasDepth) {
            this.depthTex = GlPostCore.createDepthTexture(this.width, this.height);
            GL30.glFramebufferTexture2D((int)36160, (int)36096, (int)3553, (int)this.depthTex, (int)0);
        }
        if (GL30.glCheckFramebufferStatus((int)36160) != 36053) {
            GlStateManager._glBindFramebuffer((int)36160, (int)0);
            this.destroy();
            throw new IllegalStateException("PFG: " + this.label + " framebuffer incomplete (" + this.width + "x" + this.height + ")");
        }
        GlStateManager._glBindFramebuffer((int)36160, (int)0);
    }

    public void resize(int newWidth, int newHeight) {
        newWidth = Math.max(1, newWidth);
        newHeight = Math.max(1, newHeight);
        if (newWidth == this.width && newHeight == this.height) {
            return;
        }
        this.destroy();
        this.width = newWidth;
        this.height = newHeight;
        this.create();
    }

    public void clear() {
        GlPostCore.clearColorAndDepth(this.fbo, this.hasDepth);
    }

    public int fbo() {
        return this.fbo;
    }

    public int colorTexture() {
        return this.colorTex;
    }

    public int depthTexture() {
        return this.depthTex;
    }

    public int width() {
        return this.width;
    }

    public int height() {
        return this.height;
    }

    public boolean hasDepth() {
        return this.hasDepth;
    }

    public void copyDepthInto(GlTarget dst) {
        GlPostCore.blitDepth(this.fbo, dst.fbo, this.width, this.height);
    }

    public void copyColorInto(GlTarget dst) {
        GlPostCore.blitColor(this.fbo, dst.fbo, this.width, this.height);
    }

    public void readColorRgba(ByteBuffer rgba) {
        GlPostCore.readColor(this.fbo, this.width, this.height, rgba);
    }

    public void destroy() {
        if (this.fbo != 0) {
            GL30.glDeleteFramebuffers((int)this.fbo);
            this.fbo = 0;
        }
        if (this.colorTex != 0) {
            GL11.glDeleteTextures((int)this.colorTex);
            this.colorTex = 0;
        }
        if (this.depthTex != 0) {
            GL11.glDeleteTextures((int)this.depthTex);
            this.depthTex = 0;
        }
    }
}

