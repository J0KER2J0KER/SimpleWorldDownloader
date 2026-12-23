package com.j0ker2j0ker.swd.client.download;

import com.j0ker2j0ker.swd.client.Swd;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.HorseInventoryScreen;
import net.minecraft.client.gui.screens.inventory.LecternScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.nbt.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Direction;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;

import java.util.*;

final class ContainerInteractionHandler {
    private ContainerInteractionHandler() {}

    static void onScreenClosed(Screen screen) {
        if (!SaveManager.isSaving) return;

        if (screen instanceof MerchantScreen merchantScreen && SaveManager.lastClicked instanceof AbstractVillager villager) {
            if (!Swd.CONFIG.includeEntities) return;
            boolean cached = cacheVillagerMerchantData(villager, merchantScreen.getMenu());
            if (cached) {
                SaveManager.printStatus(Component.translatable("swd.status.villager_trade_saved").withStyle(ChatFormatting.GREEN));
            }
            return;
        }

        String title = screen.getTitle().getString();

        if (screen instanceof AbstractContainerScreen<?> container && title.equals(Component.translatable("container.enderchest").getString())) {
            if (SaveManager.mc.player == null) return;

            int slotIndex = 0;
            for (ItemStack stack : container.getMenu().getItems()) {
                if (slotIndex >= 27) break;
                SaveManager.mc.player.getEnderChestInventory().setItem(slotIndex++, stack);
            }

            SaveManager.printStatus(Component.translatable("swd.status.enderchest_saved").withStyle(ChatFormatting.GREEN));
            return;
        }

        if (screen instanceof LecternScreen lecternScreen) {
            if (!(SaveManager.lastClicked instanceof BlockPos pos)) return;
            if (SaveManager.mc.level == null
                    || !(SaveManager.mc.level.getBlockState(pos).getBlock() instanceof LecternBlock)) {
                return;
            }

            LecternMenu menu = lecternScreen.getMenu();
            ItemStack book = menu.getBook();
            int page = menu.getPage();

            if (book.isEmpty()) {
                // Page without Book marks a lectern as known to be empty, so a resume merge does not restore the old book.
                CompoundTag tag = new CompoundTag();
                tag.putInt("Page", 0);
                SaveManager.cacheLecterns.put(pos, tag);
            } else {
                Optional<CompoundTag> bookTag = EntityDataSerializer.saveItem(book, SaveManager.ops);
                if (bookTag.isEmpty()) return;
                CompoundTag tag = new CompoundTag();
                tag.put("Book", bookTag.get());
                tag.putInt("Page", page);
                SaveManager.cacheLecterns.put(pos, tag);
                SaveManager.printStatus(Component.translatable("swd.status.container_saved").withStyle(ChatFormatting.GREEN));
            }

            SaveManager.saveChunkNow(pos);
            return;
        }

        List<ItemStack> items = extractContainerItems(screen);
        if (items == null) return;

        trimPlayerInventory(items);

        if (SaveManager.lastClicked instanceof BlockPos blockPos) {
            handleBlockContainer(blockPos, items, screen);
        } else if (SaveManager.lastClicked instanceof net.minecraft.world.entity.Entity entity) {
            if (!Swd.CONFIG.includeEntities) return;
            handleEntityContainer(entity, items);
        }
    }

    static List<ItemStack> extractContainerItems(Screen screen) {
        if (screen instanceof AbstractFurnaceScreen<?> fs) {
            SaveManager.printStatus(Component.translatable("swd.status.container_saved").withStyle(ChatFormatting.GREEN));
            return fs.getMenu().getItems();
        }
        if (screen instanceof AbstractContainerScreen<?> cs && isSupportedContainerScreen(screen)) {
            SaveManager.printStatus(Component.translatable("swd.status.container_saved").withStyle(ChatFormatting.GREEN));
            return cs.getMenu().getItems();
        }
        if (screen instanceof HorseInventoryScreen hs) {
            SaveManager.printStatus(Component.translatable("swd.status.container_saved").withStyle(ChatFormatting.GREEN));
            List<ItemStack> items = hs.getMenu().getItems();
            items.removeFirst();
            items.removeFirst();
            return items;
        }
        return null;
    }

    static boolean isSupportedContainerScreen(Screen screen) {
        String simpleName = screen.getClass().getSimpleName();
        return switch (simpleName) {
            case "ContainerScreen",
                 "HopperScreen",
                 "ShulkerBoxScreen",
                 "DispenserScreen",
                 "DropperScreen",
                 "BrewingStandScreen",
                 "CrafterScreen" -> true;
            default -> false;
        };
    }

    static void trimPlayerInventory(List<ItemStack> items) {
        for (int i = 0; i < SaveManager.PLAYER_INVENTORY_SLOTS && !items.isEmpty(); i++) {
            items.removeLast();
        }
    }

