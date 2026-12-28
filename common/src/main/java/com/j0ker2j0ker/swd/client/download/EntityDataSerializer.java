package com.j0ker2j0ker.swd.client.download;

import com.mojang.serialization.DynamicOps;
import com.j0ker2j0ker.swd.client.Swd;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.ChunkPos;
import java.util.*;

final class EntityDataSerializer {
    private EntityDataSerializer() {}

    static CompoundTag buildEntityChunkNbt(LevelChunk wc) {
        CompoundTag chunk = new CompoundTag();

        chunk.putInt("DataVersion", SaveManager.DATA_VERSION);

        ChunkPos pos = wc.getPos();
        chunk.putIntArray("Position", new int[]{pos.x(), pos.z()});

        ListTag entityList = new ListTag();

        if (Swd.CONFIG.includeEntities) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                    pos.getMinBlockX(), wc.getLevel().getMinY(), pos.getMinBlockZ(),
                    pos.getMaxBlockX() + 1, wc.getLevel().getMaxY(), pos.getMaxBlockZ() + 1
            );

            wc.getLevel().getEntities(null, box).forEach(entity -> {
                if (entity instanceof net.minecraft.world.entity.player.Player) return;
                if (entity instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragonPart) return;
                if (entity.isPassenger()) return;
                if (!entity.chunkPosition().equals(pos)) return;

                CompoundTag entityNbt = ChunkNbtWriter.saveEntityToNbt(entity);

                // Entity persistence: merge cached inventory/override data for interacted entities.
                // The server sends complete data for basic entities (cows, sheep, zombies, etc.)
                // but only sends inventory/trade data during active player interaction.
                // The cache preserves this interaction data across chunk re-saves.
                applyCachedDataRecursive(entityNbt);

                entityList.add(entityNbt);
            });

