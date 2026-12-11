package dev.boryaplus.client;

import dev.boryaplus.network.BoryaNetwork;
import dev.boryaplus.network.BoryaSettingsStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Borya-themed personal communication settings screen.
 * Reuses the original Borya window frame and plaque textures.
 */
public final class BoryaSettingsScreen extends Screen {
    private static final int PANEL_WIDTH = 374;
    private static final int PANEL_HEIGHT = 253;
    private static final ResourceLocation FRAME = ResourceLocation.fromNamespaceAndPath(
            "boryaplus", "textures/gui/okno/borya_window_frame.png"
    );
    private static final ResourceLocation PLAQUE = ResourceLocation.fromNamespaceAndPath(
            "boryaplus", "textures/gui/okno/borya_window_plaque.png"
    );

    private static final String[] MODES = {"RESERVED", "LIVELY", "TALKATIVE"};
    private static final String[] MODE_LABELS = {"Сдержанный", "Живой", "Общительный"};

    private String communicationMode = "LIVELY";
    private boolean jokesEnabled = true;
    private boolean suggestionsEnabled = true;
    private boolean synchronizedWithServer;

    private final Button[] modeButtons = new Button[3];
    private Button jokesButton;
    private Button suggestionsButton;

    public BoryaSettingsScreen() {
        super(Component.literal("Общение с Борей"));
    }

    @Override
    protected void init() {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        int modeWidth = 102;
        int modeGap = 5;
        int modeLeft = left + (PANEL_WIDTH - (modeWidth * 3 + modeGap * 2)) / 2;
        for (int i = 0; i < MODES.length; i++) {
            final String selected = MODES[i];
            modeButtons[i] = this.addRenderableWidget(Button.builder(
                    Component.literal(MODE_LABELS[i]),
                    button -> chooseMode(selected)
            ).bounds(modeLeft + i * (modeWidth + modeGap), top + 72, modeWidth, 20).build());
        }

        int wideX = left + 27;
        int wideWidth = PANEL_WIDTH - 54;
        jokesButton = this.addRenderableWidget(Button.builder(
                Component.literal("Шутки: включены"),
                button -> {
                    jokesEnabled = !jokesEnabled;
                    refreshLabels();
                    sendUpdate();
                }
        ).bounds(wideX, top + 119, wideWidth, 20).build());

        suggestionsButton = this.addRenderableWidget(Button.builder(
                Component.literal("Самостоятельные предложения: включены"),
                button -> {
                    suggestionsEnabled = !suggestionsEnabled;
                    refreshLabels();
                    sendUpdate();
                }
        ).bounds(wideX, top + 153, wideWidth, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Старые настройки Бори"),
                button -> this.minecraft.setScreen(new BoryaLegacySettingsScreen(this)))
                .bounds(left + 25, top + 207, 170, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Готово"), button -> this.onClose())
                .bounds(left + 249, top + 207, 100, 20).build());

        refreshLabels();
    }

    private void chooseMode(String selected) {
        communicationMode = selected;
        refreshLabels();
        sendUpdate();
    }

    private void sendUpdate() {
        if (synchronizedWithServer) {
            BoryaNetwork.updateSettings(communicationMode, jokesEnabled, suggestionsEnabled);
        }
    }

    private void refreshLabels() {
        for (int i = 0; i < modeButtons.length; i++) {
            if (modeButtons[i] == null) {
                continue;
            }
            String marker = communicationMode.equals(MODES[i]) ? "✓ " : "";
            modeButtons[i].setMessage(Component.literal(marker + MODE_LABELS[i]));
            modeButtons[i].active = synchronizedWithServer;
        }

        if (jokesButton != null) {
            jokesButton.setMessage(Component.literal(
                    "Шутки: " + (jokesEnabled ? "включены" : "выключены")
            ));
            jokesButton.active = synchronizedWithServer;
        }
        if (suggestionsButton != null) {
            suggestionsButton.setMessage(Component.literal(
                    "Самостоятельные предложения: " + (suggestionsEnabled ? "включены" : "выключены")
            ));
            suggestionsButton.active = synchronizedWithServer;
        }
    }

    public static void acceptSettings(BoryaSettingsStatePayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof BoryaSettingsScreen screen) {
            screen.communicationMode = payload.communicationMode();
            screen.jokesEnabled = payload.jokesEnabled();
            screen.suggestionsEnabled = payload.autonomousSuggestionsEnabled();
            screen.synchronizedWithServer = true;
            screen.refreshLabels();
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Disable all vanilla background blur.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {

        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;
        graphics.blit(FRAME, left, top, 0, 0, PANEL_WIDTH, PANEL_HEIGHT, PANEL_WIDTH, PANEL_HEIGHT);
        graphics.blit(PLAQUE, left + 145, top - 5, 0, 0, 84, 26, 84, 26);

        graphics.drawCenteredString(this.font, "Общение с Борей", this.width / 2, top + 13, 0xFFFFFF);
        graphics.drawCenteredString(this.font, "Выбери, как Боря будет с тобой общаться", this.width / 2, top + 47, 0xE2D8C8);
        graphics.drawString(this.font, "Стиль общения", left + 28, top + 60, 0xFFFFFF, false);
        graphics.drawString(this.font, "Дополнительное поведение", left + 28, top + 106, 0xFFFFFF, false);

        if (!synchronizedWithServer) {
            graphics.drawCenteredString(this.font, "Получаю сохранённые настройки мира...", this.width / 2, top + 188, 0xD6C6A7);
        }

        super.render(graphics, mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
