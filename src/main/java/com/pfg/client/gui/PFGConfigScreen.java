package com.pfg.client.gui;

import com.pfg.config.PFGConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.util.Mth;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.CommonComponents;
import net.minecraft.client.gui.narration.NarrationElementOutput;

public final class PFGConfigScreen
extends Screen {
    private static final int MAX_COLUMN_WIDTH = 310;
    private static final int CONTENT_TOP = 34;
    private static final int CONTENT_HEIGHT = 264;
    private static final int FOOTER_HEIGHT = 52;
    private final Screen parent;
    private final List<AbstractWidget> contentWidgets = new ArrayList<AbstractWidget>();
    private final List<Integer> contentWidgetY = new ArrayList<Integer>();
    private Button frameGenModeButton;
    private FrameGenMultiplierSlider frameGenMultSlider;
    private EditBox widthBox;
    private EditBox heightBox;
    private boolean syncingFields;
    private int columnLeft;
    private int columnWidth;
    private int scrollOffset;
    private int viewportBottom;

    public PFGConfigScreen(Screen parent) {
        super((Component)Component.translatable((String)"pfg.config.title"));
        this.parent = parent;
    }

    protected void init() {
        super.init();
        this.contentWidgets.clear();
        this.contentWidgetY.clear();
        this.scrollOffset = 0;
        this.columnWidth = Math.max(1, Math.min(310, this.width - 24));
        this.columnLeft = (this.width - this.columnWidth) / 2;
        this.viewportBottom = Math.max(35, this.height - 52);
        this.addContentWidget(Checkbox.builder((Component)Component.translatable((String)"pfg.config.enabled"), (Font)this.font).pos(this.columnLeft, 38).selected(PFGConfig.enabled()).onValueChange((box, value) -> PFGConfig.setEnabled(value)).build(), 4);
        this.addContentWidget(Checkbox.builder((Component)Component.translatable((String)"pfg.config.framegen"), (Font)this.font).pos(this.columnLeft, 60).selected(PFGConfig.frameGeneration()).onValueChange((box, value) -> PFGConfig.setFrameGeneration(value)).build(), 26);
        this.frameGenModeButton = this.addContentWidget(Button.builder((Component)Component.empty(), b -> this.onFrameGenModeClicked()).bounds(this.columnLeft + 20, 82, Math.max(1, this.columnWidth - 20), 18).build(), 48);
        this.updateFrameGenModeButton();
        this.frameGenMultSlider = this.addContentWidget(new FrameGenMultiplierSlider(this, this.columnLeft, 104, this.columnWidth, 18), 70);
        this.addContentWidget(new ScaleSlider(this, this.columnLeft, 130, this.columnWidth, 18), 96);
        this.addContentWidget(new Label(this.columnLeft, 154, this.columnWidth, (Component)Component.translatable((String)"pfg.config.resolution_label")), 120);
        int fieldGap = 24;
        int fieldWidth = Math.max(1, (this.columnWidth - fieldGap) / 2);
        this.addContentWidget(new Label(this.columnLeft, 168, fieldWidth, (Component)Component.translatable((String)"pfg.config.width")), 134);
        this.addContentWidget(new Label(this.columnLeft + fieldWidth + fieldGap, 168, fieldWidth, (Component)Component.translatable((String)"pfg.config.height")), 134);
        this.widthBox = this.addContentWidget(this.createSizeBox(this.columnLeft, 182, fieldWidth), 148);
        this.heightBox = this.addContentWidget(this.createSizeBox(this.columnLeft + fieldWidth + fieldGap, 182, fieldWidth), 148);
        this.widthBox.setValue(PFGConfig.overrideWidth() > 0 ? Integer.toString(PFGConfig.overrideWidth()) : "");
        this.heightBox.setValue(PFGConfig.overrideHeight() > 0 ? Integer.toString(PFGConfig.overrideHeight()) : "");
        this.addContentWidget(new Label(this.columnLeft + fieldWidth + 4, 186, fieldGap - 8, (Component)Component.literal((String)"\u00d7")), 152);
        this.addContentWidget(new Label(this.columnLeft, 204, this.columnWidth, (Component)Component.translatable((String)"pfg.config.resolution_hint")), 170);
        this.addContentWidget(Checkbox.builder((Component)Component.translatable((String)"pfg.config.aspect_lock"), (Font)this.font).pos(this.columnLeft, 220).selected(PFGConfig.lockAspectRatio()).onValueChange((box, value) -> PFGConfig.setLockAspectRatio(value)).build(), 186);
        this.addContentWidget(new Label(this.columnLeft, 248, this.columnWidth, (Component)Component.translatable((String)"pfg.config.sharpness_label")), 214);
        this.addContentWidget(new SharpnessSlider(this, this.columnLeft, 262, this.columnWidth, 18), 228);
        this.addContentWidget(new Label(this.columnLeft, 288, this.columnWidth, (Component)Component.translatable((String)"pfg.config.note")), 254);
        this.addRenderableWidget((GuiEventListener)Button.builder((Component)CommonComponents.GUI_DONE, b -> this.onClose()).bounds(this.width / 2 - 100, this.height - 28, 200, 20).build());
        this.updateContentPositions();
    }

    private <T extends AbstractWidget> T addContentWidget(T widget, int y) {
        this.addRenderableWidget((GuiEventListener)widget);
        this.contentWidgets.add(widget);
        this.contentWidgetY.add(y);
        return widget;
    }

    private int maxScroll() {
        return Math.max(0, 264 - (this.viewportBottom - 34));
    }

    private void updateContentPositions() {
        boolean motionVectors = PFGConfig.frameGenMode() == PFGConfig.FrameGenMode.MOTION_VECTORS;
        for (int i = 0; i < this.contentWidgets.size(); ++i) {
            AbstractWidget widget = this.contentWidgets.get(i);
            int y = 34 + this.contentWidgetY.get(i) - this.scrollOffset;
            widget.setY(y);
            boolean modeVisible = widget != this.frameGenMultSlider || motionVectors;
            boolean inViewport = y >= 34 && y + widget.getHeight() <= this.viewportBottom;
            widget.visible = modeVisible && inViewport;
        }
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseY >= 34.0 && mouseY < (double)this.viewportBottom && this.maxScroll() > 0) {
            int previous = this.scrollOffset;
            this.scrollOffset = Mth.clamp((int)(this.scrollOffset - (int)Math.signum(scrollY) * 18), (int)0, (int)this.maxScroll());
            if (this.scrollOffset != previous) {
                this.updateContentPositions();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void onFrameGenModeClicked() {
        PFGConfig.FrameGenMode next = PFGConfig.frameGenMode() == PFGConfig.FrameGenMode.DEPTH_REPROJECT ? PFGConfig.FrameGenMode.MOTION_VECTORS : PFGConfig.FrameGenMode.DEPTH_REPROJECT;
        PFGConfig.setFrameGenMode(next);
        this.updateContentPositions();
        this.updateFrameGenModeButton();
    }

    private void updateFrameGenModeButton() {
        String key = PFGConfig.frameGenMode() == PFGConfig.FrameGenMode.MOTION_VECTORS ? "pfg.config.mode.motion_vectors" : "pfg.config.mode.depth_reprojection";
        this.frameGenModeButton.setMessage((Component)Component.translatable((String)key));
    }

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFF);
        if (this.maxScroll() > 0) {
            graphics.drawCenteredString(this.font, (Component)Component.translatable((String)"pfg.config.scroll_hint"), this.width / 2, this.viewportBottom + 2, 0xA0A0A0);
        }
    }

    public void onClose() {
        PFGConfig.save();
        this.minecraft.setScreen(this.parent);
    }

    private EditBox createSizeBox(int x, int y, int w) {
        EditBox box = new EditBox(this.font, x, y, w, 18, (Component)Component.empty());
        box.setMaxLength(4);
        box.setFilter(s -> s.isEmpty() || s.chars().allMatch(Character::isDigit));
        box.setResponder(s -> this.onSizeBoxChanged(box, (String)s));
        return box;
    }

    private void onSizeBoxChanged(EditBox box, String text) {
        if (this.syncingFields) {
            return;
        }
        try {
            int value;
            int n = value = text.isEmpty() ? 0 : Integer.parseInt(text);
            if (box == this.widthBox) {
                PFGConfig.setOverrideWidth(value);
                this.syncHeightFromWidth();
            } else {
                PFGConfig.setOverrideHeight(value);
                this.syncWidthFromHeight();
            }
        }
        catch (NumberFormatException numberFormatException) {
            // empty catch block
        }
    }

    private void syncHeightFromWidth() {
        Minecraft mc = Minecraft.getInstance();
        int winW = mc.getWindow().getWidth();
        int winH = mc.getWindow().getHeight();
        this.syncingFields = true;
        if (PFGConfig.lockAspectRatio() && PFGConfig.overrideWidth() > 0) {
            int h = (int)Math.round((double)PFGConfig.overrideWidth() * (double)winH / (double)winW);
            PFGConfig.setOverrideHeight(h);
            this.heightBox.setValue(String.valueOf(h));
        }
        this.syncingFields = false;
    }

    private void syncWidthFromHeight() {
        Minecraft mc = Minecraft.getInstance();
        int winW = mc.getWindow().getWidth();
        int winH = mc.getWindow().getHeight();
        this.syncingFields = true;
        if (PFGConfig.lockAspectRatio() && PFGConfig.overrideHeight() > 0) {
            int w = (int)Math.round((double)PFGConfig.overrideHeight() * (double)winW / (double)winH);
            PFGConfig.setOverrideWidth(w);
            this.widthBox.setValue(String.valueOf(w));
        }
        this.syncingFields = false;
    }

    private class FrameGenMultiplierSlider
    extends AbstractSliderButton {
        protected FrameGenMultiplierSlider(PFGConfigScreen pFGConfigScreen, int x, int y, int w, int h) {
            super(x, y, w, h, (Component)Component.empty(), (double)(PFGConfig.frameGenMultiplier() - 2) / 4.0);
            this.updateMessage();
        }

        private int selected() {
            return (int)Math.round(this.value * 4.0 + 2.0);
        }

        protected void updateMessage() {
            this.setMessage((Component)Component.translatable((String)"pfg.config.multiplier", (Object[])new Object[]{this.selected()}));
        }

        protected void applyValue() {
            PFGConfig.setFrameGenMultiplier(this.selected());
        }
    }

    private class ScaleSlider
    extends AbstractSliderButton {
        protected ScaleSlider(PFGConfigScreen pFGConfigScreen, int x, int y, int w, int h) {
            super(x, y, w, h, (Component)Component.empty(), (PFGConfig.scalePercent() - 25.0) / 75.0);
            this.updateMessage();
        }

        protected void updateMessage() {
            this.setMessage((Component)Component.translatable((String)"pfg.config.scale", (Object[])new Object[]{(int)Math.round(this.value * 75.0 + 25.0)}));
        }

        protected void applyValue() {
            PFGConfig.setScalePercent(this.value * 75.0 + 25.0);
        }
    }

    private static class Label
    extends AbstractWidget {
        protected Label(int x, int y, int w, Component message) {
            super(x, y, w, 10, message);
        }

        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.enableScissor(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height);
            graphics.drawString(Minecraft.getInstance().font, this.getMessage(), this.getX(), this.getY() + 1, 0xA0A0A0);
            graphics.disableScissor();
        }

        public void playDownSound(SoundManager soundManager) {
        }

        protected void updateWidgetNarration(NarrationElementOutput output) {
        }
    }

    private class SharpnessSlider
    extends AbstractSliderButton {
        protected SharpnessSlider(PFGConfigScreen pFGConfigScreen, int x, int y, int w, int h) {
            super(x, y, w, h, (Component)Component.empty(), PFGConfig.rcasSharpening() / 100.0);
            this.updateMessage();
        }

        protected void updateMessage() {
            this.setMessage((Component)Component.translatable((String)"pfg.config.sharpness", (Object[])new Object[]{(int)Math.round(this.value * 100.0)}));
        }

        protected void applyValue() {
            PFGConfig.setRcasSharpening(this.value * 100.0);
        }
    }
}

