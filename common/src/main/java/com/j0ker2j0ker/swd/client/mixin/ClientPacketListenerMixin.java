package com.j0ker2j0ker.swd.client.mixin;

import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import com.j0ker2j0ker.swd.client.download.SaveManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Shadow
    private ClientLevel level;

    @Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
    private void handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        if(!SaveManager.isSaving) return;

        Minecraft mc = Minecraft.getInstance();
        if(mc.isLocalServer() || mc.getCurrentServer() == null) return;
        int chunkX = packet.x();
        int chunkZ = packet.z();
        if (!SaveManager.isWithinSaveDistance(chunkX, chunkZ)) return;
        LevelChunk wc = this.level.getChunkSource().getChunk(chunkX, chunkZ, false);
        if (wc == null || wc.isEmpty() || mc.level == null) return;

        SaveManager.saveChunkToRegion(SaveManager.path, wc, true, mc.level.dimension());
        SaveManager.scheduleDelayedChunkResave(chunkX, chunkZ, mc.level.dimension());
    }

    @Inject(method = "handleForgetLevelChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;drop(Lnet/minecraft/world/level/ChunkPos;)V"))
    private void handleForgetLevelChunk(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        if(!SaveManager.isSaving) return;

        Minecraft mc = Minecraft.getInstance();
        if(mc.isLocalServer() || mc.getCurrentServer() == null) return;
        if (!SaveManager.isWithinSaveDistance(packet.pos())) return;

        SaveManager.saveChunkNow(packet.pos().getWorldPosition());
    }

    @Inject(method = "handleRemoveEntities", at = @At("HEAD"))
    private void handleRemoveEntities(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) packet.entityIds().forEach((int id) -> SaveManager.onEntityRemoved(id));
    }

    @Inject(method = "handleAddEntity", at = @At("HEAD"))
    private void handleAddEntity(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) SaveManager.onEntityAdded(packet.getUUID());
    }

    @Inject(method = "handleRespawn", at = @At("HEAD"))
    private void handleRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) SaveManager.onRespawn();
    }

    @Inject(method = "handleAwardStats", at = @At("TAIL"))
    private void handleAwardStats(ClientboundAwardStatsPacket packet, CallbackInfo ci) {
        SaveManager.cacheAwardStatsPacket(packet);
    }

    @Inject(method = "handleUpdateAdvancementsPacket", at = @At("TAIL"))
    private void handleUpdateAdvancementsPacket(ClientboundUpdateAdvancementsPacket packet, CallbackInfo ci) {
        SaveManager.cacheAdvancementPacket(packet);
    }
}