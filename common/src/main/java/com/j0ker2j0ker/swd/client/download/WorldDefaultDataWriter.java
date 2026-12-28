package com.j0ker2j0ker.swd.client.download;

import net.minecraft.nbt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class WorldDefaultDataWriter {
    private WorldDefaultDataWriter() {}

    static void write(Path worldFolder, String spawnDimensionId, Path activeWorldPath, int dataVersion) throws IOException {
        Files.createDirectories(worldFolder.resolve("data").resolve("minecraft"));
        Path datFolder = worldFolder.resolve("data").resolve("minecraft");

        // custom_boss_events.dat
        CompoundTag root = new CompoundTag();
        root.put("data", new CompoundTag());
        root.putInt("DataVersion", dataVersion);

        Path custom_boss_eventsDat = datFolder.resolve("custom_boss_events.dat");
        NbtIo.writeCompressed(root, custom_boss_eventsDat);

        // game_rules.dat
        CompoundTag data = new CompoundTag();
        data.putByte("minecraft:spawn_wandering_traders", (byte) 1);
        data.putByte("minecraft:block_drops", (byte) 1);
        data.putByte("minecraft:reduced_debug_info", (byte) 0);
        data.putByte("minecraft:show_death_messages", (byte) 1);
        data.putByte("minecraft:spawn_monsters", (byte) 1);
        data.putByte("minecraft:spawner_blocks_work", (byte) 1);
        data.putByte("minecraft:tnt_explodes", (byte) 1);
        data.putByte("minecraft:immediate_respawn", (byte) 0);
        data.putByte("minecraft:player_movement_check", (byte) 1);
        data.putByte("minecraft:spread_vines", (byte) 1);
        data.putByte("minecraft:block_explosion_drop_decay", (byte) 1);
        data.putInt("minecraft:max_entity_cramming", 24);
        data.putByte("minecraft:forgive_dead_players", (byte) 1);
        data.putByte("minecraft:fall_damage", (byte) 1);
        data.putByte("minecraft:send_command_feedback", (byte) 1);
        data.putByte("minecraft:global_sound_events", (byte) 1);
        data.putByte("minecraft:elytra_movement_check", (byte) 1);
        data.putInt("minecraft:fire_spread_radius_around_player", 128);
        data.putByte("minecraft:freeze_damage", (byte) 1);
        data.putByte("minecraft:natural_health_regeneration", (byte) 1);
        data.putByte("minecraft:mob_explosion_drop_decay", (byte) 1);
        data.putInt("minecraft:players_nether_portal_default_delay", 80);
        data.putByte("minecraft:mob_drops", (byte) 1);
        data.putByte("minecraft:log_admin_commands", (byte) 1);
        data.putByte("minecraft:mob_griefing", (byte) 1);
        data.putByte("minecraft:spawn_mobs", (byte) 1);
        data.putByte("minecraft:pvp", (byte) 1);
        data.putByte("minecraft:spectators_generate_chunks", (byte) 1);
        data.putInt("minecraft:max_command_sequence_length", 65536);
        data.putByte("minecraft:players_nether_portal_creative_delay", (byte) 0);
        data.putInt("minecraft:players_sleeping_percentage", 100);
        data.putByte("minecraft:advance_weather", (byte) 1);
        data.putInt("minecraft:max_block_modifications", 32768);
        data.putInt("minecraft:max_command_forks", 65536);
        data.putByte("minecraft:drowning_damage", (byte) 1);
        data.putByte("minecraft:show_advancement_messages", (byte) 1);
        data.putByte("minecraft:command_block_output", (byte) 1);
        data.putByte("minecraft:locator_bar", (byte) 1);
        data.putInt("minecraft:respawn_radius", 10);
        data.putByte("minecraft:raids", (byte) 1);
        data.putByte("minecraft:spawn_phantoms", (byte) 1);
        data.putByte("minecraft:max_snow_accumulation_height", (byte) 1);
        data.putByte("minecraft:limited_crafting", (byte) 0);
        data.putByte("minecraft:allow_entering_nether_using_portals", (byte) 1);
        data.putByte("minecraft:lava_source_conversion", (byte) 0);
        data.putByte("minecraft:tnt_explosion_drop_decay", (byte) 0);
        data.putByte("minecraft:universal_anger", (byte) 0);
        data.putByte("minecraft:keep_inventory", (byte) 0);
        data.putByte("minecraft:spawn_patrols", (byte) 1);
        data.putInt("minecraft:random_tick_speed", 0);
        data.putByte("minecraft:fire_damage", (byte) 1);
        data.putByte("minecraft:entity_drops", (byte) 1);
        data.putByte("minecraft:advance_time", (byte) 1);
        data.putByte("minecraft:command_blocks_work", (byte) 1);
        data.putByte("minecraft:spawn_wardens", (byte) 1);
        data.putByte("minecraft:water_source_conversion", (byte) 1);
        data.putByte("minecraft:projectiles_can_break_blocks", (byte) 1);
        data.putByte("minecraft:ender_pearls_vanish_on_death", (byte) 1);

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path game_rulesDat = datFolder.resolve("game_rules.dat");
        NbtIo.writeCompressed(root, game_rulesDat);

        // random_sequences.dat
        data = new CompoundTag();
        data.putByte("salt", (byte) 0);
        CompoundTag sequences = new CompoundTag();
        CompoundTag snow = new CompoundTag();
        snow.putLongArray("source", new long[]{0, 0});
        sequences.put("minecraft:blocks/snow", snow);
        data.put("sequences", sequences);

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path random_sequencesDat = datFolder.resolve("random_sequences.dat");
        NbtIo.writeCompressed(root, random_sequencesDat);

        // scheduled_events.dat
        data = new CompoundTag();
        data.put("events", new ListTag());

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path scheduled_eventsDat = datFolder.resolve("scheduled_events.dat");
        NbtIo.writeCompressed(root, scheduled_eventsDat);

        // scoreboard.dat
        root = new CompoundTag();
        root.put("data", new CompoundTag());
        root.putInt("DataVersion", dataVersion);

        Path scoreboardDat = datFolder.resolve("scoreboard.dat");
        NbtIo.writeCompressed(root, scoreboardDat);

        // stopwatches.dat
        data = new CompoundTag();
        data.put("stopwatches", new CompoundTag());

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path stopwatchesDat = datFolder.resolve("stopwatches.dat");
        NbtIo.writeCompressed(root, stopwatchesDat);

        // weather.dat
        data = new CompoundTag();
        data.putByte("raining", (byte) 0);
        data.putByte("thundering", (byte) 0);
        data.putByte("clear_weather_time", (byte) 0);
        data.putInt("rain_time", 0);
        data.putInt("thunder_time", 0);

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path weatherDat = datFolder.resolve("weather.dat");
        NbtIo.writeCompressed(root, weatherDat);

        // world_clocks.dat
        data = new CompoundTag();
        CompoundTag overworld = new CompoundTag();
        overworld.putLong("total_ticks", 30);
        data.put("minecraft:overworld", overworld);
        CompoundTag the_end = new CompoundTag();
        the_end.putLong("total_ticks", 30);
        data.put("minecraft:the_end", the_end);

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path world_clocksDat = datFolder.resolve("world_clocks.dat");
        NbtIo.writeCompressed(root, world_clocksDat);

        // world_gen_settings.dat
        data = new CompoundTag();
        data.putByte("bonus_chest", (byte) 0);
        data.putByte("generate_structures", (byte) 0);
        data.putLong("seed", 0);
        CompoundTag dimensions = new CompoundTag();

        overworld = new CompoundTag();
        overworld.putString("type", "minecraft:overworld");
        CompoundTag generator = new CompoundTag();
        generator.putString("type", "minecraft:flat");
        CompoundTag settings = new CompoundTag();
        settings.putByte("features", (byte) 0);
        settings.putString("biome", "minecraft:plains");
        settings.put("layers", new ListTag());
        settings.putByte("lakes", (byte) 0);
        ListTag structure_overrides = new ListTag();
        structure_overrides.add(StringTag.valueOf("minecraft:strongholds"));
        structure_overrides.add(StringTag.valueOf("minecraft:villages"));
        settings.put("structure_overrides", structure_overrides);
        generator.put("settings", settings);
        overworld.put("generator", generator);
        dimensions.put("minecraft:overworld", overworld);

        CompoundTag the_nether = new CompoundTag();
        the_nether.putString("type", "minecraft:the_nether");
        generator = new CompoundTag();
        generator.putString("type", "minecraft:flat");
        settings = new CompoundTag();
        settings.putString("biome", "minecraft:nether_wastes");
        settings.put("layers", new ListTag());
        settings.putByte("features", (byte) 0);
        settings.putByte("lakes", (byte) 0);
        generator.put("settings", settings);
        the_nether.put("generator", generator);
        dimensions.put("minecraft:the_nether", the_nether);

        the_end = new CompoundTag();
        the_end.putString("type", "minecraft:the_end");
        generator = new CompoundTag();
        generator.putString("type", "minecraft:flat");
        settings = new CompoundTag();
        settings.putString("biome", "minecraft:the_end");
        settings.put("layers", new ListTag());
        settings.putByte("features", (byte) 0);
        settings.putByte("lakes", (byte) 0);

        ListTag end_structure_overrides = new ListTag();
        settings.put("structure_overrides", end_structure_overrides);

        generator.put("settings", settings);
        the_end.put("generator", generator);
        dimensions.put("minecraft:the_end", the_end);

        if (!"minecraft:overworld".equals(spawnDimensionId)
                && !"minecraft:the_nether".equals(spawnDimensionId)
                && !"minecraft:the_end".equals(spawnDimensionId)) {
            CompoundTag customDim = new CompoundTag();
            customDim.putString("type", "minecraft:overworld");
            CompoundTag customGenerator = new CompoundTag();
            customGenerator.putString("type", "minecraft:flat");
            CompoundTag customSettings = new CompoundTag();
            customSettings.putByte("features", (byte) 0);
            customSettings.putString("biome", "minecraft:plains");
            customSettings.put("layers", new ListTag());
            customSettings.putByte("lakes", (byte) 0);
            customSettings.put("structure_overrides", new ListTag());
            customGenerator.put("settings", customSettings);
            customDim.put("generator", customGenerator);
            dimensions.put(spawnDimensionId, customDim);
        }

        data.put("dimensions", dimensions);

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path world_gen_settingsDat = datFolder.resolve("world_gen_settings.dat");
        NbtIo.writeCompressed(root, world_gen_settingsDat);

        // ender_dragon_fight.dat
        Path endData = activeWorldPath.resolve("dimensions").resolve("minecraft").resolve("the_end").resolve("data").resolve("minecraft");
        if (!Files.exists(endData)) Files.createDirectories(endData);

        data = new CompoundTag();
        data.putByte("dragon_killed", (byte) 1);
        data.putByte("needs_state_scanning", (byte) 0);
        data.putInt("respawn_time", 0);
        data.putByte("previously_killed", (byte) 1);
        data.put("gateways", new ListTag());

        root = new CompoundTag();
        root.put("data", data);
        root.putInt("DataVersion", dataVersion);

        Path dragonDat = endData.resolve("ender_dragon_fight.dat");
        NbtIo.writeCompressed(root, dragonDat);
    }
}
