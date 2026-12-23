package com.j0ker2j0ker.swd.client.download;

import net.minecraft.nbt.*;
import java.util.UUID;

final class ChunkNbtMerger {
    private ChunkNbtMerger() {}

    static CompoundTag mergeEntityChunkNbt(CompoundTag oldChunk, CompoundTag newChunk) {
        ListTag oldList = oldChunk.getList("Entities").orElse(new ListTag());
        ListTag newList = newChunk.getList("Entities").orElse(new ListTag());

        java.util.Map<String, CompoundTag> oldByKey = new java.util.HashMap<>();
        for (int i = 0; i < oldList.size(); i++) {
            CompoundTag nbt = oldList.getCompound(i).orElseThrow();
            String key = entityMatchKey(nbt);
            if (!key.isEmpty()) oldByKey.put(key, nbt);
        }

        java.util.Set<String> matchedNewKeys = new java.util.HashSet<>();
        ListTag merged = new ListTag();

        // Process new entities
        for (int i = 0; i < newList.size(); i++) {
            CompoundTag newNbt = newList.getCompound(i).orElseThrow();
            String key = entityMatchKey(newNbt);
            CompoundTag oldNbt = key.isEmpty() ? null : oldByKey.get(key);

            if (oldNbt != null) {
                // Entity matched by stable key → keep the current server packet as the base,
                // and only restore interaction-only fields when the server packet is empty.
                CompoundTag mergedEntity = newNbt.copy();

                Tag oldItems = copyTag(oldNbt, "Items");
                if (!hasNonEmptyList(newNbt, "Items") && oldItems != null) {
                    mergedEntity.put("Items", oldItems);
                }

                Tag oldOffers = copyTag(oldNbt, "Offers");
                if (!newNbt.contains("Offers") && oldOffers != null) {
                    mergedEntity.put("Offers", oldOffers);
                    for (String tradeKey : new String[]{"Xp", "Gossips", "RestocksToday", "LastRestock", "LastGossipDecay"}) {
                        Tag oldValue = copyTag(oldNbt, tradeKey);
                        if (oldValue != null) {
                            mergedEntity.put(tradeKey, oldValue);
                        }
                    }
                }

                Tag oldVillagerData = copyTag(oldNbt, "VillagerData");
                if (!newNbt.contains("VillagerData") && oldVillagerData != null) {
                    mergedEntity.put("VillagerData", oldVillagerData);
                }

                merged.add(mergedEntity);
                matchedNewKeys.add(key);
            } else {
                // No old match → new entity, keep as-is
                merged.add(newNbt);
            }
        }

        // Add old entities that weren't matched by any new entity
        for (var entry : oldByKey.entrySet()) {
            if (!matchedNewKeys.contains(entry.getKey())) {
                merged.add(entry.getValue());
            }
        }

        CompoundTag result = oldChunk.copy();
        result.put("Entities", merged);
        return result;
    }

    static String entityMatchKey(CompoundTag nbt) {
        try {
            if (nbt.contains("UUID")) {
                var uuidTag = nbt.get("UUID");
                if (uuidTag instanceof IntArrayTag arr && arr.size() >= 4) {
                    int[] uuid = arr.getAsIntArray();
                    return new UUID(
                            ((long) uuid[0] << 32) | (uuid[1] & 0xFFFFFFFFL),
                            ((long) uuid[2] << 32) | (uuid[3] & 0xFFFFFFFFL)
                    ).toString();
                }
            }
            // Fallback for entities without UUID
            String id = nbt.getString("id").orElse("");
            if (id.isEmpty()) return "";
            ListTag pos = nbt.getList("Pos").orElse(new ListTag());
            if (pos.isEmpty()) return "";
            int bx = (int) Math.floor(pos.getDouble(0).orElse(0.0));
            int by = (int) Math.floor(pos.getDouble(1).orElse(0.0));
            int bz = (int) Math.floor(pos.getDouble(2).orElse(0.0));
            return id + "@" + bx + "," + by + "," + bz;
        } catch (Exception e) {
            return "";
        }
    }

