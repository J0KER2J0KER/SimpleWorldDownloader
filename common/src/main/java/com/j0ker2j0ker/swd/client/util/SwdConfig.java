package com.j0ker2j0ker.swd.client.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.j0ker2j0ker.swd.client.Swd;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public class SwdConfig {

    public static final int RENDER_DISTANCE_SAVE_DISTANCE = 33;
    public static final int MAX_CHUNK_SAVE_DISTANCE = 32;

    public enum NotificationMode {
        ACTIONBAR,
        BOSSBAR,
        OFF
    }

    public enum ChunkMapMode {
        OFF,
        WHILE_DOWNLOADING,
        ALWAYS
    }

    public String saveWorldTo = "";
    public boolean zipAfterDownload = true;
    public String lastWorldFolder = "";
    public boolean autoDownload = false;
    public boolean stopSavingOnDeath = false;
    public boolean resumeDownloads = true;
    public NotificationMode notificationMode = NotificationMode.ACTIONBAR;
    public ChunkMapMode chunkMapMode = ChunkMapMode.WHILE_DOWNLOADING;
    public boolean includeEntities = true;
    public boolean includeScoreboard = true;
    public boolean includePlayerData = true;
    public boolean includeResourcePacks = true;
    public boolean lockUntradedVillagers = false;
    public int chunkResaveDelaySeconds = 0;
    public int saveDistance = RENDER_DISTANCE_SAVE_DISTANCE;

    private static final Gson GSON =
            new GsonBuilder().setPrettyPrinting().create();

    private static transient Path path;

    public static SwdConfig load(Path configDir) {
        path = configDir.resolve("SimpleWorldDownloader.json");
        if (!Files.exists(path)) return new SwdConfig();

        String json;
        try {
            json = Files.readString(path);
        } catch (IOException e) {
            Swd.LOGGER.warn("Could not read config {}, using defaults", path, e);
            return new SwdConfig();
        }

        SwdConfig loaded = null;
        try {
            loaded = GSON.fromJson(json, SwdConfig.class);
        } catch (JsonParseException e) {
            Swd.LOGGER.warn("Config {} is invalid, using defaults", path, e);
            backupBrokenConfig();
        }
        if (loaded == null) loaded = new SwdConfig();
        loaded.normalize();
        return loaded;
    }

    private void normalize() {
        if (notificationMode == null) notificationMode = NotificationMode.ACTIONBAR;
        if (chunkMapMode == null) chunkMapMode = ChunkMapMode.WHILE_DOWNLOADING;
        if (saveWorldTo == null) saveWorldTo = "";
        if (lastWorldFolder == null) lastWorldFolder = "";
        if (saveDistance < 0) saveDistance = 0;
        if (saveDistance > RENDER_DISTANCE_SAVE_DISTANCE) saveDistance = RENDER_DISTANCE_SAVE_DISTANCE;
    }

    private static void backupBrokenConfig() {
        try {
            Files.copy(path, path.resolveSibling("SimpleWorldDownloader.json.bak"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Swd.LOGGER.warn("Could not back up invalid config {}", path, e);
        }
    }

    public void rememberWorldFolder(Path worldFolder) {
        if (worldFolder == null) return;
        String folder = worldFolder.toAbsolutePath().normalize().toString();
        if (folder.equals(lastWorldFolder)) return;
        lastWorldFolder = folder;
        save();
    }

    public void save() {
        if (path == null) return;
        try {
            Files.writeString(path, GSON.toJson(this));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
