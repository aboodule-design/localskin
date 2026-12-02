package com.localskin;

import com.localskin.screen.SkinScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.PlayerSkinWidget;
import net.minecraft.text.Text;

import java.util.List;

public class LocalSkinClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        LocalSkinManager.init();

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> LocalSkinManager.onJoin(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> LocalSkinManager.onDisconnect());

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof TitleScreen || screen instanceof GameMenuScreen) {
                addMenuWidgets(client, screen, scaledWidth, scaledHeight);
            }
        });
    }

    /** Adds a rotatable skin preview + "Change Skin" button on the left side of the main menu / pause menu. */
    private static void addMenuWidgets(MinecraftClient client, Screen screen, int w, int h) {
        List<ClickableWidget> widgets = Screens.getButtons(screen);
        int pw = 80;
        int ph = 112;
        int x = 8;
        // The vanilla buttons are ~200px wide and centered; only show the preview if there is free room on the left.
        boolean room = x + pw + 6 <= w / 2 - 102;

        if (room) {
            int top = Math.max(8, h / 2 - (ph + 24) / 2);
            PlayerSkinWidget preview = new PlayerSkinWidget(pw, ph, LocalSkinManager.previewModels(),
                    LocalSkinManager::getPreviewSkin);
            preview.setPosition(x, top);
            widgets.add(preview);
            widgets.add(ButtonWidget.builder(Text.literal("Change Skin"), b -> client.setScreen(new SkinScreen(screen)))
                    .dimensions(x, top + ph + 4, pw, 20)
                    .build());
        } else {
            widgets.add(ButtonWidget.builder(Text.literal("Change Skin"), b -> client.setScreen(new SkinScreen(screen)))
                    .dimensions(6, 6, pw, 20)
                    .build());
        }
    }
}
