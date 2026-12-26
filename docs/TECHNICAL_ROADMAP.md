# Borya Plus — технический план / Technical Roadmap

## Русский

Целевая платформа: Minecraft 1.21.1, NeoForge 21.1.x, Java 21.

### 1. Цель проекта

Borya Plus — единый самостоятельный мод с оригинальным Борей внутри. McFriend не должен устанавливаться отдельно. Главный принцип: расширять оригинального персонажа, сохраняя его характер, модель, анимации, мимику, диалоги, интерфейсы и существующие игровые системы.

Разработка ведётся в пределах подтверждённого публичного разрешения автора. Авторство DoNila и история происхождения изменений должны сохраняться. Проект не монетизируется.

### 2. Базовый мод и необязательные интеграции

Обязательны только Minecraft 1.21.1 и NeoForge подходящей версии. Дополнительные моды являются необязательными интеграциями: отсутствие любого из них не должно мешать запуску Borya Plus или базовым занятиям Бори.

Планируемые интеграции:
- Create — механизмы, обработка материалов и производственные цепочки.
- Create: Aeronautics — физические конструкции и воздушный транспорт.
- Sable — библиотека/физическая основа, используемая соответствующей сборкой Aeronautics.
- Sophisticated Backpacks и Sophisticated Core — рюкзаки и их улучшения.
- Create: Steam 'n' Rails для целевой сборки 1.21.1 NeoForge — железнодорожные системы. Используется отдельный NeoForge-порт Porters-of-Railways; подтверждённый mod ID — `railways`. Совместимость с выбранной версией Create проверяется отдельно.

Наличие мода не означает, что его функции автоматически доступны Боре. Интеграция считается открытой в интерфейсе только после того, как Боря хотя бы один раз обнаружил и зарегистрировал её использование в сохранении мира.

### 3. Обнаружение и постоянная память интеграций

Borya Plus проверяет наличие известных дополнительных модов при запуске и во время инициализации соответствующих интеграций.

Для каждого интеграционного модуля хранить собственные данные:
- `everSeen` — мод хотя бы однажды был обнаружен в этом мире;
- `everUsed` — Боря хотя бы однажды успешно воспользовался интеграцией;
- `firstSeenVersion` и `lastSeenVersion` — диагностическая информация о версиях;
- уровень ветки навыков и накопленный опыт;
- открытые способности и достижения;
- сохранённые настройки и доступные Боре производственные/логистические знания;
- состояние последней известной сессии, если оно необходимо для восстановления задания.

Данные сохраняются в собственном хранилище Borya Plus на стороне мира/сервера (SavedData или эквивалентный устойчивый механизм NeoForge 1.21.1), а не в данных Create, Aeronautics или Backpacks. Сохранение должно иметь версию схемы и миграции для будущих обновлений.

Правила отображения:
1. Мод установлен, но ещё не обнаруживался в этом мире — не показывать его ветку в круговом меню.
2. Мод обнаружен, но ещё не использовался — не создавать фиктивную прокачку; интерфейсная ветка открывается по согласованному правилу первого знакомства.
3. Мод раньше был обнаружен/использовался, но отсутствует сейчас — показывать ветку приглушённой/серой, блокировать действия, сохранять весь прогресс и показывать реплику Бори.
4. Мод снова установлен — восстановить активность ветки и прежнюю прокачку без сброса.
5. Если мод установлен, но не используется в мире, не создавать пустые записи и не показывать пустые ветки.

Не удалять сохранённые данные интеграции только потому, что мод отсутствует. Не пытаться загружать классы или API отсутствующего мода.

### 4. Реплики и визуальное состояние

Реплики должны соответствовать характеру Бори, быть разнообразными и не повторяться при каждом запуске. Примеры направления:
- Create: «Эй, куда исчез Create? Верни его обратно! Мне очень понравилось работать с этими механизмами!»
- Sophisticated Backpacks: «Эй, а где мои рюкзаки? Я же там всё удобно разложил! Верни мод обратно!»
- Aeronautics: «Погоди, а куда делись мои воздушные конструкции? Я ещё не закончил с ними!»
- Steam 'n' Rails: «А где поезда? Я уже привык пользоваться железной дорогой!»

При возвращении мода Боря может отреагировать отдельной положительной репликой. Выбор фраз должен учитывать, что Боря действительно встречал этот мод раньше. Не спамить сообщениями при каждом тике или повторном входе в мир: использовать cooldown или флаг уже показанной реакции на текущий эпизод отсутствия.

### 5. Интерфейс и анимации

