package com.pfg.client;

import com.pfg.PFG;
import com.pfg.client.PFGHud;
import com.pfg.client.gui.PFGConfigScreen;
import com.pfg.client.render.FrameGenDiag;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.Screen;

public final class ClientSetup {
    public static final KeyMapping KEY_OPEN_CONFIG_SCREEN = KeyBindingHelper.registerKeyBinding((KeyMapping)new KeyMapping("key.pfg.open_config", InputConstants.Type.KEYSYM, 295, "key.categories.pfg"));
    public static final KeyMapping KEY_TOGGLE_OVERLAY = KeyBindingHelper.registerKeyBinding((KeyMapping)new KeyMapping("key.pfg.toggle_overlay", InputConstants.Type.KEYSYM, 296, "key.categories.pfg"));
    private static final KeyMapping KEY_DIAG_DUMP = KeyBindingHelper.registerKeyBinding((KeyMapping)new KeyMapping("key.pfg.diag_dump", InputConstants.Type.KEYSYM, 297, "key.categories.pfg"));

    public static boolean isDiagDumpPressed() {
        return KEY_DIAG_DUMP.isDown();
    }

    private ClientSetup() {
    }

    public static void init() {
        PFGHud.init();
        ClientTickEvents.END_CLIENT_TICK.register(ClientSetup::onClientTick);
    }

    private static void onClientTick(Minecraft mc) {
        while (KEY_OPEN_CONFIG_SCREEN.consumeClick()) {
            mc.setScreen((Screen)new PFGConfigScreen(mc.screen));
        }
        while (KEY_TOGGLE_OVERLAY.consumeClick()) {
            PFGHud.cycleMode();
        }
        while (KEY_DIAG_DUMP.consumeClick()) {
            FrameGenDiag.requestDumpBurst();
        }
    }

}

