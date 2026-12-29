# Simple World Downloader

The saved world will be in the same folder as your singleplayer worlds.

This mod adds a button to the Escape menu which allows you to download a copy of the server you are on to singleplayer.

## Download

[Modrinth](https://modrinth.com/mod/simple-world-downloader) · [CurseForge](https://www.curseforge.com/minecraft/mc-mods/simple-world-downloader) · [GitHub Releases](https://github.com/J0KER2J0KER/SimpleWorldDownloader/releases/latest)

- **Loaders:** Fabric, Quilt, NeoForge, Forge
- **Fabric and Quilt** require the [Fabric API](https://modrinth.com/mod/fabric-api).

## Quick start

1. Join a server.
2. Open the pause menu (Escape).
3. Click the start button in the bottom left corner.
4. Explore, and open the containers you want to keep.
5. Click the stop button.

The world appears in your singleplayer list. It opens in Creative mode with cheats enabled.

The button next to start/stop opens the settings. You can also use `/swd config`.

## What is downloaded

### World

- Blocks and block entities
- Entities, including item frames and their items
- Maps the server has sent to you
- Scoreboard and teams
- Server resource pack (if you accepted it)
- Server icon as world icon

### Containers and villagers

- Chests, barrels, shulker boxes and other containers
- Ender Chest
- Books in lecterns
- Entity inventories (chest boats, horses, ...)
- Villager trades

### Player

- Inventory
- Advancements
- Statistics

## While downloading

- **Chunk map:** a minimap that shows which chunks are already saved
- **Resume:** continue an earlier download in the same world
- **Notifications:** action bar, boss bar or off
- **Low disk space warning:** shown when less than 1 GB is free

## What you need to know

- Containers and entity inventories are only saved if you open them while the download is running.
- Villager trades are only saved if you open the trading screen while the download is running.
- Statistics are only saved if you open the statistics screen while the download is running.
- Only data that the server sends to your client can be saved.
- Random ticks are turned off in the saved world, so crops do not grow. To restore the vanilla behavior, run `/gamerule random_tick_speed 3`.

## Settings

| Setting | Description | Default |
|---|---|---|
| Save world to | Name of the saved world. Empty uses the server address. Existing chunks in a world with this name are overwritten. | empty |
| Automatically download | Start downloading when you join a server. | Off |
| Resume saving | Continue an earlier download of the same world. | On |
| Stop saving on death | Stop the download when you die. | Off |
| Notifications | Action Bar, Boss Bar or Off. | Action Bar |
| Include entities | Save entities and their inventories. | On |
| Include scoreboard | Save scoreboard and teams. | On |
| Include player data | Save your player data. | On |
| Include resource packs | Save the server resource pack. | On |
| Lock untraded villagers | Give untraded villagers 1 XP so they keep their trades. | Off |
| Chunk re-save delay | Delay before a changed chunk is saved again (up to 5 s). | Off |
| Save distance | How many chunks around you are saved (0 = only your chunk). | Render Distance |
| Chunk map | Off, While downloading or Always. | While downloading |
| ZIP after download | Pack the world into a ZIP when saving stops and show the share pop-up. | On |

## ZIP export

When you stop a download, the world is packed into a ZIP in the `swd-backups` folder and a pop-up lets you share it by copying it to a folder of your choice. You can also use the share button for the last world in the settings.

## Replays

You can also download a world from a [Flashback](https://github.com/Moulberry/Flashback) or [Replay Mod](https://github.com/ReplayMod/ReplayMod) recording. Open the recording in the replay viewer, press Escape and click the download button in the bottom left corner.

## License

[GPL-3.0](LICENSE.txt)

## Images

<img width="2560" height="1440" alt="screenshot" src="https://github.com/user-attachments/assets/1a0f8344-ac26-4c8d-918b-1615f5816d4e" />
