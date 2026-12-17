package com.j0ker2j0ker.swd.forge;

import com.j0ker2j0ker.swd.client.Swd;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod(Swd.MOD_ID)
public class SwdForge {

    public SwdForge() {
        Swd.init(FMLPaths.CONFIGDIR.get());
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ModList.getModContainerById(Swd.MOD_ID).ifPresent(SwdForgeClient::register);
        }
    }
}
