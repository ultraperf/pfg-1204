package com.pfg.client.render.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pfg.PFG;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;

public final class GlPostCore {
    public static final int FSR_UBO_SIZE = 32;
    public static final int RCAS_UBO_SIZE = 16;
    public static final int FG_UBO_SIZE = 128;
    private static final int UBO_BINDING = 4;
    private static GlPostCore instance;
    private final Map<String, Integer> programs = new HashMap<String, Integer>();
    private static final IntBuffer VIEWPORT_SCRATCH;
    private int vao;
    private int ubo;
    private final FloatBuffer uboScratch = BufferUtils.createFloatBuffer((int)32);
    private static final String VS_SRC = "#version 330\nout vec2 texCoord;\nvoid main() {\n    vec2 pos = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)) * 2.0 - 1.0;\n    texCoord = pos * 0.5 + 0.5;\n    gl_Position = vec4(pos, 0.0, 1.0);\n}\n";
    private static final boolean UBO_VERIFY;

    public static GlPostCore get() {
        if (instance == null) {
            instance = new GlPostCore();
        }
        return instance;
    }

    private GlPostCore() {
        this.vao = GL30.glGenVertexArrays();
        GL30.glBindVertexArray((int)this.vao);
        int vbo = GL15.glGenBuffers();
        GL15.glBindBuffer((int)34962, (int)vbo);
        GL15.glBufferData((int)34962, (float[])new float[]{0.0f, 0.0f, 0.0f}, (int)35044);
        GL15.glBindBuffer((int)34962, (int)0);
        GL30.glBindVertexArray((int)0);
        this.ubo = GL15.glGenBuffers();
        GL15.glBindBuffer((int)35345, (int)this.ubo);
        GL15.glBufferData((int)35345, (long)128L, (int)35048);
        GL15.glBindBuffer((int)35345, (int)0);
    }

    public static int createColorTexture(int w, int h, boolean linear) {
        int tex = GL11.glGenTextures();
        GL11.glBindTexture((int)3553, (int)tex);
        GL11.glTexImage2D((int)3553, (int)0, (int)32856, (int)w, (int)h, (int)0, (int)6408, (int)5121, (ByteBuffer)null);
        GL11.glTexParameteri((int)3553, (int)10241, (int)(linear ? 9729 : 9728));
        GL11.glTexParameteri((int)3553, (int)10240, (int)(linear ? 9729 : 9728));
        GL11.glTexParameteri((int)3553, (int)10242, (int)33071);
        GL11.glTexParameteri((int)3553, (int)10243, (int)33071);
        GlStateManager._bindTexture((int)0);
        return tex;
    }

    public static int createDepthTexture(int w, int h) {
        int tex = GL11.glGenTextures();
        GlStateManager._bindTexture((int)tex);
        GL11.glTexImage2D((int)3553, (int)0, (int)33190, (int)w, (int)h, (int)0, (int)6402, (int)5126, (ByteBuffer)null);
        GL11.glTexParameteri((int)3553, (int)10241, (int)9728);
        GL11.glTexParameteri((int)3553, (int)10240, (int)9728);
        GL11.glTexParameteri((int)3553, (int)10242, (int)33071);
        GL11.glTexParameteri((int)3553, (int)10243, (int)33071);
        GlStateManager._bindTexture((int)0);
        return tex;
    }

    public static void copyDepthFromCurrentFb(int depthTex, int w, int h) {
        GlStateManager._bindTexture((int)depthTex);
        GL11.glCopyTexSubImage2D((int)3553, (int)0, (int)0, (int)0, (int)0, (int)0, (int)w, (int)h);
        GlStateManager._bindTexture((int)0);
    }

    public static void attachDepthTexture(int fbo, int depthTex) {
        GlStateManager._glBindFramebuffer((int)36160, (int)fbo);
        GL30.glFramebufferTexture2D((int)36160, (int)36096, (int)3553, (int)depthTex, (int)0);
        GlStateManager._glBindFramebuffer((int)36160, (int)0);
    }

    public static void detachDepthTexture(int fbo) {
        GlStateManager._glBindFramebuffer((int)36160, (int)fbo);
        GL30.glFramebufferTexture2D((int)36160, (int)36096, (int)3553, (int)0, (int)0);
        GlStateManager._glBindFramebuffer((int)36160, (int)0);
    }

