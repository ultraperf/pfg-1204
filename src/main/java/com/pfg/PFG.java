package com.pfg;

import com.mojang.logging.LogUtils;
import com.pfg.client.ClientSetup;
import com.pfg.config.PFGConfig;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.slf4j.Logger;

@Environment(value=EnvType.CLIENT)
public final class PFG
implements ClientModInitializer {
    public static final String MOD_ID = "pfg";
    public static final Logger LOGGER = LogUtils.getLogger();

    public void onInitializeClient() {
        LOGGER.info("PFG {} loaded on client - FSR1 mixin hooks registered", (Object)(PFG.class.getPackage().getImplementationVersion() == null ? "(dev)" : PFG.class.getPackage().getImplementationVersion()));
        LOGGER.info("PFG: press F7 in game to show the on-screen FSR status overlay");
        PFGConfig.load();
        ClientSetup.init();
    }
}

