package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import com.mojang.serialization.DataResult;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.ScoreboardSaveData;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

final class ScoreboardWriter {
    private static final long SAVE_INTERVAL_MS = 5000L;

    private static ScoreboardSaveData.Packed base = ScoreboardSaveData.Packed.EMPTY;
    private static ScoreboardSaveData.Packed lastNonEmptySnapshot;
    private static boolean active;
    private static boolean disabled;
    private static long lastSaveTimeMs;

    private ScoreboardWriter() {}

    static void start() {
        reset();
        if (!Swd.CONFIG.includeScoreboard) return;
        active = true;
        Path file = scoreboardFile();
        if (file == null || !Files.exists(file)) return;

        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            Tag data = root.get("data");
            if (data == null) {
                Swd.LOGGER.warn("Existing scoreboard.dat has no data tag; scoreboard will not be saved this session");
                disabled = true;
                return;
            }
            if (data instanceof ListTag list) {
                if (list.isEmpty()) {
                    base = ScoreboardSaveData.Packed.EMPTY;
                } else {
                    Swd.LOGGER.warn("Existing scoreboard.dat has an unsupported format; scoreboard will not be saved this session");
                    disabled = true;
                }
                return;
            }
            if (!(data instanceof CompoundTag)) {
                Swd.LOGGER.warn("Existing scoreboard.dat has an unreadable data tag; scoreboard will not be saved this session");
                disabled = true;
                return;
            }

            DataResult<ScoreboardSaveData.Packed> result = ScoreboardSaveData.Packed.CODEC.parse(SaveManager.ops, data);
            Optional<ScoreboardSaveData.Packed> parsed = result.result();
            if (parsed.isEmpty()) {
                Swd.LOGGER.warn("Failed to parse existing scoreboard.dat; scoreboard will not be saved this session: {}",
                        result.error().map(e -> e.message()).orElse("unknown error"));
                disabled = true;
                return;
            }
            base = parsed.get();
        } catch (Exception e) {
            Swd.LOGGER.warn("Failed to read existing scoreboard.dat; scoreboard will not be saved this session", e);
            disabled = true;
        }
    }

    static void tick() {
        if (!SaveManager.isSaving || !active || disabled || !Swd.CONFIG.includeScoreboard || SaveManager.path == null || SaveManager.mc.level == null) return;

        long now = System.currentTimeMillis();
        if (now - lastSaveTimeMs < SAVE_INTERVAL_MS) return;
        lastSaveTimeMs = now;

        try {
            saveSnapshot(captureSnapshot());
        } catch (Exception e) {
            Swd.LOGGER.error("Failed to save scoreboard", e);
        }
    }

    static void stop() {
        try {
            if (active && !disabled && Swd.CONFIG.includeScoreboard && SaveManager.path != null) {
                saveSnapshot(captureSnapshot());
            }
        } catch (Exception e) {
            Swd.LOGGER.error("Failed to save scoreboard on stop", e);
        } finally {
            reset();
        }
    }

    private static void reset() {
        base = ScoreboardSaveData.Packed.EMPTY;
        lastNonEmptySnapshot = null;
        active = false;
        disabled = false;
        lastSaveTimeMs = 0L;
    }

    private static void saveSnapshot(ScoreboardSaveData.Packed snapshot) {
        if (isEmpty(snapshot)) {
            if (lastNonEmptySnapshot == null) {
                snapshot = ScoreboardSaveData.Packed.EMPTY;
            } else {
                snapshot = lastNonEmptySnapshot;
            }
        } else {
            lastNonEmptySnapshot = snapshot;
        }
        write(merge(base, snapshot));
    }

    private static boolean isEmpty(ScoreboardSaveData.Packed packed) {
        return packed.objectives().isEmpty()
                && packed.scores().isEmpty()
                && packed.displaySlots().isEmpty()
                && packed.teams().isEmpty();
    }

    private static ScoreboardSaveData.Packed captureSnapshot() {
        if (SaveManager.mc.level == null) return ScoreboardSaveData.Packed.EMPTY;
        Scoreboard scoreboard = SaveManager.mc.level.getScoreboard();
        if (scoreboard == null) return ScoreboardSaveData.Packed.EMPTY;

        List<Objective.Packed> objectives = new ArrayList<>();
        List<Scoreboard.PackedScore> scores = new ArrayList<>();

        for (Objective objective : scoreboard.getObjectives()) {
            objectives.add(objective.pack());
            for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
                Score.Packed score = new Score.Packed(
                        entry.value(),
                        true,
                        Optional.ofNullable(entry.display()),
                        Optional.ofNullable(entry.numberFormatOverride())
                );
                scores.add(new Scoreboard.PackedScore(entry.owner(), objective.getName(), score));
            }
        }

        Map<DisplaySlot, String> displaySlots = new EnumMap<>(DisplaySlot.class);
        for (DisplaySlot slot : DisplaySlot.values()) {
            Objective objective = scoreboard.getDisplayObjective(slot);
            if (objective != null) {
                displaySlots.put(slot, objective.getName());
            }
        }

        List<PlayerTeam.Packed> teams = new ArrayList<>();
        for (PlayerTeam team : scoreboard.getPlayerTeams()) {
            teams.add(team.pack());
        }

        return new ScoreboardSaveData.Packed(
                List.copyOf(objectives),
                List.copyOf(scores),
                displaySlots,
                List.copyOf(teams)
        );
    }

    private static ScoreboardSaveData.Packed merge(ScoreboardSaveData.Packed base, ScoreboardSaveData.Packed snapshot) {
        Map<String, Objective.Packed> objectives = new LinkedHashMap<>();
        for (Objective.Packed objective : base.objectives()) {
            objectives.put(objective.name(), objective);
        }
        for (Objective.Packed objective : snapshot.objectives()) {
            objectives.put(objective.name(), objective);
        }

        Map<ScoreKey, Scoreboard.PackedScore> scores = new LinkedHashMap<>();
        for (Scoreboard.PackedScore score : base.scores()) {
            scores.put(new ScoreKey(score.owner(), score.objective()), score);
        }
        for (Scoreboard.PackedScore score : snapshot.scores()) {
            scores.put(new ScoreKey(score.owner(), score.objective()), score);
        }

        Map<DisplaySlot, String> displaySlots = new EnumMap<>(DisplaySlot.class);
        displaySlots.putAll(base.displaySlots());
        displaySlots.putAll(snapshot.displaySlots());

        Map<String, String> snapshotPlayerTeams = new LinkedHashMap<>();
        Set<String> snapshotTeamNames = new LinkedHashSet<>();
        for (PlayerTeam.Packed team : snapshot.teams()) {
            snapshotTeamNames.add(team.name());
            for (String player : team.players()) {
                snapshotPlayerTeams.put(player, team.name());
            }
        }

        Map<String, PlayerTeam.Packed> teams = new LinkedHashMap<>();
        for (PlayerTeam.Packed team : base.teams()) {
            if (snapshotTeamNames.contains(team.name())) continue;
            teams.put(team.name(), filterTeamPlayers(team, player -> !snapshotPlayerTeams.containsKey(player)));
        }
        for (PlayerTeam.Packed team : snapshot.teams()) {
            teams.put(team.name(), filterTeamPlayers(team, player -> team.name().equals(snapshotPlayerTeams.get(player))));
        }

        return new ScoreboardSaveData.Packed(
                List.copyOf(objectives.values()),
                List.copyOf(scores.values()),
                displaySlots,
                List.copyOf(teams.values())
        );
    }

    private static PlayerTeam.Packed filterTeamPlayers(PlayerTeam.Packed team, Predicate<String> keep) {
        List<String> players = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String player : team.players()) {
            if (keep.test(player) && seen.add(player)) {
                players.add(player);
            }
        }
        if (players.equals(team.players())) return team;
        return new PlayerTeam.Packed(
                team.name(),
                team.displayName(),
                team.color(),
                team.allowFriendlyFire(),
                team.seeFriendlyInvisibles(),
                team.memberNamePrefix(),
                team.memberNameSuffix(),
                team.nameTagVisibility(),
                team.deathMessageVisibility(),
                team.collisionRule(),
                List.copyOf(players)
        );
    }

    private static void write(ScoreboardSaveData.Packed packed) {
        Path file = scoreboardFile();
        if (file == null) return;

        try {
            Tag data = ScoreboardSaveData.Packed.CODEC.encodeStart(SaveManager.ops, packed).getOrThrow();
            CompoundTag root = new CompoundTag();
            root.put("data", data);
            root.putInt("DataVersion", SaveManager.DATA_VERSION);

            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = Files.createTempFile(parent, "scoreboard-", ".dat.tmp");
            try {
                NbtIo.writeCompressed(root, temp);
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                }
            }
        } catch (Exception e) {
            Swd.LOGGER.error("Failed to write scoreboard.dat", e);
        }
    }

    private static Path scoreboardFile() {
        if (SaveManager.path == null) return null;
        return SaveManager.path.resolve("data").resolve("minecraft").resolve("scoreboard.dat");
    }

    private record ScoreKey(String owner, String objective) {}
}
