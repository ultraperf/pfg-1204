package com.pfg.client.render.gl;

import com.pfg.client.render.gl.GlPostCore;
import com.mojang.blaze3d.pipeline.TextureTarget;
import org.lwjgl.opengl.GL11;

public final class DepthTextureTarget
extends TextureTarget {
    private boolean depthAttached;

    public DepthTextureTarget(int width, int height, boolean useDepth) {
        super(width, height, useDepth, false);
        if (useDepth) {
            this.attachDepthTexture();
        }
    }

    private void attachDepthTexture() {
        if (this.depthBufferId == 0) {
            this.depthBufferId = GlPostCore.createDepthTexture(this.viewWidth, this.viewHeight);
        }
        GlPostCore.attachDepthTexture(this.frameBufferId, this.depthBufferId);
        this.depthAttached = true;
    }

    public void resize(int width, int height, boolean clearError) {
        boolean wasAttached = this.depthAttached;
        super.resize(width, height, clearError);
        if (this.useDepth && wasAttached) {
            if (this.depthBufferId != 0) {
                GL11.glDeleteTextures((int)this.depthBufferId);
            }
            this.depthBufferId = 0;
            this.attachDepthTexture();
        }
    }

    public void destroyBuffers() {
        if (this.depthAttached) {
            GlPostCore.detachDepthTexture(this.frameBufferId);
            this.depthAttached = false;
        }
        super.destroyBuffers();
        if (this.depthBufferId != 0) {
            GL11.glDeleteTextures((int)this.depthBufferId);
            this.depthBufferId = 0;
        }
    }
}

