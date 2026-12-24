# Persistent Borya Plus order queue

## Русский

Очередь заказов хранится в данных мира `boryaplus_world` (SavedData), а не в состоянии клиента. Все игроки мира видят одну и ту же общую очередь открытых запросов через планшет.

### Команды

- `/borya order add <text>` — добавить общий запрос (от 1 до 120 символов).
- `/borya order list` — показать открытые запросы.
- `/borya order cancel <id>` — автор запроса может отменить собственный запрос; владелец мира может отменить любой запрос.

Очередь принимает до 32 открытых запросов и хранит до 64 записей. При необходимости закрытая история очищается. Запросы сохраняются вместе с миром и переживают перезапуск игры.

**Важное ограничение:** это постоянный журнал запросов, а не исполнитель производственных задач. Новые запросы честно помечаются как ожидающие. Процент выполнения и успешное завершение не выдумываются. Будущий исполнитель задач должен получить запрос, проверить реальные рецепты и ресурсы и продвигать его только после фактического выполнения соответствующей работы в мире.

### Права помощников

- `/borya helper <player> orders true|false` — только текущий владелец мира может разрешить или запретить помощнику добавлять запросы.
- Помощники не могут отменять чужие заказы; они могут отменять только собственные. Владелец может отменить любой открытый заказ.
- Разрешение хранится по UUID игрока и сохраняется между входами в мир. При передаче владения бывший владелец сохраняет право создавать запросы, а новый владелец получает все права владельца.

---

## English

The order queue is stored in the world's `boryaplus_world` SavedData, not in client state. All players in the world see the same shared list of open requests through the tablet.

### Commands

- `/borya order add <text>` — add a shared request (1–120 characters).
- `/borya order list` — list open requests.
- `/borya order cancel <id>` — the requester may cancel their own request; the world owner may cancel any request.

The queue accepts up to 32 open requests and stores up to 64 records. Closed history is pruned when needed. Requests survive world saves and game restarts.

**Important limitation:** this is a persistent request ledger, not a production-task executor. New requests are honestly marked as waiting. No completion percentage or success is fabricated. A future task executor must claim a request, inspect actual recipes and resources, and advance it only when the corresponding work has genuinely happened in the world.

### Helper permissions

- `/borya helper <player> orders true|false` — only the current world owner can grant or revoke a helper's ability to add requests.
- Helpers cannot cancel other players' orders; they may cancel only their own. The owner can cancel any open order.
- Permission is stored by player UUID and persists across relogs. When ownership is transferred, the former owner keeps permission to create requests, while the new owner receives full owner rights.
