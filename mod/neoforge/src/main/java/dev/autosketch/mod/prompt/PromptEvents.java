package dev.autosketch.mod.prompt;

import dev.autosketch.mod.api.Autosketch;
import dev.autosketch.mod.api.AutosketchSetupEvent;
import dev.autosketch.mod.ui.UiNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * NeoForge's hook for {@link PromptModule} (common): its registration, and the player's request mode
 * ({@link PlayerModes}, 21, *Part A*): forgotten on server start, and sent to the client half as the
 * {@code mode} client action (through the UI relay) on every change and when the player joins.
 */
@EventBusSubscriber(modid = Autosketch.MOD_ID)
public final class PromptEvents {
    private PromptEvents() {}

    @SubscribeEvent
    static void setup(AutosketchSetupEvent e) {
        PromptModule.setup(e.setup());
        PlayerModes.setActions((p, action) -> UiNetwork.relay().sendAction(p, action));
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent ev) -> PlayerModes.reset());
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent ev) -> {
            if (ev.getEntity() instanceof ServerPlayer p) PlayerModes.sendTo(p);
        });
    }
}
