package com.j0ker2j0ker.swd.client.mixin;

import com.j0ker2j0ker.swd.client.download.SaveManager;
import com.j0ker2j0ker.swd.client.download.WorldZipper;
import com.j0ker2j0ker.swd.client.util.SwdChunkMap;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {

    @Inject(method = "disconnectFromWorld", at = @At("HEAD"))
    private void onDisconnect(Component message, CallbackInfo ci) {
        SaveManager.stop();
        SwdChunkMap.clear();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void swd$tick(CallbackInfo ci) {
        WorldZipper.tick((Minecraft) (Object) this);
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void swd$onStop(CallbackInfo ci) {
        WorldZipper.beginGameShutdown();
    }

    @Inject(method = "exitWorldAndClose", at = @At("HEAD"))
    private void swd$onExitWorldAndClose(CallbackInfo ci) {
        WorldZipper.beginGameShutdown();
    }

}