Расширять существующее круговое меню навыков, не заменять его новым экраном и не удалять оригинальные иконки/анимации.

Новые ветки, которые добавляются по мере реализации:
- Инженерное дело (Create).
- Авиастроение (Create: Aeronautics).
- Логистика и рюкзаки (Sophisticated Backpacks).
- Железные дороги (Steam 'n' Rails).

Визуальные требования:
- Create: гаечный ключ на фоне шестерёнок; при наведении шестерёнки плавно вращаются, ключ имеет небольшое согласованное движение.
- Aeronautics: аккуратная анимация пропеллера/воздушной конструкции.
- Backpacks: небольшое раскрытие/движение рюкзака.
- Steam 'n' Rails: вращение колеса/элемента поезда.
- Использовать тот же визуальный язык, тайминги, easing, размеры подсказок и принципы анимации, что и у оригинального меню.
- Не использовать случайные GIF поверх кнопок. Анимации должны быть частью штатного рендеринга интерфейса.
- Отсутствующая интеграция отображается приглушённой; её прогресс остаётся читаемым, а действия недоступны.
- Не менять оригинальную модель, глаза, мимику, движения, диалоги и существующие ветки навыков без отдельной необходимости и тестов.

### 6. Архитектура кода

Предлагаемые пакеты:
- `dev.boryaplus.entity` — оригинальный персонаж и его поведение.
- `dev.boryaplus.inventory` — существующий инвентарь и экипировка.
- `dev.boryaplus.tasks` — заказы, этапы, прогресс и восстановление.
- `dev.boryaplus.skills` — навыки Бори.
- `dev.boryaplus.logistics` — поиск хранилищ, перенос и разгрузка.
- `dev.boryaplus.compat` — реестр интеграций, обнаружение, состояния и адаптеры.
- `dev.boryaplus.compat.create` — рецепты и механизмы Create.
- `dev.boryaplus.compat.aeronautics` — физические конструкции и транспорт.
- `dev.boryaplus.compat.backpacks` — Sophisticated Backpacks.
- `dev.boryaplus.compat.railways` — Steam 'n' Rails.

Ключевые компоненты:
- `IntegrationRegistry` — описания известных интеграций и их mod IDs.
- `IntegrationManager` — обнаружение наличия и жизненный цикл адаптеров.
- `IntegrationHistory` — запись первого обнаружения/использования.
- `IntegrationProgressData` — уровни, опыт, открытия и знания по каждой интеграции.
- `IntegrationAdapter` — интерфейс адаптера; реализация каждого мода изолирована.
- `IntegrationSaveData` — серверное сохранение мира с версией схемы.
- Клиентское меню получает синхронизированное состояние от сервера и не обращается к API интеграций напрямую.

Адаптеры должны безопасно отключаться, если мод отсутствует. Ссылки на классы зависимых модов не должны попадать в общие классы, загружаемые без этих модов; использовать изолированные адаптеры и безопасную проверку наличия.

### 7. Игровые системы

- Сохранить оригинальные шахту, крафт, инвентарь, экипировку и навыки.
- Расширять существующий инвентарь, а не создавать параллельное хранилище без причины.
- При заполнении инвентаря планировать возврат к доступному хранилищу, разгрузку и продолжение задания.
- Учитывать прочность и тип инструментов.
- Добавить планшет заказов с ресурсами, количеством, прогрессом и отменой.
- Сначала проверять доступные запасы, затем рассчитывать недостающие ресурсы.
- Считывать зарегистрированные рецепты и выполнять реальные этапы производства.
- Не обходить защиту чужих хранилищ и блоков.
- Развивать навыки добычи, сбора, крафта, инженерии, логистики и безопасности отдельно от прокачки предметов.

### 8. Этапы разработки

#### Этап 0 — разрешение и исходная основа
- [x] Сверено публичное разрешение автора и ограничения на монетизацию.
- [x] Зафиксирован исходный commit McFriend: `d0dff7611fdbb5c24ed01ab1fc0f38c60f93d8c6`.
- [x] Добавлено описание интеграции и сохранения авторских уведомлений.

#### Этап 1 — standalone-основа
- [x] Настроено получение общего кода, NeoForge 1.21.1-адаптера и ресурсов при сборке.
- [x] Оригинальная точка входа запускается из единственной точки входа Borya Plus.
- [x] В сборке внутреннее пространство имён перенесено с `mcfriend` на `boryaplus`.
- [x] CI успешно компилирует и упаковывает standalone JAR.
- [ ] Проверить в игре спавн Бори, модель, текстуры, анимации, диалоги, меню и сохранения.
- [ ] Проверить запуск без отдельного McFriend и отсутствие регрессий в существующих мирах.

