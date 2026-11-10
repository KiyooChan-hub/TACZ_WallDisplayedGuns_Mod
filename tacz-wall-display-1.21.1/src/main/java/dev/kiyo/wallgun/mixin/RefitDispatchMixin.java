package dev.kiyo.wallgun.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.client.input.GunInputHandler;
import com.tacz.guns.client.input.RefitKey;
import dev.kiyo.wallgun.client.PlacementClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The shared input gate runs before TaCZ reaches its refit binding. */
@Mixin(value = GunInputHandler.class, remap = false)
public abstract class RefitDispatchMixin {
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private static void wallgun$dispatchRefitInPlacementMode(InputConstants.Key key, CallbackInfo ci) {
        if (PlacementClient.interceptGun() && RefitKey.REFIT_KEY.isActiveAndMatches(key)) {
            RefitKey.onRefitPress();
            ci.cancel();
        }
    }
}