    static CompoundTag mergeBlockChunkNbt(CompoundTag oldChunk, CompoundTag newChunk) {
        ListTag oldList = oldChunk.getList("block_entities").orElse(new ListTag());
        ListTag newList = newChunk.getList("block_entities").orElse(new ListTag());

        java.util.Map<String, CompoundTag> oldByKey = new java.util.HashMap<>();
        for (int i = 0; i < oldList.size(); i++) {
            CompoundTag nbt = oldList.getCompound(i).orElseThrow();
            String key = beMatchKey(nbt);
            if (!key.isEmpty()) oldByKey.put(key, nbt);
        }

        java.util.Set<String> matchedNewKeys = new java.util.HashSet<>();
        ListTag merged = new ListTag();

        for (int i = 0; i < newList.size(); i++) {
            CompoundTag newNbt = newList.getCompound(i).orElseThrow();
            String key = beMatchKey(newNbt);
            CompoundTag oldNbt = key.isEmpty() ? null : oldByKey.get(key);

            if (oldNbt != null) {
                boolean newHasInv = newNbt.contains("Items") && !newNbt.getList("Items").orElse(new ListTag()).isEmpty();
                // Keep the current server packet as the base so empty packets do not
                // roll the block entity back to an older snapshot.
                CompoundTag mergedBe = newNbt.copy();

                Tag oldItems = copyTag(oldNbt, "Items");
                Tag oldDisabled = copyTag(oldNbt, "Disabled");
                Tag oldTriggered = copyTag(oldNbt, "Triggered");
                Tag oldCrafting = copyTag(oldNbt, "crafting_ticks_remaining");
                Tag oldBook = copyTag(oldNbt, "Book");

                if (!newHasInv && oldItems != null) mergedBe.put("Items", oldItems);
                if (!newNbt.contains("Disabled") && oldDisabled != null) mergedBe.put("Disabled", oldDisabled);
                if (!newNbt.contains("Triggered") && oldTriggered != null) mergedBe.put("Triggered", oldTriggered);
                if (!newNbt.contains("crafting_ticks_remaining") && oldCrafting != null)
                    mergedBe.put("crafting_ticks_remaining", oldCrafting);
                // Page without Book means the lectern is known to be empty.
                if (!newNbt.contains("Book") && !newNbt.contains("Page") && oldBook != null) {
                    mergedBe.put("Book", oldBook);
                    Tag oldPage = copyTag(oldNbt, "Page");
                    if (oldPage != null) mergedBe.put("Page", oldPage);
                }

                merged.add(mergedBe);
                matchedNewKeys.add(key);
            } else {
                merged.add(newNbt);
            }
        }

        // Do not keep unmatched old block entities; they may point to air now.
        CompoundTag result = newChunk.copy();
        result.put("block_entities", merged);
        return result;
    }

    static String beMatchKey(CompoundTag nbt) {
        try {
            String id = nbt.getString("id").orElse("");
            if (id.isEmpty()) return "";
            int bx = nbt.getInt("x").orElse(Integer.MIN_VALUE);
            int by = nbt.getInt("y").orElse(Integer.MIN_VALUE);
            int bz = nbt.getInt("z").orElse(Integer.MIN_VALUE);
            if (bx == Integer.MIN_VALUE) return "";
            return id + "@" + bx + "," + by + "," + bz;
        } catch (Exception e) {
            return "";
        }
    }

    static Tag copyTag(CompoundTag object, String key) {
        if (object == null || !object.contains(key)) return null;
        Tag tag = object.get(key);
        return tag == null ? null : tag.copy();
    }

    static boolean hasNonEmptyList(CompoundTag object, String key) {
        return object != null && object.getList(key).orElse(new ListTag()).size() > 0;
    }

    private static final java.util.Set<String> AIR_BLOCK_NAMES = java.util.Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");

    static boolean isEmptyChunkNbt(CompoundTag nbt) {
        if (nbt == null) return true;
        String status = nbt.getString("status").orElse("");
        if ("empty".equals(status)) return true;
        ListTag sections = nbt.getList("sections").orElse(new ListTag());
        if (sections.isEmpty()) return true;
        return isAllAirSections(sections);
    }

    static boolean isAllAirSections(ListTag sections) {
        for (int i = 0; i < sections.size(); i++) {
            CompoundTag sec = sections.getCompound(i).orElseThrow();
            Tag blockStatesTag = sec.get("block_states");
            if (!(blockStatesTag instanceof CompoundTag blockStates)) {
                continue;
            }
            ListTag palette = blockStates.getList("palette").orElse(new ListTag());
            if (palette.isEmpty()) {
                continue;
            }
            if (!isSingleAirPalette(palette)) {
                return false;
            }
        }
        return true;
    }

    static boolean isSingleAirPalette(ListTag palette) {
        if (palette.isEmpty()) return false;
        for (int i = 0; i < palette.size(); i++) {
            if (!isAirBlockEntry(palette.get(i))) return false;
        }
        return true;
    }

    static boolean isAirBlockEntry(Tag entry) {
        if (entry instanceof CompoundTag compound) {
            String name = compound.getString("Name").orElse("");
            return AIR_BLOCK_NAMES.contains(name);
        }
        if (entry instanceof StringTag str) {
            String value = str.toString();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            return AIR_BLOCK_NAMES.contains(value);
        }
        return false;
    }
}