#### Этап 2 — необязательные интеграции и память
- [x] Реализован реестр известных интеграций и безопасная проверка их наличия без жёстких ссылок на классы дополнительных модов.
- [x] История обнаружения/использования и прогресс интеграций сохраняются в серверных данных мира с версией схемы.
- [x] Добавлены отдельные уровни навыков интеграций, опыт и список открытых навыков.
- [x] При загрузке сохранения уровни и опыт нормализуются; старые значения не должны ломать прогресс.
- [ ] Игровым тестом проверить первое обнаружение, удаление, повторную установку и обновление версий интеграций.

#### Этап 3 — навыки и интерфейс
- [x] Планшет показывает состояние интеграций и общий прогресс веток.
- [ ] Добавить отдельные навыки интеграций в существующее круговое меню, не заменяя оригинальное меню.
- [ ] Сохранить все оригинальные ветки и анимации; добавить согласованные иконки, hover-анимации, подсказки и приглушённое состояние.
- [ ] Игровым тестом проверить синхронизацию интерфейса и реплики Бори при удалении/возвращении мода.

#### Этап 4 — игровые адаптеры
- [x] Create: читать зарегистрированные ProcessingRecipe, Mechanical Crafting и Sequenced Assembly; для специальных рецептов окрашивания Toolbox и копирования предметов показывать их динамический характер без выдумывания фиксированного выхода. Это каталог и поиск рецептов, не означает автоматическое выполнение каждого типа.
- [x] Create: сканировать ближайшие производственные и логистические блоки: пресс, миксер, мельницу, дробильные колёса, пилу, Mechanical Crafter, Deployer, вентилятор, Mechanical Arm, конвейеры, воронки, жёлоба, Vault, Basin и компоненты жидкостной логистики.
- [x] Create: показывать состояние реальной обработки на прессе, миксере, мельнице и дробилке; для мельницы дополнительно показывать количество предметов во входном и выходном инвентаре через её публичные поля. Для остальных кинетических станций отображать вращение. Это диагностика, а не автоматическое производство.
- [x] Create: читать запасы Vault и переносить заказанные обычные материалы в собственный мешок Бори и вложенные Sophisticated Backpacks; проверять полное количество, вместимость и права доступа. GitHub Actions компилирует код, игровая проверка ещё не выполнена.
- [x] Create: строить план сбора твёрдых ингредиентов для однозначного рецепта по фактическому каталогу Create; выбирать альтернативы с учётом запасов Бори и доступных Vault, затем создавать отдельные поручения на материалы.
  - Команда: `/borya create gather <output> <batches>`.
  - Планировщик отказывается от рецептов с жидкостными входами, неоднозначных результатов и защищённых редких материалов. Для рецептов Create PressingRecipe с одним предметным ингредиентом, MillingRecipe с одним входом и поддерживаемых MixingRecipe создаётся постоянный производственный план: после сбора полного количества Боря подаёт ингредиенты в соответствующую реальную станцию, отслеживает результат и завершает план только после фактического сбора выхода.
  - Для Mechanical Crafting теперь можно рассчитать и заказать все твёрдые ингредиенты по фактической матрице рецепта. Автоматическая раскладка матрицы и запуск Mechanical Crafter ещё не реализованы; команда честно сообщает об этом вместо имитации выполнения. Sequenced Assembly, жидкостные рецепты и другие неподдерживаемые производственные цепочки остаются явно ограниченными.
  - Исполнитель поручений переносит материалы из доступных Vault в конечный инвентарь Бори и вложенные рюкзаки; для автоматического пресс-плана нужное количество перед подачей консолидируется в основном мешке.
  - Команды управления: `/borya create plan list` и `/borya create plan cancel <id>`. Отменить можно только ожидающий план; уже запущенный цикл пресса не отменяется автоматически.
  - [x] При нехватке в Vault подключён оригинальный поход Бори в шахту для сырого железа, угля, лазурита, сырого золота и редстоуна. Используются оригинальные правила поиска жил, навигации, инструментов и подбора предметов; отдельное самодельное ломание блоков не добавлено.
  - Ограничение: поход добывает жилы по оригинальным правилам и не гарантирует конкретный заказанный ресурс; может принести другие виды руды. Медь, кварц, слитки, произвольные блоки и защищённые редкие ресурсы этим адаптером не добываются. Для остальных ингредиентов заказ остаётся ожидающим.
