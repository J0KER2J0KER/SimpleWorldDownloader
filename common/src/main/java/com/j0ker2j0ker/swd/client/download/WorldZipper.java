package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.screen.WorldZipScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.system.MemoryUtil;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class WorldZipper {

    private static final DateTimeFormatter ZIP_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);
    private static final Object STATE_LOCK = new Object();
    private static final List<PackJob> JOBS = new ArrayList<>();
    private static final Set<Path> RESERVED_PATHS = new HashSet<>();
    private static final AtomicLong DIALOG_IDS = new AtomicLong();
    private static final Map<Long, Consumer<DialogResult>> DIALOG_HANDLERS =
            new ConcurrentHashMap<>();
    private static PackJob pendingPopupJob;
    private static Screen pendingPopupParent;
    private static volatile boolean gameClosing;
    private static boolean shutdownHookInstalled;
    private static volatile SDL_DialogFileCallback dialogCallback;

    private WorldZipper() {
    }

    public static void onDownloadStopped(Path worldFolder, String worldName, Thread saveThread) {
        if (Swd.CONFIG == null || !Swd.CONFIG.zipAfterDownload) return;
        if (worldFolder == null || worldName == null || gameClosing) return;

        Path normalizedFolder = worldFolder.toAbsolutePath().normalize();
        Path backupsDir = backupsDir();
        PackJob job;
        synchronized (STATE_LOCK) {
            if (gameClosing) return;
            installShutdownHookLocked();
            Path zipPath = allocateZipPathLocked(backupsDir, worldName);
            job = new PackJob(normalizedFolder, worldName, backupsDir, zipPath,
                    PackJob.State.PACKING, saveThread);
            JOBS.add(job);
            pendingPopupJob = job;
            pendingPopupParent = null;
        }
        job.startPacking();
    }

    public static void onDownloadStarting(Path newWorldFolder) {
        if (newWorldFolder == null) return;
        Path normalizedFolder = newWorldFolder.toAbsolutePath().normalize();
        List<PackJob> cancelled = new ArrayList<>();
        synchronized (STATE_LOCK) {
            for (PackJob job : JOBS) {
                if (!job.worldFolder.equals(normalizedFolder)) continue;
                if (job.cancelPacking()) {
                    cancelled.add(job);
                    if (pendingPopupJob == job) {
                        pendingPopupJob = null;
                        pendingPopupParent = null;
                    }
                }
            }
        }
        if (cancelled.isEmpty()) return;

        for (PackJob job : cancelled) {
            job.awaitPackingStop(2000L);
        }
    }

    public static void beginGameShutdown() {
        List<PackJob> jobs;
        synchronized (STATE_LOCK) {
            gameClosing = true;
            pendingPopupJob = null;
            pendingPopupParent = null;
            DIALOG_HANDLERS.clear();
            jobs = new ArrayList<>(JOBS);
        }
        for (PackJob job : jobs) {
            job.cancelForShutdown();
        }
        for (PackJob job : jobs) {
            job.awaitPackingStop(3000L);
            job.awaitCopyStop(1000L);
        }
    }

    public static void tick(Minecraft mc) {
        if (mc == null) return;
        Screen current = mc.gui.screen();
        if (!gameClosing && current instanceof WorldZipScreen zipScreen
                && zipScreen.getJob().getState() == PackJob.State.CANCELLED) {
            zipScreen.forceClose();
            current = mc.gui.screen();
        }
        PackJob job;
        Screen parent;
        synchronized (STATE_LOCK) {
            if (gameClosing) {
                pendingPopupJob = null;
                pendingPopupParent = null;
                return;
            }
            job = pendingPopupJob;
            if (job == null) return;
            if (job.getState() == PackJob.State.CANCELLED) {
                pendingPopupJob = null;
                pendingPopupParent = null;
                return;
            }
            if (pendingPopupParent == null
                    && mc.player != null
                    && mc.player.isDeadOrDying()
                    && !(current instanceof DeathScreen)) {
                return;
            }
            parent = pendingPopupParent != null ? pendingPopupParent : current;
            if (pendingPopupParent == null && parent instanceof WorldZipScreen oldPopup) {
                parent = oldPopup.getParentScreen();
            }
            pendingPopupJob = null;
            pendingPopupParent = null;
        }
        if (current instanceof WorldZipScreen zipScreen && zipScreen.getJob() == job) return;
        mc.setScreenAndShow(new WorldZipScreen(job, parent));
    }

    public static boolean canShareLastWorld() {
        // While downloading, the world folder is still being written to
        return !SaveManager.isSaving && lastWorldFolder() != null;
    }

    public static void shareLastWorld(Screen parent) {
        Path worldFolder = lastWorldFolder();
        if (worldFolder == null || SaveManager.isSaving) return;
        String worldName = worldFolder.getFileName() != null
                ? worldFolder.getFileName().toString() : "world";

        PackJob job;
        boolean startPacking = false;
        synchronized (STATE_LOCK) {
            if (gameClosing) return;
            installShutdownHookLocked();
            job = findReusableJobLocked(worldFolder);
            if (job == null) {
                Path existingZip = findLatestZip(worldFolder, worldName);
                if (existingZip != null) {
                    job = new PackJob(worldFolder, worldName, existingZip.getParent(), existingZip,
                            PackJob.State.READY, null);
                    JOBS.add(job);
                }
            }
            if (job == null) {
                Path backupsDir = backupsDir();
                Path zipPath = allocateZipPathLocked(backupsDir, worldName);
                job = new PackJob(worldFolder, worldName, backupsDir, zipPath,
                        PackJob.State.PACKING, SaveManager.saveThread);
                JOBS.add(job);
                startPacking = true;
            }
            pendingPopupJob = job;
            pendingPopupParent = parent;
        }
        if (startPacking) job.startPacking();
    }

    public static void requestShare(PackJob job) {
        if (job == null || gameClosing) return;
        if (!job.openDialog()) return;

        long dialogId = DIALOG_IDS.incrementAndGet();
        DIALOG_HANDLERS.put(dialogId, result -> {
            try {
                job.finishDialog(result.path(), result.error(), result.cancelled());
            } catch (Throwable t) {
                Swd.LOGGER.warn("Failed to handle folder selection for ZIP {}", job.zipPath, t);
            }
        });
        try {
            Minecraft mc = Minecraft.getInstance();
            String location = mc.gameDirectory != null ? mc.gameDirectory.getAbsolutePath() : null;
            long windowHandle = mc.getWindow() != null ? mc.getWindow().handle() : 0L;
            SDL_DialogFileCallback callback = dialogCallback();
            SDLDialog.SDL_ShowOpenFolderDialog(callback, dialogId, windowHandle, location, false);
        } catch (Throwable t) {
            DIALOG_HANDLERS.remove(dialogId);
            job.dialogFailed(describeThrowable(t));
        }
    }

    private static SDL_DialogFileCallback dialogCallback() {
        SDL_DialogFileCallback callback = dialogCallback;
        if (callback != null) return callback;
        synchronized (STATE_LOCK) {
            if (dialogCallback == null) {
                dialogCallback = SDL_DialogFileCallback.create(WorldZipper::handleDialogCallback);
            }
            return dialogCallback;
        }
    }

    private static void handleDialogCallback(long userData, long fileList, int filter) {
        try {
            Consumer<DialogResult> handler = DIALOG_HANDLERS.remove(userData);
            if (handler == null) return;
            String chosenPath = null;
            String errorMessage = null;
            boolean cancelled = false;
            try {
                if (fileList == 0L) {
                    String sdlError = SDLError.SDL_GetError();
                    errorMessage = sdlError == null || sdlError.isBlank()
                            ? "Unknown SDL error" : sdlError;
                } else {
                    long first = MemoryUtil.memGetAddress(fileList);
                    if (first == 0L) {
                        cancelled = true;
                    } else {
                        chosenPath = MemoryUtil.memUTF8(first);
                    }
                }
            } catch (Throwable t) {
                errorMessage = describeThrowable(t);
            }
            handler.accept(new DialogResult(chosenPath, errorMessage, cancelled));
        } catch (Throwable t) {
            Swd.LOGGER.warn("Failed to process ZIP folder dialog result", t);
        }
    }

    private record DialogResult(String path, String error, boolean cancelled) {
    }

    private static Path backupsDir() {
        return Minecraft.getInstance().gameDirectory.toPath()
                .resolve("swd-backups")
                .toAbsolutePath()
                .normalize();
    }

    private static Path lastWorldFolder() {
        if (Swd.CONFIG == null || Swd.CONFIG.lastWorldFolder == null
                || Swd.CONFIG.lastWorldFolder.isEmpty()) {
            return null;
        }
        try {
            Path folder = Path.of(Swd.CONFIG.lastWorldFolder).toAbsolutePath().normalize();
            return Files.isDirectory(folder) ? folder : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static PackJob findReusableJobLocked(Path worldFolder) {
        for (int i = JOBS.size() - 1; i >= 0; i--) {
            PackJob job = JOBS.get(i);
            if (!job.worldFolder.equals(worldFolder)) continue;
            if (job.getState() == PackJob.State.PACKING) return job;
            if (job.getState() == PackJob.State.READY && isCurrentZip(job.zipPath, worldFolder)) {
                return job;
            }
        }
        return null;
    }

    // The marker is rewritten on every download start, so an older ZIP misses chunks
    private static boolean isCurrentZip(Path zip, Path worldFolder) {
        if (!Files.isRegularFile(zip)) return false;
        Path marker = worldFolder.resolve(SwdWorldMarker.FILE_NAME);
        if (!Files.exists(marker)) return true;
        try {
            return Files.getLastModifiedTime(zip).compareTo(Files.getLastModifiedTime(marker)) >= 0;
        } catch (IOException e) {
            return false;
        }
    }

    private static Path findLatestZip(Path worldFolder, String worldName) {
        Path backupsDir = backupsDir();
        if (!Files.isDirectory(backupsDir)) return null;
        // Exact timestamp match: a plain prefix would also pick up "<name>-other-...zip"
        Pattern zipName = Pattern.compile(Pattern.quote(sanitize(worldName))
                + "-\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}(-\\d+)?\\.zip");
        Path latest = null;
        long latestModified = Long.MIN_VALUE;
        try (var stream = Files.newDirectoryStream(backupsDir)) {
            for (Path path : stream) {
                String fileName = path.getFileName().toString();
                if (!zipName.matcher(fileName).matches()) continue;
                if (!isCurrentZip(path, worldFolder)) continue;
                long modified = Files.getLastModifiedTime(path).toMillis();
                if (latest == null || modified > latestModified
                        || (modified == latestModified
                        && fileName.compareTo(latest.getFileName().toString()) > 0)) {
                    latest = path;
                    latestModified = modified;
                }
            }
        } catch (IOException e) {
            Swd.LOGGER.warn("Could not search ZIP backups in {}", backupsDir, e);
        }
        return latest == null ? null : latest.toAbsolutePath().normalize();
    }

    private static Path allocateZipPathLocked(Path backupsDir, String worldName) {
        String safeName = sanitize(worldName);
        if (safeName.isBlank()) safeName = "world";
        String base = safeName + "-" + LocalDateTime.now().format(ZIP_TIME);
        String fileName = base + ".zip";
        int suffix = 2;
        while (true) {
            Path candidate = backupsDir.resolve(fileName);
            Path temp = candidate.resolveSibling(candidate.getFileName().toString() + ".tmp");
            if (!RESERVED_PATHS.contains(candidate)
                    && !Files.exists(candidate)
                    && !Files.exists(temp)) {
                RESERVED_PATHS.add(candidate);
                return candidate;
            }
            fileName = base + "-" + suffix + ".zip";
            suffix++;
        }
    }

    private static void releaseReservation(Path zipPath) {
        synchronized (STATE_LOCK) {
            RESERVED_PATHS.remove(zipPath);
        }
    }

    private static String sanitize(String name) {
        if (name == null) return "";
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private static void installShutdownHookLocked() {
        if (shutdownHookInstalled) return;
        shutdownHookInstalled = true;
        try {
            Runtime.getRuntime().addShutdownHook(
                    new Thread(WorldZipper::beginGameShutdown, "SWD ZIP shutdown"));
        } catch (IllegalStateException ignored) {
        }
    }

    private static String describeThrowable(Throwable t) {
        if (t == null) return "Unknown error";
        String message = t.getMessage();
        if (message != null && !message.isBlank()) return message;
        Throwable cause = t.getCause();
        if (cause != null && cause != t) {
            String causeMessage = cause.getMessage();
            if (causeMessage != null && !causeMessage.isBlank()) return causeMessage;
        }
        return t.getClass().getSimpleName();
    }

    public static final class PackJob {

        public enum State {
            PACKING,
            READY,
            ERROR,
            CANCELLED
        }

        private final Path worldFolder;
        private final String worldName;
        private final Path backupsDir;
        private final Path zipPath;
        private final Path tempPath;
        private final Thread saveThread;
        private final Object lock = new Object();
        private final Thread packingThread;
        private Thread copyThread;
        private volatile State state;
        private volatile String errorMessage;
        private volatile boolean cancelRequested;
        private volatile boolean dialogOpen;
        private volatile boolean copyInProgress;
        private volatile Path pendingShareDir;
        private volatile Path copiedTo;
        private volatile String shareErrorReason;
        private volatile boolean copyCancelRequested;

        private PackJob(Path worldFolder, String worldName, Path backupsDir, Path zipPath,
                        State initialState, Thread saveThread) {
            this.worldFolder = worldFolder;
            this.worldName = worldName;
            this.backupsDir = backupsDir;
            this.zipPath = zipPath;
            this.tempPath = initialState == State.PACKING
                    ? zipPath.resolveSibling(zipPath.getFileName().toString() + ".tmp")
                    : null;
            this.saveThread = saveThread;
            this.state = initialState;
            if (initialState == State.PACKING) {
                this.packingThread = new Thread(this::pack, "SWD ZIP pack");
                this.packingThread.setDaemon(true);
            } else {
                this.packingThread = null;
            }
        }

        public State getState() {
            return state;
        }

        public Path getZipPath() {
            return zipPath;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public boolean isDialogOpen() {
            return dialogOpen;
        }

        public boolean isCopyInProgress() {
            return copyInProgress;
        }

        public boolean isCopyPending() {
            return pendingShareDir != null;
        }

        public Path getCopiedTo() {
            return copiedTo;
        }

        public String getShareErrorReason() {
            return shareErrorReason;
        }

        public boolean isShareBusy() {
            return dialogOpen || copyInProgress || pendingShareDir != null;
        }

        public void clearShareFeedback() {
            synchronized (lock) {
                if (!copyInProgress && pendingShareDir == null) {
                    copiedTo = null;
                    shareErrorReason = null;
                }
            }
        }

        private void startPacking() {
            Thread thread = packingThread;
            if (thread == null) return;
            synchronized (lock) {
                if (state != State.PACKING || cancelRequested || gameClosing) return;
            }
            try {
                thread.start();
            } catch (Throwable t) {
                synchronized (lock) {
                    if (state == State.PACKING) {
                        state = State.ERROR;
                        errorMessage = describeThrowable(t);
                        pendingShareDir = null;
                    }
                }
                try {
                    Files.deleteIfExists(tempPath);
                } catch (IOException ignored) {
                }
                releaseReservation(zipPath);
                Swd.LOGGER.warn("Could not start ZIP packing thread for {}", worldFolder, t);
            }
        }

        private boolean cancelPacking() {
            synchronized (lock) {
                if (state != State.PACKING) return false;
                cancelRequested = true;
                state = State.CANCELLED;
                pendingShareDir = null;
            }
            Thread thread = packingThread;
            if (thread != null) thread.interrupt();
            return true;
        }

        private void cancelForShutdown() {
            Thread packThread;
            Thread copy;
            synchronized (lock) {
                if (state == State.PACKING) {
                    cancelRequested = true;
                    state = State.CANCELLED;
                }
                pendingShareDir = null;
                if (copyInProgress) copyCancelRequested = true;
                packThread = packingThread;
                copy = copyThread;
            }
            if (packThread != null && packThread.isAlive()) packThread.interrupt();
            if (copy != null && copy.isAlive()) copy.interrupt();
        }

        private void awaitPackingStop(long timeoutMs) {
            Thread thread = packingThread;
            if (thread == null || thread == Thread.currentThread()) return;
            try {
                thread.join(timeoutMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void awaitCopyStop(long timeoutMs) {
            Thread thread;
            synchronized (lock) {
                thread = copyThread;
            }
            if (thread == null || thread == Thread.currentThread()) return;
            try {
                thread.join(timeoutMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private boolean openDialog() {
            synchronized (lock) {
                if (gameClosing || dialogOpen || copyInProgress || pendingShareDir != null) {
                    return false;
                }
                if (state != State.PACKING && state != State.READY) return false;
                dialogOpen = true;
                copiedTo = null;
                shareErrorReason = null;
                return true;
            }
        }

        private void dialogFailed(String reason) {
            synchronized (lock) {
                dialogOpen = false;
                if (!gameClosing) {
                    copiedTo = null;
                    shareErrorReason = reason;
                }
            }
        }

        private void finishDialog(String chosenPath, String errorMessage, boolean cancelled) {
            Thread copyStart = null;
            synchronized (lock) {
                dialogOpen = false;
                if (gameClosing) return;
                if (errorMessage != null) {
                    copiedTo = null;
                    shareErrorReason = errorMessage;
                    return;
                }
                if (cancelled || chosenPath == null || chosenPath.isEmpty()) return;

                Path destination;
                try {
                    destination = Path.of(chosenPath);
                } catch (Exception e) {
                    copiedTo = null;
                    shareErrorReason = describeThrowable(e);
                    return;
                }
                if (!Files.isDirectory(destination)) {
                    copiedTo = null;
                    shareErrorReason = "Not a directory: " + destination;
                    return;
                }
                if (state == State.READY) {
                    copyStart = startCopyLocked(destination);
                } else if (state == State.PACKING) {
                    pendingShareDir = destination;
                } else {
                    copiedTo = null;
                    shareErrorReason = "ZIP is not available";
                }
            }
            if (copyStart != null) launchCopyThread(copyStart);
        }

        private Thread startCopyLocked(Path destinationDir) {
            if (copyInProgress || state != State.READY) return null;
            copyInProgress = true;
            copyCancelRequested = false;
            copiedTo = null;
            shareErrorReason = null;
            copyThread = new Thread(() -> copyZip(destinationDir), "SWD ZIP share copy");
            copyThread.setDaemon(true);
            return copyThread;
        }

        private Thread preparePendingCopyLocked() {
            if (pendingShareDir == null) return null;
            Path destination = pendingShareDir;
            pendingShareDir = null;
            return startCopyLocked(destination);
        }

        private void launchCopyThread(Thread thread) {
            if (thread == null) return;
            try {
                thread.start();
            } catch (Throwable t) {
                synchronized (lock) {
                    copyInProgress = false;
                    copyThread = null;
                    copiedTo = null;
                    shareErrorReason = describeThrowable(t);
                }
                Swd.LOGGER.warn("Could not start ZIP copy thread for {}", zipPath, t);
            }
        }

        private void pack() {
            boolean moved = false;
            Thread copyStart = null;
            try {
                if (saveThread != null && saveThread != Thread.currentThread()) {
                    saveThread.join();
                }
                checkCancelled();
                Files.createDirectories(backupsDir);
                if (!Files.isDirectory(worldFolder)) {
                    throw new IOException("World folder not found: " + worldFolder);
                }
                try (OutputStream fileOut = Files.newOutputStream(tempPath,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                     ZipOutputStream zipOut = new ZipOutputStream(
                             new BufferedOutputStream(fileOut), StandardCharsets.UTF_8)) {
                    writeWorld(zipOut);
                } catch (FileAlreadyExistsException e) {
                    throw new IOException("ZIP temporary file already exists: " + tempPath, e);
                }

                synchronized (lock) {
                    if (state == State.PACKING && !cancelRequested && !gameClosing) {
                        moveZip();
                        moved = true;
                        errorMessage = null;
                        state = State.READY;
                        copyStart = preparePendingCopyLocked();
                    } else if (state == State.PACKING) {
                        state = State.CANCELLED;
                    }
                }
            } catch (Throwable t) {
                boolean wasCancelled;
                synchronized (lock) {
                    wasCancelled = state == State.CANCELLED;
                    if (!wasCancelled) {
                        state = State.ERROR;
                        errorMessage = describeThrowable(t);
                    }
                    pendingShareDir = null;
                }
                if (!wasCancelled) {
                    Swd.LOGGER.warn("Failed to pack world {} into {}", worldFolder, zipPath, t);
                }
            } finally {
                if (!moved) {
                    try {
                        Files.deleteIfExists(tempPath);
                    } catch (IOException ignored) {
                    }
                }
                releaseReservation(zipPath);
            }
            if (copyStart != null) launchCopyThread(copyStart);
        }

        private void writeWorld(ZipOutputStream zipOut) throws IOException {
            String rootName = worldFolder.getFileName() != null
                    ? worldFolder.getFileName().toString() : "world";
            Files.walkFileTree(worldFolder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                        throws IOException {
                    checkCancelled();
                    Path relative = worldFolder.relativize(dir);
                    String relativeName = relative.toString().replace('\\', '/');
                    String entryName = relativeName.isEmpty()
                            ? rootName + "/"
                            : rootName + "/" + relativeName + "/";
                    zipOut.putNextEntry(new ZipEntry(entryName));
                    zipOut.closeEntry();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                        throws IOException {
                    if (!attrs.isRegularFile()) return FileVisitResult.CONTINUE;
                    if ("session.lock".equals(file.getFileName().toString())) {
                        return FileVisitResult.CONTINUE;
                    }
                    checkCancelled();
                    String relativeName = worldFolder.relativize(file).toString().replace('\\', '/');
                    zipOut.putNextEntry(new ZipEntry(rootName + "/" + relativeName));
                    try (InputStream in = Files.newInputStream(file)) {
                        byte[] buffer = new byte[65536];
                        int read;
                        while ((read = in.read(buffer)) >= 0) {
                            checkCancelled();
                            zipOut.write(buffer, 0, read);
                        }
                    }
                    zipOut.closeEntry();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                    throw exc;
                }
            });
        }

        private void moveZip() throws IOException {
            try {
                Files.move(tempPath, zipPath, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempPath, zipPath);
            }
        }

        private void checkCancelled() throws IOException {
            if (cancelRequested || gameClosing || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("ZIP packing cancelled");
            }
        }

        private void copyZip(Path destinationDir) {
            Path tempCopy = null;
            try {
                if (!Files.isDirectory(destinationDir)) {
                    throw new IOException("Destination is not a directory: " + destinationDir);
                }
                if (!Files.isRegularFile(zipPath)) {
                    throw new IOException("ZIP not found: " + zipPath);
                }
                String fileName = zipPath.getFileName().toString();
                int dot = fileName.lastIndexOf('.');
                String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
                String extension = dot > 0 ? fileName.substring(dot) : "";

                tempCopy = Files.createTempFile(destinationDir, "." + stem + "-", ".tmp");
                try (InputStream in = Files.newInputStream(zipPath);
                     OutputStream out = Files.newOutputStream(tempCopy,
                             StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        checkCopyCancelled();
                        out.write(buffer, 0, read);
                    }
                }
                checkCopyCancelled();

                Path result = null;
                int suffix = 0;
                while (result == null) {
                    Path candidate = suffix == 0
                            ? destinationDir.resolve(fileName)
                            : destinationDir.resolve(stem + " " + suffix + extension);
                    if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                        suffix++;
                        continue;
                    }
                    try {
                        Files.move(tempCopy, candidate);
                        tempCopy = null;
                        result = candidate;
                    } catch (FileAlreadyExistsException | DirectoryNotEmptyException e) {
                        suffix++;
                    }
                }

                synchronized (lock) {
                    copiedTo = result;
                    shareErrorReason = null;
                    copyInProgress = false;
                }
            } catch (Throwable t) {
                boolean wasCancelled;
                synchronized (lock) {
                    wasCancelled = copyCancelRequested || gameClosing;
                    if (!wasCancelled) {
                        copiedTo = null;
                        shareErrorReason = describeThrowable(t);
                    }
                    copyInProgress = false;
                }
                if (!wasCancelled) {
                    Swd.LOGGER.warn("Failed to copy ZIP {} to {}", zipPath, destinationDir, t);
                }
            } finally {
                if (tempCopy != null) {
                    try {
                        Files.deleteIfExists(tempCopy);
                    } catch (IOException ignored) {
                    }
                }
                synchronized (lock) {
                    if (copyThread == Thread.currentThread()) copyThread = null;
                    copyInProgress = false;
                }
            }
        }

        private void checkCopyCancelled() throws IOException {
            if (copyCancelRequested || gameClosing || Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("ZIP copy cancelled");
            }
        }
    }
}