    public int program(String name) {
        Integer cached = this.programs.get(name);
        if (cached != null) {
            return cached;
        }
        Object frag = GlPostCore.readShaderSource(name);
        if (Boolean.getBoolean("pfg.tProbe")) {
            int nl = ((String)frag).indexOf(10);
            frag = ((String)frag).substring(0, nl + 1) + "#define PFG_TPROBE 1\n" + ((String)frag).substring(nl + 1);
        }
        int vs = GlPostCore.compile(35633, VS_SRC, name + "(vsh)");
        int fs = GlPostCore.compile(35632, (String)frag, name + ".fsh");
        int id = GL20.glCreateProgram();
        GL20.glAttachShader((int)id, (int)vs);
        GL20.glAttachShader((int)id, (int)fs);
        GL20.glLinkProgram((int)id);
        if (GL20.glGetProgrami((int)id, (int)35714) == 0) {
            String log = GL20.glGetProgramInfoLog((int)id, (int)8192);
            GL20.glDeleteProgram((int)id);
            throw new IllegalStateException("PFG: link failed for " + name + ": " + log);
        }
        GL20.glDeleteShader((int)vs);
        GL20.glDeleteShader((int)fs);
        int blockIdx = GL31.glGetUniformBlockIndex((int)id, (CharSequence)"FsrConfig");
        if (blockIdx < 0) {
            blockIdx = GL31.glGetUniformBlockIndex((int)id, (CharSequence)"FgConfig");
        }
        if (blockIdx < 0) {
            blockIdx = GL31.glGetUniformBlockIndex((int)id, (CharSequence)"FgParams");
        }
        if (blockIdx >= 0) {
            GL31.glUniformBlockBinding((int)id, (int)blockIdx, (int)4);
        }
        this.programs.put(name, id);
        return id;
    }

    private static String readShaderSource(String name) {
        String string;
        block9: {
            String path = "/assets/pfg/shaders/" + name + ".fsh";
            InputStream in = GlPostCore.class.getResourceAsStream(path);
            try {
                if (in == null) {
                    throw new IllegalStateException("PFG: shader missing: " + path);
                }
                string = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                if (in == null) break block9;
            }
            catch (Throwable throwable) {
                try {
                    if (in != null) {
                        try {
                            in.close();
                        }
                        catch (Throwable throwable2) {
                            throwable.addSuppressed(throwable2);
                        }
                    }
                    throw throwable;
                }
                catch (Exception e) {
                    throw new IllegalStateException("PFG: cannot read shader " + path, e);
                }
            }
            in.close();
        }
        return string;
    }

    private static int compile(int type, String src, String label) {
        int sh = GL20.glCreateShader((int)type);
        GL20.glShaderSource((int)sh, (CharSequence)src);
        GL20.glCompileShader((int)sh);
        if (GL20.glGetShaderi((int)sh, (int)35713) == 0) {
            String log = GL20.glGetShaderInfoLog((int)sh, (int)8192);
            GL20.glDeleteShader((int)sh);
            throw new IllegalStateException("PFG: compile failed for " + label + ": " + log);
        }
        return sh;
    }

    public void uploadUbo(float[] floats) {
        this.uboScratch.clear();
        this.uboScratch.put(floats).flip();
        GL15.glBindBuffer((int)35345, (int)this.ubo);
        GL15.glBufferSubData((int)35345, (long)0L, (FloatBuffer)this.uboScratch);
        if (UBO_VERIFY && floats.length >= 32) {
            FloatBuffer back = BufferUtils.createFloatBuffer((int)floats.length);
            GL15.glGetBufferSubData((int)35345, (long)0L, (FloatBuffer)back);
            StringBuilder sb = new StringBuilder("PFG UBOVERIFY: uploaded");
            for (float f : floats) {
                sb.append(' ').append(f);
            }
            sb.append(" | readback");
            for (int i = 0; i < floats.length; ++i) {
                sb.append(' ').append(back.get(i));
            }
            PFG.LOGGER.info(sb.toString());
        }
        GL15.glBindBuffer((int)35345, (int)0);
    }

    public void bindUbo() {
        GL31.glBindBufferBase((int)35345, (int)4, (int)this.ubo);
    }

    private static GlState captureState() {
        VIEWPORT_SCRATCH.clear();
        GL11.glGetIntegerv((int)2978, (IntBuffer)VIEWPORT_SCRATCH);
        return new GlState(GL11.glGetInteger((int)36006), VIEWPORT_SCRATCH.get(0), VIEWPORT_SCRATCH.get(1), VIEWPORT_SCRATCH.get(2), VIEWPORT_SCRATCH.get(3), GL11.glIsEnabled((int)3042), GL11.glIsEnabled((int)2929), GL11.glGetBoolean((int)2930), GL11.glIsEnabled((int)2884));
    }

    private static void restoreState(GlState s) {
        GlStateManager._glBindFramebuffer((int)36160, (int)s.fbo());
        GlStateManager._viewport((int)s.vpX(), (int)s.vpY(), (int)s.vpW(), (int)s.vpH());
        if (s.blend()) {
            GlStateManager._enableBlend();
        } else {
            GlStateManager._disableBlend();
        }
        if (s.depthTest()) {
            GlStateManager._enableDepthTest();
        } else {
            GlStateManager._disableDepthTest();
        }
        GlStateManager._depthMask((boolean)s.depthMask());
        if (s.cull()) {
            GlStateManager._enableCull();
        } else {
            GlStateManager._disableCull();
        }
    }

