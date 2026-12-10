package com.alpha.musicvoice.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class MusicScreen extends Screen {

    private TextFieldWidget urlField;

    public MusicScreen() {
        super(Text.literal("Музыка для всех"));
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int centerY = this.height / 2;

        urlField = new TextFieldWidget(this.textRenderer, centerX - 160, centerY - 20, 320, 20, Text.literal("Ссылка"));
        urlField.setMaxLength(128);
        urlField.setPlaceholder(Text.literal("ссылка YouTube / VK / mp3 / m4a"));
        urlField.setText(MusicVoiceClient.lastUrl());
        addDrawableChild(urlField);
        setInitialFocus(urlField);

        addDrawableChild(ButtonWidget.builder(Text.literal("OK"), button -> submit())
                .dimensions(centerX - 160, centerY + 14, 100, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Стоп"), button -> {
            MusicInjector.stop();
            close();
        }).dimensions(centerX - 50, centerY + 14, 100, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Отмена"), button -> close())
                .dimensions(centerX + 60, centerY + 14, 100, 20).build());
    }

    private void submit() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) {
            return;
        }
        MusicVoiceClient.rememberUrl(url);
        MusicInjector.load(url);
        close();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            submit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, this.height / 2 - 50, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("YouTube, VK, SoundCloud или прямая ссылка на файл. Звук идёт в микрофон голосового чата"),
                this.width / 2, this.height / 2 - 36, 0xA0A0A0);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
