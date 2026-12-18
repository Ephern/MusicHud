package indi.etern.musichud.platform.mod.fabric.registry;

import indi.etern.musichud.client.interfaces.IClientEventService;
import indi.etern.musichud.client.interfaces.IKeyRegistryService;
import indi.etern.musichud.client.utils.HeldKeyGuard;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

import java.util.LinkedHashMap;

@SuppressWarnings("unused")
public class FabricKeyRegistryService implements IKeyRegistryService {
    private static volatile FabricKeyRegistryService instance;
    private final LinkedHashMap<KeyMapping, Runnable> bindings = new LinkedHashMap<>();
    private final HeldKeyGuard heldKeyGuard = new HeldKeyGuard();

    private FabricKeyRegistryService() {
        IClientEventService.getInstance().registerClientTickPost(() -> {
            bindings.forEach((mapping, runnable) ->
                    heldKeyGuard.run(mapping, !mapping.isDown(), ignored -> runnable.run()));
        });
    }

    @Override
    public void register(KeyMapping keyMapping, Runnable action) {
        bindings.put(keyMapping, action);
        KeyMappingHelper.registerKeyMapping(keyMapping);
    }

    public static FabricKeyRegistryService getInstance() {
        if (instance == null) {
            synchronized (FabricKeyRegistryService.class) {
                if (instance == null) {
                    instance = new FabricKeyRegistryService();
                }
            }
        }
        return instance;
    }
}
