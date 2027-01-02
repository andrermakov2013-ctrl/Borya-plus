package dev.boryaplus.client;

import dev.boryaplus.network.BoryaNetwork;
import dev.boryaplus.network.BoryaTabletStatePayload;
import net.donila.friend.platform.Platform;
import net.donila.friend.wheel.WheelAsk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * Borya Plus tablet: displays the live task, location, meters, bag contents,
 * stock totals, persistent orders, integration progression, and Create diagnostics
 * reported by the logical server. Actions that mutate world state remain server-side
 * and are exposed through validated commands or the original request interface.
 */
public final class BoryaTabletScreen extends Screen {
    private static final int PANEL_WIDTH = 374;
    private static final int PANEL_HEIGHT = 253;
    private static final ResourceLocation FRAME = ResourceLocation.fromNamespaceAndPath(
            "boryaplus", "textures/gui/okno/borya_window_frame.png"
    );
    private static final ResourceLocation PLAQUE = ResourceLocation.fromNamespaceAndPath(
            "boryaplus", "textures/gui/okno/borya_window_plaque.png"
    );

    private static volatile BoryaTabletStatePayload latestState;
    private BoryaTabletStatePayload state;
    private boolean received;
    private int page = 2;
    private int refreshTicks;
    private int skillScrollOffset;

    public BoryaTabletScreen() {
        super(Component.literal("Планшет Бори"));
    }

    @Override
    protected void init() {
        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        this.addRenderableWidget(Button.builder(
                Component.literal("Поручение"),
                button -> {
                    this.onClose();
                    Platform.get().sendToServer(new WheelAsk(WheelAsk.НИКУДА));
                }
        ).bounds(left + 14, top + 218, 68, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal(pageLabel((this.page + 1) % 6)),
                button -> {
                    this.page = (this.page + 1) % 6;
                    this.skillScrollOffset = 0;
                    button.setMessage(Component.literal(pageLabel((this.page + 1) % 6)));
                }
        ).bounds(left + 86, top + 218, 70, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Обновить"),
                button -> {
                    received = false;
                    refreshTicks = 0;
                    BoryaNetwork.requestTabletSnapshot();
                }
        ).bounds(left + 160, top + 218, 68, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Настройки"),
                button -> {
                    this.minecraft.setScreen(new BoryaSettingsScreen());
                    BoryaNetwork.requestSettings();
                }
        ).bounds(left + 232, top + 218, 74, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Закрыть"),
                button -> this.onClose()
        ).bounds(left + 310, top + 218, 50, 20).build());
    }

