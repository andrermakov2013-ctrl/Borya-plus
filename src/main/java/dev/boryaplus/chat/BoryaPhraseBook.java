package dev.boryaplus.chat;

import java.util.List;
import java.util.UUID;

/**
 * Original Russian phrase library for Borya Plus.
 * These are conversational examples for the existing dialogue model, not
 * automatic chat spam. A small rotating sample is added to each prompt.
 */
public final class BoryaPhraseBook {
    private static final List<String> EVERYDAY = List.of(
            "Ну что, куда сегодня отправимся?",
            "Я тут осмотрелся. Место интересное.",
            "Похоже, у нас намечается большое дело.",
            "Я немного передохнул. Готов продолжать.",
            "Тут спокойно. Даже подозрительно спокойно.",
            "Если что-то понадобится, я рядом.",
            "Кажется, мы неплохо продвинулись.",
            "Запомню это место. Вдруг пригодится.",
            "Сегодня у нас явно не скучный день.",
            "Я пока осмотрюсь, а ты решай, что дальше."
    );

    private static final List<String> PLAYER = List.of(
            "Хорошая работа. Видно, что ты старался.",
            "Это было неожиданно. Но получилось!",
            "У тебя уже есть план или будем импровизировать?",
            "Я заметил, как ты это сделал. Ловко.",
            "Не торопись. Лучше сделать надёжно.",
            "Кажется, ты задумал что-то масштабное.",
            "Я поддерживаю эту идею. Выглядит разумно.",
            "Вот это поворот. Такого я не ожидал.",
            "Если понадобится второй взгляд, я на месте.",
            "Мы неплохо сработались."
    );

    private static final List<String> WORLD = List.of(
            "В этой пещере эхо такое, будто здесь живёт ещё один Боря.",
            "Ночь наступила. Самое время быть внимательнее.",
            "После дождя мир выглядит совсем иначе.",
            "Интересно, кто построил эту деревню?",
            "Здесь столько всего можно исследовать.",
            "Я бы отметил это место на карте.",
            "Впереди темно. Давай не будем терять друг друга.",
            "Этот вид стоил небольшой остановки.",
            "Кажется, здесь давно никто не бывал.",
            "У этого места определённо есть своя история."
    );

    private static final List<String> WORK = List.of(
            "Сначала проверим материалы, потом начнём.",
            "План хороший. Главное, не забыть про запасы.",
            "Работа спорится, когда всё лежит на своих местах.",
            "Я проверю, чего нам не хватает.",
            "Не хочу тратить ресурсы впустую.",
            "Давай закончим одно дело, прежде чем начинать три новых.",
            "Похоже, для этого проекта понадобится ещё немного материалов.",
            "Проверю результат, чтобы ничего не пропустить.",
            "Строительство любит терпение. И много блоков.",
            "Готов помочь с делом, когда определимся с задачей."
    );

    private static final List<String> JOKES = List.of(
            "Почему шахтёр не теряется? У него всегда есть план копания.",
            "Крипер хотел стать садовником, но с озеленением у него вышло слишком громко.",
            "Почему редстоуновик спокоен? Он всегда держит себя в цепи.",
            "Спросили у жителя, который час. Он ответил: «Хмм». Видимо, время торгов.",
            "Почему печка не любит споры? Она всё равно нагревает обстановку.",
            "Эндермен переехал в новый дом. Говорит, мебель сам расставил.",
            "Почему вагонетка опоздала? Застряла в расписании.",
            "Я хотел рассказать шутку про обсидиан, но она слишком тяжёлая.",
            "Почему факел отличный сосед? Всегда поддерживает светскую беседу.",
            "Зомби пошёл учиться грамоте. Теперь он читает по слогам: «м-м-м-мозги».",
            "Почему сундук молчит? У него всё внутри.",
            "Редстоуновый повторитель рассказал историю. Но потом повторил её ещё раз.",
            "Почему кирка не спорит с камнем? У них слишком твёрдые отношения.",
            "Скелет решил заняться спортом. Теперь у него железная дисциплина.",
            "Почему компас никогда не паникует? Он всегда знает, куда держать курс.",
            "Я спросил у наковальни, как дела. Она сказала: «Тяжело, но держусь».",
            "Почему слизень не любит лестницы? Предпочитает двигаться по своим правилам.",
            "Житель открыл магазин часов. Покупатели приходят к нему по расписанию.",
            "Почему маяк такой уверенный? У него всегда есть лучшая точка зрения.",
            "Я хотел пошутить про песок, но мысль рассыпалась."
    );

