package dev.boryaplus.compat;

/** Pure status mapping for optional Create kinetic stations. */
final class CreateStationStatusRules {
    private CreateStationStatusRules() {
    }

    static String mechanicalCrafter(String phase, boolean occupied) {
        if (phase == null) return "Состояние не определяется";
        return switch (phase) {
            case "IDLE" -> occupied ? "Предметы ждут запуска механического сборщика" : "Свободен";
            case "ACCEPTING" -> "Принимает предметы в сетку";
            case "ASSEMBLING" -> "Собирает матрицу рецепта";
            case "EXPORTING" -> "Передаёт предметы следующему сборщику";
            case "WAITING" -> "Ожидает соседние сборщики";
            case "CRAFTING" -> "Создаёт результат рецепта";
            case "INSERTING" -> "Выводит готовый результат";
            default -> "Состояние не определяется";
        };
    }

    static String deployer(String state, String mode, boolean redstoneLocked,
                           boolean rotating, int pendingItems) {
        if (redstoneLocked) return "Заблокирован редстоуном";
        if ("PUNCH".equals(mode)) return rotating
                ? "Работает в режиме удара"
                : "Режим удара: нет вращения";
        if (!"USE".equals(mode)) return "Неизвестный режим деплойера";
        if (state == null) return "Состояние не определяется";
        return switch (state) {
            case "WAITING" -> pendingItems > 0
                    ? rotating ? "Предметы ожидают применения" : "Ожидает вращения для применения"
                    : rotating ? "Ожидает предметы" : "Нет вращения";
            case "EXPANDING" -> rotating
                    ? "Применяет установленный инструмент"
                    : "Остановлен во время применения";
            case "RETRACTING" -> rotating
                    ? "Возвращает инструмент"
                    : "Остановлен при возврате инструмента";
            case "DUMPING" -> rotating
                    ? "Выгружает результат"
                    : "Остановлен при выгрузке результата";
            default -> "Состояние не определяется";
        };
    }

    static String fan(String processingType, float maxDistance, boolean rotating) {
        if (!rotating) return "Нет вращения";
        if (!Float.isFinite(maxDistance) || maxDistance <= 0.0f) return "Поток не сформирован";
        if (processingType == null || processingType.isBlank()) return "Поток активен, катализатор не установлен";
        String operation = switch (processingType) {
            case "BlastingType" -> "обжигает предметы";
            case "HauntingType" -> "искажает предметы";
            case "SmokingType" -> "коптит предметы";
            case "SplashingType" -> "промывает предметы";
            default -> "выполняет обработку воздушным потоком";
        };
        return "Вентилятор " + operation;
    }

    static String saw(float remainingTime, boolean appliedRecipe, int inputCount,
                      int outputCount, boolean rotating) {
        if (!Float.isFinite(remainingTime) || inputCount < 0 || outputCount < 0) {
            return "Состояние не определяется";
        }
        if (inputCount > 0 && remainingTime > 0 && !appliedRecipe) {
            return rotating
                    ? "Пила обрабатывает предметы (вход: " + inputCount + ")"
                    : "Пила остановлена во время обработки (вход: " + inputCount + ")";
        }
        if (outputCount > 0) {
            return "Готовый результат ожидает выгрузки: " + outputCount + " предметов";
        }
        if (inputCount > 0) {
            return rotating
                    ? "Пила готовит обработку: " + inputCount + " предметов"
                    : "Предметы ожидают запуска пилы: " + inputCount;
        }
        return rotating ? "Есть вращение" : "Нет вращения";
    }
}
