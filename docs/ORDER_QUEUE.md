# Persistent Borya Plus order queue

The order queue is stored in the world's `boryaplus_world` SavedData, not in client state.
All players in the world see the same open queue through the tablet.

Commands:
- `/borya order add <text>` — add a shared request (1–120 characters).
- `/borya order list` — list open requests.
- `/borya order cancel <id>` — the requester may cancel their own request; the world owner may cancel any request.

The queue accepts up to 32 open requests and stores up to 64 records, pruning closed history
when needed. Requests survive world saves and restarts.

Important limitation: this is the persistent request ledger, not the production executor.
New requests are honestly marked as waiting. No completion percentage or success is fabricated.
A later task-execution adapter must claim a request, inspect real recipes and resources, and
advance it only when the corresponding in-world work actually happens.

Helper permissions:
- `/borya helper <player> orders true|false` — only the current world owner can grant or revoke a helper's ability to add requests.
- Helpers cannot cancel other players' orders; they may cancel only their own. The owner can cancel any open order.
- Permission is stored by player UUID and persists across relogs. When ownership is transferred, the former owner keeps permission to create requests; the new owner receives full owner rights.
