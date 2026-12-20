# UI_SPEC.md

Source of truth: the "Sticker app: UI designs" artifact.
- Page **Kisscut**: the target look. Dark screens in the top row, light screens directly below. Boards: Look (design language), Keyboard setup, Library, Inside a collection, Keyboard in a chat, Save with nested picker.
- Page **Skeletal**: the plain reference version of every screen.

All eight screens now exist in Kisscut, dark and light. Skeletal's Collections list and Settings were also updated (nested tree, theme row), so the Skeletal page matches this spec.

Boards on the Kisscut page for the three most recent screens: "Collections, nested", "Select mode", "Settings" (each with a light twin).

Screen-specific notes from those designs:
- **Collections list:** each row is a Surface card with up to three overlapping mini stickers, name (Gabarito 17/700), total count including subcollections, and a chevron button (48dp) to expand or collapse. Children indent with a 2dp Line-colored rail on the left; depth 3 is the maximum. An expanded top-level row uses Raised fill. System rows: Favorites (heart on pink tint) and Unsorted (tray icon) have no chevron. No New pill or New row (2026-12-21): the + on the island makes collections.
- **Select mode:** the Library without the hero tile. Every tile shows a selection circle top-left: empty ring when off, lime filled check when on, plus a 3dp lime inset ring on the tile. The floating nav is replaced by an action bar: lime "Move" pill, outlined "Favorite", outlined trash icon button in the danger color (#FF8A7A dark, #B3261E light). Count in the title ("3 selected"), "Select all" at the right, close button at the left.
- **Settings:** keyboard status card (lime tint, tappable, leads to keyboard setup), a Theme segmented control (System, Dark, Light; selected segment uses the inverted fill), one group of rows with violet icon tiles that open the Keyboard, Backup and sharing, and About pages, and a storage row. Pages under Settings have a round back button and a 26sp title, and no nav bar. The nav shows Settings as the active lime pill. Drafts: "Settings: every page" on the App screens page (2026-12-20).
- Light-mode substitutions for these: violet icons use #5B4BD6, selection ring and check badge use Olive (#4D6B00) with a white check.

## Look: "Kisscut"

Dark, sticker-first. Every transparent sticker gets a white cut line and a soft shadow, like a real sticker. Color lives in the stickers; the interface stays quiet.

## Tokens

Define once in `Theme.kt` as a Material 3 color scheme plus an extras object. Do not hard-code hex values in screens.

### Dark
| Token | Hex | Use |
|---|---|---|
| Ink | #0F0E15 | background |
| Surface | #181722 | cards, sheets |
| Raised | #211F2E | chips, nav bar |
| Line | #2D2B3D | borders |
| Text | #F5F4FB | primary text |
| Muted | #A9A7BC | secondary text |
| Lime | #C8F23D | primary and active; text on lime is Ink |
| Violet | #9B8CFF | accent |

### Light
| Token | Hex | Use |
|---|---|---|
| Paper | #F7F6FB | background |
| Surface | #FFFFFF | cards, sheets |
| Raised | #ECEAF4 | chips, nav bar |
| Line | #DDDAEA | borders |
| Ink | #14131C | primary text |
| Muted | #5E5C72 | secondary text |
| Lime | #C8F23D | button and active pill fill, with Ink text on it |
| Olive | #4D6B00 | lime used as text or icon |
| Violet | #9B8CFF | accent |

Other constants: sticker eye/mouth ink `#14131C`. Collection tiles use soft tinted fills taken from the designs (flat colors, no gradients). Light mode uses pastel tints and a stronger sticker shadow (about 25% black versus 40% in dark; match the designs).

Theme: follow the system setting by default; Settings can force dark or light. One color scheme swapped, not two sets of screens.

### Type
- **Gabarito** (700, 800): titles and buttons.
- **Atkinson Hyperlegible Next** (500, 600, 700; the keyboard also uses 800): body and labels. Both replaced Bricolage Grotesque and Figtree on 2026-12-20 (user's call: too common in AI-made designs; picked from four pairs on the canvas, "Brand" page).
- Bundle both as font resources (do not use downloadable fonts; offline only).
- Sizes: Title 36 (800, letter-spacing about -1), Heading 18 (700), Body 15 (600), Label 12 (700).

### Shape
Corner radii: 20 (tiles), 26 (cards), 32 (sheets, top corners), pill (buttons, chips, nav). Primary button is a 44dp-high pill; chips 36dp.

### Parts
- **Primary button:** Lime fill, Ink text, pill, Gabarito 15/800.
- **Selected chip:** Text-colored fill with Ink text; **Chip:** transparent, Line border, Muted text.
- **Floating pill nav bar:** Raised fill, floats above content with a short fade behind it (the only gradient allowed, purely functional). Three tabs: Stickers, Collections, Settings. Beside it (12dp gap), a round lime Add button the bar's height (68dp) with a + icon, on Stickers and Collections only (user's call, 2026-11-23: the + used to sit inside the pill between Collections and Settings, which mixed an action with places). It is the only add button (user's call, 2026-12-21: Collections also had a New pill and a New row, three ways to add on one screen): it opens the **Add menu**, a Raised card (30dp corners, Line border) above the + with Photos, Folder and New collection (44dp tinted circle icon, Heading 17), over a dim scrim; the + turns into a close button; the scrim, the close button and Back close it. Inside a collection, Photos starts the Save sheet in that collection and New collection makes one inside it (hidden at depth 3); elsewhere both use Unsorted and the top level. "Adding: one + for everything" on the board.
- **Sticker tile:** see below.

## Sticker rendering

| Image | Look |
|---|---|
| Transparent PNG or WebP (`hasAlpha`) | White cut line about 3dp around the shape plus a soft shadow offset down. Generate the outline once at import into the thumbnail (cache it); never compute per frame. |
| Opaque image | Rounded tile (radius 20), no cut line |
| Animated (GIF, animated WebP) | Plain rounded tile with a small "GIF" badge bottom-left; plays only while visible and only if animation is enabled |

If building the true cut line proves too slow or ugly, fall back to a white 3dp rounded-shape border and tell the user.

## Screens

1. **Keyboard setup (onboarding):** three steps (turn on, choose, add stickers) with one main button for the current step: open the system keyboard settings, show the keyboard picker, or add stickers. Step states follow the system live (it watches the enabled and default keyboard settings; the picker is a dialog, so a resume check alone misses it). Shown at launch until Skip or Done, never after a share; reachable later from the keyboard card in Settings.
2. **Library (main):** top title, search is not in v1; filter chips (All, Favorites, Recents, then collections), sticker grid with a spanning hero tile at the top for the latest or a favorite, floating pill nav (Library, Collections, Settings).
   - **Library sections** (user's call, 2026-11-22; not on the design boards): on the All view, outside select mode, once the view has at least 16 stickers, the page reads top to bottom: **Most used** (the hero tile plus the next 2 beside it; only used stickers; hidden until something is used), **New** (6 newest), **Least used** (6 picked at random from the stickers with the fewest uses; the pick stays the same while the app is open and changes on the next open), then **All stickers** (the full grid, every sticker). A sticker is in at most one section but always also in All stickers. Headings use Heading type. The Static/Animated chips filter the sections too. Favorites, Recents and collections keep the plain grid with its hero. No toggle to hide the sections in v1 (a Settings switch could come later).
3. **Select mode:** long-press enters; top bar shows count; actions: move, favorite, delete.
4. **Collections list:** nested list with expand/collapse, counts (total including descendants), long-press for rename, move, delete. New collections come from the Add menu.
5. **Inside a collection:** breadcrumb of parents, child collections as tiles first, then stickers. No dashed New tile (the Add menu's New collection makes one here).
5a. **Import folder** (Add > Folder, 2026-12-21; "Import a folder" on the board): after the system folder picker, a full screen over the app: back button and "Import folder" title; a card with the folder's name and Change; "Reading n images" with a spinner while it reads; then "Becomes", a card listing the collections it makes (the folder, then its subfolders indented 22dp a level, each with its count of new stickers); a two-part card with New and Already saved (danger color when not 0); a Delete originals switch (on by default); a full-width lime "Import n". While importing the button reads "Importing n of m" and Back and Change go; afterwards the card reads Added and Already saved, lines say how many images couldn't be read or originals couldn't be deleted, and the button is Done (IMPORT_EXPORT, Import a folder).
6. **Save (from share sheet):** bottom sheet with preview, a nested collection picker (tree with disclosure), "New collection", Save button. Handles multiple incoming images. While saving, the button reads "Saving n of m"; while a large GIF is shrunk it reads "Saving n of m, 40%" (n is the item being saved).
7. **Keyboard in a chat:** see KEYBOARD.md. Suggestion strip (M7, "Suggestion strip" page of the board): one row above the letters with three slots, best word bold in the middle, a coming autocorrection marked with a lime bar and the typed word in quotes beside it. Panel height about 40% of the screen; top row of tabs led by a search button (M8, "Search" page: magnifier on a Raised pill; opens the letters with the search line in their top row and a row of 68 dp result tiles above them, the keyboard growing by that row; see KEYBOARD Sticker search), then Emoji, Recents and Favorites as icons, top-level collections, then Unsorted while it has stickers; a chip row with the selected collection's subcollections (All first, hidden when there are none; a subcollection with its own subfolders shows "Name ›" and opens its level in the same row, led by a "‹ Name" back chip in the plain chip style; user's call, 2026-11-28, not on the boards) or, on the Emoji tab, the emoji categories (M6, KEYBOARD Emoji tab); a 5-column grid on phones; bottom row with an ABC key (back to the letters; hold for the keyboard list), an All/Static/GIF switch and Backspace (settled with the user in M4; the board's globe moved to the letters in M4.1 and became hold-Space in M6 step 7). The typing keyboard (M4.1, no board) uses the same panel height and tokens: keys on Raised, special keys on Line, Enter on Lime. Clipboard history (M7.4, "Clipboard" page, option C): with Toolbar on, the toolbar reads Stickers and emoji, the newest-copy chip (flex; a 34 dp Raised pill in the 48 dp row, the copy on one line cut off with an ellipsis, or eight dots and a small lime lock for a copied password), Clipboard (a clipboard icon) and Settings; there is no Switch keyboard button (hold Space). With Toolbar off the chip sits alone in the suggestion row. The chip shows only in an empty field, never over suggestions or next-word guesses. The Clipboard button opens the clipboard panel in place of the keys, under the same toolbar with the Clipboard button lit (Lime fill, dark icon) and a "Clipboard" title where the chip was: copies newest first on Raised rows (at least 48 dp, text up to 2 lines, the age in Muted on the right, "1m", "18m"), a tapped row shows a lime check and "Pasted" for 2 seconds; "Nothing copied" in Muted when empty; bottom row ABC and Backspace like the keys. Password chips (M7.5, "Passwords" page, Android 11+): while the password manager offers logins they take the whole top row (toolbar, clipboard chip and words come back when they go); one 36 dp pill per account in the 48 dp row (the chip's touch target is the full 48 dp), Raised fill with a 1 px Line border, on one line the manager's icon (18 dp, Muted), the username in Muted cut with an ellipsis (the login name is hidden); dark and light from the keyboard palette. Every account chip is 168 dp wide, 8 dp apart; the row scrolls sideways with the last chip cut off at the edge, and a pinned chip (only if the manager sends one) sits fixed at the right outside the scrolling part. Android draws the chips, so their font is the system sans-serif and the text is centred in the chip.
8. **Settings and its pages** (split 2026-12-20, user's call: the one long page was cluttered; "Settings: every page" on the board):
   - **Main:** keyboard card (title only); Theme segmented control (System, Dark, Light; applies to the app, its system bar icons and the keyboard); one group of rows, Keyboard, Backup and sharing, About, each opening its page; Storage row (sticker count and size on the phone).
   - **Keyboard** (M6 on): four groups. **Typing:** Autocorrect, Suggestions (indented under Autocorrect, with no divider between them but a tree line hanging from Autocorrect into it, and shown only while Autocorrect is off, since Autocorrect always shows suggestions; its own choice is kept and returns when Autocorrect goes off; user's call), Swipe typing, with Trail thickness (Thin, Medium, Thick segments) nested under it on the same tree line and shown only while it is on. **Learned words:** Learn new words (M7.1), with "Clear learned words" (danger text, with "N words learned" under it) on the tree line under it while any words are learned; it asks first ("Clear learned words?", Clear in danger color, Cancel). **Top row:** Toolbar, Clipboard history (M7.4, off by default), Password suggestions (M7.5, on by default; label only; shown only on Android 11+). **Layout and feel:** Number row, Keyboard height (Small, Normal, Large segments like Theme), Sound on key press, Vibrate on key press. The whole row toggles a switch.
   - **Backup and sharing:** Automatic backup group: "Back up automatically" switch; How often (Daily, Weekly segments, only while on); Folder (the picked folder's path, "Choose a folder", or "Choose it again" in danger when access is lost; opens the folder picker); Last backup ("Today 03:10 · 21 MB", "Not yet", or "Last try failed" in danger); Kept ("Last 2"). Under it "Runs while charging." (while on), then a full-width lime "Back up now" (IMPORT_EXPORT, Automatic backup). Files group: "Share a collection" (collection picker, then the share sheet; no settings), "Import a pack" (system file picker). Progress dialogs have Cancel (nothing is kept); results and errors are plain-language dialogs. A pack opened from another app shows the same dialogs over any screen. The main page's Backup and sharing row shows Daily, Weekly or Off.
   - **About:** a card with the app name and "Version x", then "Open-source licenses" (M7: a list of the bundled parts, word list, word pairs (M7.2), Android libraries and the two fonts, each opening its full license text in a monospace scroll; Back returns to the list, then to About).
   - The animation toggle comes in MX with playback.

## Navigation

Single-activity, Navigation Compose. Top-level destinations: Library, Collections, Settings. Collection detail and Save are pushed or shown as a sheet. The Save screen is also the entry for `ACTION_SEND` and `ACTION_SEND_MULTIPLE` intents with `image/*`.

## Interaction and accessibility

- Min touch target 48dp. Content descriptions on all icon buttons and stickers (use "Sticker" plus collection name when no better label exists).
- Support font scaling to 200% without clipping in rows and buttons.
- Respect the system "remove animations" setting: static first frame.
- No emoji in UI text. Icons from Material Icons (outlined).
- Empty states: Library empty shows a short explanation and an "Add stickers" action; empty collection shows "Nothing here yet".

## Performance rules (UI)

- Lazy grids with stable keys (sticker id) and fixed cell sizes.
- Load thumbnails in lists; load the original only for animated stickers while visible.
- Never decode full images on the main thread.

## Checking your work

After each UI task: build, install, take a screenshot with `adb exec-out screencap`, save it in `artifacts/`, compare against the matching board in the artifact, and list differences in your task notes. Test both light and dark (`adb shell cmd uimode night yes|no`).
