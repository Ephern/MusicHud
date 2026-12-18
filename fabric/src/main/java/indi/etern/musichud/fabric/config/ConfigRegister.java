package indi.etern.musichud.fabric.config;

import fuzs.forgeconfigapiport.fabric.api.v6.ConfigRegistry;
import fuzs.forgeconfigapiport.fabric.fml.config.ModConfig;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.platform.mod.forgeConfig.config.ClientConfigDefinition;
import indi.etern.musichud.platform.mod.forgeConfig.config.ServerConfigDefinition;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;

public class ConfigRegister implements DedicatedServerModInitializer, ClientModInitializer {
    @Override
    public void onInitializeServer() {
        ConfigRegistry.INSTANCE.register(MusicHud.MOD_ID, ModConfig.Type.SYNCED, ServerConfigDefinition.configure.getRight());
    }

    @Override
    public void onInitializeClient() {
        ConfigRegistry.INSTANCE.register(MusicHud.MOD_ID, ModConfig.Type.LOCAL, ServerConfigDefinition.configure.getRight());
        ConfigRegistry.INSTANCE.register(MusicHud.MOD_ID, ModConfig.Type.CLIENT, ClientConfigDefinition.configure.getRight());
    }
}