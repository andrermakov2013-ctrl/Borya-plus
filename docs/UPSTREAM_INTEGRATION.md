# Original Borya source integration

Borya Plus incorporates the original Borya (McFriend) implementation by DoNila.

Upstream repository: https://github.com/norwenkenji/mcfriend
Pinned source revision: d0dff7611fdbb5c24ed01ab1fc0f38c60f93d8c6

The original common Java sources, NeoForge 1.21.1 adapter and resources are fetched
from that immutable revision during the Gradle build. The generated build copy
changes the internal resource namespace from `mcfriend` to `boryaplus` and
uses the Borya Plus mod entry point, so players do not need a separate McFriend
installation.

The original attribution and permission notice are preserved in the resulting
JAR as `LICENSE_mcfriend`. The original author's public permission allows
community modifications and ports on the condition that the mod is not
monetized. Borya Plus will not sell access, builds, or the mod itself.

This integration does not grant rights to unrelated third-party assets or
libraries. Their own licenses and terms continue to apply.