- [x] Create: передавать подходящие предметы из мешка Бори ближайшему механическому прессу через штатную симуляцию рецепта Create и размещение ItemEntity в зоне обработки. Проверяются права доступа, загруженность чанков, наличие опорной площадки и фактическое принятие предмета миром.
  - Команда: `/borya create press <slot> <amount>` (слот мешка нумеруется с нуля).
  - Сам цикл запускает и выполняет Create через PressingBehaviour; Borya Plus не меняет таймеры и внутренние поля пресса.
  - [x] Постоянный мониторинг штатного цикла пресса и постепенный сбор подтверждённого результата в мешок Бори. Задание сохраняется в SavedData и отслеживает исходный ItemEntity, ожидаемый item ID и фактически собранное количество.
  - Автосбор ограничен рецептами с одним однозначным типом результата, отличным от входного предмета и не принимаемым прессом повторно. Неоднозначные, много-выходные и цепные рецепты отклоняются. Если Боря далеко или мешок заполнен, результат остаётся у пресса с задержкой подбора до возвращения Бори/освобождения места.
  - GitHub Actions подтверждает компиляцию этой логики; фактическое поведение ещё нужно проверить в Minecraft.
- [x] Create: ручная подача в мельницу, отслеживание выхода и автоматические планы для детерминированных рецептов.
  - Команда: `/borya create mill <slot> <amount>` (слот мешка нумеруется с нуля); `/borya create gather <output> <batches>` автоматически создаёт план мельницы, если найден однозначный рецепт с одним предметным ингредиентом.
  - Проверяются права доступа, вращение мельницы, пустой входной слот и пустые выходные слоты; сначала выполняется `simulate=true`, затем проверяется фактически принятый остаток.
  - Для безопасной автоматизации принимаются только рецепты с одним гарантированным предметным выходом (chance = 1), без побочного предмета и с выходом, отличным от входа. Рецепты со случайными/несколькими выходами отклоняются.
  - Задание сохраняется в SavedData; Боря проверяет штатный таймер мельницы и постепенно забирает только ожидаемый результат. Если он далеко или мешок заполнен, предметы остаются в выходных слотах мельницы.
  - GitHub Actions подтверждает компиляцию; фактическое поведение требует тестирования в Minecraft.
- [x] Create: ручная подача в механический миксер и отслеживание результата через Basin.
  - Команда: `/borya create mix <slot> <amount>`; `/borya create gather <output> <batches>` создаёт автоматический план миксера и для рецептов с несколькими твёрдыми ингредиентами, если у них один гарантированный предметный выход и нет жидкостей.
  - Проверяются права доступа, вращение миксера, пустой Basin, пустые жидкостные резервуары и направление выхода вниз. После подачи вызывается штатная проверка `BasinRecipe.match`; сам рецепт выполняет MechanicalMixerBlockEntity.
  - Поддерживаются рецепты с одним или несколькими твёрдыми ингредиентами, без жидкостных входов/выходов и с одним гарантированным предметным результатом. Случайные и жидкостные рецепты отклоняются.
  - Задание сохраняется в SavedData; Боря ждёт завершения штатного цикла и постепенно забирает только ожидаемый результат из выходных слотов Basin.
  - GitHub Actions подтверждает компиляцию; фактическое поведение требует тестирования в Minecraft.
- [x] Create: связать поддерживаемые станки в ограниченные многоэтапные производственные цепочки с подтверждением каждого промежуточного результата.
  - [x] Сохранять упорядоченные этапы плана в SavedData и мигрировать старые одноэтапные планы.
  - [x] Строить цепочку зависимостей глубиной до 8 уровней и длиной до 32 этапов по поддерживаемым рецептам PressingRecipe, MillingRecipe, MixingRecipe, CompactingRecipe, CuttingRecipe и Deployer item-application; учитывать доступные запасы и резервировать их между зависимостями.
  - [x] Исполнять этапы на шести типах станков: механический пресс, мельница, миксер, компактирующий пресс, механическая пила и деплойер. Переходить дальше только после завершения задания и сбора подтверждённого результата в мешок Бори.
  - [ ] Проверить реальные цепочки в Minecraft: несколько станков, повторяющиеся материалы, частичные запасы, заполненный мешок, выгрузка чанка и перезапуск мира.
  - Жидкостные Basin-рецепты, Sequenced Assembly, fan processing, Crushing Wheels и автоматический Mechanical Crafter остаются вне этого пути.
  - Пресс обрабатывает ItemEntity через штатный путь Create после обязательной симуляции рецепта. Миксер и компактирующий пресс используют реальные Basin-содержимое и BasinRecipe.match; пила фиксирует фактический выход CuttingRecipe, а не пытается заранее угадать случайные результаты. Деплойер использует штатный ItemApplicationRecipe, совместимый установленный инструмент и Depot.
  - Все задания сохраняются в SavedData и отслеживают фактические результаты; если состояние станка или содержимое выхода неоднозначно, автоматический сбор останавливается для ручной проверки.
  - Источник API: Create repository, source snapshot c09e7a396d1a979ccd8637fd85551fa54132c33a (1.21.1 source tree); runtime behavior still requires in-game tests.