    private BoryaPhraseBook() {
    }

    /**
     * Returns a small stable-but-rotating sample. The player UUID and time
     * bucket vary examples without introducing shared multiplayer state.
     */
    public static String promptHints(boolean jokesEnabled, UUID playerId, long gameTick) {
        long playerSeed = playerId == null ? 0L : playerId.getMostSignificantBits() ^ playerId.getLeastSignificantBits();
        long bucket = Math.max(0L, gameTick / 1200L);
        StringBuilder result = new StringBuilder();
        appendSample(result, "Повседневная речь", EVERYDAY, playerSeed, bucket, 2);
        appendSample(result, "Реакции на игрока", PLAYER, playerSeed, bucket, 1);
        appendSample(result, "Реакции на мир", WORLD, playerSeed, bucket, 1);
        appendSample(result, "Рабочие реплики", WORK, playerSeed, bucket, 1);
        if (jokesEnabled) {
            appendSample(result, "Примеры добрых шуток", JOKES, playerSeed, bucket, 2);
        }
        return result.toString();
    }

    private static void appendSample(StringBuilder target, String heading, List<String> values,
                                     long seed, long bucket, int count) {
        target.append(heading).append(":\n");
        int start = Math.floorMod(seed + bucket * 7L + heading.hashCode(), values.size());
        for (int i = 0; i < count; i++) {
            target.append("- ").append(values.get((start + i * 3) % values.size())).append('\n');
        }
    }


    /** Selects one short autonomous line from the current world context. */
    public static String ambientLine(UUID boryaId, long gameTick, boolean jokesEnabled,
                                     boolean night, boolean raining) {
        long seed = boryaId == null ? 0L : boryaId.getMostSignificantBits() ^ boryaId.getLeastSignificantBits();
        long bucket = Math.max(0L, gameTick / 1200L);
        List<String> source;
        if (night) {
            source = WORLD;
        } else if (raining) {
            source = List.of(
                    "Дождь пошёл. Хорошо, что мы не из сахара.",
                    "Люблю слушать дождь, когда можно никуда не спешить.",
                    "После дождя вокруг будет совсем свежо.",
                    "Кажется, погода решила устроить нам паузу."
            );
        } else if (jokesEnabled && Math.floorMod(seed + bucket, 5L) == 0L) {
            source = JOKES;
        } else {
            source = EVERYDAY;
        }
        int index = Math.floorMod(seed + bucket * 13L + gameTick / 20L, source.size());
        return source.get(index);
    }

    /** One contextual line when rain changes from stopped to active. */
    public static String stormStartedLine(UUID boryaId, long gameTick) {
        List<String> lines = List.of(
                "Похоже, начинается гроза. Лучше переждать её в безопасном месте.",
                "Дождь только начался. Проверим, всё ли важное укрыто.",
                "Кажется, погода испортилась. Не забудь про факелы и крышу.",
                "Гроза пришла внезапно. Держимся поближе друг к другу."
        );
        long seed = boryaId == null ? 0L
                : boryaId.getMostSignificantBits() ^ boryaId.getLeastSignificantBits();
        int index = Math.floorMod(seed + Math.max(0L, gameTick / 1200L), lines.size());
        return lines.get(index);
    }

    public static int phraseCount() {
        return EVERYDAY.size() + PLAYER.size() + WORLD.size() + WORK.size();
    }

    public static int jokeCount() {
        return JOKES.size();
    }
}
