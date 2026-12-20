# DATA_MODEL.md

Room (KMP) database shared by the app and the keyboard. Collections organise stickers; tags (since v2, M8) make them searchable.

## Entities

### StickerCollection
| Column | Type | Notes |
|---|---|---|
| id | Long PK autogenerate | |
| name | String | not blank, trimmed |
| parentId | Long? | self FK, ON DELETE CASCADE handled in repository (see delete rules) |
| sortOrder | Int | position among siblings |
| createdAt | Long | epoch ms |

Index on `parentId`.

### Sticker
| Column | Type | Notes |
|---|---|---|
| id | Long PK autogenerate | |
| filePath | String | relative to `files/stickers/` |
| thumbPath | String | relative to `files/thumbs/` |
| mimeType | String | type of the **stored** file: usually image/webp; also image/png (API 26-28 or kept original), image/jpeg (small JPEG kept), image/gif. See IMPORT_EXPORT, Stored format |
| isAnimated | Boolean | |
| hasAlpha | Boolean | true when the image has transparency (decides cut-line style) |
| hash | String | SHA-256 of the bytes **as received**, before conversion, **unique index** (dedupe) |
| collectionId | Long? | FK to StickerCollection, ON DELETE SET NULL; null = Unsorted |
| isFavorite | Boolean | default false |
| useCount | Int | default 0 |
| lastUsedAt | Long? | |
| addedAt | Long | |
| taggedBy | Int? | since v2: version of the tagging model that made the auto tags; null = not tagged yet |

Indexes: unique `hash`; `collectionId`; `isFavorite`; `lastUsedAt`.

### StickerTag (since v2)
| Column | Type | Notes |
|---|---|---|
| stickerId | Long | FK to Sticker, ON DELETE CASCADE; primary key with `tag` |
| tag | String | lowercase, trimmed, inner spaces collapsed |
| source | String | `auto` (on-device model), `user`, or `removed` (the user deleted an auto tag; a tombstone, never shown or searched) |
| score | Float? | model confidence for auto tags; null otherwise |

Index on `tag`. Re-tagging (a new model version) replaces only `auto` rows: user tags stay and removed tags never come back. Rules live in `TagRepository` (shared:core, `tags`).

`hasAlpha` drives the UI: transparent stickers get the white cut line and shadow; opaque images and GIFs get a plain rounded tile. Compute once at import, store it, never recompute while scrolling.

## DAOs

### CollectionDao
- `observeChildren(parentId: Long?)`: Flow of collections with direct sticker count, ordered by `sortOrder`.
- `observeById(id)`
- `insert`, `rename`, `move(id, newParentId, newSortOrder)`, `reorder`
- `descendantIds(id)`: recursive CTE (below)
- `totalStickerCount(id)`: counts stickers in the collection and all descendants
- `delete(id)`

### StickerDao
- `observeAll()`, `observeInCollection(id)`, `observeUnsorted()`, `observeFavorites()`, `observeRecents(limit)`
- `findByHash(hash)`
- `insert` with `OnConflictStrategy.IGNORE` (returns -1 on duplicate)
- `moveTo(ids, collectionId?)`
- `setFavorite(ids, value)`
- `markUsed(id, now)`: increments `useCount`, sets `lastUsedAt`
- `delete(ids)`
- `allOnce()`: one-shot list for export

