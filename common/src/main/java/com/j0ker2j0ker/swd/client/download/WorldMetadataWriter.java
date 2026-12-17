package com.j0ker2j0ker.swd.client.download;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class WorldMetadataWriter {
    private static final int DATA_VERSION = 5136;
    private static final String VERSION_NAME = "26.4";
    private static final byte IS_SNAPSHOT = (byte) 0;

    private WorldMetadataWriter() {}

    public static void createLevelDat(Path worldFolder, String worldName, LocalPlayer p, Minecraft mc, Path activeWorldPath) throws IOException {
        Files.createDirectories(worldFolder);
        CompoundTag data = new CompoundTag();

        data.putInt("DataVersion", DATA_VERSION);
        data.putString("LevelName", worldName);
        data.putLong("LastPlayed", System.currentTimeMillis());
        data.putInt("version", 19133);
        data.putInt("GameType", 1);
        data.putByte("initialized", (byte) 1);
        data.putByte("allowCommands", (byte) 1);

        CompoundTag difficulty_settings = new CompoundTag();
        difficulty_settings.putString("difficulty", "normal");
        difficulty_settings.putByte("hardcore", (byte) 0);
        difficulty_settings.putByte("locked", (byte) 0);
        data.put("difficulty_settings", difficulty_settings);

        data.putLong("Time", 0);

        String spawnDimensionId = mc.level != null
                ? mc.level.dimension().identifier().toString()
                : "minecraft:overworld";

        CompoundTag spawn = new CompoundTag();
        spawn.putFloat("pitch", 0);
        spawn.putFloat("yaw", 0);
        spawn.putString("dimension", spawnDimensionId);
        spawn.putIntArray("pos", new int[]{p.getBlockX(), p.getBlockY(), p.getBlockZ()});
        data.put("spawn", spawn);

        CompoundTag version = new CompoundTag();
        version.putString("Name", VERSION_NAME);
        version.putInt("Id", DATA_VERSION);
        version.putString("Series", "main");
        version.putByte("Snapshot", IS_SNAPSHOT);
        data.put("Version", version);

        CompoundTag gameRulesV2 = new CompoundTag();
        gameRulesV2.putByte("minecraft:do_daylight_cycle", (byte) 1);
        gameRulesV2.putByte("minecraft:do_weather_cycle", (byte) 1);
        gameRulesV2.putInt("minecraft:random_tick_speed", 0);
        data.put("game_rules", gameRulesV2);

        CompoundTag dataPacks = new CompoundTag();
        ListTag enabled = new ListTag();
        enabled.add(StringTag.valueOf("vanilla"));
        enabled.add(StringTag.valueOf("fabric-convention-tags-v2"));
        enabled.add(StringTag.valueOf("fabric-gametest-api-v1"));
        dataPacks.put("Enabled", enabled);
        ListTag disabled = new ListTag();
        disabled.add(StringTag.valueOf("minecart_improvements"));
        disabled.add(StringTag.valueOf("redstone_experiments"));
        disabled.add(StringTag.valueOf("trade_rebalance"));
        dataPacks.put("Disabled", disabled);
        data.put("DataPacks", dataPacks);

        CompoundTag root = new CompoundTag();
        root.put("Data", data);

        Path levelDat = worldFolder.resolve("level.dat");
        NbtIo.writeCompressed(root, levelDat);

        long now = System.currentTimeMillis();
        ByteBuffer buf = ByteBuffer.allocate(8).putLong(now);
        Files.write(worldFolder.resolve("session.lock"), buf.array());

        WorldDefaultDataWriter.write(worldFolder, spawnDimensionId, activeWorldPath, DATA_VERSION);
    }

}
