package com.j0ker2j0ker.swd.client.download;

import com.google.gson.JsonObject;
import com.j0ker2j0ker.swd.client.Swd;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.stats.Stat;
import java.io.IOException;
import java.util.Map;
import java.util.HashSet;
import java.util.UUID;
import java.nio.file.Path;

final class PlayerProgressTracker {
    private PlayerProgressTracker() {}

    static void cacheAwardStatsPacket(ClientboundAwardStatsPacket packet) {
        if (!SaveManager.isSaving || SaveManager.path == null || SaveManager.mc.player == null || SaveManager.mc.isLocalServer() || SaveManager.mc.getCurrentServer() == null)
            return;
        if (SaveManager.cachedStatsByType == null) SaveManager.cachedStatsByType = new JsonObject();
        if (SaveManager.cachePlayerUuid == null) SaveManager.cachePlayerUuid = SaveManager.mc.getUser().getProfileId();

        boolean changed = false;
        for (Object2IntMap.Entry<Stat<?>> entry : packet.stats().object2IntEntrySet()) {
            Stat<?> stat = entry.getKey();
            String typeId = PlayerProgressStorage.getStatTypeId(stat);
            String valueId = PlayerProgressStorage.getStatValueId(stat);
            if (typeId == null || valueId == null) continue;

            JsonObject typeObject = PlayerProgressStorage.getOrCreateJsonObject(SaveManager.cachedStatsByType, typeId);
            int incomingValue = entry.getIntValue();
            int existingValue = PlayerProgressStorage.getInt(typeObject, valueId, Integer.MIN_VALUE);
            if (incomingValue > existingValue) {
                typeObject.addProperty(valueId, incomingValue);
                changed = true;
            }
        }

        if (changed) {
            SaveManager.statsDirty = true;
            maybeFlushPlayerMetaFiles();
        }
    }

    static void cacheAdvancementPacket(ClientboundUpdateAdvancementsPacket packet) {
        if (!SaveManager.isSaving || SaveManager.path == null || SaveManager.mc.player == null || SaveManager.mc.isLocalServer() || SaveManager.mc.getCurrentServer() == null)
            return;
        if (SaveManager.cachedAdvancements == null) SaveManager.cachedAdvancements = new JsonObject();
        if (SaveManager.removedAdvancements == null) SaveManager.removedAdvancements = new HashSet<>();
        if (SaveManager.cachePlayerUuid == null) SaveManager.cachePlayerUuid = SaveManager.mc.getUser().getProfileId();

        boolean changed = false;
        boolean hadProgressUpdates = !packet.progress().isEmpty();
        boolean hadRemovals = !packet.removed().isEmpty();

        if (packet.shouldReset()) {
            SaveManager.cachedAdvancements = new JsonObject();
            SaveManager.removedAdvancements.clear();
            SaveManager.advancementsResetThisSession = true;
            if (hadProgressUpdates || hadRemovals) {
                changed = true;
            }
        }

        for (Identifier removedId : packet.removed()) {
            String key = removedId.toString();
            SaveManager.cachedAdvancements.remove(key);
            SaveManager.removedAdvancements.add(key);
            changed = true;
        }

        packet.progress().forEach((advancementId, progress) -> {
            String key = advancementId.toString();
            JsonObject incoming = PlayerProgressStorage.buildAdvancementJson(progress);
            JsonObject existing = PlayerProgressStorage.getObject(SaveManager.cachedAdvancements, key);
            JsonObject merged = PlayerProgressStorage.mergeAdvancementObjects(existing, incoming);
            SaveManager.cachedAdvancements.add(key, merged);
            SaveManager.removedAdvancements.remove(key);
        });

        if (hadProgressUpdates) {
            changed = true;
        }

        if (changed) {
            SaveManager.advancementsDirty = true;
            maybeFlushPlayerMetaFiles();
        }
    }

    static void bootstrapAdvancementsFromClientCache() {
        if (!SaveManager.isSaving || SaveManager.mc.getConnection() == null || SaveManager.cachedAdvancements == null) return;

        try {
            ClientPacketListener connection = SaveManager.mc.getConnection();
            ClientAdvancements clientAdvancements = connection.getAdvancements();

            var progressField = ClientAdvancements.class.getDeclaredField("progress");
            progressField.setAccessible(true);

            Map<AdvancementHolder, AdvancementProgress> progressMap =
                    (Map<AdvancementHolder, AdvancementProgress>) progressField.get(clientAdvancements);

            if (progressMap == null || progressMap.isEmpty()) return;

            boolean seeded = false;
            for (Map.Entry<AdvancementHolder, AdvancementProgress> entry : progressMap.entrySet()) {
                AdvancementHolder holder = entry.getKey();
                AdvancementProgress progress = entry.getValue();
                if (holder == null || progress == null) continue;

                String key = holder.id().toString();
                JsonObject existing = PlayerProgressStorage.getObject(SaveManager.cachedAdvancements, key);
                JsonObject merged = PlayerProgressStorage.mergeAdvancementObjects(existing, PlayerProgressStorage.buildAdvancementJson(progress));
                SaveManager.cachedAdvancements.add(key, merged);
                seeded = true;
            }

            if (seeded) {
                SaveManager.advancementsDirty = true;
            }
        } catch (ReflectiveOperationException e) {
            Swd.LOGGER.warn("Failed to bootstrap advancements from client cache", e);
        }
    }

    static void maybeFlushPlayerMetaFiles() {
        flushPlayerMetaFiles(false);
    }

    static void flushPlayerMetaFiles(boolean force) {
        if ((!SaveManager.statsDirty && !SaveManager.advancementsDirty) && !force) return;
        if (SaveManager.path == null) return;

        long now = System.currentTimeMillis();
        if (!force && now - SaveManager.lastMetaFlushTimeMs < SaveManager.META_FLUSH_INTERVAL_MS) return;

        UUID targetPlayerUuid = SaveManager.cachePlayerUuid;
        if (targetPlayerUuid == null && SaveManager.mc.player != null) {
            targetPlayerUuid = SaveManager.mc.getUser().getProfileId();
        }
        if (targetPlayerUuid == null) return;

        Path playersPath = SaveManager.path.resolve("players");
        try {
            if (SaveManager.statsDirty || force) {
                PlayerProgressStorage.writeStatsFile(playersPath.resolve("stats").resolve(targetPlayerUuid + ".json"), SaveManager.cachedStatsByType, SaveManager.DATA_VERSION);
                SaveManager.statsDirty = false;
            }

            if (SaveManager.advancementsDirty || force) {
                PlayerProgressStorage.writeAdvancementsFile(playersPath.resolve("advancements").resolve(targetPlayerUuid + ".json"), SaveManager.cachedAdvancements, SaveManager.removedAdvancements, SaveManager.advancementsResetThisSession, SaveManager.DATA_VERSION);
                SaveManager.advancementsDirty = false;
            }

            SaveManager.lastMetaFlushTimeMs = now;
        } catch (IOException e) {
            Swd.LOGGER.error("Failed to write player advancement/stats files", e);
        }
    }
}