    public void runPass(int program, int dstFbo, int w, int h, String[] samplers, int[] textures, boolean linear) {
        int i;
        GlState prev = GlPostCore.captureState();
        GlStateManager._glBindFramebuffer((int)36160, (int)dstFbo);
        if (dstFbo != 0) {
            GL20.glDrawBuffers((int)36064);
        }
        GlStateManager._viewport((int)0, (int)0, (int)w, (int)h);
        GlStateManager._disableBlend();
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask((boolean)false);
        GlStateManager._disableCull();
        this.bindUbo();
        GlStateManager._glUseProgram((int)program);
        for (i = 0; i < samplers.length; ++i) {
            int loc = GL20.glGetUniformLocation((int)program, (CharSequence)samplers[i]);
            if (loc < 0) continue;
            GL13.glActiveTexture((int)(33984 + i));
            GlStateManager._bindTexture((int)textures[i]);
            int filter = linear ? 9729 : 9728;
            GL11.glTexParameteri((int)3553, (int)10241, (int)filter);
            GL11.glTexParameteri((int)3553, (int)10240, (int)filter);
            GL20.glUniform1i((int)loc, (int)i);
        }
        GL30.glBindVertexArray((int)this.vao);
        GL11.glDrawArrays((int)4, (int)0, (int)3);
        GL30.glBindVertexArray((int)0);
        GlStateManager._glUseProgram((int)0);
        for (i = samplers.length - 1; i >= 0; --i) {
            GL13.glActiveTexture((int)(33984 + i));
            GlStateManager._bindTexture((int)0);
        }
        GL13.glActiveTexture((int)33984);
        GlPostCore.restoreState(prev);
    }

    public static void clearColorAndDepth(int fbo, boolean depth) {
        GlStateManager._glBindFramebuffer((int)36160, (int)fbo);
        GlStateManager._clearColor((float)0.0f, (float)0.0f, (float)0.0f, (float)1.0f);
        GL11.glClear((int)(0x4000 | (depth ? 256 : 0)));
        GlStateManager._glBindFramebuffer((int)36160, (int)0);
    }

    public static void readColor(int fbo, int w, int h, ByteBuffer into) {
        int prev = GL11.glGetInteger((int)36010);
        GlStateManager._glBindFramebuffer((int)36008, (int)fbo);
        GL11.glReadPixels((int)0, (int)0, (int)w, (int)h, (int)6408, (int)5121, (ByteBuffer)into);
        GlStateManager._glBindFramebuffer((int)36008, (int)prev);
    }

    public static void blitColor(int srcFbo, int dstFbo, int w, int h) {
        GlStateManager._glBindFramebuffer((int)36008, (int)srcFbo);
        GlStateManager._glBindFramebuffer((int)36009, (int)dstFbo);
        GL30.glBlitFramebuffer((int)0, (int)0, (int)w, (int)h, (int)0, (int)0, (int)w, (int)h, (int)16384, (int)9728);
        GlStateManager._glBindFramebuffer((int)36008, (int)0);
        GlStateManager._glBindFramebuffer((int)36009, (int)0);
    }

    public static void blitDepth(int srcFbo, int dstFbo, int w, int h) {
        GlStateManager._glBindFramebuffer((int)36008, (int)srcFbo);
        GlStateManager._glBindFramebuffer((int)36009, (int)dstFbo);
        GL30.glBlitFramebuffer((int)0, (int)0, (int)w, (int)h, (int)0, (int)0, (int)w, (int)h, (int)256, (int)9728);
        GlStateManager._glBindFramebuffer((int)36008, (int)0);
        GlStateManager._glBindFramebuffer((int)36009, (int)0);
    }

    public static void bindRead(int fbo) {
        GlStateManager._glBindFramebuffer((int)36008, (int)fbo);
    }

    public static int tempColorFbo(int colorTexture) {
        int fbo = GL30.glGenFramebuffers();
        GlStateManager._glBindFramebuffer((int)36160, (int)fbo);
        GL30.glFramebufferTexture2D((int)36160, (int)36064, (int)3553, (int)colorTexture, (int)0);
        GlStateManager._glBindFramebuffer((int)36160, (int)0);
        return fbo;
    }

    public static void releaseTempFbo(int fbo) {
        GlStateManager._glDeleteFramebuffers((int)fbo);
    }

    public static boolean onRenderThread() {
        return RenderSystem.isOnRenderThread();
    }

    public void destroy() {
        for (int id : this.programs.values()) {
            GL20.glDeleteProgram((int)id);
        }
        this.programs.clear();
        if (this.ubo != 0) {
            GL15.glDeleteBuffers((int)this.ubo);
            this.ubo = 0;
        }
        if (this.vao != 0) {
            GL30.glDeleteVertexArrays((int)this.vao);
            this.vao = 0;
        }
    }

    static {
        VIEWPORT_SCRATCH = BufferUtils.createIntBuffer((int)4);
        UBO_VERIFY = Boolean.getBoolean("pfg.uboVerify");
    }

    private record GlState(int fbo, int vpX, int vpY, int vpW, int vpH, boolean blend, boolean depthTest, boolean depthMask, boolean cull) {
    }
}