- [ ] Sophisticated Backpacks: завершить поддержку API, вместимости, уровней и улучшений во всех задачах Бори.
- [ ] Aeronautics: исследовать и завершить публичные API для конструкций, сидений и транспорта.
- [ ] Steam 'n' Rails: завершить API поездов, станций и железнодорожной логистики.
- Не объявлять интеграцию реализованной до тестов в игре.

#### Этап 5 — тестирование и выпуск
- Проверить запуск без каждого дополнительного мода по отдельности.
- Проверить, что история и прогресс сохраняются при удалении/повторной установке.
- Проверить клиент/сервер, старые миры, обновление схемы сохранения и отсутствие регрессий оригинальных анимаций.
- Выпускать только бесплатные сборки в рамках разрешения автора.

### 9. Критерии готовности

- Borya Plus запускается без McFriend.
- Без дополнительных модов доступны базовые функции Бори.
- Впервые не использованные интеграции не засоряют интерфейс.
- После знакомства с модом его ветка и прогресс сохраняются в данных Borya Plus.
- Удалённая интеграция отображается приглушённой и не вызывает вылет.
- Повторная установка восстанавливает прежнюю прокачку.
- Новые ветки и анимации визуально согласованы с оригинальным меню.
- Оригинальные модель, анимации, глаза, мимика, диалоги и механики не теряются.
- Интеграции используют реальные API и рецепты зависимых модов.

---

## English

Target platform: Minecraft 1.21.1, NeoForge 21.1.x, Java 21.

### 1. Project goal

Borya Plus is a single, standalone mod that includes the original Borya character. McFriend must not need to be installed separately. The core principle is to expand the original character while preserving his personality, model, animations, facial expressions, dialogue, interfaces, and existing gameplay systems.

Development must remain within the author's confirmed public permission. DoNila's authorship and the history of the project's origins must be preserved. The project is non-commercial.

### 2. Base mod and optional integrations

Only Minecraft 1.21.1 and a compatible NeoForge version are required. Additional mods are optional integrations: the absence of any of them must not prevent Borya Plus from launching or Borya from performing his basic activities.

Planned integrations:
- Create — machinery, material processing, and production chains.
- Create: Aeronautics — physics-based structures and air transport.
- Sable — the library/physics foundation used by the relevant Aeronautics setup.
- Sophisticated Backpacks and Sophisticated Core — backpacks and their upgrades.
- Create: Steam 'n' Rails for the target Minecraft 1.21.1 NeoForge setup — railway systems. The separate Porters-of-Railways NeoForge port is used; its confirmed mod ID is `railways`. Compatibility with the selected Create version must be checked separately.

The presence of a mod does not automatically mean its features are available to Borya. An integration is considered unlocked in the interface only after Borya has encountered it and its use has been recorded in the world save at least once.

### 3. Integration detection and persistent memory

Borya Plus checks for known optional mods at startup and while initializing the corresponding integrations.

Store the following data for each integration:
- `everSeen` — the mod has been detected in this world at least once;
- `everUsed` — Borya has successfully used the integration at least once;
- `firstSeenVersion` and `lastSeenVersion` — diagnostic version information;
- skill-branch level and accumulated experience;
- unlocked abilities and achievements;
- saved settings and production/logistics knowledge available to Borya;
- the last known session state, if needed to resume a task.

Data must be stored in Borya Plus' own world/server storage (SavedData or an equivalent persistent NeoForge 1.21.1 mechanism), not in Create, Aeronautics, or Backpacks data. The save format must have a schema version and migration support for future updates.

Display rules:
1. If a mod is installed but has never been detected in this world, do not show its branch in the circular menu.
2. If a mod has been detected but never used, do not create fake progression. The interface branch becomes visible according to the agreed first-encounter rule.
3. If a previously detected or used mod is now absent, show its branch in a dimmed/grey state, disable its actions, preserve all progress, and let Borya comment on its absence.
4. If the mod is installed again, restore the branch's active state and previous progression without resetting it.
5. Do not create empty records or display empty branches for mods that are installed but have not been used in the world.

