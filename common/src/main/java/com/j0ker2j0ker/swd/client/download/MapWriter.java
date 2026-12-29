package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.mixin.ClientLevelAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

final class MapWriter {
    private static final long SAVE_INTERVAL_MS = 5000L;

    private static final Map<Integer, Integer> written = new HashMap<>();
    private static int lastId = -1;
    private static long lastSaveTimeMs;

    private MapWriter() {}

    static void start() {
        written.clear();
        lastSaveTimeMs = 0L;
        lastId = readLastId();
    }

    static void tick() {
        if (!SaveManager.isSaving) return;
        long now = System.currentTimeMillis();
        if (now - lastSaveTimeMs < SAVE_INTERVAL_MS) return;
        lastSaveTimeMs = now;
        save();
    }

    static void stop() {
        save();
        written.clear();
    }

    private static void save() {
        if (SaveManager.path == null || SaveManager.mc.level == null) return;
        Map<MapId, MapItemSavedData> maps = ((ClientLevelAccessor) SaveManager.mc.level).swd$getAllMapData();
        int highestId = lastId;
        for (Map.Entry<MapId, MapItemSavedData> entry : maps.entrySet()) {
            int id = entry.getKey().id();
            MapItemSavedData map = entry.getValue();
            int hash = Arrays.hashCode(map.colors);
            if (Integer.valueOf(hash).equals(written.get(id))) continue;
            try {
                Tag data = MapItemSavedData.CODEC.encodeStart(SaveManager.ops, map.locked()).getOrThrow();
                ScoreboardWriter.writeData(mapsFolder().resolve(id + ".dat"), data);
                written.put(id, hash);
                highestId = Math.max(highestId, id);
            } catch (Exception e) {
                Swd.LOGGER.error("Failed to save map {}", id, e);
            }
        }
        if (highestId == lastId) return;
        try {
            CompoundTag data = new CompoundTag();
            data.putInt("map", highestId);
            ScoreboardWriter.writeData(mapsFolder().resolve("last_id.dat"), data);
            lastId = highestId;
        } catch (IOException e) {
            Swd.LOGGER.error("Failed to save last map id", e);
        }
    }

    private static int readLastId() {
        Path file = mapsFolder().resolve("last_id.dat");
        if (!Files.exists(file)) return -1;
        try {
            return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompoundOrEmpty("data").getIntOr("map", -1);
        } catch (IOException e) {
            Swd.LOGGER.warn("Can't read last map id", e);
            return -1;
        }
    }

    private static Path mapsFolder() {
        return SaveManager.path.resolve("data").resolve("minecraft").resolve("maps");
    }
}