            String chunkKey = ChunkSaveCoordinator.packChunkDimKey(pos, wc.getLevel().dimension());
            SaveManager.unloadedEntities.forEach((uuid, unloaded) -> {
                if (unloaded.chunkKey().equals(chunkKey) && wc.getLevel().getEntity(uuid) == null) {
                    entityList.add(unloaded.nbt().copy());
                }
            });
        }

        chunk.put("Entities", entityList);

        return chunk;
    }

    static CompoundTag buildChunkNbt(LevelChunk wc) {
        CompoundTag chunk = ChunkNbtWriter.createBaseChunkNbt(wc, SaveManager.ops, SaveManager.DATA_VERSION);

        ListTag blockEntities = new ListTag();
        wc.getBlockEntities().forEach((bePos, be) -> {
            if (wc.getBlockState(bePos).isAir() || !wc.getBlockState(bePos).hasBlockEntity()) {
                return;
            }
            CompoundTag beTag = be.saveWithFullMetadata(wc.getLevel().registryAccess());
            boolean syncsItems = be instanceof net.minecraft.world.level.block.entity.ShelfBlockEntity
                    || be instanceof net.minecraft.world.level.block.entity.CampfireBlockEntity;
            if (!syncsItems && beTag.getList("Items").map(ListTag::isEmpty).orElse(false)) beTag.remove("Items");
            if (beTag.getIntArray("disabled_slots").map(slots -> slots.length == 0).orElse(false)) beTag.remove("disabled_slots");
            int[] disabledSlots = SaveManager.cacheDisabledSlots.get(bePos);
            if (disabledSlots != null) beTag.putIntArray("disabled_slots", disabledSlots.clone());
            injectCachedBlockInventory(bePos, beTag);
            if (be instanceof LecternBlockEntity) {
                injectCachedLectern(bePos, wc.getBlockState(bePos).getValue(LecternBlock.HAS_BOOK), beTag);
            }
            blockEntities.add(beTag);
        });
        chunk.put("block_entities", blockEntities);
        return chunk;
    }

    static void injectCachedBlockInventory(BlockPos pos, CompoundTag beTag) {
        if (SaveManager.cacheBlockInventories.containsKey(pos)) {
            beTag.put("Items", buildItemsListTag(SaveManager.cacheBlockInventories.get(pos)));
        }
    }

    static void injectCachedLectern(BlockPos pos, boolean hasBook, CompoundTag beTag) {
        if (!hasBook) {
            SaveManager.cacheLecterns.remove(pos);
            beTag.putInt("Page", 0); // known to be empty, see ChunkNbtMerger
            return;
        }
        CompoundTag cached = SaveManager.cacheLecterns.get(pos);
        if (cached == null) return;
        Tag book = cached.get("Book");
        if (book != null) beTag.put("Book", book.copy());
        beTag.putInt("Page", cached.getIntOr("Page", 0));
    }

    static UUID readUuidFromNbt(CompoundTag nbt) {
        if (!nbt.contains("UUID")) return null;
        Tag t = nbt.get("UUID");
        if (t instanceof IntArrayTag arr && arr.size() >= 4) {
            int[] u = arr.getAsIntArray();
            return new UUID(
                    ((long) u[0] << 32) | (u[1] & 0xFFFFFFFFL),
                    ((long) u[2] << 32) | (u[3] & 0xFFFFFFFFL)
            );
        }
        return null;
    }

    static void applyCachedDataRecursive(CompoundTag entityNbt) {
        if (entityNbt.getList("Items").map(ListTag::isEmpty).orElse(false)) entityNbt.remove("Items");
        UUID uuid = readUuidFromNbt(entityNbt);
        if (uuid != null && SaveManager.interactedEntities.contains(uuid)) {
            if (SaveManager.cacheEntityInventories.containsKey(uuid)) {
                entityNbt.put("Items", buildItemsListTag(SaveManager.cacheEntityInventories.get(uuid)));
            }
            CompoundTag override = SaveManager.cacheEntityOverrides.get(uuid);
            if (override != null) {
                for (String key : override.keySet()) {
                    entityNbt.put(key, override.get(key));
                }
            }
        }

        entityNbt.getList("Passengers").ifPresent(passengers -> {
            for (int i = 0; i < passengers.size(); i++) {
                passengers.getCompound(i).ifPresent(EntityDataSerializer::applyCachedDataRecursive);
            }
        });
    }

    static Optional<CompoundTag> saveMerchantOffers(MerchantOffers offers) {
        if (offers.isEmpty()) return Optional.empty();
        int[] specialPriceDiffs = new int[offers.size()];
        for (int i = 0; i < offers.size(); i++) {
            MerchantOffer offer = offers.get(i);
            specialPriceDiffs[i] = offer.getSpecialPriceDiff();
            offer.resetSpecialPriceDiff();
        }
        try {
            return MerchantOffers.CODEC.encodeStart(SaveManager.ops, offers)
                    .resultOrPartial(err -> System.err.println("Failed to encode merchant offers: " + err))
                    .map(tag -> (CompoundTag) tag);
        } finally {
            for (int i = 0; i < offers.size(); i++) {
                offers.get(i).addToSpecialPriceDiff(specialPriceDiffs[i]);
            }
        }
    }

    static int gossipPriceDiff(MerchantOffer offer, MobEffectInstance hero) {
        int diff = offer.getSpecialPriceDiff();
        if (hero != null) {
            double discount = 0.3D + 0.0625D * hero.getAmplifier();
            diff += Math.max((int) Math.floor(discount * offer.getBaseCostA().getCount()), 1);
        }
        return diff;
    }

    static int estimateReputation(MerchantOffers offers) {
        if (offers.isEmpty()) return 0;
        MobEffectInstance hero = SaveManager.mc.player != null ? SaveManager.mc.player.getEffect(MobEffects.HERO_OF_THE_VILLAGE) : null;

        double lowerBound = Double.NEGATIVE_INFINITY;
        for (MerchantOffer offer : offers) {
            float multiplier = offer.getPriceMultiplier();
            if (multiplier <= 0f) continue;
            lowerBound = Math.max(lowerBound, -gossipPriceDiff(offer, hero) / (double) multiplier);
        }
        if (lowerBound == Double.NEGATIVE_INFINITY) return 0;

        int estimate = clampReputation(Math.ceil(lowerBound - 1.0E-6D));
        for (int delta : new int[]{0, 1, -1, 2, -2}) {
            int candidate = estimate + delta;
            if (reproducesPrices(offers, hero, candidate)) {
                return clampReputation(candidate);
            }
        }
        return estimate;
    }

    static boolean reproducesPrices(MerchantOffers offers, MobEffectInstance hero, int reputation) {
        for (MerchantOffer offer : offers) {
            float multiplier = offer.getPriceMultiplier();
            if (multiplier <= 0f) continue;
            int expected = -(int) Math.floor((double) ((float) reputation * multiplier));
            if (expected != gossipPriceDiff(offer, hero)) return false;
        }
        return true;
    }

    static int clampReputation(double reputation) {
        return (int) Math.max(-SaveManager.MAX_GOSSIP_REPUTATION, Math.min(SaveManager.MAX_GOSSIP_REPUTATION, reputation));
    }

    static ListTag buildGossips(int reputation, UUID target) {
        ListTag gossips = new ListTag();
        if (reputation == 0 || target == null) return gossips;

        String sign = reputation > 0 ? "positive" : "negative";
        int remaining = Math.min(Math.abs(reputation), SaveManager.MAX_GOSSIP_REPUTATION);
        int major = Math.min(remaining / 5, 100);
        int minor = Math.min(remaining - major * 5, 200);

        addGossipEntry(gossips, target, "major_" + sign, major);
        addGossipEntry(gossips, target, "minor_" + sign, minor);
        return gossips;
    }

    static void addGossipEntry(ListTag gossips, UUID target, String type, int value) {
        if (value <= 0) return;
        CompoundTag entry = new CompoundTag();
        entry.put("Target", new IntArrayTag(SaveManager.uuidToIntArray(target)));
        entry.putString("Type", type);
        entry.putInt("Value", value);
        gossips.add(entry);
    }

    static Optional<CompoundTag> saveVillagerData(VillagerData data) {
        return VillagerData.CODEC.encodeStart(SaveManager.ops, data)
                .resultOrPartial(err -> System.err.println("Failed to encode villager data: " + err))
                .map(tag -> (CompoundTag) tag);
    }

    static long readLongField(Object target, String fieldName) {
        try {
            var field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.getLong(target);
        } catch (ReflectiveOperationException e) {
            return 0L;
        }
    }

    static int readIntField(Object target, String fieldName) {
        try {
            var field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.getInt(target);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    static ListTag buildItemsListTag(List<ItemStack> items) {
        ListTag list = new ListTag();
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = items.get(i);
            if (!stack.isEmpty()) {
                int finalI = i;
                saveItem(stack, SaveManager.ops).ifPresent(tag -> {
                    tag.putByte("Slot", (byte) finalI);
                    list.add(tag);
                });
            }
        }
        return list;
    }

    static Optional<CompoundTag> saveItem(ItemStack stack, DynamicOps<Tag> itemOps) {
        if (stack == null || stack.isEmpty()) return Optional.empty();

        return ItemStack.CODEC.encodeStart(SaveManager.ops, stack)
                .resultOrPartial(err -> System.err.println("Failed to encode item: " + err))
                .map(tag -> (CompoundTag) tag);
    }
}