### TagDao (since v2)
- `observeUntagged(version, limit)`: stickers whose `taggedBy` is null or older than `version`, newest first (the `AutoTagger` queue)
- `observeTags(stickerId)`: visible tags, user tags first
- `search(prefix, related, collectionIds, limit)`: stickers with a visible tag starting with `prefix` (whole tag or any word in it), a visible tag equal to one of the `related` words (`RelatedTags`), or in one of `collectionIds`, most used first (`TagRepository.search` picks the collections whose name contains the query, in Kotlin, since SQLite's LIKE ignores case for ASCII only)
- `insertIgnore`, `upsert`, `deleteAutoTags`, `delete`, `setTaggedBy`

## Nesting

- Depth cap: **3** levels (root = depth 1). Enforced in `CollectionRepository`; reject moves and creates that would exceed it, and reject moves that would create a cycle (moving a collection into its own descendant).
- Recursive CTE for descendants:

```sql
WITH RECURSIVE tree(id) AS (
  SELECT id FROM StickerCollection WHERE id = :rootId
  UNION ALL
  SELECT c.id FROM StickerCollection c JOIN tree t ON c.parentId = t.id
)
SELECT id FROM tree
```

- "All stickers in a collection and below" = stickers whose `collectionId` is in that set.

## Delete rules

Deleting a collection asks the user to pick one:
1. **Collection only:** re-parent child collections to the deleted collection's parent, and move its stickers to the parent (or Unsorted if the parent is null). No stickers are lost.
2. **Delete everything:** delete the collection, all descendants, and all stickers inside them, including their files and thumbnails.

Deleting stickers always removes the files from disk in the same operation. If a file delete fails, log it and keep going; a startup sweep removes orphan files not referenced by any row.

## Rules to enforce in repositories

- Collection names are trimmed and non-blank. Sibling names don't need to be unique.
- Importing a sticker whose hash exists is a no-op that returns the existing sticker (optionally moving it into the chosen collection).
- `markUsed` is called after a successful insert into a chat app, not on tap.

## Migrations

- Schema export on (`exportSchema = true`), JSON files committed under `app/shared/db/schemas/`.
- Version 1 is the first release shape. If `parentId` or `hasAlpha` are added after an early build, write a real migration; never use destructive fallback.
- Version 2 (M8) adds `StickerTag` and `Sticker.taggedBy`. Additive, so Room's `@AutoMigration(1, 2)` covers it; old stickers start untagged and the `AutoTagger` tags them in the background.
- Each migration has a test using `MigrationTestHelper` with old data.

## Learned words (not in Room)

Since M7.1: the keyboard's learned words live in `no_backup/learned_words.txt`, never in the database, backups or packs. Format and rules: KEYBOARD.md, Learned words.

## Clipboard history (never stored)

Since M7.4: copied text is held in the keyboard's memory only, for at most an hour, and is never written to the database, a file, backups or packs, or shared. Off by default; passwords are never listed, the keyboard reads at most one character on each side of the cursor to see whether the field is empty, and turning it off forgets every copy at once. Rules: KEYBOARD.md, Clipboard history.

## Settings (not in Room)

DataStore (file `settings`) keys: `keyboard_setup_dismissed` (bool, since M4: setup was finished or skipped). `theme` (string: system, dark, light; since M5). Keyboard settings (since M6): `kb_key_sound` (bool, default false), `kb_vibration` (bool, default true), `kb_number_row` (bool, default false), `kb_toolbar` (bool, default false; since M6 step 7), `kb_autocorrect` (bool, default false; M7), `kb_suggestions` (bool, default true; M7; ignored while autocorrect is on), `kb_learn_words` (bool, default true; M7.1), `kb_swipe` (bool, default true; M7), `kb_swipe_trail` (string: thin, medium, thick; unknown means medium; M7), `kb_height` (string: small, normal, large; unknown means normal), `kb_clipboard_history` (bool, default false; M7.4; off means the keyboard never reads the clipboard; the copies themselves are never stored), `kb_password_suggestions` (bool, default true; M7.5; off means the keyboard asks for no password chips); never exported. `animateStickers` (bool) comes in MX with playback. Automatic backup (since 2026-12-20): `backup_auto` (bool, default false), `backup_frequency` (string: daily, weekly), `backup_folder` (string: the picked folder's tree uri), `backup_last_at` (long, epoch ms), `backup_last_bytes` (long), `backup_last_failed` (bool), `backup_pending` (string: the file a run is writing; set until it is complete); never exported. Every backup always includes the theme (user's own backup); shared collections never include settings; `keyboard_setup_dismissed` is never exported. Importing a pack with a theme applies it. All keys live in one DataStore file through one delegate (`setup/AndroidKeyboardSetup.kt`); a second delegate on the same file would crash.
