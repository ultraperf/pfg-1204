package com.pfg.client;

import com.pfg.client.render.FrameGen;
import com.pfg.client.render.FsrUpscaler;
import com.pfg.config.PFGConfig;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.FormattedText;

public final class PFGHud {
    private static Mode mode = Mode.HIDDEN;

    private PFGHud() {
    }

    public static void init() {
        HudRenderCallback.EVENT.register(PFGHud::render);
    }

    public static void cycleMode() {
        Mode[] values = Mode.values();
        mode = values[(mode.ordinal() + 1) % values.length];
    }

    public static Mode mode() {
        return mode;
    }

    private static void render(GuiGraphics guiGraphics, float tickDelta) {
        if (mode == Mode.HIDDEN) {
            return;
        }
        FsrUpscaler fsr = FsrUpscaler.INSTANCE;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        String status = fsr.statusLine();
        if (status == null) {
            if (mode == Mode.FULL) {
                status = "OFF (enable it in the config screen, F6)";
            } else {
                return;
            }
        }
        int x = 4;
        int y = 4;
        PFGHud.drawBackedText(guiGraphics, font, status, x, y, PFGHud.activeColor(fsr));
        y += 10;
        String fgStatus = FrameGen.INSTANCE.statusLine();
        if (fgStatus != null) {
            PFGHud.drawBackedText(guiGraphics, font, fgStatus, x, y, FrameGen.INSTANCE.isDisabledForSession() ? 0xFF6060 : 0x80FF80);
            y += 10;
        }
        if (mode == Mode.FULL) {
            String gpu = fsr.gpuDescription();
            PFGHud.drawBackedText(guiGraphics, font, "GPU: " + (gpu != null ? gpu : "<not initialized - FSR has not run yet>"), x, y, 0xC0C0C0);
            PFGHud.drawBackedText(guiGraphics, font, "Frames composited: " + fsr.framesComposited() + " | Scale " + Math.round(PFGConfig.scalePercent()) + "% | Sharpening " + Math.round(PFGConfig.rcasSharpening()) + "%", x, y += 10, 0xC0C0C0);
            y += 10;
            if (fsr.isDisabledForSession()) {
                PFGHud.drawBackedText(guiGraphics, font, "Vanilla rendering is active - see the log for the full error", x, y, 0xFF8080);
            }
        }
    }

    private static void drawBackedText(GuiGraphics guiGraphics, Font font, String text, int x, int y, int color) {
        MutableComponent component = Component.literal((String)text);
        int width = font.width((FormattedText)component);
        guiGraphics.fill(x - 2, y - 2, x + width + 2, y + 9, -1879048192);
        guiGraphics.drawString(font, (Component)component, x, y, color, false);
    }

    private static int activeColor(FsrUpscaler fsr) {
        if (fsr.isDisabledForSession()) {
            return 0xFF6060;
        }
        if (fsr.isActive()) {
            return 0x80FF80;
        }
        return 16760928;
    }

    public static enum Mode {
        HIDDEN,
        STATUS,
        FULL;

    }
}