    public static void acceptState(BoryaTabletStatePayload payload) {
        latestState = payload;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof BoryaTabletScreen screen) {
            screen.state = payload;
            screen.received = true;
        }
    }

    public static BoryaTabletStatePayload latestState() {
        return latestState;
    }

    public void requestInitialSnapshot() {
        this.received = false;
        this.refreshTicks = 0;
        BoryaNetwork.requestTabletSnapshot();
    }

    public void clientTick() {
        if (++this.refreshTicks >= 100) {
            this.refreshTicks = 0;
            BoryaNetwork.requestTabletSnapshot();
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Disable all vanilla background blur.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        // Draw and flush each background layer before adding the tablet UI.
        // This prevents buffered world-blur / texture layers from covering the panel.
        graphics.fill(0, 0, this.width, this.height, 0xD0000000);
        graphics.flush();

        int left = (this.width - PANEL_WIDTH) / 2;
        int top = (this.height - PANEL_HEIGHT) / 2;

        // A solid inner surface is intentional: the original frame texture is very dark
        // and can visually disappear against a blurred/dim world background.
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xFF242424);
        graphics.flush();
        graphics.blit(FRAME, left, top, 0, 0, PANEL_WIDTH, PANEL_HEIGHT, PANEL_WIDTH, PANEL_HEIGHT);
        graphics.flush();
        graphics.blit(PLAQUE, left + 145, top - 5, 0, 0, 84, 26, 84, 26);
        graphics.flush();

        graphics.drawCenteredString(this.font, "Планшет Бори", this.width / 2, top + 13, 0xFFFFFFFF);
        graphics.drawString(this.font, "ОБЗОР СПУТНИКА", left + 25, top + 36, 0xD6C6A7, false);
        graphics.fill(left + 186, top + 47, left + 187, top + 204, 0xFF645C50);

        if (!this.received || this.state == null) {
            graphics.drawCenteredString(
                    this.font,
                    "Получаю данные от Бори...",
                    this.width / 2,
                    top + 124,
                    0xE2D8C8
            );
        } else if (this.page == 0) {
            drawOrders(graphics, left, top);
        } else if (this.page == 1) {
            drawSupplies(graphics, left, top);
        } else if (this.page == 3) {
            drawIntegrations(graphics, left, top);
        } else if (this.page == 4) {
            drawCreateProduction(graphics, left, top);
        } else if (this.page == 5) {
            drawIntegrationSkills(graphics, left, top);
        } else if (!this.state.present()) {
            graphics.drawCenteredString(
                    this.font,
                    "Боря пока не найден в этом мире.",
                    this.width / 2,
                    top + 112,
                    0xE2D8C8
            );
            graphics.drawCenteredString(
                    this.font,
                    "Проверь, загружен ли мир, где он находится.",
                    this.width / 2,
                    top + 128,
                    0xAFA391
            );
        } else {
            drawActivity(graphics, left, top);
            drawMaterials(graphics, left, top);
            drawMeters(graphics, left, top);
            drawLocation(graphics, left, top);
        }

        // Finish panel text/bars before Minecraft draws the interactive buttons.
        graphics.flush();
        super.render(graphics, mouseX, mouseY, delta);
    }

    private void drawOrders(GuiGraphics graphics, int left, int top) {
        graphics.drawString(this.font, "ОБЩАЯ ОЧЕРЕДЬ ПОРУЧЕНИЙ", left + 25, top + 39, 0xFFFFFF, false);
        graphics.drawString(
                this.font,
                "Активных: " + this.state.openOrderCount() + "  •  Последние поручения",
                left + 25,
                top + 56,
                0xB7B0A3,
                false
        );

        List<BoryaTabletStatePayload.OrderView> orders = this.state.orders();
        if (orders.isEmpty()) {
            graphics.drawCenteredString(this.font, "Пока нет поручений.", this.width / 2, top + 112, 0xE2D8C8);
        } else {
            int y = top + 75;
            for (int i = 0; i < Math.min(5, orders.size()); i++) {
                BoryaTabletStatePayload.OrderView order = orders.get(i);
                int statusColor = switch (order.status()) {
                    case "В работе", "Добывает дерево", "Ищет еду" -> 0xFFE7C36E;
                    case "Приостановлено" -> 0xFFE6A06C;
                    case "Выполнено" -> 0xFF9BCC91;
                    case "Отменено" -> 0xFFB88C8C;
                    default -> 0xFFB7C9A6;
                };

                String heading = "#" + order.id() + "  •  " + order.status() + "  •  " + order.progress() + "%";
                graphics.drawString(this.font, heading, left + 25, y, statusColor, false);

                String detail = order.description();
                if (!order.requesterName().isBlank()) {
                    detail += "  (" + order.requesterName() + ")";
                }
                int maxWidth = PANEL_WIDTH - 52;
                String originalDetail = detail;
                while (detail.length() > 5 && this.font.width(detail) > maxWidth) {
                    detail = detail.substring(0, detail.length() - 1);
                }
                if (!detail.equals(originalDetail)) {
                    detail += "…";
                }
                graphics.drawString(this.font, detail, left + 25, y + 10, 0xFFE2D8C8, false);

                int barX = left + 25;
                int barY = y + 19;
                int barWidth = PANEL_WIDTH - 52;
                graphics.fill(barX, barY, barX + barWidth, barY + 3, 0xFF282720);
                int filled = Math.round(barWidth * (order.progress() / 100.0F));
                if (filled > 0) {
                    graphics.fill(barX, barY, barX + filled, barY + 3, statusColor);
                }
                y += 25;
            }
        }
        graphics.drawString(
                this.font,
                "Команды: /borya order start, pause, progress, complete",
                left + 25,
                top + 205,
                0xFFB7B0A3,
                false
        );
    }

    private void drawSupplies(GuiGraphics graphics, int left, int top) {
        graphics.drawString(this.font, "ДОСТУПНЫЕ ЗАПАСЫ БОРИ", left + 25, top + 39, 0xFFFFFF, false);
        graphics.drawString(this.font, "Остаток / нормальный запас", left + 25, top + 55, 0xFFB7B0A3, false);

        List<BoryaTabletStatePayload.SupplyView> supplies = this.state.supplies();
        if (supplies.isEmpty()) {
            graphics.drawCenteredString(
                    this.font,
                    "Данные о запасах пока не получены.",
                    this.width / 2,
                    top + 112,
                    0xFFE2D8C8
            );
            return;
        }

        int y = top + 72;
        int barX = left + 25;
        int barWidth = PANEL_WIDTH - 52;
        for (int i = 0; i < Math.min(7, supplies.size()); i++) {
            BoryaTabletStatePayload.SupplyView supply = supplies.get(i);
            boolean low = supply.amount() < supply.threshold();
            int color = low ? 0xFFE7C36E : 0xFF9BCC91;
            graphics.drawString(
                    this.font,
                    supply.label() + ": " + supply.amount() + " / " + supply.threshold(),
                    barX,
                    y,
                    color,
                    false
            );

            float fraction = supply.threshold() <= 0
                    ? 1.0F
                    : Mth.clamp(supply.amount() / (float) supply.threshold(), 0.0F, 1.0F);
            int barY = y + 10;
            graphics.fill(barX, barY, barX + barWidth, barY + 3, 0xFF282720);
            int filled = Math.round(barWidth * fraction);
            if (filled > 0) {
                graphics.fill(barX, barY, barX + filled, barY + 3, color);
            }
            y += 18;
        }

        graphics.drawString(
                this.font,
                "Учитываются сумка, вложенные рюкзаки и домашние сундуки.",
                left + 25,
                top + 199,
                0xFFB7B0A3,
                false
        );
        graphics.drawString(
                this.font,
                "Обычные ресурсы из доступных хранилищ Create тоже включены.",
                left + 25,
                top + 209,
                0xFFB7B0A3,
                false
        );
    }

    private static String pageLabel(int page) {
        return switch (page) {
            case 0 -> "Очередь";
            case 1 -> "Запасы";
            case 2 -> "Обзор";
            case 3 -> "Интеграции";
            case 4 -> "Производство";
            case 5 -> "Навыки";
            default -> "Обзор";
        };
    }

    private void drawIntegrations(GuiGraphics graphics, int left, int top) {
        graphics.drawString(this.font, "ИНТЕГРАЦИИ И НАВЫКИ", left + 25, top + 39, 0xFFFFFF, false);
        graphics.drawString(this.font, "Прогресс сохраняется в этом мире", left + 25, top + 55, 0xFFB7B0A3, false);

        List<BoryaTabletStatePayload.IntegrationView> integrations = this.state.integrations();
        if (integrations.isEmpty()) {
            graphics.drawCenteredString(this.font, "Дополнительные системы пока не обнаружены.", this.width / 2, top + 112, 0xFFE2D8C8);
            return;
        }

        int y = top + 73;
        for (int i = 0; i < Math.min(5, integrations.size()); i++) {
            BoryaTabletStatePayload.IntegrationView integration = integrations.get(i);
            String status;
            int color;
            if (integration.installed() && integration.seen()) {
                status = integration.used() ? "активна, использовалась" : "активна, ещё не использовалась";
                color = 0xFF9BCC91;
            } else if (integration.installed()) {
                status = "установлена, ожидает регистрации в мире";
                color = 0xFFE7C36E;
            } else if (integration.seen()) {
                status = "не установлена, прогресс сохранён";
                color = 0xFFE6A06C;
            } else {
                status = "не обнаружена";
                color = 0xFFB7B0A3;
            }

            graphics.drawString(this.font, integration.displayName(), left + 25, y, 0xFFE2D8C8, false);
            graphics.drawString(this.font, status, left + 25, y + 9, color, false);
            graphics.drawString(
                    this.font,
                    "Уровень " + integration.level() + "  •  опыт " + integration.experience(),
                    left + 25,
                    y + 18,
                    0xFFB7B0A3,
                    false
            );
            y += 26;
        }

        graphics.drawString(
                this.font,
                "Опыт начисляется только после успешного использования интеграции.",
                left + 25,
                top + 205,
                0xFFB7B0A3,
                false
        );
    }

    private List<IntegrationSkillRow> integrationSkillRows() {
        return this.state.integrations().stream()
                .filter(BoryaTabletStatePayload.IntegrationView::seen)
                .flatMap(integration -> integration.skills().stream().map(skill ->
                        new IntegrationSkillRow(integration.displayName(), integration.installed(), skill)))
                .toList();
    }

    private void drawIntegrationSkills(GuiGraphics graphics, int left, int top) {
        graphics.drawString(this.font, "ПРОКАЧКА НАВЫКОВ ИНТЕГРАЦИЙ", left + 25, top + 39, 0xFFFFFF, false);
        graphics.drawString(this.font, "Показываются только уже встреченные системы", left + 25, top + 55, 0xFFB7B0A3, false);

        List<IntegrationSkillRow> rows = integrationSkillRows();
        if (rows.isEmpty()) {
            graphics.drawCenteredString(this.font, "Боря пока не знаком с дополнительными системами.",
                    this.width / 2, top + 112, 0xFFE2D8C8);
            return;
        }

        int maxOffset = Math.max(0, rows.size() - 6);
        this.skillScrollOffset = Mth.clamp(this.skillScrollOffset, 0, maxOffset);
        int visible = Math.min(6, rows.size() - this.skillScrollOffset);
        for (int i = 0; i < visible; i++) {
            IntegrationSkillRow row = rows.get(this.skillScrollOffset + i);
            BoryaTabletStatePayload.IntegrationSkillView skill = row.skill();
            int y = top + 72 + i * 21;
            int titleColor = row.installed() ? 0xFFE2D8C8 : 0xFF9A9388;
            String title = row.integrationName() + " · " + skill.displayName();
            while (title.length() > 8 && this.font.width(title) > PANEL_WIDTH - 52) {
                title = title.substring(0, title.length() - 1);
            }
            if (!title.equals(row.integrationName() + " · " + skill.displayName())) title += "…";
            graphics.drawString(this.font, title, left + 25, y, titleColor, false);

            String progress = skill.level() >= 100
                    ? "Уровень 100 · максимум"
                    : "Уровень " + skill.level() + " · опыт " + skill.experience()
                    + " / " + skill.experienceToNextLevel();
            graphics.drawString(this.font, progress, left + 25, y + 10, 0xFFB7B0A3, false);

            int barX = left + 25;
            int barY = y + 18;
            int barWidth = PANEL_WIDTH - 52;
            graphics.fill(barX, barY, barX + barWidth, barY + 2, 0xFF282720);
            float fraction = skill.experienceToNextLevel() <= 0L
                    ? 1.0F
                    : Mth.clamp(skill.experience() / (float) skill.experienceToNextLevel(), 0.0F, 1.0F);
            int filled = Math.round(barWidth * fraction);
            if (filled > 0) graphics.fill(barX, barY, barX + filled, barY + 2, titleColor);
        }

        if (rows.size() > 6) {
            graphics.drawString(this.font,
                    "Колесо мыши: " + (this.skillScrollOffset + 1) + "–"
                            + (this.skillScrollOffset + visible) + " из " + rows.size(),
                    left + 25, top + 205, 0xFFB7B0A3, false);
        } else {
            graphics.drawString(this.font,
                    "Опыт начисляется после подтверждённого действия Бори.",
                    left + 25, top + 205, 0xFFB7B0A3, false);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.page == 5 && this.received && this.state != null) {
            int maxOffset = Math.max(0, integrationSkillRows().size() - 6);
            int direction = Double.compare(scrollY, 0.0);
            if (direction != 0) {
                this.skillScrollOffset = Mth.clamp(this.skillScrollOffset - direction, 0, maxOffset);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private record IntegrationSkillRow(
            String integrationName,
            boolean installed,
            BoryaTabletStatePayload.IntegrationSkillView skill
    ) {
    }

    private void drawCreateProduction(GuiGraphics graphics, int left, int top) {
        graphics.drawString(this.font, "ПРОИЗВОДСТВО CREATE", left + 25, top + 39, 0xFFFFFF, false);

        if (!this.state.createInstalled()) {
            graphics.drawCenteredString(this.font, "Create не установлен.", this.width / 2, top + 112, 0xFFE2D8C8);
            return;
        }
        if (!this.state.createAvailable()) {
            graphics.drawCenteredString(this.font, this.state.createMessage(), this.width / 2, top + 104, 0xFFE6A06C);
            return;
        }

        List<BoryaTabletStatePayload.CreatePlanView> plans = this.state.createPlans();
        graphics.drawString(this.font,
                "Рецептов: " + this.state.createRecipeCount()
                        + " • Станций: " + this.state.createStationCount()
                        + " • Планов: " + plans.size(),
                left + 25, top + 55, 0xFFB7B0A3, false);

        graphics.drawString(this.font, "ПЛАНЫ ПРОИЗВОДСТВА", left + 25, top + 72, 0xFFFFFF, false);
        int recipeY;
        if (plans.isEmpty()) {
            graphics.drawString(this.font, "Активных планов нет.", left + 25, top + 85, 0xFFB7B0A3, false);
            recipeY = top + 104;
        } else {
            int shownPlans = Math.min(2, plans.size());
            for (int i = 0; i < shownPlans; i++) {
                BoryaTabletStatePayload.CreatePlanView plan = plans.get(i);
                int y = top + 84 + i * 22;
                int statusColor = switch (plan.status()) {
                    case "В механическом прессе", "В мельнице", "В миксере", "Готово" -> 0xFF9BCC91;
                    case "Нужна проверка" -> 0xFFE6A06C;
                    case "Отменён" -> 0xFFB7B0A3;
                    default -> 0xFFE7C36E;
                };
                graphics.drawString(this.font,
                        "#" + plan.id() + " • " + plan.status() + " • " + plan.progress() + "%",
                        left + 25, y, statusColor, false);
                String route = plan.input() + " → " + plan.output();
                if (route.length() > 48) route = route.substring(0, 47) + "…";
                graphics.drawString(this.font, route, left + 25, y + 10, 0xFFE2D8C8, false);
            }
            recipeY = top + 84 + shownPlans * 22 + 4;
        }

        List<BoryaTabletStatePayload.CreateRecipeView> recipes = this.state.createRecipes();
        graphics.drawString(this.font, "РЕЦЕПТЫ И ХРАНИЛИЩА", left + 25, recipeY, 0xFFFFFF, false);
        if (recipes.isEmpty()) {
            graphics.drawString(this.font, "Рецепты и доступные хранилища не найдены.",
                    left + 25, recipeY + 12, 0xFFB7B0A3, false);
        } else {
            BoryaTabletStatePayload.CreateRecipeView recipe = recipes.getFirst();
            String heading = recipe.category() + " • " + recipe.recipeId();
            if (heading.length() > 48) heading = heading.substring(0, 47) + "…";
            graphics.drawString(this.font, heading, left + 25, recipeY + 12, 0xFFE7C36E, false);
            String route = recipe.inputs() + " → " + recipe.outputs();
            if (route.length() > 54) route = route.substring(0, 53) + "…";
            graphics.drawString(this.font, route, left + 25, recipeY + 22, 0xFFE2D8C8, false);
        }

        int stationY = Math.min(top + 169, recipeY + 36);
        graphics.drawString(this.font, "БЛИЖАЙШАЯ СТАНЦИЯ", left + 25, stationY, 0xFFFFFF, false);
        List<BoryaTabletStatePayload.CreateStationView> stations = this.state.createStations();
        if (stations.isEmpty()) {
            graphics.drawString(this.font, "Станции в радиусе поиска не найдены.",
                    left + 25, stationY + 12, 0xFFB7B0A3, false);
        } else {
            BoryaTabletStatePayload.CreateStationView station = stations.getFirst();
            graphics.drawString(this.font,
                    station.name() + " • " + station.coordinates(),
                    left + 25, stationY + 12, 0xFFE2D8C8, false);
            graphics.drawString(this.font, station.status(),
                    left + 25, stationY + 22, 0xFFB7B0A3, false);
        }
        graphics.drawString(this.font, "Автоподача: пресс, мельница и миксер.",
                left + 25, top + 199, 0xFFB7B0A3, false);
    }

    private void drawActivity(GuiGraphics graphics, int left, int top) {
        BoryaTabletStatePayload snapshot = this.state;
        graphics.drawString(this.font, "ТЕКУЩАЯ РАБОТА", left + 25, top + 49, 0xFFFFFF, false);
        graphics.drawString(
                this.font,
                snapshot.playerOrder() ? "Поручение игрока" : "Самостоятельное занятие",
                left + 25,
                top + 64,
                snapshot.playerOrder() ? 0xE9C46A : 0xA9C6A0,
                false
        );

        String activity = snapshot.currentActivity().isBlank() ? "Пока ничего не делает" : snapshot.currentActivity();
        List<net.minecraft.util.FormattedCharSequence> lines = this.font.split(Component.literal(activity), 145);
        int lineY = top + 82;
        for (int i = 0; i < Math.min(4, lines.size()); i++) {
            graphics.drawString(this.font, lines.get(i), left + 25, lineY, 0xE2D8C8, false);
            lineY += 11;
        }

        graphics.drawString(
                this.font,
                snapshot.viewerIsOwner() ? "Твои права: главный игрок" : "Твои права: помощник",
                left + 25,
                top + 137,
                0xB7B0A3,
                false
        );

        if (!snapshot.currentCraftItem().isBlank()) {
            String craftLine = "Изготавливает: " + snapshot.currentCraftItem();
            while (craftLine.length() > 5 && this.font.width(craftLine) > 145) {
                craftLine = craftLine.substring(0, craftLine.length() - 1);
            }
            if (!craftLine.equals("Изготавливает: " + snapshot.currentCraftItem())) {
                craftLine += "…";
            }
            graphics.drawString(this.font, craftLine, left + 25, top + 149, 0xFFE7C36E, false);
        }
    }

    private void drawMaterials(GuiGraphics graphics, int left, int top) {
        graphics.drawString(this.font, "МАТЕРИАЛЫ В СУМКЕ", left + 203, top + 49, 0xFFFFFF, false);
        graphics.drawString(
                this.font,
                snapshotSlotsText(),
                left + 203,
                top + 64,
                0xB7B0A3,
                false
        );

        List<String> materials = this.state.materials();
        if (materials.isEmpty()) {
            graphics.drawString(this.font, "Сумка пуста", left + 203, top + 87, 0xAFA391, false);
            return;
        }

        int y = top + 84;
        for (int i = 0; i < Math.min(8, materials.size()); i++) {
            String row = materials.get(i);
            int maxWidth = 144;
            if (this.font.width(row) > maxWidth) {
                while (row.length() > 4 && this.font.width(row + "…") > maxWidth) {
                    row = row.substring(0, row.length() - 1);
                }
                row += "…";
            }
            graphics.drawString(this.font, row, left + 203, y, 0xE2D8C8, false);
            y += 13;
        }
    }

    private String snapshotSlotsText() {
        return this.state.occupiedSlots() + " / " + this.state.totalSlots() + " занято";
    }

    private void drawMeters(GuiGraphics graphics, int left, int top) {
        drawBar(graphics, left + 25, top + 161, 98, 0xFFE18B83,
                "Здоровье", this.state.health(), this.state.maxHealth());
        drawBar(graphics, left + 25, top + 182, 98, 0xFFE3BD69,
                "Сытость", this.state.satiety(), 10.0F);
        drawBar(graphics, left + 203, top + 182, 126, 0xFF8DA8D7,
                "Энергия", this.state.energy(), 10.0F);
    }

    private void drawLocation(GuiGraphics graphics, int left, int top) {
        String dimension = switch (this.state.dimension()) {
            case "minecraft:overworld" -> "Верхний мир";
            case "minecraft:the_nether" -> "Незер";
            case "minecraft:the_end" -> "Энд";
            default -> this.state.dimension();
        };
        String coordinates = "Координаты: " + this.state.x() + " " + this.state.y() + " " + this.state.z();
        graphics.drawString(this.font, dimension, left + 203, top + 160, 0xB7B0A3, false);
        graphics.drawString(this.font, coordinates, left + 25, top + 202, 0xB7B0A3, false);
    }

    private void drawBar(GuiGraphics graphics, int x, int y, int width, int color, String label, float value, float max) {
        float safeMax = Math.max(0.01F, max);
        float fraction = Mth.clamp(value / safeMax, 0.0F, 1.0F);
        graphics.drawString(
                this.font,
                label + ": " + String.format(java.util.Locale.ROOT, "%.0f/%.0f", value, safeMax),
                x,
                y,
                0xE2D8C8,
                false
        );
        graphics.fill(x, y + 11, x + width, y + 15, 0xFF282720);
        graphics.fill(x, y + 11, x + Math.round(width * fraction), y + 15, color);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