Never delete saved integration data merely because the mod is absent. Never attempt to load classes or APIs belonging to a missing mod.

### 4. Dialogue and visual state

Dialogue must fit Borya's personality, be varied, and not repeat on every launch. Example directions:
- Create: “Hey, where did Create go? Bring it back! I really liked working with those machines!”
- Sophisticated Backpacks: “Hey, where are my backpacks? I had everything organized in there! Bring the mod back!”
- Aeronautics: “Wait, where did my aircraft structures go? I wasn't finished with them!”
- Steam 'n' Rails: “Where are the trains? I've gotten used to using the railway!”

When a mod returns, Borya may respond with a separate positive line. Dialogue selection must account for whether Borya actually encountered that mod before. Avoid messages on every tick or every world join: use a cooldown or a flag indicating that the reaction for the current absence event has already been shown.

### 5. Interface and animations

Extend the existing circular skill menu. Do not replace it with a new screen or remove original icons/animations.

New branches to add as implementation progresses:
- Engineering (Create).
- Aircraft engineering (Create: Aeronautics).
- Logistics and backpacks (Sophisticated Backpacks).
- Railways (Steam 'n' Rails).

Visual requirements:
- Create: a wrench over gears; on hover, the gears rotate smoothly and the wrench makes a small coordinated movement.
- Aeronautics: a subtle propeller/aircraft-structure animation.
- Backpacks: a small opening or movement animation.
- Steam 'n' Rails: rotation of a wheel or train component.
- Use the same visual language, timing, easing, tooltip dimensions, and animation principles as the original menu.
- Do not place arbitrary GIFs over buttons. Animations must be part of the normal interface rendering.
- A missing integration is shown dimmed; its progress remains readable while its actions are unavailable.
- Do not change the original model, eyes, facial expressions, movement, dialogue, or existing skill branches without a separate reason and testing.

### 6. Code architecture

Proposed packages:
- `dev.boryaplus.entity` — the original character and behavior.
- `dev.boryaplus.inventory` — existing inventory and equipment.
- `dev.boryaplus.tasks` — orders, stages, progress, and recovery.
- `dev.boryaplus.skills` — Borya's skills.
- `dev.boryaplus.logistics` — storage discovery, item transfer, and unloading.
- `dev.boryaplus.compat` — integration registry, detection, states, and adapters.
- `dev.boryaplus.compat.create` — Create recipes and machinery.
- `dev.boryaplus.compat.aeronautics` — physics-based structures and transport.
- `dev.boryaplus.compat.backpacks` — Sophisticated Backpacks.
- `dev.boryaplus.compat.railways` — Steam 'n' Rails.

Key components:
- `IntegrationRegistry` — descriptions of known integrations and their mod IDs.
- `IntegrationManager` — presence detection and adapter lifecycle.
- `IntegrationHistory` — records first detection and first use.
- `IntegrationProgressData` — levels, experience, unlocks, and knowledge for each integration.
- `IntegrationAdapter` — adapter interface; each mod implementation is isolated.
- `IntegrationSaveData` — server-side world data with a schema version.
- The client menu receives synchronized state from the server and does not call integration APIs directly.

Adapters must safely disable themselves when a mod is absent. References to dependent-mod classes must not enter common classes that load without those mods. Use isolated adapters and safe presence checks.

### 7. Gameplay systems

- Preserve the original mining, crafting, inventory, equipment, and skill systems.
- Expand the existing inventory instead of creating a parallel storage system without a clear reason.
- When the inventory is full, plan a return to accessible storage, unloading, and task continuation.
- Account for tool durability and tool type.
- Add an order tablet showing resources, quantities, progress, and cancellation.
- Check available supplies first, then calculate missing resources.
- Read registered recipes and perform actual production stages.
- Never bypass protection on other players' storage or blocks.
- Develop mining, gathering, crafting, engineering, logistics, and safety skills separately from item upgrades.

### 8. Development stages

#### Stage 0 — permission and upstream foundation
- [x] Reviewed the author's public permission and non-monetization restriction.
- [x] Pinned the McFriend source commit: `d0dff7611fdbb5c24ed01ab1fc0f38c60f93d8c6`.
- [x] Added integration documentation and preserved the author notice.

