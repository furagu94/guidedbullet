package org.furagu94.guidedbullet;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import org.furagu94.guidedbullet.config.ModConfigs;
import org.furagu94.guidedbullet.guidance.MissileChunkLoader;
import org.furagu94.guidedbullet.network.ModNetwork;
import org.slf4j.Logger;

@Mod(guidedbullet.MODID)
public class guidedbullet {
    public static final String MODID = "guidedbullet";
    public static final Logger LOGGER = LogUtils.getLogger();

    public guidedbullet() {
        ModConfigs.register();
        ModNetwork.register();
        MissileChunkLoader.registerCallback();
        LOGGER.info("TaCZ Guidance Addon ({}) initialized.", MODID);
    }
}