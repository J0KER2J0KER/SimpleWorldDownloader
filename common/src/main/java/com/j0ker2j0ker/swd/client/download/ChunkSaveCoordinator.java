package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.util.SwdChunkMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.client.multiplayer.ClientLevel;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

final class ChunkSaveCoordinator {
    private ChunkSaveCoordinator() {}

    static void saveChunksAround(int radius) {
        saveChunksAround(radius, false);
    }

    static void saveChunksAround(int radius, boolean touchOnResume) {
        ClientLevel world = SaveManager.mc.level;

        if (world == null || SaveManager.mc.player == null) return;

        if (SaveManager.isSaveDistanceLimited()) {
            radius = Math.min(radius, SaveManager.getSaveDistance());
        }

        int playerChunkX = SaveManager.mc.player.chunkPosition().x();
        int playerChunkZ = SaveManager.mc.player.chunkPosition().z();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int chunkX = playerChunkX + dx;
                int chunkZ = playerChunkZ + dz;

                LevelChunk chunk = world.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk != null && !chunk.isEmpty()) {
                    if (!SaveManager.isResumingExistingWorld || touchOnResume) {
                        touchChunk(chunk.getPos(), world.dimension());
                    }
                    saveChunkToRegion(SaveManager.path, chunk, false, world.dimension());
                }
            }
        }
    }

    static void saveChunkToRegion(Path worldFolder, LevelChunk wc, boolean showMessage, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) {
        if (wc.isEmpty()) return;

        String dedupKey = packChunkDimKey(wc.getPos(), dimension);

        // Dedup: skip if this exact chunk+dimension is already queued
        if (!SaveManager.queuedChunks.add(dedupKey)) {
            return; // already queued, skip
        }
        if (SaveManager.saveQueue.size() >= SaveManager.MAX_QUEUE_SIZE) {
            SaveManager.queuedChunks.remove(dedupKey);
            if (showMessage)
                SaveManager.printStatus(Component.translatable("swd.status.queue_full", wc.getPos().toString()).withStyle(ChatFormatting.RED));
            return;
        }

        CompoundTag blockNbt = EntityDataSerializer.buildChunkNbt(wc);
        CompoundTag entityNbt = EntityDataSerializer.buildEntityChunkNbt(wc);

        SaveManager.saveQueue.add(new SaveManager.ChunkSaveTask(wc.getPos(), blockNbt, entityNbt, dimension,
                SaveManager.isResumingExistingWorld, SaveManager.touchedChunks.contains(dedupKey)));
        SwdChunkMap.markChunk(dimension, wc);

        // Detect dimension change: when player enters a new dimension, trigger a batch save.
        // Update SaveManager.lastSavedDimension BEFORE saveChunksAround to prevent re-entrant triggering.
        var previousDim = SaveManager.lastSavedDimension;
        SaveManager.lastSavedDimension = dimension;

        if (previousDim != null && dimension != null && previousDim != dimension) {
            int dimensionRadius = SaveManager.isSaveDistanceLimited() ? SaveManager.getSaveDistance() : 6;
            saveChunksAround(dimensionRadius);
        }

        if (SaveManager.saveThread == null || !SaveManager.saveThread.isAlive()) {
            SaveManager.saveThread = new Thread(() -> ChunkSaveQueue.process(worldFolder));
            SaveManager.saveThread.start();
        }

        if (showMessage) {
            SaveManager.printStatus(Component.translatable("swd.status.saving_chunk", wc.getPos().toString()).withStyle(ChatFormatting.GREEN));
        }
    }

    static void scheduleDelayedChunkResave(int chunkX, int chunkZ,
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) {
        int delaySeconds = Math.max(0, Math.min(5, Swd.CONFIG.chunkResaveDelaySeconds));
        if (!SaveManager.isSaving || delaySeconds == 0 || SaveManager.mc.level == null || SaveManager.mc.isLocalServer() || SaveManager.mc.getCurrentServer() == null) return;
        if (!SaveManager.isWithinSaveDistance(chunkX, chunkZ)) return;

        ChunkPos pos = new ChunkPos(chunkX, chunkZ);
        String key = packChunkDimKey(pos, dimension);
        if (!SaveManager.pendingDelayedResaves.add(key)) return;
        long session = SaveManager.saveSessionId;
        ClientLevel expectedLevel = SaveManager.mc.level;
        Path expectedPath = SaveManager.path;

        SaveManager.delayedResaveExecutor.schedule(() -> SaveManager.mc.execute(() -> {
            SaveManager.pendingDelayedResaves.remove(key);
            if (!SaveManager.isSaving || session != SaveManager.saveSessionId || SaveManager.mc.level != expectedLevel || SaveManager.path != expectedPath
                    || SaveManager.mc.level == null || !dimension.equals(SaveManager.mc.level.dimension())) return;
            if (!SaveManager.isWithinSaveDistance(chunkX, chunkZ)) return;
            LevelChunk current = SaveManager.mc.level.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (current != null && !current.isEmpty()) {
                SaveManager.queuedChunks.remove(key);
                saveChunkToRegion(expectedPath, current, false, dimension);
            }
        }), delaySeconds, TimeUnit.SECONDS);
    }

    static void touchChunk(ChunkPos pos, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim) {
        SaveManager.touchedChunks.add(packChunkDimKey(pos, dim));
    }

    static String packChunkDimKey(ChunkPos pos, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim) {
        String dimId = dim != null ? dim.identifier().toString() : "minecraft:overworld";
        return dimId + "|" + pos.x() + "," + pos.z();
    }
}
