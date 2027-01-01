# Persistent Borya Plus order queue

## Русский

Общая очередь поручений хранится в данных мира `boryaplus_world` (SavedData), а не в состоянии клиента. Все игроки мира видят одну и ту же очередь через планшет.

### Команды

- `/borya order add <text>` — добавить общий запрос (от 1 до 120 символов).
- `/borya order list` — показать последние записи и активные поручения.
- `/borya order dispatch <id> wood` — передать Боре поручение по добыче дерева через оригинальную систему McFriend.
- `/borya order dispatch <id> food` — передать Боре поручение по поиску еды через оригинальную систему McFriend.
- `/borya order cancel <id>` — автор запроса может отменить собственный запрос; владелец мира может отменить любой запрос.
- `/borya order start|pause|progress|complete <id>` — вручную изменить статус и прогресс, если для поручения нет автоматического исполнителя или требуется ручное подтверждение.

Очередь принимает до 32 открытых запросов и хранит до 64 записей. Закрытая история очищается при необходимости. Запросы сохраняются вместе с миром и переживают перезапуск игры.

### Подтверждение выполнения

Для поручений по дереву прогресс берётся из фактически срубленных брёвен оригинальной системой Бори. Для поиска еды завершение подтверждается окончанием задания и изменением инвентаря получателя; если получение еды нельзя подтвердить, поручение требует ручной проверки.

Автоматические исполнители поддерживают только явно распознанные действия. Произвольный текст не превращается в выдуманную задачу: неподдерживаемые запросы остаются ожидающими, пока их не обработает отдельная функция или игрок не обновит статус вручную.

Производственные задания Create (перенос материалов, планы цепочек и задания станков) хранятся в отдельных структурах мира и исполняются отдельным монитором. Они не должны ошибочно считаться завершёнными только из-за наличия записи в общей очереди.

### Права помощников

- `/borya helper <player> orders true|false` — только текущий владелец мира может разрешить или запретить помощнику добавлять запросы.
- Помощники не могут отменять чужие заказы; они могут отменять только собственные. Владелец может отменить любой открытый заказ.
- Разрешение хранится по UUID игрока и сохраняется между входами в мир. При передаче владения бывший владелец сохраняет право создавать запросы, а новый владелец получает все права владельца.

---

## English

The shared order queue is stored in the world's `boryaplus_world` SavedData, not in client state. All players in the world see the same queue through the tablet.

### Commands

- `/borya order add <text>` — add a shared request (1–120 characters).
- `/borya order list` — list recent records and open requests.
- `/borya order dispatch <id> wood` — assign a wood-gathering request to Borya through the original McFriend system.
- `/borya order dispatch <id> food` — assign a food-search request to Borya through the original McFriend system.
- `/borya order cancel <id>` — the requester may cancel their own request; the world owner may cancel any request.
- `/borya order start|pause|progress|complete <id>` — manually update status and progress when no automatic executor exists or manual confirmation is required.

The queue accepts up to 32 open requests and stores up to 64 records. Closed history is pruned when needed. Requests survive world saves and game restarts.

### Completion verification

Wood-gathering progress is read from the logs actually chopped by Borya's original system. Food-search completion requires the search task to end and the recipient's inventory to change; if delivery cannot be confirmed, the request requires manual review.

Only explicitly supported actions are dispatched automatically. Arbitrary text does not become a fabricated task: unsupported requests remain pending until a dedicated executor handles them or a player updates their status manually.

Create production work (material transfers, production chains, and machine jobs) is stored in separate world data and executed by its own monitor. It must not be reported complete merely because a shared request record exists.

### Helper permissions

- `/borya helper <player> orders true|false` — only the current world owner can grant or revoke a helper's ability to add requests.
- Helpers cannot cancel other players' orders; they may cancel only their own. The owner can cancel any open request.
- Permission is stored by player UUID and persists across relogs. When ownership is transferred, the former owner keeps permission to create requests, while the new owner receives full owner rights.
