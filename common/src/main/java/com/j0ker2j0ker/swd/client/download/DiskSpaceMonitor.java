package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

final class DiskSpaceMonitor {
    static final long LOW_DISK_SPACE_THRESHOLD = 1024 * 1024 * 1024;
    private static final long CHECK_INTERVAL_SECONDS = 30L;

    private static final Object LOCK = new Object();
    private static ScheduledExecutorService executor;
    private static long sessionId;
    private static boolean warned;
    private static boolean unknownLogged;

    private DiskSpaceMonitor() {
    }

    static void start(long newSessionId) {
        synchronized (LOCK) {
            shutdownExecutor();
            sessionId = newSessionId;
            warned = false;
            unknownLogged = false;
            executor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "SWD disk space monitor");
                thread.setDaemon(true);
                return thread;
            });
            executor.scheduleWithFixedDelay(
                    () -> checkSafely(newSessionId),
                    CHECK_INTERVAL_SECONDS,
                    CHECK_INTERVAL_SECONDS,
                    TimeUnit.SECONDS
            );
        }
    }

    static void checkNow(long expectedSessionId) {
        synchronized (LOCK) {
            if (executor == null) return;
            executor.execute(() -> checkSafely(expectedSessionId));
        }
    }

    static void stop() {
        synchronized (LOCK) {
            shutdownExecutor();
            sessionId = 0L;
            warned = false;
            unknownLogged = false;
        }
    }

    private static void shutdownExecutor() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    // An exception escaping a periodic task would silently cancel all further runs.
    private static void checkSafely(long expectedSessionId) {
        try {
            check(expectedSessionId);
        } catch (Exception e) {
            Swd.LOGGER.warn("Disk space check failed", e);
        }
    }

    private static void check(long expectedSessionId) {
        if (!isActive(expectedSessionId)) return;

        Path savePath = SaveManager.path;
        if (savePath == null) return;

        File directory = savePath.toFile();
        long totalSpace;
        long usableSpace;
        try {
            totalSpace = directory.getTotalSpace();
            if (totalSpace == 0L) {
                logUnknownSpaceOnce(expectedSessionId, savePath);
                return;
            }
            usableSpace = directory.getUsableSpace();
        } catch (SecurityException e) {
            logUnknownSpaceOnce(expectedSessionId, savePath, e);
            return;
        }

        synchronized (LOCK) {
            if (!isActiveLocked(expectedSessionId)) return;
            if (usableSpace >= LOW_DISK_SPACE_THRESHOLD) {
                warned = false;
                return;
            }
            if (warned) return;
            warned = true;
        }

        long freeMb = usableSpace / (1024L * 1024L);
        Swd.LOGGER.warn("Low disk space: only {} MB free in {}", freeMb, savePath);
        SaveManager.mc.execute(() -> {
            if (!SaveManager.isSaving || SaveManager.saveSessionId != expectedSessionId) return;
            WorldSessionFiles.printWarningStatus(Component.translatable("swd.status.low_disk_space", freeMb).withStyle(ChatFormatting.RED));
        });
    }

    private static boolean isActive(long expectedSessionId) {
        synchronized (LOCK) {
            return isActiveLocked(expectedSessionId);
        }
    }

    private static boolean isActiveLocked(long expectedSessionId) {
        return expectedSessionId == sessionId && SaveManager.isSaving;
    }

    private static void logUnknownSpaceOnce(long expectedSessionId, Path savePath) {
        synchronized (LOCK) {
            if (!isActiveLocked(expectedSessionId) || unknownLogged) return;
            unknownLogged = true;
        }
        Swd.LOGGER.warn("Cannot determine free disk space for {}", savePath);
    }

    private static void logUnknownSpaceOnce(long expectedSessionId, Path savePath, SecurityException e) {
        synchronized (LOCK) {
            if (!isActiveLocked(expectedSessionId) || unknownLogged) return;
            unknownLogged = true;
        }
        Swd.LOGGER.warn("Cannot determine free disk space for {}", savePath, e);
    }
}
