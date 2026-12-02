package com.localskin.mixin;

import com.localskin.LocalSkinManager;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.SkinTextures;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * getSkin() is the single source of the skin texture AND the arm model (wide/slim)
 * for a client player, including first-person arms. We only replace it for the local player.
 */
@Mixin(AbstractClientPlayerEntity.class)
public abstract class AbstractClientPlayerEntityMixin {

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void localskin$overrideSkin(CallbackInfoReturnable<SkinTextures> cir) {
        if ((Object) this instanceof ClientPlayerEntity) {
            LocalSkinManager.rememberVanilla(cir.getReturnValue());
            SkinTextures custom = LocalSkinManager.getActiveSkin();
            if (custom != null) {
                cir.setReturnValue(custom);
            }
        }
    }
}
