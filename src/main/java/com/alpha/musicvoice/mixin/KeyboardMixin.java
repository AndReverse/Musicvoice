package com.alpha.musicvoice.mixin;

import com.alpha.musicvoice.client.MusicInjector;
import net.minecraft.client.Keyboard;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Keyboard.class)
public class KeyboardMixin {

    @Inject(method = "onKey", at = @At("HEAD"), cancellable = true)
    private void musicvoice$stopOnF5(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) {
        if (key == GLFW.GLFW_KEY_F5 && action == GLFW.GLFW_PRESS && MusicInjector.isPlaying()) {
            MusicInjector.stop();
            ci.cancel();
        }
    }
}