    static void handleBlockContainer(BlockPos pos, List<ItemStack> items, Screen screen) {
        if (cachePairedChestInventories(pos, items)) {
            return;
        }

        SaveManager.cacheBlockInventories.put(pos, new ArrayList<>(items)); // defensive copy

        // Snapshot the full BlockEntity NBT for Crafter/Dropper/Dispenser.
        // The server only sends inventory data during active GUI interaction;
        // non-inventory fields (Crafter disabled/triggered, etc.) must come from
        // the client-side BE at the moment the player closes the screen.
        if (SaveManager.mc.level != null && isPrecisionBlockEntityScreen(screen)) {
            var be = SaveManager.mc.level.getBlockEntity(pos);
            if (be != null) {
                CompoundTag snapshot = be.saveWithFullMetadata(SaveManager.mc.level.registryAccess());
                // Remove the Items key from the snapshot — we'll inject from cache later.
                snapshot.remove("Items");
                SaveManager.blockEntitySnapshots.put(pos, snapshot);
            }
        }

        SaveManager.saveChunkNow(pos);
    }

    static boolean isPrecisionBlockEntityScreen(Screen screen) {
        if (screen == null) return false;
        return switch (screen.getClass().getSimpleName()) {
            case "CrafterScreen", "DispenserScreen", "DropperScreen" -> true;
            default -> false;
        };
    }

    static boolean cachePairedChestInventories(BlockPos pos, List<ItemStack> items) {
        if (SaveManager.mc.level == null || items.size() < SaveManager.DOUBLE_CHEST_SLOTS) return false;

        BlockState state = SaveManager.mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock)
                || !state.hasProperty(ChestBlock.TYPE)
                || !state.hasProperty(ChestBlock.FACING)) {
            return false;
        }

        ChestType type = state.getValue(ChestBlock.TYPE);
        if (type == ChestType.SINGLE) return false;

        Direction facing = state.getValue(ChestBlock.FACING);
        Direction offset = type == ChestType.LEFT ? facing.getClockWise() : facing.getCounterClockWise();
        BlockPos partnerPos = pos.relative(offset);

        BlockState partnerState = SaveManager.mc.level.getBlockState(partnerPos);
        if (!(partnerState.getBlock() instanceof ChestBlock)
                || !partnerState.hasProperty(ChestBlock.TYPE)
                || partnerState.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
            return false;
        }

        List<ItemStack> leftHalf = new ArrayList<>(items.subList(0, SaveManager.SINGLE_CHEST_SLOTS));
        List<ItemStack> rightHalf = new ArrayList<>(items.subList(SaveManager.SINGLE_CHEST_SLOTS, SaveManager.DOUBLE_CHEST_SLOTS));

        if (type == ChestType.LEFT) {
            SaveManager.cacheBlockInventories.put(pos, leftHalf);
            SaveManager.cacheBlockInventories.put(partnerPos, rightHalf);
        } else {
            SaveManager.cacheBlockInventories.put(pos, rightHalf);
            SaveManager.cacheBlockInventories.put(partnerPos, leftHalf);
        }

        SaveManager.saveChunkNow(pos);
        SaveManager.saveChunkNow(partnerPos);
        return true;
    }

    static void handleEntityContainer(net.minecraft.world.entity.Entity entity, List<ItemStack> items) {
        if (!Swd.CONFIG.includeEntities) return;
        UUID uuid = entity.getUUID();
        if (!SaveManager.interactedEntities.contains(uuid)) return;
        SaveManager.cacheEntityInventories.put(uuid, new ArrayList<>(items));
        SaveManager.interactedEntities.add(uuid);
        SaveManager.saveChunkNow(entity.blockPosition());
    }

    static boolean cacheVillagerMerchantData(AbstractVillager merchant, MerchantMenu menu) {
        if (!SaveManager.interactedEntities.contains(merchant.getUUID())) return false;

        if (!Swd.CONFIG.includeEntities) return false;
        CompoundTag overlay = new CompoundTag();

        MerchantOffers offers = menu.getOffers();
        int reputation = merchant instanceof Villager ? EntityDataSerializer.estimateReputation(offers) : 0;
        EntityDataSerializer.saveMerchantOffers(offers).ifPresent(tag -> overlay.put("Offers", tag));

        int traderXp = menu.getTraderXp();
        if (Swd.CONFIG.lockUntradedVillagers && merchant instanceof Villager
                && menu.getTraderLevel() <= 1 && traderXp == 0 && !offers.isEmpty()) {
            traderXp = 1;
        }
        overlay.putInt("Xp", traderXp);
        overlay.putInt("RestocksToday", EntityDataSerializer.readIntField(merchant, "numberOfRestocksToday"));
        overlay.putLong("LastRestock", EntityDataSerializer.readLongField(merchant, "lastRestockGameTime"));
        overlay.putLong("LastGossipDecay", EntityDataSerializer.readLongField(merchant, "lastGossipDecayTime"));

        if (merchant instanceof Villager villager) {
            VillagerData data = villager.getVillagerData().withLevel(menu.getTraderLevel());
            EntityDataSerializer.saveVillagerData(data).ifPresent(tag -> overlay.put("VillagerData", tag));
            overlay.putBoolean("VillagerDataFinalized", true);

            UUID gossipTarget = SaveManager.cachePlayerUuid != null ? SaveManager.cachePlayerUuid : (SaveManager.mc.player != null ? SaveManager.mc.player.getUUID() : null);
            overlay.put("Gossips", EntityDataSerializer.buildGossips(reputation, gossipTarget));
        }

        SaveManager.cacheEntityOverrides.put(merchant.getUUID(), overlay);
        SaveManager.interactedEntities.add(merchant.getUUID());
        SaveManager.saveChunkNow(merchant.blockPosition());
        return true;
    }
}