#### Stage 1 — standalone foundation
- [x] Configured build-time retrieval of common code, the NeoForge 1.21.1 adapter, and resources.
- [x] The original entry point is launched through the single Borya Plus entry point.
- [x] Relocated the internal namespace from `mcfriend` to `boryaplus` in the generated build.
- [x] CI successfully compiles and packages the standalone JAR.
- [ ] Test Borya spawning, model, textures, animations, dialogue, menu, and saves in-game.
- [ ] Verify launch without a separate McFriend installation and check existing worlds for regressions.

#### Stage 2 — optional integrations and memory
- [x] Implemented a registry of known integrations and safe presence checks without hard links to optional-mod classes.
- [x] Integration discovery/use history and progression are stored in versioned server-side world data.
- [x] Added individual integration skill levels, experience, and unlocked-skill tracking.
- [x] Normalize stored levels and experience on save load to protect progression from malformed or stale values.
- [ ] Verify first encounter, removal, reinstallation, and version updates in-game.

#### Stage 3 — skills and interface
- [x] The tablet displays integration availability and overall branch progression.
- [ ] Add individual integration skills to the existing circular menu without replacing the original menu.
- [ ] Preserve all original branches and animations; add matching icons, hover animations, tooltips, and dimmed states.
- [ ] Verify UI synchronization and Borya's dialogue when an integration is removed and restored.

#### Stage 4 — gameplay adapters
- [x] Create: read recipes and scan nearby production stations.
- [x] Create: report actual processing state on presses, mixers, millstones, and crushing wheels; the millstone also reports item counts in its input and output inventories using its public fields. Other kinetic stations report rotation only. This is diagnostics, not automated production.
- [x] Create: read Vault stock and move requested common materials into Borya's own bag and nested Sophisticated Backpacks; validate full quantities, capacity, and access permissions. GitHub Actions compiles the code; in-game behavior is not yet verified.
- [x] Create: build a solid-ingredient gathering plan for one unambiguous recipe from Create's actual recipe registry; choose ingredient alternatives using Borya's carried stock and accessible Vaults, then create individual material-fetch orders.
  - Command: `/borya create gather <output> <batches>`.
  - The planner rejects recipes with unsupported fluid inputs, ambiguous outputs, and protected rare materials. It can create persistent production stages for supported PressingRecipe, MillingRecipe, supported MixingRecipe, CompactingRecipe, CuttingRecipe, and Deployer item-application recipes when their input layout and output behavior meet the adapter's safety rules. Recipes without a complete execution adapter remain gathering-only plans; this does not imply that every Create recipe is automated.
  - The order executor transfers materials from accessible Vaults into Borya's finite inventory and nested backpacks; for automatic press plans, the required amount is consolidated into the main bag before handoff.
  - Plan commands: `/borya create plan list` and `/borya create plan cancel <id>`. Only a pending plan can be cancelled; an active press cycle is not automatically cancelled.
  - [x] When Vault stock is insufficient, connect the original Borya mine expedition for raw iron, coal, lapis lazuli, raw gold, and redstone. The original vein search, navigation, tools, and item pickup remain in control; no custom block-breaking implementation is added.
  - Limitation: the expedition mines veins according to its original rules and does not guarantee the exact requested resource; it may collect other ores too. Copper, quartz, ingots, arbitrary blocks, and protected rare resources are not mined by this adapter. Other missing ingredients remain pending.
- [x] Create: hand compatible items from Borya's bag to the nearest mechanical press using Create's native recipe simulation and a real ItemEntity in its processing area. The adapter checks access permissions, loaded chunks, a valid support area, and successful entity insertion.
  - Command: `/borya create press <slot> <amount>` (bag slots are zero-based).
  - Create's own PressingBehaviour starts and completes the cycle; Borya Plus does not modify press timers or internal fields.
  - [x] Persistent monitoring of the native press cycle and incremental collection of verified output into Borya's bag. The job is stored in SavedData and tracks the source ItemEntity, expected output item ID, and the amount actually collected.
  - Automatic collection is limited to recipes with one unambiguous output item type, different from the input and not accepted for another cycle by the same press. Ambiguous, multi-output, and chained recipes are rejected. If Borya is away or his bag is full, the output stays beside the press with pickup disabled until he returns/space is available.
  - GitHub Actions confirms compilation of this logic; in-game behavior still needs validation.
