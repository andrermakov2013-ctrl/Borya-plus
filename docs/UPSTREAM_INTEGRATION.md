# Original Borya source integration

## Русский

Borya Plus включает реализацию оригинального персонажа Боря (McFriend), созданную DoNila.

- Исходный репозиторий: https://github.com/norwenkenji/mcfriend
- Закреплённая ревизия исходников: `d0dff7611fdbb5c24ed01ab1fc0f38c60f93d8c6`

Во время сборки Gradle получает общие исходники, адаптер NeoForge 1.21.1 и ресурсы из этой неизменяемой ревизии. В генерируемой копии внутреннее пространство имён ресурсов меняется с `mcfriend` на `boryaplus`, а точкой входа становится Borya Plus. Поэтому игрокам не требуется отдельно устанавливать McFriend.

Уведомление об авторстве и разрешении оригинального автора сохраняется в итоговом JAR в файле `LICENSE_mcfriend`. Публичное разрешение автора допускает изменения и портирование сообществом при условии, что мод не монетизируется. Borya Plus не будет продавать доступ, сборки или сам мод.

Эта интеграция не предоставляет прав на сторонние ресурсы и библиотеки, не относящиеся к оригинальному проекту. Для них продолжают действовать собственные лицензии и условия.

---

## English

Borya Plus incorporates the original Borya (McFriend) implementation created by DoNila.

- Upstream repository: https://github.com/norwenkenji/mcfriend
- Pinned source revision: `d0dff7611fdbb5c24ed01ab1fc0f38c60f93d8c6`

During the Gradle build, the common Java sources, the NeoForge 1.21.1 adapter, and the resources are fetched from this immutable revision. The generated source copy changes the internal resource namespace from `mcfriend` to `boryaplus` and uses the Borya Plus mod entry point. Players therefore do not need a separate McFriend installation.

The original attribution and permission notice are preserved in the resulting JAR as `LICENSE_mcfriend`. The original author's public permission allows community modifications and ports on the condition that the mod is not monetized. Borya Plus will not sell access, builds, or the mod itself.

This integration does not grant rights to unrelated third-party assets or libraries. Their own licenses and terms continue to apply.
