package com.typeomega.qa;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

import com.typeomega.lib.lang.TrLanguageProvider;
import com.typeomega.qa.perf.factory.ClientFrameBench;
import com.typeomega.qa.perf.factory.FactoryBenchCommand;
import com.typeomega.qa.spi.OmegaQaBootstrap;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Omega QA: GameTest DSL, rigs, sweeps, reports, perf benches and the QA wand for the Type Omega mods. Loaded only in
 * dev, CI and test packs; players never need it.
 */
@Mod(OmegaQA.MOD_ID)
@SuppressWarnings("removal")
public final class OmegaQA {

    public static final String MOD_ID = "omegaqa";
    public static final Logger LOGGER = LogManager.getLogger("Omega QA");

    public OmegaQA() {
        OmegaQaBootstrap.init();
        MinecraftForge.EVENT_BUS.addListener(FactoryBenchCommand::register);
        MinecraftForge.EVENT_BUS.addListener(FactoryBenchCommand::onServerTick);
        com.typeomega.qa.staged.StagedCommand.init(MinecraftForge.EVENT_BUS);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientFrameBench.init();
            com.typeomega.qa.perf.client.ClientBenchProbe.init();
        }
        FMLJavaModLoadingContext.get().getModEventBus().addListener(OmegaQA::gatherData);
    }

    private static void gatherData(GatherDataEvent event) {
        TrLanguageProvider.addAll(event, MOD_ID, MOD_ID + ".", true);
    }
}
