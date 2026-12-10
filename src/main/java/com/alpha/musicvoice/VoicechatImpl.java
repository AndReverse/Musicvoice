package com.alpha.musicvoice;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;

public final class VoicechatImpl implements VoicechatPlugin {

    public static volatile VoicechatApi API;

    @Override
    public String getPluginId() {
        return "musicvoice";
    }

    @Override
    public void initialize(VoicechatApi api) {
        API = api;
    }
}
