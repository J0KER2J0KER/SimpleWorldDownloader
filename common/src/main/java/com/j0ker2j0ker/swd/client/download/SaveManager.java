package com.j0ker2j0ker.swd.client.download;

import com.google.gson.JsonObject;
import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.util.SwdChunkMap;
import com.j0ker2j0ker.swd.client.util.SwdConfig;
import com.mojang.serialization.DynamicOps;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

public class SaveManager {

    static final int DATA_VERSION = SharedConstants.getCurrentVersion().dataVersion().version();
    static final int PLAYER_INVENTORY_SLOTS = 36;
    static final int DOUBLE_CHEST_SLOTS = 54;
    static final int SINGLE_CHEST_SLOTS = 27;
    static final int MAX_GOSSIP_REPUTATION = 700;
    static final long META_FLUSH_INTERVAL_MS = 5000L;
    static final Queue<ChunkSaveTask> saveQueue = new ConcurrentLinkedQueue<>();
    static final java.util.Set<String> queuedChunks = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static final java.util.Set<String> touchedChunks = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static final int MAX_QUEUE_SIZE = 4096;
    static final ScheduledExecutorService delayedResaveExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "SWD delayed chunk resave");
        thread.setDaemon(true);
        return thread;
    });
    static final java.util.Set<String> pendingDelayedResaves = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static volatile long saveSessionId;
    public static Thread saveThread = null;

    public static volatile boolean isSaving = false;
    static volatile net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> lastSavedDimension = null;
    static volatile ChunkPos lastPlayerChunkPos = null;
    static volatile net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> lastPlayerChunkDimension = null;
    static volatile int lastTrackedSaveDistance = -1;
    static boolean isResumingExistingWorld = false;
    public static String name;
    public static Path path;

    static HashMap<BlockPos, List<ItemStack>> cacheBlockInventories;
    static HashMap<BlockPos, CompoundTag> cacheLecterns;
    static HashMap<UUID, List<ItemStack>> cacheEntityInventories;
    static HashMap<UUID, CompoundTag> cacheEntityOverrides;
    static HashMap<BlockPos, int[]> cacheDisabledSlots;
    static List<ItemStack> cacheEnderItems;
    static final Map<UUID, UnloadedEntity> unloadedEntities = new HashMap<>();
    static java.util.Set<UUID> interactedEntities;
    static UUID cachePlayerUuid;
    static JsonObject cachedStatsByType;
    static JsonObject cachedAdvancements;
    static Set<String> removedAdvancements;
    static boolean advancementsResetThisSession;
    static boolean statsDirty;
    static boolean advancementsDirty;
    static long lastMetaFlushTimeMs;

    public static Object lastClicked;

    static final Minecraft mc = Minecraft.getInstance();
    static DynamicOps<Tag> ops;

    public static void toggle() {
        if (isSaving) stop();
        else start();
    }

    public static void start() {
        if (isSaving || mc.player == null) return;

        ops = Objects.requireNonNull(mc.level).registryAccess().createSerializationContext(NbtOps.INSTANCE);
        WorldSessionFiles.clearStatusSuppression();
        WorldSessionFiles.determineWorldName();
        Path newPath = mc.getLevelSource().getBaseDir().resolve(name);

        WorldZipper.onDownloadStarting(newPath);
        joinSaveThread(saveThread);

        path = newPath;
        isSaving = true;
        saveSessionId++;
        SwdChunkMap.onDownloadStarted();
        if (Swd.CONFIG != null) {
            Swd.CONFIG.rememberWorldFolder(path);
        }

        cacheEnderItems = null;
        unloadedEntities.clear();
        WorldSessionFiles.setupWorldFolder();
        DiskSpaceMonitor.start(saveSessionId);
        ScoreboardWriter.start();
        MapWriter.start();
        if (Swd.CONFIG.includePlayerData) {
            WorldSessionFiles.createPlayerDataFile();
        }

        cacheBlockInventories = new HashMap<>();
        cacheLecterns = new HashMap<>();
        cacheEntityInventories = new HashMap<>();
        cacheEntityOverrides = new HashMap<>();
        cacheDisabledSlots = new HashMap<>();
        interactedEntities = new HashSet<>();
        cachePlayerUuid = mc.getUser().getProfileId();
        cachedStatsByType = new JsonObject();
        cachedAdvancements = new JsonObject();
        removedAdvancements = new HashSet<>();
        advancementsResetThisSession = false;
        statsDirty = false;
        advancementsDirty = false;
        lastMetaFlushTimeMs = 0L;
        lastSavedDimension = mc.level != null ? mc.level.dimension() : null;
        lastPlayerChunkPos = mc.player != null ? mc.player.chunkPosition() : null;
        lastPlayerChunkDimension = mc.level != null ? mc.level.dimension() : null;
        lastTrackedSaveDistance = isSaveDistanceLimited() ? getSaveDistance() : -1;

        PlayerProgressTracker.bootstrapAdvancementsFromClientCache();

        int saveRadius = getSaveRadius();
        if (isResumingExistingWorld) {
            printStatus(Component.translatable("swd.status.resume_saving").withStyle(ChatFormatting.GREEN));
            DiskSpaceMonitor.checkNow(saveSessionId);
            ChunkSaveCoordinator.saveChunksAround(saveRadius, true);
        } else {
            printStatus(Component.translatable("swd.status.started_saving").withStyle(ChatFormatting.GREEN));
            DiskSpaceMonitor.checkNow(saveSessionId);
            saveChunksAround(saveRadius);
        }
    }

    private static void joinSaveThread(Thread thread) {
        if (thread == null || thread == Thread.currentThread()) return;
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    public static void stop() {
        DiskSpaceMonitor.stop();
        if (!isSaving) {
            SwdChunkMap.onDownloadStopped();
            return;
        }
        ScoreboardWriter.stop();
        MapWriter.stop();
        PlayerProgressTracker.flushPlayerMetaFiles(true);
        resaveLoadedChunks(getSaveRadius());
        Thread saveThreadForZip = saveThread;
        Path stoppedWorldFolder = path;
        String stoppedWorldName = name;
        isSaving = false;

        if (Swd.CONFIG.includePlayerData) {
            WorldSessionFiles.createPlayerDataFile();
        }
        WorldSessionFiles.printStatus(Component.translatable("swd.status.stopped_saving").withStyle(ChatFormatting.RED), true);
        WorldSessionFiles.clearStatusSuppression();

        queuedChunks.clear();
        touchedChunks.clear();
        saveSessionId++;
        pendingDelayedResaves.clear();

        if (cacheBlockInventories != null) cacheBlockInventories.clear();
        if (cacheLecterns != null) cacheLecterns.clear();
        if (cacheEntityInventories != null) cacheEntityInventories.clear();
        if (cacheEntityOverrides != null) cacheEntityOverrides.clear();
        if (cacheDisabledSlots != null) cacheDisabledSlots.clear();
        cacheEnderItems = null;
        unloadedEntities.clear();
        if (interactedEntities != null) interactedEntities.clear();
        cachePlayerUuid = null;
        cachedStatsByType = null;
        cachedAdvancements = null;
        removedAdvancements = null;
        advancementsResetThisSession = false;
        statsDirty = false;
        advancementsDirty = false;
        lastMetaFlushTimeMs = 0L;
        lastSavedDimension = null;
        lastPlayerChunkPos = null;
        lastPlayerChunkDimension = null;
        lastTrackedSaveDistance = -1;
        isResumingExistingWorld = false;
        SwdChunkMap.onDownloadStopped();
        if (Swd.CONFIG != null && stoppedWorldFolder != null) {
            Swd.CONFIG.rememberWorldFolder(stoppedWorldFolder);
            if (stoppedWorldName != null) {
                WorldZipper.onDownloadStopped(stoppedWorldFolder, stoppedWorldName, saveThreadForZip);
            }
        }
    }

    public static void onScreenClosed(Screen screen) {
        ContainerInteractionHandler.onScreenClosed(screen);
        if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>
                && mc.player != null && mc.player.containerMenu == mc.player.inventoryMenu) {
            lastClicked = null;
        }
    }

    public static void onEntityRemoved(int entityId) {
        if (!isSaving || mc.level == null || mc.player == null || mc.isLocalServer() || !Swd.CONFIG.includeEntities) return;
        net.minecraft.world.entity.Entity entity = mc.level.getEntity(entityId);
        if (entity == null || !entity.isAlive()) return;
        entity = entity.getRootVehicle();
        if (entity instanceof net.minecraft.world.entity.player.Player || !entity.isAlive()) return;
        if (entity instanceof net.minecraft.world.entity.projectile.Projectile
                || entity instanceof net.minecraft.world.entity.item.PrimedTnt
                || entity instanceof net.minecraft.world.entity.item.FallingBlockEntity) return;
        double dx = entity.getX() - mc.player.getX();
        double dz = entity.getZ() - mc.player.getZ();
        if (!mc.player.isDeadOrDying() && dx * dx + dz * dz <= 32 * 32) return;
        CompoundTag nbt = ChunkNbtWriter.saveEntityToNbt(entity);
        if (!nbt.contains("id")) return;
        EntityDataSerializer.applyCachedDataRecursive(nbt);
        unloadedEntities.putIfAbsent(entity.getUUID(), new UnloadedEntity(
                ChunkSaveCoordinator.packChunkDimKey(entity.chunkPosition(), mc.level.dimension()), nbt));
    }

    public static void onEntityAdded(UUID uuid) {
        unloadedEntities.remove(uuid);
    }

    public static void onRespawn() {
        if (!isSaving || mc.level == null || mc.isLocalServer()) return;
        resaveLoadedChunks(getSaveRadius());
    }

    /** Caches entity interaction data so it is retained in later chunk saves. */
    public static void onEntityInteract(net.minecraft.world.entity.Entity entity) {
        if (!isSaving || mc.level == null) return;

        UUID uuid = entity.getUUID();
        interactedEntities.add(uuid);

        // ItemFrame / GlowItemFrame: cache the displayed item
        if (entity instanceof net.minecraft.world.entity.decoration.ItemFrame frame) {
            ItemStack displayed = frame.getItem();
            if (!displayed.isEmpty()) {
                List<ItemStack> items = new ArrayList<>();
                items.add(displayed.copy());
                cacheEntityInventories.put(uuid, items);
                printStatus(Component.translatable("swd.status.itemframe_saved").withStyle(ChatFormatting.GREEN));
            }
        }

        saveChunkNow(entity.blockPosition());
    }

    public static int getSaveDistance() {
        if (Swd.CONFIG == null) return SwdConfig.RENDER_DISTANCE_SAVE_DISTANCE;
        return Math.max(0, Math.min(SwdConfig.RENDER_DISTANCE_SAVE_DISTANCE, Swd.CONFIG.saveDistance));
    }

    public static boolean isSaveDistanceLimited() {
        return getSaveDistance() <= SwdConfig.MAX_CHUNK_SAVE_DISTANCE;
    }

    public static int getSaveRadius() {
        if (isSaveDistanceLimited()) return getSaveDistance();
        return mc.options.renderDistance().get() + 3;
    }

    public static boolean isWithinSaveDistance(int chunkX, int chunkZ) {
        if (!isSaveDistanceLimited()) return true;
        if (mc.player == null) return false;
        ChunkPos center = mc.player.chunkPosition();
        int dx = Math.abs(chunkX - center.x());
        int dz = Math.abs(chunkZ - center.z());
        return Math.max(dx, dz) <= getSaveDistance();
    }

    public static boolean isWithinSaveDistance(ChunkPos pos) {
        return pos != null && isWithinSaveDistance(pos.x(), pos.z());
    }

    public static void tickChunkTracking() {
        if (!isSaving || mc.player == null || mc.level == null) return;

        ChunkPos current = mc.player.chunkPosition();
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = mc.level.dimension();
        ChunkPos previous = lastPlayerChunkPos;
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> previousDimension = lastPlayerChunkDimension;
        boolean sameChunk = current.equals(previous);
        boolean sameDimension = dimension.equals(previousDimension);

        lastPlayerChunkPos = current;
        lastPlayerChunkDimension = dimension;

        if (!isSaveDistanceLimited() || path == null) {
            lastTrackedSaveDistance = -1;
            return;
        }

        int radius = getSaveDistance();
        int previousRadius = lastTrackedSaveDistance;
        lastTrackedSaveDistance = radius;

        boolean radiusChanged = previousRadius >= 0 && previousRadius != radius;
        if (sameChunk && sameDimension && !radiusChanged) return;

        boolean dimensionChanged = previous == null || !sameDimension;
        boolean hasPreviousRegion = !dimensionChanged && previous != null && previousRadius >= 0;

        // Save chunks leaving the radius once more while they are still loaded.
        if (hasPreviousRegion) {
            for (int x = previous.x() - previousRadius; x <= previous.x() + previousRadius; x++) {
                for (int z = previous.z() - previousRadius; z <= previous.z() + previousRadius; z++) {
                    if (Math.max(Math.abs(x - current.x()), Math.abs(z - current.z())) <= radius) continue;
                    saveChunkNow(new ChunkPos(x, z).getWorldPosition(), true);
                }
            }
        }

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int chunkX = current.x() + dx;
                int chunkZ = current.z() + dz;
                if (hasPreviousRegion) {
                    int oldDx = Math.abs(chunkX - previous.x());
                    int oldDz = Math.abs(chunkZ - previous.z());
                    if (Math.max(oldDx, oldDz) <= previousRadius) continue;
                }
                LevelChunk chunk = mc.level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk != null && !chunk.isEmpty()) {
                    ChunkSaveCoordinator.touchChunk(chunk.getPos(), dimension);
                    saveChunkToRegion(path, chunk, true, dimension);
                }
            }
        }
    }

    private static void resaveLoadedChunks(int radius) {
        if (mc.level == null || mc.player == null) return;

        ChunkPos center = mc.player.chunkPosition();
        for (int x = center.x() - radius; x <= center.x() + radius; x++) {
            for (int z = center.z() - radius; z <= center.z() + radius; z++) {
                saveChunkNow(new ChunkPos(x, z).getWorldPosition());
            }
        }
    }

    public static void saveChunkNow(BlockPos pos) {
        saveChunkNow(pos, false);
    }

    public static void saveChunkNow(BlockPos pos, boolean showMessage) {
        if (mc.level == null) return;
        LevelChunk wc = mc.level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (wc != null) {
            ChunkSaveCoordinator.touchChunk(wc.getPos(), mc.level.dimension());
            // Clear dedup so that subsequent saveChunkNow calls with fresh
            // cache data (from onScreenClosed → cacheVillagerMerchantData,
            // handleBlockContainer, etc.) are not silently dropped.
            queuedChunks.remove(ChunkSaveCoordinator.packChunkDimKey(wc.getPos(), mc.level.dimension()));
            saveChunkToRegion(path, wc, showMessage, mc.level.dimension());
        }
    }

    public static void cacheAwardStatsPacket(ClientboundAwardStatsPacket packet) { PlayerProgressTracker.cacheAwardStatsPacket(packet); }
    public static void cacheAdvancementPacket(ClientboundUpdateAdvancementsPacket packet) { PlayerProgressTracker.cacheAdvancementPacket(packet); }

    public static CompoundTag buildEntityChunkNbt(LevelChunk chunk) {
        return EntityDataSerializer.buildEntityChunkNbt(chunk);
    }

    public static CompoundTag buildChunkNbt(LevelChunk chunk) {
        return EntityDataSerializer.buildChunkNbt(chunk);
    }

    public static void saveChunksAround(int radius) { ChunkSaveCoordinator.saveChunksAround(radius); }
    public static void tickScoreboard() { ScoreboardWriter.tick(); }
    public static void tickMaps() { MapWriter.tick(); }
    public static void saveChunkToRegion(Path folder, LevelChunk chunk, boolean showMessage, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) { ChunkSaveCoordinator.saveChunkToRegion(folder, chunk, showMessage, dimension); }
    public static void scheduleDelayedChunkResave(int x, int z, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) { ChunkSaveCoordinator.scheduleDelayedChunkResave(x, z, dimension); }
    public static void printStatus(Component message) { WorldSessionFiles.printStatus(message); }

    static int[] uuidToIntArray(UUID uuid) {
        long most = uuid.getMostSignificantBits();
        long least = uuid.getLeastSignificantBits();
        return new int[]{(int) (most >> 32), (int) most, (int) (least >> 32), (int) least};
    }

    record UnloadedEntity(String chunkKey, CompoundTag nbt) {}

    static record ChunkSaveTask(ChunkPos pos, CompoundTag blockNbt, CompoundTag entityNbt,
                                 net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                 boolean resuming, boolean touched) {
    }

}
