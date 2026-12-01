# Provider plugins
Implement `Provider` (Data.kt): `name`, `search(text, filter, page)`, `item(id)`, `sources(item)`.
Return a `Src` only through `Checker.check(url, label)` so a Play button appears only for sources that answered with video data.
Add the provider to `Catalog.providers`. Never bypass DRM, login or paywalls.
Hindi audio is never assumed from metadata: PlayerActivity reads the real audio tracks and stores them.
