package com.j0ker2j0ker.swd.client.download;

import com.google.gson.*;
import com.j0ker2j0ker.swd.client.Swd;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.CriterionProgress;
import net.minecraft.resources.Identifier;
import net.minecraft.stats.Stat;
import net.minecraft.core.registries.BuiltInRegistries;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.Instant;
import java.util.*;

final class PlayerProgressStorage {
    private PlayerProgressStorage() {}
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter ADVANCEMENT_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).withZone(ZoneId.systemDefault());

    static void writeStatsFile(Path statsFile, JsonObject cachedStatsByType, int dataVersion) throws IOException {
        if (!Swd.CONFIG.includePlayerData) return;
        JsonObject existingRoot = readJsonObject(statsFile);
        JsonObject mergedStats = new JsonObject();

        JsonObject existingStats = getObject(existingRoot, "stats");
        if (existingStats != null) {
            existingStats.entrySet().forEach(typeEntry -> {
                if (!(typeEntry.getValue() instanceof JsonObject typeObj)) return;
                mergedStats.add(typeEntry.getKey(), typeObj.deepCopy());
            });
        }

        if (cachedStatsByType != null) {
            cachedStatsByType.entrySet().forEach(typeEntry -> {
                if (!(typeEntry.getValue() instanceof JsonObject incomingTypeObj)) return;

                JsonObject mergedTypeObj = getOrCreateJsonObject(mergedStats, typeEntry.getKey());
                incomingTypeObj.entrySet().forEach(statEntry -> {
                    int incoming = statEntry.getValue().isJsonPrimitive() ? statEntry.getValue().getAsInt() : 0;
                    int existing = getInt(mergedTypeObj, statEntry.getKey(), Integer.MIN_VALUE);
                    if (incoming > existing) {
                        mergedTypeObj.addProperty(statEntry.getKey(), incoming);
                    }
                });
            });
        }

        JsonObject root = new JsonObject();
        root.add("stats", mergedStats);
        root.addProperty("DataVersion", dataVersion);
        writeJsonObject(statsFile, root);
    }

    static void writeAdvancementsFile(Path advancementsFile, JsonObject cachedAdvancements, Set<String> removedAdvancements, boolean advancementsResetThisSession, int dataVersion) throws IOException {
        if (!Swd.CONFIG.includePlayerData) return;
        JsonObject existingRoot = readJsonObject(advancementsFile);
        JsonObject mergedRoot = new JsonObject();

        if (!advancementsResetThisSession) {
            existingRoot.entrySet().forEach(entry -> {
                if ("DataVersion".equals(entry.getKey())) return;
                mergedRoot.add(entry.getKey(), entry.getValue().deepCopy());
            });
        }

        if (removedAdvancements != null) {
            removedAdvancements.forEach(mergedRoot::remove);
        }

        if (cachedAdvancements != null) {
            cachedAdvancements.entrySet().forEach(entry -> {
                if (!(entry.getValue() instanceof JsonObject incomingObj)) return;
                JsonObject existing = getObject(mergedRoot, entry.getKey());
                mergedRoot.add(entry.getKey(), mergeAdvancementObjects(existing, incomingObj));
            });
        }

        mergedRoot.addProperty("DataVersion", dataVersion);
        writeJsonObject(advancementsFile, mergedRoot);
    }

    static JsonObject buildAdvancementJson(AdvancementProgress progress) {
        JsonObject result = new JsonObject();
        JsonObject criteria = new JsonObject();

        for (String criterionName : progress.getCompletedCriteria()) {
            CriterionProgress criterionProgress = progress.getCriterion(criterionName);
            if (criterionProgress == null || !criterionProgress.isDone()) continue;
            Instant obtained = criterionProgress.getObtained();
            if (obtained != null) {
                criteria.addProperty(criterionName, ADVANCEMENT_TIME_FORMAT.format(obtained));
            }
        }

        result.add("criteria", criteria);
        result.addProperty("done", progress.isDone());
        return result;
    }

    static JsonObject mergeAdvancementObjects(JsonObject base, JsonObject incoming) {
        JsonObject merged = new JsonObject();

        JsonObject baseCriteria = getObject(base, "criteria");
        JsonObject incomingCriteria = getObject(incoming, "criteria");
        JsonObject mergedCriteria = new JsonObject();

        if (baseCriteria != null) {
            baseCriteria.entrySet().forEach(entry -> mergedCriteria.add(entry.getKey(), entry.getValue().deepCopy()));
        }
        if (incomingCriteria != null) {
            incomingCriteria.entrySet().forEach(entry -> mergedCriteria.add(entry.getKey(), entry.getValue().deepCopy()));
        }

        merged.add("criteria", mergedCriteria);
        boolean done = getBoolean(base, "done") || getBoolean(incoming, "done");
        merged.addProperty("done", done);
        return merged;
    }

    static String getStatTypeId(Stat<?> stat) {
        Identifier typeId = BuiltInRegistries.STAT_TYPE.getKey(stat.getType());
        return typeId == null ? null : typeId.toString();
    }

    static String getStatValueId(Stat<?> stat) {
        Identifier valueId = ((net.minecraft.core.Registry) stat.getType().getRegistry()).getKey(stat.getValue());
        if (valueId != null) return valueId.toString();
        Object rawValue = stat.getValue();
        return rawValue == null ? null : rawValue.toString();
    }

    static JsonObject getOrCreateJsonObject(JsonObject parent, String key) {
        JsonObject existing = getObject(parent, key);
        if (existing != null) return existing;

        JsonObject created = new JsonObject();
        parent.add(key, created);
        return created;
    }

    static JsonObject getObject(JsonObject object, String key) {
        if (object == null) return null;
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    static int getInt(JsonObject object, String key, int fallback) {
        if (object == null) return fallback;
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()) return fallback;
        try {
            return value.getAsInt();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    static boolean getBoolean(JsonObject object, String key) {
        if (object == null) return false;
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    static JsonObject readJsonObject(Path file) throws IOException {
        if (!Files.exists(file)) return new JsonObject();
        try {
            JsonElement element = JsonParser.parseString(Files.readString(file));
            return element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            Swd.LOGGER.warn("Invalid JSON at {}, starting from empty object", file, e);
            return new JsonObject();
        }
    }

    static void writeJsonObject(Path file, JsonObject json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json));
    }
}
