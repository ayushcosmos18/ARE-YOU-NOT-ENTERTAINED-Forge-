package com.ayush.deathrematch;

import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

@Mod(DeathRematchMod.MODID)
public class DeathRematchMod {
    public static final String MODID = "deathrematch";
    public static final Logger LOGGER = LogUtils.getLogger();

    public DeathRematchMod() {
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new RematchEvents());
        LOGGER.info("Death Rematch initialized (server-only mode).");
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        RematchCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        RematchManager.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        RematchSavedData data = RematchManager.data(event.getServer());
        if (data.state != RematchState.IDLE) {
            data.setDirty();
            LOGGER.info("Persisted active rematch state ({}) before server stop.", data.state);
        }
    }
}
