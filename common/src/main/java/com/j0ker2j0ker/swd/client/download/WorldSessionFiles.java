package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.util.SwdBossBar;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PlayerDataStorage;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class WorldSessionFiles {
    private static final long STATUS_SUPPRESSION_MS = 5000L;
    private static volatile long statusSuppressedUntilMs;

    private WorldSessionFiles() {}

    static void setupWorldFolder() {
        try {
            if (!Files.exists(SaveManager.path)) {
                Files.createDirectories(SaveManager.path);
                WorldMetadataWriter.createLevelDat(SaveManager.path, SaveManager.name, SaveManager.mc.player, SaveManager.mc, SaveManager.path);

                if (SaveManager.mc.getCurrentServer() != null && SaveManager.mc.getCurrentServer().getIconBytes() != null) {
                    byte[] icon = SaveManager.mc.getCurrentServer().getIconBytes();
                    Path iconPath = SaveManager.path.resolve("icon.png");

                    try (FileOutputStream fos = new FileOutputStream(iconPath.toFile())) {
                        fos.write(icon);
                    }
                }
            }

            SwdWorldMarker.writeMarker(SaveManager.path);
        } catch (IOException e) {
            Swd.LOGGER.error("Can't create save directory or write icon!", e);
        }

        if (Swd.CONFIG.includeResourcePacks
                && Minecraft.getInstance().getCurrentServer() != null
                && Minecraft.getInstance().getCurrentServer().getResourcePackStatus().name().equalsIgnoreCase("ENABLED")) {
            Path packTempPath = Swd.resourcepack_locations;
            Path pathResourcepacks = SaveManager.path.resolve("resourcepacks");
            if (!Files.exists(pathResourcepacks)) {
                try {
                    Files.createDirectory(pathResourcepacks);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
            Path packTargetPath = pathResourcepacks.resolve("resources.zip");
            try {
                if (packTempPath != null) {
                    Files.copy(packTempPath, packTargetPath, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    static void determineWorldName() {
        SaveManager.isResumingExistingWorld = false;
        boolean allowResume = Swd.CONFIG.resumeDownloads;
        if (Swd.CONFIG.saveWorldTo.isEmpty()) {
            if (SaveManager.mc.getCurrentServer() != null) SaveManager.name = SaveManager.mc.getCurrentServer().ip.replaceAll("[\\\\/:*?\"<>|]", "_");
            else {
                if (SaveManager.mc.getSingleplayerServer() == null) SaveManager.name = "Replay Mod";
                else if (SaveManager.mc.getSingleplayerServer().getWorldData().getLevelName().equalsIgnoreCase("Replay"))
                    SaveManager.name = "Flashback";
                else SaveManager.name = SaveManager.mc.getSingleplayerServer().getWorldData().getLevelName().replaceAll("[\\\\/:*?\"<>|]", "_");
            }
            Path saves = SaveManager.mc.getLevelSource().getBaseDir();
            // Reuse existing SWD world: if a directory with the base name was already
            // saved by this mod, continue writing into it instead of creating a new one.
            if (allowResume && SwdWorldMarker.isMarked(saves.resolve(SaveManager.name))) {
                SaveManager.isResumingExistingWorld = true;
                return;
            }
            if (Files.exists(saves.resolve(SaveManager.name))) {
                int i = 1;
                while (Files.exists(saves.resolve(SaveManager.name + " " + i))) i++;
                SaveManager.name += " " + i;
            }
        } else {
            Path saves = SaveManager.mc.getLevelSource().getBaseDir();
            if (allowResume && SwdWorldMarker.isMarked(saves.resolve(Swd.CONFIG.saveWorldTo))) {
                SaveManager.isResumingExistingWorld = true;
            }
            SaveManager.name = Swd.CONFIG.saveWorldTo;
        }
    }

    static void createPlayerDataFile() {
        try (LevelStorageSource.LevelStorageAccess access =
                     LevelStorageSource.createDefault(SaveManager.mc.getLevelSource().getBaseDir()).createAccess(SaveManager.name)) {
            PlayerDataStorage playerStorage = access.createPlayerStorage();
            playerStorage.save(SaveManager.mc.player);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static void printStatus(Component msg) {
        printStatus(msg, false);
    }

    static void printWarningStatus(Component msg) {
        statusSuppressedUntilMs = System.currentTimeMillis() + STATUS_SUPPRESSION_MS;
        printStatus(msg, true);
    }

    static void printStatus(Component msg, boolean force) {
        if (!force && System.currentTimeMillis() < statusSuppressedUntilMs) return;
        switch (Swd.CONFIG.notificationMode) {
            case ACTIONBAR -> SaveManager.mc.gui.hud.setOverlayMessage(msg, false);
            case BOSSBAR -> SwdBossBar.show(msg);
            case OFF -> { /* no notification */ }
        }
    }

    static void clearStatusSuppression() {
        statusSuppressedUntilMs = 0L;
    }

    static void checkPathExists(Path path) {
        if (!Files.exists(path)) {
            try {
                Files.createDirectories(path);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
    }
}
