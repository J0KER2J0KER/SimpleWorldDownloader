package com.j0ker2j0ker.swd.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(ClientLevel.class)
public interface ClientLevelAccessor {

    @Invoker("getAllMapData")
    Map<MapId, MapItemSavedData> swd$getAllMapData();
}
