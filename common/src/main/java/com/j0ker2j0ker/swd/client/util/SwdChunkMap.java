package com.j0ker2j0ker.swd.client.util;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.download.SaveManager;
import com.j0ker2j0ker.swd.client.download.SwdWorldMarker;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class SwdChunkMap {

    private static final int RADIUS = 24;
    private static final int GRID = RADIUS * 2 + 1;
    private static final int CHUNK_SIZE = 16;
    private static final int CHUNK_BLOCKS = GRID * CHUNK_SIZE;
    private static final int MAP_SIZE = 128;
    private static final int MARGIN = 4;
    private static final int TOP = 4;
    private static final int TOP_WITH_EFFECTS = 54;
    private static final int HEADER_SIZE = 4096;
    private static final long REFRESH_INTERVAL_NANOS = 500_000_000L;
    private static final int TERRAIN_BUDGET_PER_TICK = 24;
    private static final int CEILING_CHUNK_COST = 4;

    private static final int TRANSPARENT_COLOR = 0x00000000;
    private static final int EARLIER_CHUNK_COLOR = 0x8000AA00;
    private static final int PLAYER_COLOR = 0xFFFFFFFF;
    private static final int NO_SURFACE = Integer.MIN_VALUE;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "SWD chunk map");
        thread.setDaemon(true);
        return thread;
    });
    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);
    private static final AtomicLong GENERATION = new AtomicLong();

    private static final Map<String, DimensionTerrain> TERRAIN = new HashMap<>();
    private static boolean terrainDirty = true;

    private static volatile Snapshot snapshot;
    private static long lastRequestNanos;
    private static String trackedDimension = "";
    private static String trackedServer = "";

    private static TextureResources mapTexture;
    private static int[] lastPixels;
    private static int lastBuiltCenterX = Integer.MIN_VALUE;
    private static int lastBuiltCenterZ = Integer.MIN_VALUE;
    private static String lastBuiltDimension = "";
    private static Path lastBuiltFolder;
    private static boolean lastBuiltDownloading;
    private static boolean lastBuiltReadAllowed;
    private static boolean lastBuiltResumeDownloads;
    private static Snapshot lastBuiltSnapshot;

    private SwdChunkMap() {
    }

    public static void markChunk(ResourceKey<Level> dimension, LevelChunk chunk) {
        if (!SaveManager.isSaving || chunk == null) return;
        Minecraft mc = Minecraft.getInstance();
        // Disconnect handlers may stop the download off the client thread
        if (!mc.isSameThread()) return;
        Level level = mc.level;
        if (level == null) return;

        String dimensionKey = dimension != null
                ? dimension.identifier().toString()
                : level.dimension().identifier().toString();
        ChunkPos pos = chunk.getPos();
        long key = chunkKey(pos.x(), pos.z());
        DimensionTerrain terrain = TERRAIN.computeIfAbsent(dimensionKey, ignored -> new DimensionTerrain());
        if (terrain.marked.add(key)) terrainDirty = true;
        boolean ceiling = level.dimensionType().hasCeiling();
        int playerY = mc.player != null ? mc.player.blockPosition().getY() : level.getMinY();
        terrain.pending.put(key, new PendingTerrain(level, chunk, pos.x(), pos.z(), ceiling, playerY));
    }

    /** Must clear immediately: SaveManager.start() marks chunks right after this call. */
    public static void onDownloadStarted() {
        clearTerrain();
    }

    public static void onDownloadStopped() {
        runOnClientThread(SwdChunkMap::clearStoppedTerrain);
    }

    public static void clear() {
        runOnClientThread(SwdChunkMap::clearOnClientThread);
    }

    // Minecraft.execute() also defers on the client thread while another task is running
    private static void runOnClientThread(Runnable action) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            action.run();
        } else {
            mc.execute(action);
        }
    }

    // A deferred clear must not wipe the marks of a newer download
    private static void clearStoppedTerrain() {
        if (!SaveManager.isSaving) clearTerrain();
    }

    private static void clearOnClientThread() {
        clearStoppedTerrain();
        GENERATION.incrementAndGet();
        snapshot = null;
        lastRequestNanos = 0L;
        trackedDimension = "";
        trackedServer = "";
        releaseTexture();
        resetBuiltState();
    }

    public static void render(GuiGraphicsExtractor graphics, Minecraft mc) {
        if (mc.level == null || mc.player == null) return;

        SwdConfig config = Swd.CONFIG;
        if (config == null) return;
        SwdConfig.ChunkMapMode mode = config.chunkMapMode;
        if (mode == null || mode == SwdConfig.ChunkMapMode.OFF) {
            dropSnapshotAndTexture();
            return;
        }

        if (mc.gui.hud.isHidden()) return;
        if (mc.debugEntries.isOverlayVisible()) return;

        Level level = mc.level;
        String dimensionKey = level.dimension().identifier().toString();
        String serverKey = mc.getCurrentServer() == null ? "" : mc.getCurrentServer().ip;
        if (!trackedServer.equals(serverKey)) {
            trackedServer = serverKey;
            snapshot = null;
            lastRequestNanos = 0L;
            GENERATION.incrementAndGet();
        }
        if (!trackedDimension.equals(dimensionKey)) {
            trackedDimension = dimensionKey;
            snapshot = null;
            lastRequestNanos = 0L;
            GENERATION.incrementAndGet();
        }

        boolean downloading = SaveManager.isSaving;
        Path folder;
        boolean checkMarker;
        if (downloading) {
            folder = SaveManager.path;
            checkMarker = false;
        } else if (mode == SwdConfig.ChunkMapMode.ALWAYS) {
            if (mc.getCurrentServer() == null) return;
            String name = config.saveWorldTo == null ? "" : config.saveWorldTo.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (name.isEmpty()) {
                name = mc.getCurrentServer().ip.replaceAll("[\\\\/:*?\"<>|]", "_");
            }
            try {
                folder = mc.getLevelSource().getBaseDir().resolve(name);
            } catch (RuntimeException e) {
                return;
            }
            checkMarker = true;
        } else {
            return;
        }

        boolean readAllowed = !checkMarker || config.resumeDownloads;

        Snapshot current = snapshot;
        if (current != null && !current.matches(folder, dimensionKey)) {
            snapshot = null;
            current = null;
            lastRequestNanos = 0L;
            GENERATION.incrementAndGet();
        }
        if (folder == null) {
            snapshot = null;
            current = null;
            GENERATION.incrementAndGet();
        } else if (readAllowed) {
            long now = System.nanoTime();
            if (now - lastRequestNanos >= REFRESH_INTERVAL_NANOS && IN_FLIGHT.compareAndSet(false, true)) {
                lastRequestNanos = now;
                ChunkPos center = mc.player.chunkPosition();
                long generation = GENERATION.get();
                Request request = new Request(
                        folder,
                        folder.resolve("dimensions")
                                .resolve(level.dimension().identifier().getNamespace())
                                .resolve(level.dimension().identifier().getPath())
                                .resolve("region"),
                        dimensionKey,
                        center.x(),
                        center.z(),
                        checkMarker,
                        config.resumeDownloads
                );
                try {
                    WORKER.execute(() -> {
                        try {
                            Snapshot built = buildSnapshot(request);
                            if (GENERATION.get() == generation) {
                                snapshot = built;
                            }
                        } finally {
                            IN_FLIGHT.set(false);
                        }
                    });
                } catch (RuntimeException e) {
                    IN_FLIGHT.set(false);
                }
            }
        }

        int centerX = mc.player.chunkPosition().x();
        int centerZ = mc.player.chunkPosition().z();
        Snapshot activeSnapshot = snapshot;
        DimensionTerrain terrain = TERRAIN.get(dimensionKey);

        boolean needsBuild = terrainDirty
                || mapTexture == null
                || lastBuiltCenterX != centerX
                || lastBuiltCenterZ != centerZ
                || !lastBuiltDimension.equals(dimensionKey)
                || !Objects.equals(lastBuiltFolder, folder)
                || lastBuiltDownloading != downloading
                || lastBuiltReadAllowed != readAllowed
                || lastBuiltResumeDownloads != config.resumeDownloads
                || lastBuiltSnapshot != activeSnapshot;
        if (needsBuild) {
            int[] pixels = buildPixels(
                    centerX,
                    centerZ,
                    terrain,
                    activeSnapshot,
                    folder,
                    dimensionKey,
                    downloading,
                    config.resumeDownloads
            );
            if (lastPixels == null || !Arrays.equals(lastPixels, pixels)) {
                uploadTexture(pixels);
                lastPixels = pixels;
            }
            terrainDirty = false;
            lastBuiltCenterX = centerX;
            lastBuiltCenterZ = centerZ;
            lastBuiltDimension = dimensionKey;
            lastBuiltFolder = folder;
            lastBuiltDownloading = downloading;
            lastBuiltReadAllowed = readAllowed;
            lastBuiltResumeDownloads = config.resumeDownloads;
            lastBuiltSnapshot = activeSnapshot;
        }

        int mapX = graphics.guiWidth() - MARGIN - MAP_SIZE;
        int mapY = mc.player.getActiveEffects().isEmpty() ? TOP : TOP_WITH_EFFECTS;

        if (mapTexture != null) {
            graphics.blit(mapTexture.textureView(), mapTexture.sampler(),
                    mapX, mapY, mapX + MAP_SIZE, mapY + MAP_SIZE,
                    0f, 1f, 0f, 1f);
        }

        int dotX = mapX + MAP_SIZE / 2;
        int dotY = mapY + MAP_SIZE / 2;
        graphics.fill(dotX - 1, dotY - 1, dotX + 2, dotY + 2, PLAYER_COLOR);
    }

    /** Samples queued chunks once per client tick, independent of HUD visibility. */
    public static void tick(Minecraft mc) {
        if (TERRAIN.isEmpty()) return;

        String currentDimension = mc.level != null
                ? mc.level.dimension().identifier().toString()
                : "";
        int centerX = mc.player != null ? mc.player.chunkPosition().x() : 0;
        int centerZ = mc.player != null ? mc.player.chunkPosition().z() : 0;

        int budget = TERRAIN_BUDGET_PER_TICK;
        while (budget > 0) {
            PendingSelection selection = selectNextPending(currentDimension, centerX, centerZ);
            if (selection == null) break;

            PendingTerrain pending = selection.pending;
            int cost = pending.ceiling ? CEILING_CHUNK_COST : 1;
            if (cost > budget) break;
            budget -= cost;

            selection.terrain.pending.remove(selection.key);
            int[] colors = sampleChunk(
                    pending.level,
                    pending.chunk,
                    pending.chunkX,
                    pending.chunkZ,
                    pending.ceiling,
                    pending.playerY,
                    pending.level.getMinY(),
                    pending.level.getMaxY()
            );
            int[] previous = selection.terrain.colors.put(selection.key, colors);
            if (previous == null || !Arrays.equals(previous, colors)) {
                terrainDirty = true;
            }
        }
    }

    private static PendingSelection selectNextPending(String currentDimension, int centerX, int centerZ) {
        DimensionTerrain current = TERRAIN.get(currentDimension);
        if (current != null && !current.pending.isEmpty()) {
            long bestKey = 0L;
            long bestDistance = Long.MAX_VALUE;
            PendingTerrain best = null;
            for (Map.Entry<Long, PendingTerrain> entry : current.pending.entrySet()) {
                PendingTerrain pending = entry.getValue();
                long dx = (long) pending.chunkX - centerX;
                long dz = (long) pending.chunkZ - centerZ;
                long distance = dx * dx + dz * dz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    bestKey = entry.getKey();
                    best = pending;
                }
            }
            if (best != null) {
                return new PendingSelection(current, bestKey, best);
            }
        }

        for (DimensionTerrain terrain : TERRAIN.values()) {
            if (!terrain.pending.isEmpty()) {
                Map.Entry<Long, PendingTerrain> entry = terrain.pending.entrySet().iterator().next();
                return new PendingSelection(terrain, entry.getKey(), entry.getValue());
            }
        }
        return null;
    }

    private static void clearTerrain() {
        TERRAIN.clear();
        terrainDirty = true;
    }

    private static void dropSnapshotAndTexture() {
        GENERATION.incrementAndGet();
        snapshot = null;
        lastRequestNanos = 0L;
        releaseTexture();
        resetBuiltState();
    }

    private static void resetBuiltState() {
        lastBuiltCenterX = Integer.MIN_VALUE;
        lastBuiltCenterZ = Integer.MIN_VALUE;
        lastBuiltDimension = "";
        lastBuiltFolder = null;
        lastBuiltDownloading = false;
        lastBuiltReadAllowed = false;
        lastBuiltResumeDownloads = false;
        lastBuiltSnapshot = null;
    }

    private static int[] sampleChunk(Level level, LevelChunk chunk, int chunkX, int chunkZ,
                                     boolean ceiling, int playerY, int minY, int maxY) {
        int[] heights = new int[CHUNK_SIZE * CHUNK_SIZE];
        int[] colors = new int[CHUNK_SIZE * CHUNK_SIZE];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int lz = 0; lz < CHUNK_SIZE; lz++) {
            for (int lx = 0; lx < CHUNK_SIZE; lx++) {
                heights[lx + lz * CHUNK_SIZE] = findSurfaceY(
                        chunk, chunkX, chunkZ, lx, lz, ceiling, playerY, minY, maxY, pos);
            }
        }

        int[] northRow = null;
        ChunkAccess northAccess = level.getChunk(chunkX, chunkZ - 1, ChunkStatus.FULL, false);
        if (northAccess instanceof LevelChunk northChunk) {
            northRow = new int[CHUNK_SIZE];
            for (int lx = 0; lx < CHUNK_SIZE; lx++) {
                northRow[lx] = findSurfaceY(
                        northChunk, chunkX, chunkZ - 1, lx, CHUNK_SIZE - 1,
                        ceiling, playerY, minY, maxY, pos);
            }
        }

        int bedrockColor = 0;
        if (ceiling) {
            MapColor bedrock = Blocks.BEDROCK.defaultBlockState().getMapColor(level, BlockPos.ZERO);
            if (bedrock == MapColor.NONE) bedrock = MapColor.STONE;
            bedrockColor = bedrock.calculateARGBColor(MapColor.Brightness.NORMAL);
        }

        int baseX = chunkX * CHUNK_SIZE;
        int baseZ = chunkZ * CHUNK_SIZE;

        for (int lz = 0; lz < CHUNK_SIZE; lz++) {
            for (int lx = 0; lx < CHUNK_SIZE; lx++) {
                int index = lx + lz * CHUNK_SIZE;
                int height = heights[index];
                if (height == NO_SURFACE) {
                    colors[index] = ceiling ? bedrockColor : TRANSPARENT_COLOR;
                    continue;
                }

                int worldX = baseX + lx;
                int worldZ = baseZ + lz;
                MapColor mapColor = null;
                for (int y = height; y >= minY; y--) {
                    pos.set(worldX, y, worldZ);
                    BlockState state = chunk.getBlockState(pos);
                    MapColor candidate = state.getMapColor(level, pos);
                    if (candidate != MapColor.NONE) {
                        mapColor = candidate;
                        break;
                    }
                }
                if (mapColor == null) {
                    colors[index] = ceiling ? bedrockColor : TRANSPARENT_COLOR;
                    continue;
                }

                int northHeight = lz > 0
                        ? heights[index - CHUNK_SIZE]
                        : (northRow != null ? northRow[lx] : height);
                MapColor.Brightness brightness;
                if (northHeight == NO_SURFACE || height == northHeight) {
                    brightness = MapColor.Brightness.NORMAL;
                } else if (height > northHeight) {
                    brightness = MapColor.Brightness.HIGH;
                } else {
                    brightness = MapColor.Brightness.LOW;
                }
                colors[index] = mapColor.calculateARGBColor(brightness);
            }
        }

        return colors;
    }

    private static int findSurfaceY(ChunkAccess chunk, int chunkX, int chunkZ, int lx, int lz,
                                    boolean ceiling, int playerY, int minY, int maxY,
                                    BlockPos.MutableBlockPos pos) {
        if (!ceiling) {
            int topY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
            return topY >= minY ? topY : NO_SURFACE;
        }

        int startY = Math.min(Math.max(playerY, minY), maxY);
        int worldX = chunkX * CHUNK_SIZE + lx;
        int worldZ = chunkZ * CHUNK_SIZE + lz;
        for (int y = startY; y >= minY; y--) {
            pos.set(worldX, y, worldZ);
            if (chunk.getBlockState(pos).isSolid()) {
                return y;
            }
        }
        return NO_SURFACE;
    }

    private static int[] buildPixels(int centerX, int centerZ, DimensionTerrain terrain,
                                     Snapshot current, Path folder, String dimensionKey,
                                     boolean downloading, boolean resumeDownloads) {
        int[] pixels = new int[MAP_SIZE * MAP_SIZE];
        boolean snapshotUsable = resumeDownloads
                && current != null
                && current.matches(folder, dimensionKey)
                && current.allowed;
        if ((!downloading || terrain == null) && !snapshotUsable) {
            return pixels;
        }

        int leftBlockX = (centerX - RADIUS) * CHUNK_SIZE;
        int leftBlockZ = (centerZ - RADIUS) * CHUNK_SIZE;

        for (int py = 0; py < MAP_SIZE; py++) {
            int blockZ = leftBlockZ + ((py * 2 + 1) * CHUNK_BLOCKS) / (MAP_SIZE * 2);
            int chunkZ = blockZ >> 4;
            int localZ = blockZ & 15;
            int rowOffset = py * MAP_SIZE;
            for (int px = 0; px < MAP_SIZE; px++) {
                int blockX = leftBlockX + ((px * 2 + 1) * CHUNK_BLOCKS) / (MAP_SIZE * 2);
                int chunkX = blockX >> 4;
                int localX = blockX & 15;

                long key = chunkKey(chunkX, chunkZ);
                int color = TRANSPARENT_COLOR;
                // Chunks of the running download are never green, even while their colors are pending
                if (downloading && terrain != null && terrain.marked.contains(key)) {
                    int[] chunkColors = terrain.colors.get(key);
                    if (chunkColors != null) {
                        color = chunkColors[localX + localZ * CHUNK_SIZE];
                    }
                } else if (snapshotUsable && current.isStored(chunkX, chunkZ)) {
                    color = EARLIER_CHUNK_COLOR;
                }
                pixels[rowOffset + px] = color;
            }
        }
        return pixels;
    }

    private static void uploadTexture(int[] pixels) {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, MAP_SIZE, MAP_SIZE, false);
        try {
            for (int y = 0; y < MAP_SIZE; y++) {
                int rowOffset = y * MAP_SIZE;
                for (int x = 0; x < MAP_SIZE; x++) {
                    image.setPixel(x, y, pixels[rowOffset + x]);
                }
            }
            if (mapTexture == null) {
                mapTexture = TextureResources.from2dImage(() -> "SWD chunk map", image);
            } else {
                CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
                image.writeToGpuTexture(encoder, mapTexture.texture());
            }
        } finally {
            image.close();
        }
    }

    private static void releaseTexture() {
        if (mapTexture != null) {
            mapTexture.close();
            mapTexture = null;
        }
        lastPixels = null;
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    private static Snapshot buildSnapshot(Request request) {
        boolean allowed = !request.checkMarker
                || (request.resumeDownloads && SwdWorldMarker.isMarked(request.folder));
        boolean[] stored = new boolean[GRID * GRID];

        if (allowed) {
            int minChunkX = request.centerX - RADIUS;
            int maxChunkX = request.centerX + RADIUS;
            int minChunkZ = request.centerZ - RADIUS;
            int maxChunkZ = request.centerZ + RADIUS;
            int minRegionX = minChunkX >> 5;
            int maxRegionX = maxChunkX >> 5;
            int minRegionZ = minChunkZ >> 5;
            int maxRegionZ = maxChunkZ >> 5;

            Map<Long, ByteBuffer> headers = new HashMap<>();
            for (int regionX = minRegionX; regionX <= maxRegionX; regionX++) {
                for (int regionZ = minRegionZ; regionZ <= maxRegionZ; regionZ++) {
                    Path file = request.regionDir.resolve("r." + regionX + "." + regionZ + ".mca");
                    ByteBuffer header = readHeader(file);
                    if (header != null) {
                        headers.put(packRegion(regionX, regionZ), header);
                    }
                }
            }

            if (!headers.isEmpty()) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    int chunkZ = request.centerZ + dz;
                    for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                        int chunkX = request.centerX + dx;
                        ByteBuffer header = headers.get(packRegion(chunkX >> 5, chunkZ >> 5));
                        if (header == null) continue;
                        int entry = ((chunkX & 31) + (chunkZ & 31) * 32) * 4;
                        if (header.getInt(entry) != 0) {
                            stored[(dx + RADIUS) + (dz + RADIUS) * GRID] = true;
                        }
                    }
                }
            }
        }

        return new Snapshot(
                request.folder,
                request.dimension,
                request.centerX,
                request.centerZ,
                allowed,
                stored
        );
    }

    private static ByteBuffer readHeader(Path file) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            ByteBuffer header = ByteBuffer.allocate(HEADER_SIZE);
            while (header.hasRemaining()) {
                int read = channel.read(header);
                if (read < 0) return null;
            }
            return header.flip();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static long packRegion(int regionX, int regionZ) {
        return ((long) regionX << 32) | (regionZ & 0xFFFFFFFFL);
    }

    private static final class DimensionTerrain {
        private final Set<Long> marked = new HashSet<>();
        private final Map<Long, int[]> colors = new HashMap<>();
        private final Map<Long, PendingTerrain> pending = new HashMap<>();
    }

    private static final class PendingTerrain {
        private final Level level;
        private final LevelChunk chunk;
        private final int chunkX;
        private final int chunkZ;
        private final boolean ceiling;
        private final int playerY;

        private PendingTerrain(Level level, LevelChunk chunk, int chunkX, int chunkZ,
                               boolean ceiling, int playerY) {
            this.level = level;
            this.chunk = chunk;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.ceiling = ceiling;
            this.playerY = playerY;
        }
    }

    private record PendingSelection(DimensionTerrain terrain, long key, PendingTerrain pending) {
    }

    private record Request(
            Path folder,
            Path regionDir,
            String dimension,
            int centerX,
            int centerZ,
            boolean checkMarker,
            boolean resumeDownloads
    ) {
    }

    private static final class Snapshot {
        private final Path folder;
        private final String dimension;
        private final int centerX;
        private final int centerZ;
        private final boolean allowed;
        private final boolean[] stored;

        private Snapshot(Path folder, String dimension, int centerX, int centerZ,
                         boolean allowed, boolean[] stored) {
            this.folder = folder;
            this.dimension = dimension;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.allowed = allowed;
            this.stored = stored;
        }

        private boolean matches(Path folder, String dimension) {
            return Objects.equals(this.folder, folder) && this.dimension.equals(dimension);
        }

        private boolean isStored(int chunkX, int chunkZ) {
            int dx = chunkX - centerX;
            int dz = chunkZ - centerZ;
            if (dx < -RADIUS || dx > RADIUS || dz < -RADIUS || dz > RADIUS) return false;
            return stored[(dx + RADIUS) + (dz + RADIUS) * GRID];
        }
    }
}
