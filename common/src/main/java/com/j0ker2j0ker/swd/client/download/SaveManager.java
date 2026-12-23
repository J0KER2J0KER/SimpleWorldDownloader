package com.j0ker2j0ker.swd.client.download;

import com.google.gson.JsonObject;
import com.j0ker2j0ker.swd.client.Swd;
import com.mojang.serialization.DynamicOps;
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

    static final int DATA_VERSION = 5136;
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
    static boolean isResumingExistingWorld = false;
    public static String name;
    public static Path path;

    static HashMap<BlockPos, List<ItemStack>> cacheBlockInventories;
    static HashMap<BlockPos, CompoundTag> cacheLecterns;
    static HashMap<UUID, List<ItemStack>> cacheEntityInventories;
    static HashMap<UUID, CompoundTag> cacheEntityOverrides;
    static HashMap<BlockPos, CompoundTag> blockEntitySnapshots;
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
        isSaving = true;
        saveSessionId++;

        WorldSessionFiles.determineWorldName();
        path = mc.getLevelSource().getBaseDir().resolve(name);

        WorldSessionFiles.setupWorldFolder();
        ScoreboardWriter.start();
        if (Swd.CONFIG.includePlayerData) {
            WorldSessionFiles.createPlayerDataFile();
        }

        cacheBlockInventories = new HashMap<>();
        cacheLecterns = new HashMap<>();
        cacheEntityInventories = new HashMap<>();
        cacheEntityOverrides = new HashMap<>();
        blockEntitySnapshots = new HashMap<>();
        interactedEntities = new HashSet<>();
        cachePlayerUuid = mc.player.getUUID();
        cachedStatsByType = new JsonObject();
        cachedAdvancements = new JsonObject();
        removedAdvancements = new HashSet<>();
        advancementsResetThisSession = false;
        statsDirty = false;
        advancementsDirty = false;
        lastMetaFlushTimeMs = 0L;
        lastSavedDimension = mc.level != null ? mc.level.dimension() : null;

        PlayerProgressTracker.bootstrapAdvancementsFromClientCache();

        if (isResumingExistingWorld) {
            printStatus(Component.translatable("swd.status.resume_saving").withStyle(ChatFormatting.GREEN));
            ChunkSaveCoordinator.saveChunksAround(mc.options.renderDistance().get() + 3, true);
        } else {
            printStatus(Component.translatable("swd.status.started_saving").withStyle(ChatFormatting.GREEN));
            saveChunksAround(mc.options.renderDistance().get() + 3);
        }
    }

    public static void stop() {
        if (!isSaving) return;
        ScoreboardWriter.stop();
        PlayerProgressTracker.flushPlayerMetaFiles(true);
        resaveLoadedChunks(mc.options.renderDistance().get() + 3);
        isSaving = false;

        if (Swd.CONFIG.includePlayerData) {
            WorldSessionFiles.createPlayerDataFile();
        }
        printStatus(Component.translatable("swd.status.stopped_saving").withStyle(ChatFormatting.RED));

        queuedChunks.clear();
        touchedChunks.clear();
        saveSessionId++;
        pendingDelayedResaves.clear();

        if (cacheBlockInventories != null) cacheBlockInventories.clear();
        if (cacheLecterns != null) cacheLecterns.clear();
        if (cacheEntityInventories != null) cacheEntityInventories.clear();
        if (cacheEntityOverrides != null) cacheEntityOverrides.clear();
        if (blockEntitySnapshots != null) blockEntitySnapshots.clear();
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
        isResumingExistingWorld = false;
    }

    public static void onScreenClosed(Screen screen) {
        ContainerInteractionHandler.onScreenClosed(screen);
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
        if (mc.level == null) return;
        LevelChunk wc = mc.level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (wc != null) {
            ChunkSaveCoordinator.touchChunk(wc.getPos(), mc.level.dimension());
            // Clear dedup so that subsequent saveChunkNow calls with fresh
            // cache data (from onScreenClosed → cacheVillagerMerchantData,
            // handleBlockContainer, etc.) are not silently dropped.
            queuedChunks.remove(ChunkSaveCoordinator.packChunkDimKey(wc.getPos(), mc.level.dimension()));
            saveChunkToRegion(path, wc, false, mc.level.dimension());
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
    public static void saveChunkToRegion(Path folder, LevelChunk chunk, boolean showMessage, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) { ChunkSaveCoordinator.saveChunkToRegion(folder, chunk, showMessage, dimension); }
    public static void scheduleDelayedChunkResave(int x, int z, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension) { ChunkSaveCoordinator.scheduleDelayedChunkResave(x, z, dimension); }
    public static void printStatus(Component message) { WorldSessionFiles.printStatus(message); }

    static int[] uuidToIntArray(UUID uuid) {
        long most = uuid.getMostSignificantBits();
        long least = uuid.getLeastSignificantBits();
        return new int[]{(int) (most >> 32), (int) most, (int) (least >> 32), (int) least};
    }

    static record ChunkSaveTask(ChunkPos pos, CompoundTag blockNbt, CompoundTag entityNbt,
                                 net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                 boolean resuming, boolean touched) {
    }

}
