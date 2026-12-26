package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CreateStationStatusRulesTest {
    @Test
    void mapsMechanicalCrafterPhases() {
        assertEquals("Свободен", CreateStationStatusRules.mechanicalCrafter("IDLE", false));
        assertEquals("Предметы ждут запуска механического сборщика",
                CreateStationStatusRules.mechanicalCrafter("IDLE", true));
        assertEquals("Принимает предметы в сетку",
                CreateStationStatusRules.mechanicalCrafter("ACCEPTING", false));
        assertEquals("Собирает матрицу рецепта",
                CreateStationStatusRules.mechanicalCrafter("ASSEMBLING", false));
        assertEquals("Передаёт предметы следующему сборщику",
                CreateStationStatusRules.mechanicalCrafter("EXPORTING", false));
        assertEquals("Ожидает соседние сборщики",
                CreateStationStatusRules.mechanicalCrafter("WAITING", false));
        assertEquals("Создаёт результат рецепта",
                CreateStationStatusRules.mechanicalCrafter("CRAFTING", false));
        assertEquals("Выводит готовый результат",
                CreateStationStatusRules.mechanicalCrafter("INSERTING", false));
        assertEquals("Состояние не определяется",
                CreateStationStatusRules.mechanicalCrafter("UNKNOWN", false));
        assertEquals("Состояние не определяется",
                CreateStationStatusRules.mechanicalCrafter(null, false));
    }

    @Test
    void reportsDeployerModeAndMotion() {
        assertEquals("Заблокирован редстоуном",
                CreateStationStatusRules.deployer("WAITING", "USE", true, true, 1));
        assertEquals("Применяет установленный инструмент",
                CreateStationStatusRules.deployer("EXPANDING", "USE", false, true, 0));
        assertEquals("Остановлен во время применения",
                CreateStationStatusRules.deployer("EXPANDING", "USE", false, false, 0));
        assertEquals("Выгружает результат",
                CreateStationStatusRules.deployer("DUMPING", "USE", false, true, 0));
        assertEquals("Работает в режиме удара",
                CreateStationStatusRules.deployer("EXPANDING", "PUNCH", false, true, 0));
        assertEquals("Режим удара: нет вращения",
                CreateStationStatusRules.deployer("EXPANDING", "PUNCH", false, false, 0));
        assertEquals("Неизвестный режим деплойера",
                CreateStationStatusRules.deployer("WAITING", "OTHER", false, true, 0));
        assertEquals("Состояние не определяется",
                CreateStationStatusRules.deployer(null, "USE", false, true, 0));
        assertEquals("Предметы ожидают применения",
                CreateStationStatusRules.deployer("WAITING", "USE", false, true, 2));
        assertEquals("Ожидает предметы",
                CreateStationStatusRules.deployer("WAITING", "USE", false, true, 0));
    }

    @Test
    void reportsFanCatalystAndProcessingType() {
        assertEquals("Нет вращения", CreateStationStatusRules.fan("BlastingType", 4.0f, false));
        assertEquals("Поток не сформирован", CreateStationStatusRules.fan("", 0.0f, true));
        assertEquals("Поток активен, катализатор не установлен",
                CreateStationStatusRules.fan("", 4.0f, true));
        assertEquals("Вентилятор обжигает предметы",
                CreateStationStatusRules.fan("BlastingType", 4.0f, true));
        assertEquals("Вентилятор промывает предметы",
                CreateStationStatusRules.fan("SplashingType", 4.0f, true));
        assertEquals("Вентилятор коптит предметы",
                CreateStationStatusRules.fan("SmokingType", 4.0f, true));
        assertEquals("Вентилятор искажает предметы",
                CreateStationStatusRules.fan("HauntingType", 4.0f, true));
        assertEquals("Поток не сформирован",
                CreateStationStatusRules.fan("BlastingType", Float.NaN, true));
        assertEquals("Поток не сформирован",
                CreateStationStatusRules.fan("BlastingType", Float.POSITIVE_INFINITY, true));
        assertEquals("Вентилятор выполняет обработку воздушным потоком",
                CreateStationStatusRules.fan("CustomProcessingType", 4.0f, true));
    }

    @Test
    void reportsSawInputProcessingAndOutputIndependently() {
        assertEquals("Пила обрабатывает предметы (вход: 2)",
                CreateStationStatusRules.saw(12.5f, false, 2, 0, true));
        assertEquals("Пила остановлена во время обработки (вход: 1)",
                CreateStationStatusRules.saw(2.0f, false, 1, 0, false));
        assertEquals("Готовый результат ожидает выгрузки: 5 предметов",
                CreateStationStatusRules.saw(0.0f, true, 0, 5, true));
        assertEquals("Предметы ожидают запуска пилы: 1",
                CreateStationStatusRules.saw(-1.0f, false, 1, 0, false));
        assertEquals("Состояние не определяется",
                CreateStationStatusRules.saw(Float.NaN, false, 0, 0, true));
    }
}
