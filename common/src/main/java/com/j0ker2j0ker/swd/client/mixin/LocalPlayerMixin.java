package com.j0ker2j0ker.swd.client.mixin;

import com.j0ker2j0ker.swd.client.download.SaveManager;
import com.j0ker2j0ker.swd.client.Swd;
import com.j0ker2j0ker.swd.client.util.SwdChunkMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void stopSavingOnDeath(CallbackInfo ci) {
        SaveManager.tickScoreboard();
        SaveManager.tickMaps();
        SaveManager.tickChunkTracking();
        SwdChunkMap.tick(Minecraft.getInstance());
        LocalPlayer player = (LocalPlayer) (Object) this;
        if (Swd.CONFIG != null && Swd.CONFIG.stopSavingOnDeath
                && SaveManager.isSaving && player.isDeadOrDying()) {
            SaveManager.stop();
        }
    }

    @Inject(method = "sendOpenInventory", at = @At("HEAD"))
    public void sendOpenInventory(CallbackInfo ci) {
        if (Minecraft.getInstance().player != null) {
            var vehicle = Minecraft.getInstance().player.getVehicle();
            SaveManager.lastClicked = vehicle;
            if (vehicle != null) {
                SaveManager.onEntityInteract(vehicle);
            }
        }
    }
}
