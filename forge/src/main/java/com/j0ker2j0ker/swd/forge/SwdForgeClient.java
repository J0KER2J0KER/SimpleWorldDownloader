package com.j0ker2j0ker.swd.forge;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.download.SaveManager;
import com.j0ker2j0ker.swd.client.download.WorldZipper;
import com.j0ker2j0ker.swd.client.screen.SwdConfigScreen;
import com.j0ker2j0ker.swd.client.util.SwdBossBar;
import com.j0ker2j0ker.swd.client.util.SwdChunkMap;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.resources.Identifier;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.overlay.ForgeLayeredDraw;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.ModContainer;

public final class SwdForgeClient {

    private SwdForgeClient() {}

    public static void register(ModContainer modContainer) {
        modContainer.registerExtensionPoint(
                ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((container, parent) -> new SwdConfigScreen(parent))
        );

        ClientPlayerNetworkEvent.LoggingIn.BUS.addListener(SwdForgeClient::onLoggingIn);
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> {
            SaveManager.stop();
            SwdChunkMap.clear();
        });
        ScreenEvent.Closing.BUS.addListener(event -> SaveManager.onScreenClosed(event.getScreen()));
        PlayerInteractEvent.RightClickBlock.BUS.addListener(event -> {
            if (event.getEntity().level().isClientSide()) {
                SaveManager.lastClicked = event.getPos();
            }
        });
        PlayerInteractEvent.EntityInteractSpecific.BUS.addListener(event -> {
            if (event.getEntity().level().isClientSide()) {
                SaveManager.lastClicked = event.getTarget();
                SaveManager.onEntityInteract(event.getTarget());
            }
        });
        AddGuiOverlayLayersEvent.BUS.addListener(SwdForgeClient::addBossBarLayer);
        RegisterClientCommandsEvent.BUS.addListener(SwdForgeClient::registerCommands);
        GameShuttingDownEvent.BUS.addListener(event -> stopAndSave());
    }

    private static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (SaveManager.isSaving) {
            SaveManager.stop();
            SaveManager.start();
        } else if (Swd.CONFIG.autoDownload && !Minecraft.getInstance().isLocalServer()) {
            SaveManager.start();
        }
    }

    private static void addBossBarLayer(AddGuiOverlayLayersEvent event) {
        Identifier name = Identifier.fromNamespaceAndPath(Swd.MOD_ID, "bossbar");
        event.getLayeredDraw().addAbove(
                ForgeLayeredDraw.PRE_SLEEP_STACK,
                name,
                ForgeLayeredDraw.BOSS_OVERLAY,
                (graphics, deltaTracker) -> {
                    Minecraft client = Minecraft.getInstance();
                    SwdBossBar.render(graphics, client.font, client.getWindow().getGuiScaledWidth());
                    SwdChunkMap.render(graphics, client);
                }
        );
    }

    private static void registerCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("swd").then(Commands.literal("config").executes(context -> {
                    Minecraft.getInstance().execute(() -> Minecraft.getInstance().setScreenAndShow(
                            new SwdConfigScreen(Minecraft.getInstance().gui.screen())
                    ));
                    return 1;
                }))
        );
    }

    private static void stopAndSave() {
        WorldZipper.beginGameShutdown();
        SaveManager.stop();
        SwdChunkMap.clear();
        Swd.CONFIG.save();

        if (SaveManager.saveThread != null && SaveManager.saveThread.isAlive()) {
            try {
                SaveManager.saveThread.join(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
