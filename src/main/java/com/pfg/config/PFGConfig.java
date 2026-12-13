package com.pfg.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pfg.PFG;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import net.fabricmc.loader.api.FabricLoader;

public final class PFGConfig {
    public static final int MIN_DIMENSION = 240;
    public static final int MAX_DIMENSION = 7680;
    public static final double MIN_SCALE_PERCENT = 25.0;
    public static final double MAX_SCALE_PERCENT = 100.0;
    public static final double FSR1_MIN_RECOMMENDED_SCALE_PERCENT = 50.0;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static boolean enabled = false;
    private static boolean frameGeneration = false;
    private static FrameGenMode frameGenMode = FrameGenMode.DEPTH_REPROJECT;
    private static int frameGenMultiplier = 2;
    private static double scalePercent = 75.0;
    private static int overrideWidth = 0;
    private static int overrideHeight = 0;
    private static boolean lockAspectRatio = true;
    private static double rcasSharpening = 80.0;

    private PFGConfig() {
    }

    private static Path filePath() {
        return FabricLoader.getInstance().getConfigDir().resolve("pfg.json");
    }

    public static void load() {
        Path path = PFGConfig.filePath();
        if (!Files.exists(path, new LinkOption[0])) {
            return;
        }
        try {
            String json = Files.readString(path);
            Data data = (Data)GSON.fromJson(json, Data.class);
            if (data != null) {
                enabled = data.enabled;
                frameGeneration = data.frameGeneration;
                frameGenMode = FrameGenMode.byName(data.frameGenMode);
                frameGenMultiplier = PFGConfig.clamp(data.frameGenMultiplier, 2, 6);
                scalePercent = PFGConfig.clamp(data.renderScalePercent, 25.0, 100.0);
                overrideWidth = PFGConfig.clamp(data.overrideWidth, 0, 7680);
                overrideHeight = PFGConfig.clamp(data.overrideHeight, 0, 7680);
                lockAspectRatio = data.lockAspectRatio;
                rcasSharpening = PFGConfig.clamp(data.rcasSharpening, 0.0, 100.0);
            }
        }
        catch (Exception e) {
            PFG.LOGGER.error("Failed to read PFG configuration, using defaults", (Throwable)e);
        }
    }

    public static void save() {
        Data data = new Data();
        data.enabled = enabled;
        data.frameGeneration = frameGeneration;
        data.frameGenMode = frameGenMode.name();
        data.frameGenMultiplier = frameGenMultiplier;
        data.renderScalePercent = scalePercent;
        data.overrideWidth = overrideWidth;
        data.overrideHeight = overrideHeight;
        data.lockAspectRatio = lockAspectRatio;
        data.rcasSharpening = rcasSharpening;
        try {
            Path path = PFGConfig.filePath();
            Files.createDirectories(path.getParent(), new FileAttribute[0]);
            Files.writeString(path, (CharSequence)GSON.toJson((Object)data), new OpenOption[0]);
        }
        catch (IOException e) {
            PFG.LOGGER.error("Failed to save PFG configuration", (Throwable)e);
        }
    }

    public static boolean enabled() {
        return enabled;
    }

    public static boolean frameGeneration() {
        return frameGeneration;
    }

    public static FrameGenMode frameGenMode() {
        return frameGenMode;
    }

    public static int frameGenMultiplier() {
        return frameGenMultiplier;
    }

    public static double scalePercent() {
        return scalePercent;
    }

    public static int overrideWidth() {
        return overrideWidth;
    }

    public static int overrideHeight() {
        return overrideHeight;
    }

    public static boolean lockAspectRatio() {
        return lockAspectRatio;
    }

    public static double rcasSharpening() {
        return rcasSharpening;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static void setFrameGeneration(boolean value) {
        frameGeneration = value;
    }

    public static void setFrameGenMode(FrameGenMode mode) {
        frameGenMode = mode != null ? mode : FrameGenMode.DEPTH_REPROJECT;
    }

    public static void setFrameGenMultiplier(int multiplier) {
        frameGenMultiplier = PFGConfig.clamp(multiplier, 2, 6);
    }

    public static void setScalePercent(double percent) {
        scalePercent = PFGConfig.clamp(percent, 25.0, 100.0);
    }

    public static void setOverrideWidth(int width) {
        overrideWidth = PFGConfig.clamp(width, 0, 7680);
    }

    public static void setOverrideHeight(int height) {
        overrideHeight = PFGConfig.clamp(height, 0, 7680);
    }

    public static void setLockAspectRatio(boolean lock) {
        lockAspectRatio = lock;
    }

    public static void setRcasSharpening(double percent) {
        rcasSharpening = PFGConfig.clamp(percent, 0.0, 100.0);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampDim(int value, int windowLimit) {
        int min = Math.min(240, Math.max(1, windowLimit));
        return PFGConfig.clamp(value, min, windowLimit);
    }

    public static int nativeWidth(int windowWidth, int windowHeight) {
        int width = overrideWidth > 0 ? overrideWidth : (lockAspectRatio && overrideHeight > 0 ? (int)Math.round((double)overrideHeight * (double)windowWidth / (double)windowHeight) : (int)Math.round((double)windowWidth * scalePercent / 100.0));
        return PFGConfig.clampDim(width, windowWidth);
    }

    public static int nativeHeight(int windowWidth, int windowHeight) {
        int height = lockAspectRatio ? (int)Math.round((double)PFGConfig.nativeWidth(windowWidth, windowHeight) * (double)windowHeight / (double)windowWidth) : (overrideHeight > 0 ? overrideHeight : (int)Math.round((double)windowHeight * scalePercent / 100.0));
        return PFGConfig.clampDim(height, windowHeight);
    }

    private static final class Data {
        boolean enabled = PFGConfig.enabled;
        boolean frameGeneration = PFGConfig.frameGeneration;
        String frameGenMode = PFGConfig.frameGenMode.name();
        int frameGenMultiplier = PFGConfig.frameGenMultiplier;
        double renderScalePercent = PFGConfig.scalePercent;
        int overrideWidth = PFGConfig.overrideWidth;
        int overrideHeight = PFGConfig.overrideHeight;
        boolean lockAspectRatio = PFGConfig.lockAspectRatio;
        double rcasSharpening = PFGConfig.rcasSharpening;

        private Data() {
        }
    }

    public static enum FrameGenMode {
        DEPTH_REPROJECT,
        MOTION_VECTORS;

        public static final int MAX_MULTIPLIER = 6;

        static FrameGenMode byName(String name) {
            if (name != null) {
                for (FrameGenMode mode : FrameGenMode.values()) {
                    if (!mode.name().equals(name)) continue;
                    return mode;
                }
            }
            return DEPTH_REPROJECT;
        }
    }
}

