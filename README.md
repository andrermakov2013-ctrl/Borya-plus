# Borya Plus

[Русский](#русский) · [English](#english)

## Русский

**Borya Plus — самостоятельный мод для Minecraft 1.21.1 на NeoForge.**

Borya Plus развивается как единый мод с оригинальным Борей внутри. Отдельная установка McFriend не потребуется. Главная задача — сохранить персонажа, его характер, модель, анимации, мимику, диалоги и существующие игровые системы, дополнив их новыми возможностями. Сводное ТЗ и фактическая готовность каждой функции ведутся в [матрице ТЗ и готовности](docs/ТЗ_И_ГОТОВНОСТЬ.md).

### Базовый мод и дополнительные интеграции

Сам Borya Plus должен работать без дополнительных технических модов. По желанию игрока можно подключить интеграции:

- Create — механизмы и производственные цепочки.
- Create: Aeronautics — физические конструкции и воздушный транспорт.
- Sable — компонент, связанный с физической системой Aeronautics.
- Sophisticated Backpacks и Sophisticated Core — рюкзаки и улучшения.
- Create: Steam 'n' Rails — железнодорожные системы (для 1.21.1 NeoForge используется отдельный порт с mod ID `railways`; совместимость версий проверяется отдельно).

Отсутствие интеграции не должно мешать запуску Borya Plus или базовым занятиям Бори.

### Память интеграций

Borya Plus будет хранить в собственных данных мира:
- какие интеграции Боря уже встречал;
- какими интеграциями он пользовался;
- уровни навыков, опыт и открытые способности;
- знания и прогресс, полученные при работе с дополнительными модами.

Если мод исчезнет из сборки, ранее открытая ветка останется в меню приглушённой, прогресс сохранится, а Боря сообщит, что мод пропал. После повторной установки прежний прогресс восстановится. Интеграции, с которыми Боря ещё не сталкивался, не будут показываться как пустые ветки.

### Интерфейс

Новые ветки будут встроены в оригинальное круговое меню навыков. Их иконки и hover-анимации должны соответствовать стилю оригинального интерфейса. Оригинальные иконки, анимации, глаза, мимика и диалоги не должны исчезать или заменяться.

### Цели проекта

- Сохранить оригинального Борю и его существующие механики.
- Расширить инвентарь, экипировку, добычу, крафт и задания.
- Добавить инженерные навыки и работу с реальными механизмами Create.
- Добавить логистику, рюкзаки, транспорт и железнодорожные системы через отдельные адаптеры.
- Сохранять прогресс интеграций независимо от наличия соответствующего мода.

### Техническая база

- Minecraft: 1.21.1
- NeoForge: 21.1.x
- Java: 21
- ModDevGradle: 2.0.78
- Mod ID: boryaplus
- Версия проекта: 0.1.100 (Build 100)

#### Сборка

При установленной Java 21 и Gradle 8.10.2 из корня проекта:

```bash
gradle build
```

GitHub Actions настроен на автоматическую сборку при push и pull request в ветку main.

### Текущий статус

Оригинальная основа Бори уже подключена к самостоятельной сборке: Gradle получает закреплённый исходный commit, включает общий код, NeoForge 1.21.1-адаптер и ресурсы, а точка входа Borya Plus запускает оригинальные игровые системы. В генерируемой копии пространство имён перенесено с `mcfriend` на `boryaplus`, поэтому отдельный McFriend не нужен. Сборка Minecraft 1.21.1 / NeoForge 21.1.266 / Java 21 успешно прошла GitHub Actions. Проверка непосредственно в игре ещё не выполнена.

Уже реализованы серверная память мира и игроков, очередь поручений, отслеживание выполнения сбора дерева и поиска еды, монитор запасов с порогами не ниже 15 предметов (предупреждения произносит Боря, они не отправляются в чат), планшет с данными о задачах и ресурсах, а также обнаружение и сохранение прогресса необязательных интеграций. Интеграция Create умеет читать зарегистрированные рецепты, диагностировать станции и искать обычные материалы в доступных Vault. Для автоматизированных производственных цепочек поддерживаются шесть типов штатной обработки: механический пресс, мельница, миксер, компактирующий пресс, механическая пила и деплойер. Планировщик строит ограниченные цепочки до 8 уровней и 32 этапов, учитывает доступный запас и передаёт промежуточные результаты между этапами. Адаптеры используют собственную обработку Create и сохраняют задания в данных мира; результаты проверяются и собираются в основной мешок Бори или поддерживаемые вложенные Sophisticated Backpacks. Автоматизация ограничена однозначными рецептами с предсказуемыми предметными результатами: рецепты с жидкостями, случайными выходами и неподдерживаемыми типами обработки не запускаются автоматически. Для Basin требуются подходящая конфигурация и пустые жидкостные слоты; для Deployer — совместимый установленный инструмент и свободный Depot; для пилы результат сначала фиксируется по фактическому выходу станка. Если в Vault не хватает сырого железа, угля, лазурита, сырого золота или редстоуна, Боря может начать собственный поход в шахту через оригинальную систему McFriend; добыча жил, навигация, инструменты и подбор предметов остаются под управлением оригинального мода. Команды: `/borya create gather <результат> <циклы>` создаёт поручения на ингредиенты; `/borya create press <слот> <количество>`, `/borya create mill <слот> <количество>` и `/borya create mix <слот> <количество>` вручную передают материалы в соответствующие станки; `/borya create jobs` показывает активные задания прессов, мельниц, миксеров, пил и деплойеров; `/borya create plan list` показывает производственные планы, а `/borya create plan cancel <id>` отменяет ещё не запущенный план. Команда `/borya create crafter check <x> <y> <z> <recipe_id>` выполняет только диагностику Mechanical Crafter — автоматическая сборка на нём отключена. Посадка Бори на пассажирские места поездов Create и поддерживаемых воздушных конструкций реализована через отдельные адаптеры.

**Важные ограничения:** поход в шахту использует оригинальную систему Бори и может добывать другие жилы по её собственным правилам, а не только заказанный ресурс. Автоматический сбор пока поддерживает только сырой металл (железо и золото), уголь, лазурит и редстоун; медь, кварц, слитки, произвольные блоки и редкие ресурсы не добываются этим адаптером. Для механического пресса добавлены постоянные задания обработки: Боря отслеживает штатный цикл Create и постепенно забирает подтверждённый результат в мешок. Автосбор разрешён только для рецептов с одним однозначным типом результата, отличным от входа и не подходящим для повторной обработки тем же прессом; неоднозначные и много-выходные рецепты отклоняются. Если Боря далеко или его мешок заполнен, результат остаётся у пресса до возвращения/освобождения места. Планировщик и последовательное исполнение ограниченных многоэтапных цепочек Create уже реализованы в коде: Боря сохраняет этапы, учитывает доступные запасы и переходит к следующей операции после сбора промежуточного результата. Игровая проверка цепочек ещё не выполнена. Рецепты Basin с жидкостями, расширенная логистика и улучшения Sophisticated Backpacks, расширенная работа со станциями Aeronautics и Steam 'n' Rails требуют дальнейшей разработки. GitHub Actions подтверждает компиляцию, но не заменяет тестирование в Minecraft. Подробный статус и этапы указаны в технической дорожной карте: [docs/TECHNICAL_ROADMAP.md](docs/TECHNICAL_ROADMAP.md).

### Авторы и лицензия

Borya Plus основан на оригинальном моде **«Боря» (McFriend)**.

- **DoNila** — автор оригинального мода и персонажа Боря.
- **norwenkenji** и участники оригинального проекта — порт и общая кодовая база McFriend.
- **Borya Plus** — дальнейшие изменения и дополнительные функции этого проекта.

Оригинальные права и условия сохранены в корневом файле [LICENSE](LICENSE). Публичное разрешение автора на развитие и портирование, включая условие о полном отказе от монетизации, описано в [docs/AUTHOR_PERMISSION.md](docs/AUTHOR_PERMISSION.md). Borya Plus и производные от оригинального мода не продаются и не монетизируются. Сторонние библиотеки и ресурсы остаются под лицензиями их правообладателей.

---

## English

**Borya Plus is a standalone Minecraft 1.21.1 mod for NeoForge.**

Borya Plus is developed as a single mod that includes the original Borya character. A separate McFriend installation is not required. The main goal is to preserve the character, personality, model, animations, facial expressions, dialogue, and existing gameplay systems while expanding them with new features. The consolidated requirements and implementation status are tracked in the [requirements and implementation matrix](docs/ТЗ_И_ГОТОВНОСТЬ.md).

### Base mod and optional integrations

Borya Plus must run without additional technical mods. Players may optionally install integrations:

- Create — machinery and production chains.
- Create: Aeronautics — physics-based structures and air transport.
- Sable — a component associated with Aeronautics' physics system.
- Sophisticated Backpacks and Sophisticated Core — backpacks and upgrades.
- Create: Steam 'n' Rails — railway systems (the 1.21.1 NeoForge setup uses a separate port with mod ID `railways`; version compatibility is checked separately).

Missing integrations must not prevent Borya Plus from launching or Borya from performing his basic activities.

### Integration memory

Borya Plus stores the following information in its own world data:
- which integrations Borya has encountered;
- which integrations he has used;
- skill levels, experience, and unlocked abilities;
- knowledge and progress gained while working with additional mods.

If an integration is removed from the modpack, its previously unlocked skill branch remains visible but dimmed, its progress is preserved, and Borya reports that the mod is missing. Reinstalling the integration restores the branch and its previous progress. Integrations Borya has never encountered are not displayed as empty branches.

### Interface

New branches are intended to be integrated into the original circular skill menu. Their icons and hover animations must match the original interface style. Original icons, animations, eyes, facial expressions, and dialogue must not be removed or replaced.

### Project goals

- Preserve the original Borya character and existing mechanics.
- Expand inventory, equipment, gathering, crafting, and tasks.
- Add engineering skills and interaction with actual Create machinery.
- Add logistics, backpacks, transport, and railway systems through separate adapters.
- Preserve integration progress even when the corresponding mod is absent.

### Technical stack

- Minecraft: 1.21.1
- NeoForge: 21.1.x
- Java: 21
- ModDevGradle: 2.0.78
- Mod ID: boryaplus
- Project version: 0.1.100 (Build 100)

#### Building

With Java 21 and Gradle 8.10.2 installed, run this command from the project root:

```bash
gradle build
```

GitHub Actions is configured to build the project automatically on pushes and pull requests targeting the `main` branch.

### Current status

The original Borya implementation is connected to the standalone build. Gradle retrieves a pinned upstream commit and includes the common code, the NeoForge 1.21.1 adapter, and the resources. The Borya Plus entry point launches the original gameplay systems. In the generated source copy, the internal namespace is relocated from `mcfriend` to `boryaplus`, so a separate McFriend installation is unnecessary. The Minecraft 1.21.1 / NeoForge 21.1.266 / Java 21 build has passed GitHub Actions. In-game testing has not yet been completed.

Implemented systems include world- and player-scoped memory, a persistent order queue, progress tracking for wood gathering and food searches, supply monitoring with a minimum threshold of 15 items per category (warnings are spoken by Borya and are not sent to chat), a tablet showing tasks and resources, and persistent discovery/progression for optional integrations. The Create integration reads registered recipes, diagnoses nearby stations, and searches accessible Vaults for common materials. Six native processing station types are supported by the bounded production-chain executor: mechanical press, millstone, mixer, compacting press, mechanical saw, and Deployer. The planner builds chains up to eight levels and 32 stages, accounts for available stock, and passes intermediate outputs between stages. Adapters use Create's own processing behavior and persist jobs in world data; verified results are collected into Borya's main bag or supported nested Sophisticated Backpacks. Automation is restricted to unambiguous recipes with predictable item outputs: fluid recipes, random outputs, and unsupported processing types are not automatically started. Basin jobs require a compatible setup and empty fluid slots; Deployer jobs require a matching installed tool and an available Depot; saw outputs are captured from the machine's actual output. If Vault stock is insufficient for raw iron, coal, lapis lazuli, raw gold, or redstone, Borya can start his original mine expedition; the upstream mining, navigation, tools, vein handling, and item pickup remain in control. Commands: `/borya create gather <output> <batches>` creates ingredient-fetch orders; `/borya create press <slot> <amount>`, `/borya create mill <slot> <amount>`, and `/borya create mix <slot> <amount>` manually feed the corresponding machines; `/borya create jobs` lists active press, millstone, mixer, saw, and Deployer jobs; `/borya create plan list` lists production plans, and `/borya create plan cancel <id>` cancels a plan that has not started processing. `/borya create crafter check <x> <y> <z> <recipe_id>` performs read-only Mechanical Crafter diagnostics; automatic crafting on that machine remains disabled. Separate adapters support Borya taking passenger seats on Create trains and supported Aeronautics contraptions.

**Important limitations:** the mine fallback uses Borya's original expedition and may mine other veins according to its own rules rather than only the requested resource. Automatic gathering currently supports only raw iron, raw gold, coal, lapis lazuli, and redstone; copper, quartz, ingots, arbitrary blocks, and protected rare resources are not mined by this adapter. Mechanical-press jobs are now persistent: Borya observes Create's native cycle and incrementally collects verified output into his bag. Automatic collection is limited to recipes with one unambiguous output item type that differs from the input and cannot be processed again by the same press; ambiguous and multi-output recipes are rejected. If Borya is away or his bag is full, the output waits beside the press. The bounded multi-stage Create planner and sequential executor are now implemented in code: Borya persists stages, accounts for accessible stock, and advances after collecting each intermediate result. In-game chain validation is still pending. Fluid-based Basin recipes, advanced Sophisticated Backpacks logistics and upgrades, expanded Aeronautics station handling, and Steam 'n' Rails station/logistics support still require further development. GitHub Actions confirms compilation, not in-game behavior. See the [technical roadmap](docs/TECHNICAL_ROADMAP.md) for the detailed status and remaining stages.

### Authors and license

Borya Plus is based on the original **Borya (McFriend)** mod.

- **DoNila** — original mod author and creator of the Borya character.
- **norwenkenji** and the original project contributors — McFriend port and shared codebase.
- **Borya Plus** — further development and additional changes made in this project.

The original rights and terms are preserved in the root [LICENSE](LICENSE) file. The author's public permission to develop and port the mod, including the condition that it must not be monetized, is described in [docs/AUTHOR_PERMISSION.md](docs/AUTHOR_PERMISSION.md). Borya Plus and derivatives of the original mod are not sold or monetized. Third-party libraries and resources remain subject to their respective owners' licenses.