- [x] Create: manual millstone input, output tracking, and automatic plans for deterministic recipes.
  - Command: `/borya create mill <slot> <amount>` (bag slots are zero-based); `/borya create gather <output> <batches>` also creates a millstone plan when one unambiguous recipe has a single item ingredient.
  - The adapter checks access permissions, kinetic rotation, an empty input slot, and empty output slots; it simulates insertion first, then verifies the actual remainder.
  - For safe automation, only recipes with one guaranteed item output (chance = 1), no crafting remainder, and an output different from the input are accepted. Random and multi-output recipes are rejected.
  - The job is persisted in SavedData; Borya observes the native millstone timer and incrementally collects only the expected result. If he is away or his bag is full, items remain in the millstone output slots.
  - GitHub Actions confirms compilation; in-game behavior still needs validation.
- [x] Create: manual mechanical-mixer input and output tracking through the Basin.
  - Command: `/borya create mix <slot> <amount>`; `/borya create gather <output> <batches>` also creates an automatic mixer plan for recipes with multiple solid ingredients, provided they have one guaranteed item output and no fluids.
  - The adapter checks access permissions, mixer rotation, an empty Basin, empty fluid tanks, and downward output. After insertion it invokes Create's native `BasinRecipe.match`; MechanicalMixerBlockEntity performs the actual recipe.
  - Recipes with one or multiple solid ingredients are supported when they have no fluid inputs/outputs and one guaranteed item result. Random-output and fluid recipes are rejected.
  - The job is persisted in SavedData; Borya waits for the native cycle to finish and incrementally collects only the expected result from Basin output slots.
  - GitHub Actions confirms compilation; in-game behavior still needs validation.
- [~] Create: connect multiple supported machines into multi-stage production chains, verifying every intermediate result.
  - [x] Persist ordered stages in SavedData and migrate legacy single-stage plans.
  - [x] Build bounded dependency chains from supported PressingRecipe, MillingRecipe, MixingRecipe, CompactingRecipe, CuttingRecipe, and Deployer item-application recipes; account for accessible stock and reserve it across dependencies.
  - [x] Execute the active stage through its machine adapter and advance only after the job completes and its output is collected into Borya's bag.
  - [ ] Validate real chains in Minecraft, including multiple machines, repeated materials, partial stock, a full bag, chunk unloads, and world restarts.
  - Fluid Basin recipes, Sequenced Assembly, fan processing, and automatic Mechanical Crafter execution remain outside this path. Crushing wheels are not used as an automatic station. The Mechanical Crafter adapter contract and verified native state-machine constraints are documented in [CREATE_MECHANICAL_CRAFTER_ADAPTER.md](CREATE_MECHANICAL_CRAFTER_ADAPTER.md).
  - The mechanical press adapter processes ItemEntity inputs through Create's native press processing path after recipe simulation. It does not write internal timers or force processing.
  - Mixer and compacting adapters use the Basin's actual contents and Create's native Basin recipe matching/processing flow. The compacting adapter uses the press above the Basin as required by Create's station layout.
  - The saw adapter captures the actual randomized CuttingRecipe outputs after Create applies the recipe, persists that exact output tally, and then collects it incrementally. It does not guess random drops in advance.
  - The Deployer adapter is restricted to deterministic item-application recipes with reserved output capacity, a valid tool/depot arrangement, and persistent output tracking. Other Deployer behaviors remain unsupported.
  - Multi-stage plans now persist ordered stages, build bounded dependencies from supported recipes, and execute them sequentially after each result is confirmed and collected. The next stage is in-game validation and edge-case handling.
  - API source: Create repository, source snapshot c09e7a396d1a979ccd8637fd85551fa54132c33a (1.21.1 source tree); runtime behavior still requires in-game tests.
- [ ] Sophisticated Backpacks: finish API, capacity, level, and upgrade support across Borya's tasks.
- [ ] Aeronautics: investigate and complete public APIs for structures, seats, and transport.
- [ ] Steam 'n' Rails: complete APIs for trains, stations, and railway logistics.
- Do not claim an integration is implemented until it has been tested in-game.

#### Stage 5 — testing and release
- Test launching with each optional mod removed individually.
- Verify that history and progress survive removal and reinstallation.
- Test client/server behavior, old worlds, save-schema updates, and preservation of original animations.
- Release only free builds within the author's permission.

### 9. Acceptance criteria

- Borya Plus launches without McFriend.
- Basic Borya features work without optional mods.
- Integrations that have never been used do not clutter the interface.
- After Borya encounters an integration, its branch and progress are saved in Borya Plus data.
- A removed integration is shown dimmed and does not cause a crash.
- Reinstalling an integration restores its previous progression.
- New branches and animations are visually consistent with the original menu.
- The original model, animations, eyes, facial expressions, dialogue, and mechanics are preserved.
- Integrations use the actual APIs and recipes of the dependent mods.
