package com.alpha.musicvoice.mixin;

import com.alpha.musicvoice.client.MusicInjector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "de.maxhenkel.voicechat.voice.client.MicThread", remap = false)
public class MicThreadMixin {

    @Inject(method = "pollProcessedAudio", at = @At("RETURN"), cancellable = true, remap = false)
    private void musicvoice$muteMic(boolean whispering, CallbackInfoReturnable<short[]> cir) {
        if (MusicInjector.isPlaying()) {
            cir.setReturnValue(null);
        }
    }
}
