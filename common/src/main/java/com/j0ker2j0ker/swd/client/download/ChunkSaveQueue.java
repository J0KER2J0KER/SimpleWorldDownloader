package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import net.minecraft.nbt.CompoundTag;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

final class ChunkSaveQueue {
    private ChunkSaveQueue() {}

    static void process(Path worldFolder) {
        java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, RegionStorage> blockStorages = new java.util.HashMap<>();
        java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, RegionStorage> entityStorages = new java.util.HashMap<>();
        try {

            while (true) {
                SaveManager.ChunkSaveTask task = SaveManager.saveQueue.poll();
                if (task == null) {
                    if (!SaveManager.isSaving) {
                        break;
                    }
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }

                var dimKey = task.dimension() != null ? task.dimension() : net.minecraft.world.level.Level.OVERWORLD;

                RegionStorage blockStorage = blockStorages.computeIfAbsent(dimKey, dk -> {
                    String ns = dk.identifier().getNamespace();
                    String p = dk.identifier().getPath();
                    Path dir = worldFolder.resolve("dimensions").resolve(ns).resolve(p).resolve("region");
                    WorldSessionFiles.checkPathExists(dir);
                    return new RegionStorage(dir);
                });
                RegionStorage entityStorage = entityStorages.computeIfAbsent(dimKey, dk -> {
                    String ns = dk.identifier().getNamespace();
                    String p = dk.identifier().getPath();
                    Path dir = worldFolder.resolve("dimensions").resolve(ns).resolve(p).resolve("entities");
                    WorldSessionFiles.checkPathExists(dir);
                    return new RegionStorage(dir);
                });

                String dedupKey = ChunkSaveCoordinator.packChunkDimKey(task.pos(), task.dimension());
                boolean touched = SaveManager.touchedChunks.contains(dedupKey);
                boolean skipBlockWrite = false;
                boolean skipEntityWrite = false;
                CompoundTag oldBlockNbt = null;

                if (SaveManager.isResumingExistingWorld && !touched) {
                    try {
                        oldBlockNbt = blockStorage.read(task.pos(), task.dimension());
                        boolean hasRealBlockChunk = oldBlockNbt != null && !ChunkNbtMerger.isEmptyChunkNbt(oldBlockNbt);
                        skipBlockWrite = hasRealBlockChunk;
                    } catch (IOException ignored) {
                    }
                    try {
                        CompoundTag oldEntityNbt = entityStorage.read(task.pos(), task.dimension());
                        skipEntityWrite = oldEntityNbt != null && oldEntityNbt.getList("Entities")
                                .map(list -> !list.isEmpty()).orElse(false);
                    } catch (IOException ignored) {
                    }
                }

                if (!skipBlockWrite) {
                    CompoundTag finalBlockNbt = task.blockNbt();
                    if (SaveManager.isResumingExistingWorld && touched && task.blockNbt() != null) {
                        try {
                            CompoundTag mergeSource = oldBlockNbt != null ? oldBlockNbt : blockStorage.read(task.pos(), task.dimension());
                            boolean mergeSourceEmpty = mergeSource != null && ChunkNbtMerger.isEmptyChunkNbt(mergeSource);
                            if (mergeSource != null && !mergeSourceEmpty) {
                                finalBlockNbt = ChunkNbtMerger.mergeBlockChunkNbt(mergeSource, task.blockNbt());
                            }
                        } catch (IOException ignored) {
                        }
                    }
                    blockStorage.write(task.pos(), finalBlockNbt, task.dimension());
                }

                if (!skipEntityWrite) {
                    CompoundTag finalEntityNbt = task.entityNbt();
                    if (SaveManager.isResumingExistingWorld && touched && task.entityNbt() != null) {
                        try {
                            CompoundTag oldEntityNbt = entityStorage.read(task.pos(), task.dimension());
                            if (oldEntityNbt != null) {
                                finalEntityNbt = ChunkNbtMerger.mergeEntityChunkNbt(oldEntityNbt, task.entityNbt());
                            }
                        } catch (IOException ignored) {
                        }
                    }
                    entityStorage.write(task.pos(), finalEntityNbt, task.dimension());
                }

                // Remove from dedup set after successful write/skip
                SaveManager.queuedChunks.remove(ChunkSaveCoordinator.packChunkDimKey(task.pos(), task.dimension()));
            }
        } catch (IOException e) {
            Swd.LOGGER.error("Failed to process chunk save queue!", e);
        } finally {
            for (RegionStorage rs : blockStorages.values()) {
                try {
                    rs.close();
                } catch (Exception ignored) {
                }
            }
            for (RegionStorage rs : entityStorages.values()) {
                try {
                    rs.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
