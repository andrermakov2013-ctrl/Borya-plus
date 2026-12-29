package dev.boryaplus.compat;

import java.util.List;
import java.util.Map;

/**
 * Data-only definition of Borya's optional-mod skill branches.
 * These identifiers are persisted in the world save, so do not rename them
 * without adding a save migration.
 */
public final class IntegrationSkillCatalog {
    public static final int MAX_LEVEL = IntegrationSkillProgressRules.MAX_LEVEL;

    private static final Map<String, List<SkillDefinition>> SKILLS = Map.of(
            IntegrationManager.CREATE, List.of(
                    new SkillDefinition("mechanisms", "Механизмы", "Работа с кинетическими механизмами и передачей вращения."),
                    new SkillDefinition("processing", "Обработка", "Работа с прессами, мельницами, миксерами и другими станциями."),
                    new SkillDefinition("logistics", "Логистика", "Доставка материалов из хранилищ Create к рабочим станциям."),
                    new SkillDefinition("automation", "Автоматизация", "Построение устойчивых производственных цепочек."),
                    new SkillDefinition("engineering", "Инженерия", "Планирование и обслуживание сложных конструкций."),
                    new SkillDefinition("trains", "Поезда", "Посадка в пассажирские места, поездки и безопасное использование поездов Create.")
            ),
            IntegrationManager.BACKPACKS, List.of(
                    new SkillDefinition("capacity", "Грузоподъёмность", "Рациональное использование доступного места."),
                    new SkillDefinition("sorting", "Сортировка", "Сортировка и распределение предметов."),
                    new SkillDefinition("upgrades", "Модификации", "Использование улучшений рюкзака."),
                    new SkillDefinition("logistics", "Логистика", "Перенос и доставка ресурсов между рабочими местами.")
            ),
            IntegrationManager.STEAM_N_RAILS, List.of(
                    new SkillDefinition("trains", "Поезда", "Подготовка и использование поездов."),
                    new SkillDefinition("stations", "Станции", "Работа со станциями и остановками."),
                    new SkillDefinition("routing", "Маршруты", "Планирование железнодорожных маршрутов."),
                    new SkillDefinition("maintenance", "Обслуживание", "Обслуживание железнодорожной инфраструктуры.")
            ),
            IntegrationManager.AERONAUTICS, List.of(
                    new SkillDefinition("assembly", "Сборка", "Сборка физических конструкций."),
                    new SkillDefinition("flight", "Полёт", "Управление воздушными конструкциями."),
                    new SkillDefinition("safety", "Безопасность", "Подготовка и безопасная эксплуатация.")
            ),
            IntegrationManager.FARMERS_DELIGHT, List.of(
                    new SkillDefinition("cooking", "Готовка", "Приготовление блюд по рецептам Farmer's Delight."),
                    new SkillDefinition("food_prep", "Подготовка продуктов", "Подготовка ингредиентов и кухонных станций."),
                    new SkillDefinition("kitchen_logistics", "Кухонная логистика", "Хранение, сортировка и подача продуктов.")
            )
    );

    private IntegrationSkillCatalog() {
    }

    public static List<SkillDefinition> skillsFor(String integrationId) {
        return SKILLS.getOrDefault(integrationId, List.of());
    }

    public static boolean contains(String integrationId, String skillId) {
        return skillsFor(integrationId).stream().anyMatch(skill -> skill.id().equals(skillId));
    }

    public static long experienceToNextLevel(int currentLevel) {
        return IntegrationSkillProgressRules.experienceToNextLevel(currentLevel);
    }

    public record SkillDefinition(String id, String displayName, String description) {
    }
}
