package com.pfg.client.gui;

import com.pfg.client.gui.PFGConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class PFGModMenu
implements ModMenuApi {
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return PFGConfigScreen::new;
    }
}

