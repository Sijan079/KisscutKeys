# KEYBOARD.md

The keyboard is an `InputMethodService` in the Android app module (`keyboard` package). Native Views, not Compose.

## Purpose

A basic typing keyboard plus the sticker panel (typing added in ROADMAP M4.1, user's call). Letters, numbers and symbols, with English suggestions, autocorrect and swipe typing from ROADMAP M7 (sections below); sticker search from M8 (Sticker search); no emoji search. A sticker key swaps the letters for the sticker panel and an ABC key swaps back. Holding the space bar opens the system keyboard list, to switch to another keyboard (no globe key since M6 step 7, user's call; Gboard does the same, and most phones also show their own switch button).

Privacy: keys are sent to the field as they are pressed. Nothing typed is logged, read back or sent anywhere. The only typing kept is new words for the personal word list, on this phone only (Learned words; never in password, email, web address, no-suggestion or incognito fields). The only reads of the field are the cursor's caps mode (for auto-capitalization) and the editor's action (Send, Search, Done) for the Enter key. Moving the cursor uses arrow key events, which read nothing. With Clipboard history on (off by default), the keyboard also reads what the user copies, keeps text copies in memory for an hour, never saved or shared, and never keeps passwords in the list; it reads at most one character on each side of the cursor to see whether the field is empty; turning it off forgets every copy at once (Clipboard history, below).

### Typing layout (M4.1)

- Letters: `q`-`p`, `a`-`l`, then Shift, `z`-`m`, Backspace; bottom row `?123`, sticker key, comma, space (labelled "Space"), period, Enter. The sticker key shows a sticker with a peeled corner and no face, so it is never confused with the Emoji tab's smiley.
- Shift: tap for one capital, double-tap for caps lock. Auto-capital at sentence start when the field asks for it. While typing, `CapsTracker` works it out from the keyboard's own edits by Android's rule (`TextUtils.getCapsMode`), keeping yes or no facts, never text. The app is asked (`getCursorCapsMode`) only when it can't know: a field start, a cursor move, a deletion past the current word, a sticker, emoji or paste. That question can block for up to 2 seconds in a busy app, so it runs off the main thread and a late answer is dropped (issue 8).
- `?123` page: digits and common symbols, with a `=\<` page for the rest. `ABC` returns to letters.
- Enter performs the field's action (Send, Search, Go, Done, Next) unless the field sets `IME_FLAG_NO_ENTER_ACTION` or names no action; then it types a new line. Being multi-line alone does not count (2026-12-08: the Play Store search box is multi-line with action Search, and got a new line); Android's multi-line `EditText` sets the flag itself, so paragraph boxes still get a new line.
- Backspace repeats while held. Keys give a light haptic tap.
- Fast typing: a letter types when its finger lifts or when the next finger lands, whichever comes first, so overlapping fingers type in the order they were pressed (Space too).
- Key popups (M6): a bubble shows the pressed key above it; the key types on release (or on the next press, above). Holding a key with alternates (accents on e a o u i n c s y z, punctuation on the period) for 350 ms opens a row with the most common choice above the finger; slide to pick, release to type. Accents follow Shift (one with no one-letter capital, like `ß`, stays as it is). TalkBack gets each alternate as a key action ("Type é").
- Cursor slide (M6): sliding a finger on the space bar past the touch slop moves the cursor one character per 12 dp, with a tick per step, and types no space. The keyboard sends arrow key events (DPAD left and right), so the field moves its own cursor and nothing is read.
- Hold Space (M6 step 7): holding the space bar still for 500 ms opens the system keyboard list and types nothing; sliding first cancels it. TalkBack gets "Switch keyboard" as an action on the space bar.
- Number and phone fields open on the `?123` page. Password fields open on letters and the sticker key is off.
- The keyboard opens on the view used last (letters or stickers), except in password, number and phone fields.
- Same panel height as the sticker panel, same tokens: keys on Raised, special keys on Line, Enter on Lime.

### Keyboard settings (M6)

In the app's Settings screen, Keyboard group:

- Sound on key press (default off): the system key-click sound, a little under media volume. Plays even when the phone's Touch sounds are off (this switch is the setting).
- Vibrate on key press (default on): the light haptic tap.
- Number row (default off): digits 1 to 0 above the letters. The panel grows by one key row, so keys keep their size.
- Toolbar (default off, M6 step 7): a 48 dp row above the letters, on every page. Left: one Stickers and emoji button (the sticker key's icon; the panel opens on the tab used last, Emoji included), dimmed in password fields. It used to sit next to a separate Emoji button that opened the same panel on its Emoji tab; merged as duplicative (user's call, 2026-12-08). Then the clipboard chip (flex, Clipboard history only), and on the right Clipboard (only while Clipboard history is on; opens the clipboard panel) and Keyboard settings (a gear; opens the app on Settings through `MainActivity.EXTRA_OPEN_SETTINGS`). The Switch keyboard button left the toolbar for good in M7.4 (user's call, 2026-12-11; hold Space does it). The sticker key leaves the bottom row; the panel grows by the toolbar's height, so keys keep their size. Design: "Space key" page, option B; "Clipboard" page, option C.
- Clipboard history (default off, M7.4): recent copies as a chip and a clipboard panel (Clipboard history, below). Applies to the running keyboard at once.
- Keyboard height: Small (0.85x), Normal, Large (1.15x). The letters and the sticker panel share the height.

Sound and vibration apply on the next tap (`KeyFeedback` reads them each time). Number row, toolbar and height rebuild the views when the next field opens, like the theme (or at once when Clipboard history changes while the keyboard shows). Not part of backups or shared packs.

### Emoji tab (M6)

- First tab of the sticker panel (user's call, 2026-11-23: a tab, not a key on the letters). Never the tab the panel opens on.
- Category chips in the chip row: Smileys, People, Animals and nature, Food and drink, Activities, Travel and places, Objects, Symbols. The chosen category is kept while the keyboard runs.
- A tap types the emoji as text, like a key. No recent emoji (user's call, M6: nothing typed was stored then; learned words since M7.1 did not change this), no search, no skin tones.
- The All/Static/GIF switch is hidden (kept in place, so the row does not jump). Works with an empty library.
- The list lives in code (UI strings carry no emoji); emoji the phone cannot draw are left out, so older phones show no empty boxes. Symbols that default to text style (heart, plane, arrows) carry U+FE0F so they show and send in color; a JVM test checks this.

### Word list (M7)

English words for suggestions, autocorrect and swipe (used from M7 step 2 on). Source: AOSP LatinIME `dictionaries/en_US_wordlist.combined.gz` (blob `8aed9c5e0b94d0f3e9654f66104d7af1e84c454f`), Apache License 2.0, Copyright 2008 The Android Open Source Project. `tools/wordlist/build_en.py` turns a hand-downloaded copy into two assets (it never touches the network):
- `assets/words/en_US.txt`: the 50,000 most common words (user's call), `word<TAB>frequency` with frequency the source's 0-255 score; `possibly_offensive` words carry a third column `o` and are known but never suggested or used as a correction. Entries with `f=0` or `not_a_word` are dropped. About 600 KB; the APK compresses it.
- `assets/words/en_US_fixes.txt`: the source's 99 typed-to-fix pairs (`cant` to `can't`, `alot` to `a lot`). Some typed sides are real words (`ill`, `lets`), so step 2 decides when a pair applies.

Both files say in their header that they were changed from the source. `shared:core` `words.WordList` parses them (strict: a malformed line fails with its line number). The license text ships in `assets/licenses/` and shows on Settings, Open-source licenses.

### Word pairs (M7.2)

Which words usually follow which, so suggestions and corrections can use the previous word (from M7.2 step 3 on). Source: Google Books Ngram Viewer v3 (20200217), English Fiction 2-grams, 47 files, about 25 GB (Creative Commons Attribution 3.0; credit and license text in `assets/licenses/CC-BY-3.0-Google-Books-Ngram.txt`, on Settings, Open-source licenses). Fiction is the smallest English set and the closest to chat; book English, so personal learning covers slang. Built once in a cloud session that streamed the files; the build script is not kept in the repo (user's call, 2026-11-28), so a rebuild means writing it again from these rules. It kept the pairs where both words are in `en_US.txt` (a capitalized word counts as its lowercase form, so "The" is "the"; tagged tokens like `clan_NOUN` and punctuation never match) and wrote `assets/words/en_US_pairs.txt`:
- Counts from books of 1950 on. Pairs seen fewer than 40 times are dropped, offensive next words too (they are never suggested); each word keeps its 12 most likely next words.
- Words are merged by lowercase on both sides ("US" and "us", "God" and "god"): previous words are written in lowercase, a next word in its most common spelling.
- One line per previous word: `previous<TAB>next score[<TAB>next score...]`, most likely first, scores 1-255 (log of the count). 46,550 previous words, 533,866 pairs, 4.4 MB (1.7 MB compressed; the APK compresses it).
- `shared:core` `words.WordPairs` parses it (strict, like `WordList`); lookups ignore case. Compact in memory (one shared string per word, scores as bytes): about 10 MB and 0.1 s to load on a desktop JVM; it loads with the word list, off the main thread.
- Ranking (`Speller`, step 3): the word before (`Composer.previous`, Typing pipeline) adds up to `PAIR_WEIGHT` (50) to a correction or completion that often follows it, in proportion to the pair score. Its next words are also offered as completions from the first letter on ("thank y" suggests "you", "good m" suggests "morning"); the general completions start at the second letter. A typo costs 100 and a neighbouring key 60, so context settles close calls ("thank tou" to "you", "the doot" to "door", "right noe" suggests "now" first) but never outweighs a whole extra typo. Known words, undone words and the other autocorrect rules are unchanged; with no word before, autocorrect is as before.
- Contractions are single tokens in the source ("don't"), but "'s" is split off ("it 's"), so pairs never cover "it's" or "John's".

### Suggestions and autocorrect (M7)

`shared:core` `words.Speller` works over a list of word lists at once (English now, Tagalog later; no language switch). It is pure: the keyboard passes in what was typed and what the user undid.
- Matching ignores case and apostrophes ("dont" meets "don't"). Typo costs: 1 for a change, 0.6 for a neighbouring QWERTY key or two swapped letters, 0.4 for a missed or extra double letter ("helo", "helllo"). Suggestions reach 2; autocorrect 1, or 2 for words of 6 letters or more (user's call, 2026-11-25: "wlrdld" to "world"; big keyboards fix two-typo long words too, using context we don't have, so short words stay at 1). Only words whose first letter is the typed one, a neighbouring key or a swapped first pair are checked, and the letters used must be close, so a keystroke checks a few thousand words.
- Suggestions (up to 3): a fix pair, corrections (frequency minus 100 per unit of cost) and completions from the second letter on, plus the word as typed when it is a known word (its frequency plus 30). The typed word is always offered, and second when another word ranks above it; a correction never ranks above it, so only a completion or the word before can ("see yo" suggests "you", then "yo"; "bot" stays above "not"). Offensive words are never offered, and ALL CAPS words ("CD", "TT") only for the same letters ("cd"), not for a lowercase prefix ("c"). The typed case carries over ("Teh" gives "The", "TEH" gives "THE").
- Autocorrect never changes a known word, a word with digits or symbols, ALL CAPS, MixedCase, chat shorthand (`CHAT_WORDS`: lol, thx, idk and similar; "thx" otherwise became "the"), a word the user undid, or into an offensive word. A fix pair applies only when the typed word is not a real word ("bot" stays, "not" is suggested). Otherwise one typo at most (two from 6 letters on), a target with frequency 60 or more, at least 3 letters, and a lead of 25 over the runner-up; apostrophe and case-only fixes ("dont", "i") always apply.
- Speed (Redmi M2103K19G, debug build, `SpellerTimingTest`): 8 ms median and 14 ms at the 95th percentile per keystroke; loading the list takes about 2.5 s, so it loads off the main thread once per keyboard start.

### Learned words (M7.1)
`shared:core` `words.PersonalWords` holds names, slang and Taglish the bundled lists lack. Pure and immutable; the keyboard decides which words reach it.
- A word typed twice (`LEARN_COUNT`) and left alone by autocorrect is learned; a word whose autocorrection the user undid is learned at once. Counting ignores case; once typed in lower case the word stays lower case ("Kain" at a sentence start, then "kain").
- Never kept: digits or symbols, fewer than two letters, more than 32 characters. A word seen once is dropped 30 days after it was last seen (user's call: kept across days, not just one sitting). At most 5,000 learned and 2,000 not-yet-learned words; the least recently seen go first.
- `Speller.withLearned` adds the learned words as a second, small index (frequency 150) next to the bundled one: known (never corrected), suggested, and usable as corrections. The bundled index is shared, so nothing big is rebuilt when a word is learned.
- Settings: "Learn new words" (`kb_learn_words`, on by default; applies at the next field) and "Clear learned words" under it while any are learned (asks first; the running keyboard drops them at once). There is no app-wide reset; "Delete everything" only deletes a collection.
- What reaches it (`Composer` learner, `StickerImeService.learn`): a word that stood on its own and was kept as typed, ended by a space, punctuation, Enter or a sticker, and not already known; a word the user chose over its correction (Backspace undo, or the quoted word in the strip) is learned at once. Swiped words never (they come from the list). Only in fields with typing aids and without `IME_FLAG_NO_PERSONALIZED_LEARNING` (`allowsLearning`; incognito tabs set it). The keyboard swaps in a new `Speller.withLearned` whenever the list changes, so a learned or cleared word applies at once.
- Storage (`LearnedWordsRepository`, `DiskLearnedWordsFile`): one text file, `learned_words.txt` in `noBackupFilesDir`, a header line then `word<TAB>count<TAB>lastSeen` lines. Not the Room database: Android copies app data, the database included, to a new phone even with `allowBackup="false"`, and `no_backup` is never copied or backed up. Written through a temporary file, so a crash leaves the old or the new list. Changes apply in order and are saved once per batch; an unreadable file starts an empty list. Never in `.stickerpack` files (`PackRoundTripTest`).

### Typing pipeline (M7)

- Privacy: the keyboard reads nothing from the field except, when a word starts where it did not put the cursor itself (a box that already has text, after a tap, an Enter that sends, a sticker or a Backspace; not at the start of the field), the one character before the cursor, to see whether that word stands on its own; it keeps nothing (user's call, 2026-11-25, after Discord kept drafts and the first word never got corrected). In plain text fields it holds only the word being typed, built from its own key presses (`shared:core` `words.Composer`), and shows it underlined with `setComposingText`; the word is dropped when it ends. For word pairs (M7.2) it also holds the word it committed just before (`Composer.previous`), in memory only, while only its own space follows it: punctuation other than a space, Enter, a sticker, a cursor move, a Backspace the field handles and a new field drop it, and so does a word that didn't stand on its own. Nothing typed is sent; the only typing kept is new words (Learned words). The setup screen says so. With Clipboard history on (off by default), the keyboard also reads at most one character before and one after the cursor to see whether the field is empty, and keeps nothing it read; copies stay in memory only for an hour, never saved or shared, passwords never listed, all forgotten when it is turned off (Privacy, above; Clipboard history).
- Where: plain text fields only (`allowsTypingAids`): never in password, number, phone, date, email or web address fields, fields flagged "no suggestions", or fields with no input type. Elsewhere, and when both Autocorrect and Suggestions are off, keys go straight to the field as before.
- Letters, digits and apostrophes extend the word. Space and `. , ! ? ; :` end it and may autocorrect it (only when Autocorrect is on); other symbols end it as typed. Only a word that starts at a word boundary is corrected (the field start, or right after a space or new line), so "gmail" in "john@gmail.com", "@teh" and "#teh" are left alone. After the keyboard's own space it knows; otherwise it checks the one character before the cursor once, when the word starts. Enter, the sticker or emoji panel, a space-bar cursor slide, switching keyboards and leaving the field keep it as typed.
- Backspace shortens the word; right after an autocorrection it puts back what was typed (deleting only the correction it just wrote) and that word is not corrected again in this field.
- Cursor safety (`CursorTracker`): from the lengths of its own edits the keyboard knows where the cursor should be. A selection update it doesn't expect (a tap elsewhere, the app changing the text) keeps the word as it stands and drops the undo, so Backspace never deletes away from the correction. The expected position is recorded before the edits are sent: in a field in this app's own process the update arrives before `endBatchEdit` returns (the device tests caught this). Before each edit to the word the keyboard re-marks it with `setComposingRegion` from those positions, because some apps drop the underline without any selection update; without that the next letter typed the word twice ("heyheya", caught on the phone). An update that shows a different underline length also lets go of the word.
- The word list loads once per keyboard start on a background thread; until then typing works without corrections.
- Settings: `kb_autocorrect` (default off until a Tagalog list lands, so Taglish isn't "fixed") and `kb_suggestions` (default on); Autocorrect on forces suggestions on (`KeyboardSettings.showsSuggestions`). The Autocorrect and Suggestions switches are in Settings, Keyboard (added in step 3 so autocorrect can be tried; the strip itself is step 4).

### Suggestion strip (M7)

- One row above the letters, `TOOLBAR_DP` high, shared with the toolbar. It exists whenever Toolbar, Suggestions or Clipboard history is on (`topRow`; the last so the clipboard chip has a home), in every field, so the keyboard never changes height (user's call: an empty row between words rather than a jump). The sticker panel grows by the same height.
- While a word is being typed in a plain text field: three slots (`stripSlots`). Without a coming fix: second choice, best (bold, middle), third choice. When Autocorrect will change the word on Space: the typed word in quotes (left, keeps it), the fix (bold, middle, lime bar), the next choice. Between words: next-word guesses when there are any (Next-word guesses, below), else the clipboard chip in an empty field (in the toolbar, or alone with Toolbar off; Clipboard history), else the toolbar icons if Toolbar is on, else a blank row. Suggestions and guesses always win over the chip (Top row, below).
- Tapping a slot puts its word in with a space (`Composer.pick`); the quoted word also stops that word being corrected again in the field. Slots are 1/3 of the width and 48 dp high; TalkBack reads the word, or "Keep teh".
- The lookup runs off the main thread on each keystroke and a result for a word that has changed since is dropped, so typing never waits on it. Typing also never waits for the app's caps mode (Typing layout). Nor for the empty-field check (Clipboard history). One short read still waits for the app: the character before a new word that starts where this keyboard didn't put the cursor. The start of the field (an app emptied it, as on Send) and the keyboard's own new line need no read: such a word stands on its own (`CursorTracker.atStart`, `Composer.newLine`).

### Next-word guesses (M7.2)

- After the keyboard's own space, while `Composer.previous` holds the word before, the strip shows up to three words that often follow it (`Speller.predict`, from the word-pair table; known words only, never offensive), laid out like suggestions (`nextWordSlots`): second, best (bold, middle), third. Same switch as suggestions (Settings, Suggestions), and the same fields.
- The guesses take the whole row, the toolbar included (user's call, 2026-12-08: three guesses, the toolbar only when there are none). So with Toolbar on, the sticker button is out of reach while guesses show; it is back at a sentence start, after Enter, a cursor move or in a new field, where there is no word before.
- Tapping a guess puts it in with a space (`Composer.next`) and makes it the word before, so guesses follow each other ("thank" gives "you", then the words after "you"). Nothing is learned from a guess.
- No word before (field start, after punctuation other than a space, Enter, a sticker, a cursor move): no guesses. Enter refreshes the row so old guesses never stay up. The lookup reads at most 12 pairs, off the main thread like suggestions.

### Clipboard history (M7.4)

`shared:core` `clipboard.ClipboardHistory` holds recent copies for the chip and the clipboard panel. Pure, in memory only (nothing is ever saved), with an injected clock. Settings: "Clipboard history" (`kb_clipboard_history`, off by default; Settings, Keyboard group, under Toolbar).
- Text only. An event with no clip yet (the phone fires one per copy), blank text and the keyboard's own writes (the sticker fallback's `clip-<hash>.png`) are ignored and change nothing. A non-text clip copied in another app (an image) never enters the history but, as a newer copy, ends the held sensitive one.
- One copy fires the listener two or three times, and the same clip may be read again later. The clipboard holds one clip, so a repeat is always the clip heard last: an event with the same timestamp (`ClipDescription.getTimestamp`) and text hash as the last event heard is ignored, whether that copy was taken, used or cleared. So a used sensitive copy or a cleared history never comes back on a re-read. Only that one hash is kept, not the text. Timestamps are not otherwise compared, so a clock set back or two copies with the same timestamp still count. Copying the same text again later moves it to the top; it never shows twice.
- A timestamp of 0 or less counts as unknown and a future one as now, so a copy ages from no later than when it was heard; if the clock is set back later, held copies move back with it, so they last at most one more hour. Copies older than 1 hour are dropped on every call. At most 10 (`MAX_CLIPS`; the panel lists them), oldest first out.
- Sensitive copies (`EXTRA_IS_SENSITIVE`: passwords, card numbers) never enter the history: at most one is held, offered first and flagged so the strip shows dots. It is gone after one use, a newer copy (text or not), 1 hour or a clear. Matching text works both ways: a sensitive copy takes the same text out of the history, and a normal copy of the held sensitive text counts as sensitive too. Using a normal copy keeps it where it is. `Clip.toString` never prints a sensitive text.
- The chip is offered only while the field is empty (`fieldEmpty`, set by the keyboard), also after the user deletes everything; a field with a draft gets none (user's call, 2026-12-11, replacing "until the first key"). Before the keyboard first says a field is empty, none. Once pasted, the field is no longer empty, so the chip goes; whether a chip tap "touches" the field no longer matters. `recent` gives the panel the normal copies whatever the field holds, never the sensitive one. `clear` empties it (the off switch).

Wiring (`StickerImeService`, M7.4 step 4):
- Listener: while Clipboard history is on, an `OnPrimaryClipChangedListener` is added (removed in `onDestroy`). The service follows the saved setting (`watchSwitches`, collecting `keyboardSettingsStore.settings` for this switch and Password suggestions; checked again at every field start), so the switch applies at once, without a field or clip event. Off: the listener goes, every copy is forgotten, the chip goes and the clipboard panel closes at once. While the keyboard shows, the views are rebuilt on the spot (`rebuildInField`, the word being typed kept), so the Clipboard button, and the top row when nothing else needs it, goes too; hidden, the next field start rebuilds them. On: the listener is added, the button comes back the same way, and chips start with the next copy (the next field start also reads the current clip). Each event reads the primary clip once: the first item's text, only for a `text/` type (a text clip that is only a link to a file is not opened); `ClipDescription.getTimestamp`; `EXTRA_IS_SENSITIVE` on Android 13+ (else not sensitive); and own write when the item's URI belongs to this app's `FileProvider` (`fileProviderAuthority`), which only the sticker fallback puts on the clipboard, so it holds across keyboard restarts. No clip yet goes in as text with none (it changes nothing). The clip is also read once at each field start, for a copy made before the keyboard started.
- Empty field (`clipboard.fieldIsEmpty`): checked at field start and on every selection update, only while the keyboard shows and a copy is held (hidden, no reads and no chip; the next field start checks again). A cursor past the start or a selection means not empty without any read; otherwise it reads `getTextBeforeCursor(1)` and `getTextAfterCursor(1)`, keeps nothing, and a read the field can't answer means not empty. The reads run off the main thread, so a busy app never holds up typing; until the answer the chip stays as it was (none in a new field). Every field with an input type gets the chip, password fields too (the dots chip is how a copied password gets in); fields with no input type never.
- The chip (`TypingView.showClip`): the newest offer, the sensitive copy first. In the toolbar between Stickers and Clipboard, or alone in the suggestion row with Toolbar off; hidden while suggestions or guesses show. One line, whitespace collapsed (`clipPreview`); a sensitive copy shows eight bullets (built in code, not a string) and a lime lock. TalkBack: "Paste <text>", or "Paste copied password".
- Paste: a tap calls `use`; the text goes in with `commitText` after the word being typed is kept and the cursor tracker told. A sensitive copy is then gone. If `use` returns null (expired, replaced, or the clock changed under the chip), nothing is pasted and the chip and panel are redrawn from `offers` and `recent`.
- Clipboard panel (toolbar only): the Clipboard button swaps the keys for the panel inside `TypingView`, so the height never changes. The toolbar stays, with Clipboard lit and a "Clipboard" title; normal copies newest first, ages in whole minutes (`clipAgeMinutes`, 1 to 60); a tap pastes and the row shows "Pasted" for 2 seconds; ABC (or Clipboard again) goes back; Backspace deletes like the key. "Nothing copied" when empty. A new copy redraws the list. A new field or the sticker panel closes it.

### Top row (M7.5)

One rule decides what the row above the keys shows: `shared:core` `autofill.topRowContent`, JVM-tested; `TypingView.renderTopRow` draws its answer. First match wins:

| Situation | The row shows |
|---|---|
| Clipboard panel open | The toolbar (with the panel's title), or a blank row with Toolbar off; no chips, no words |
| Password chips showing | The password chips, the whole row |
| Suggestions or next-word guesses | The three slots |
| A clipboard chip offered | The chip in the toolbar, or alone in the row with Toolbar off |
| Toolbar on | The toolbar icons |
| Otherwise | A blank row |

Password suggestions (M7.5): `autofill.PasswordChips` holds the password manager's chips for the open field without ever looking inside one. Each request Android makes (a new field) clears the chips and gets a ticket; only the answer for the latest ticket is kept, so a late answer for an old field is dropped; an empty answer clears them, and so does turning the setting off. Chips keep the order given, split into the scrolling ones and the pinned ones. Chips take the whole row (approved at the step 3 design review); the toolbar and the clipboard chip come back when they go. Settings: "Password suggestions" (`kb_password_suggestions`, on by default; Settings, Keyboard group, under Clipboard history; shown only on Android 11+; added at the user's request in step 5).

Wiring (M7.5 step 4, Android 11+ only): `method.xml` declares `supportsInlineSuggestions`, or Android never asks. Every `Inline*` class stays in `keyboard/InlinePasswordChips.kt` (`@RequiresApi(R)`); the service's two overrides only hand over, so Android 8 to 10 asks nothing, shows nothing and loads none of it (the manager's own popup works there as before).
- Request (`onCreateInlineSuggestionsRequest`): asked in every field Android offers it for, the sticker panel open or not (the chips show when the letters do). It clears the old chips (`PasswordChips.asked`, a new ticket) and returns one `InlinePresentationSpec` (Android uses the last spec for every chip past the list), unlimited count, height 48 dp (the whole row, so the 48 dp touch target reaches the chip; the 36 dp pill is drawn inside it), width 48 dp up to the screen width minus 8 dp each side (`passwordChipSizes`, JVM-tested). No request (null) when Password suggestions is off, the keyboard has no top row (Toolbar, Suggestions and Clipboard history all off) or the manager doesn't take the v1 style (`androidx.autofill.inline.UiVersions`): Android then shows the manager's own popup.
- Style (`androidx.autofill.inline.v1.InlineSuggestionUi.newStyleBuilder`, from the current `KeyboardPalette`, dark or light): a pill on the key color (`raised`) with a 1 px `line` border; the manager's icon 18 dp, tinted `muted` (a manager keeps a colored icon untinted with `Icon.setTintBlendMode(BlendMode.DST)`, as the inline API intends); the username 13 sp in `muted`, cut with an ellipsis by Android; the title (login or site name) is styled transparent at 0.1 sp, because a long name pushed the username out of the chip (user's call, 2026-12-11). Bitwarden sends the same globe icon for every chip, no site icons. Android draws chips in its own process, so the font is the system sans-serif (our body font can't load there) and the text sits centred in the chip. The style has no corner radius or border, so the pill is a picture: drawn once per theme and size at the chip's full size (48 dp tall, the 36 dp pill centred with clear bands above and below), sent as a PNG (`Icon.createWithData`, a few KB; raw pixels would be about 200 KB per request). The pinned chip (the single-icon style) gets its own 48 x 48 dp picture. Account chips and icon-only pinned chips match their picture exactly; a pinned chip with text, or an unpinned icon-only one, would show it stretched. The style is fixed when Android asks, so a theme changed while chips show keeps the old colors until the next field (accepted).
- Answer (`onInlineSuggestionsResponse`, returns true): kept only for the latest ticket. Android needs real pixel sizes (wrap-content fails without a word, step 1), so every account chip is drawn 168 dp wide (two fit on a phone and the third is cut off at the edge) and a pinned one 48 dp, clamped to the range the chip's own spec allows. `InlineSuggestion.inflate` draws in Android's process; its callbacks come on the main thread (`mainExecutor`; there is no work here to move off it), are collected by index, and the row updates once all are back. A chip Android fails to draw is left out; if none drew, nothing shows. Callbacks for an older request, answer or field are dropped (a generation counter bumped on each). An empty answer clears the chips.
- Field end: when the keyboard hides (`onFinishInputView`) or the field ends (`onFinishInput`), `hidden` takes the chips down but keeps the ticket, so an answer that comes after it is still taken. Android sends the answer again when the keyboard comes back to the same field, and it can end a field right after asking for its chips (it starts the same field again): dropping the ticket there lost the chips (found 2026-12-30). Android sends no answer for a field that is no longer open (`PasswordChipsTest`), and a new request drops the old chips. Known Android limit (seen on Android 13): when a login is the first field after the keyboard starts, Android sometimes asks before the keyboard's window has a token, then takes the chips back instead of drawing them. Only turning Password suggestions off and `onDestroy` call `stop`, which ignores late answers, so late drawing callbacks never reach old views. A chip tap fills the login through Android and the manager, which then sends an empty answer.
- Row (`TypingView.showPasswordChips`): a `HorizontalScrollView` with the chips 8 dp apart, and the pinned chip fixed in its own holder beside it on the right (never overlapping: the chips are surface views). The row is rebuilt with the keys; the same chip views are moved into the new one. `renderTopRow` only shows or hides it, so nothing runs per keystroke beyond what Android sends. 36 dp pills in 48 dp tall chips filling the row (`TOOLBAR_DP`), so the touch target is the full 48 dp. The row holds one pinned chip (the first), so the shown count is the scrolling chips plus at most one.
- The switch: the service follows the saved setting in the same watcher as Clipboard history (`watchSwitches`), so turning it off clears any chips at once (`fieldEnded`: an answer still on its way is dropped) and asks for none from then on; the password manager then shows its own popup. Turning it on again brings chips with the next field, not the open one: Android asks only when a field starts.
- TalkBack: the scroll view reads "Password suggestions" and offers scroll forward and back; each chip carries the manager's own description.
- Privacy: the keyboard never sees what a chip says (no username, no password, no site): Android draws it and a tap goes to the manager. Only the chip count and the pinned flag are seen; nothing is logged or kept.

### Sticker search (M8)

Designed on the canvas ("Search" page, "Keyboard: search grows the panel"; the user picked Gboard's emoji-search style, 2026-12-11).
- Open: a search button (magnifier on a Raised pill) leads the sticker panel's tab row. It swaps in the letters and adds a results row above them, so the keyboard grows by that row (68 dp tiles, about 74 dp); the letters keep their size. Nothing else changes the keyboard's height.
- The search line (back chevron, then a pill with a magnifier, what was typed and a lime caret; "Search stickers" as the placeholder) takes the letters' top row over words, chips and the toolbar. With no top row (Toolbar, Suggestions and Clipboard history all off) it sits in the results row's view, above the results.
- Typing: the letter, symbol and Space keys add to the search, Backspace takes the last character (a whole emoji at once); nothing reaches the field, no swipe, no autocorrect, no cursor slide, no auto-capitals. At most 40 characters. Enter shows Done.
- Results (`KeyboardModel.search`, JVM-tested): Recents while nothing is typed; else `TagRepository.search` (a tag word starting with the query, a whole tag related to it, or a collection name containing it; most used first). Related words (`shared:core` `tags.RelatedTags`, 2026-12-20, after "happy" found nothing on the phone): same-meaning groups find each other ("happy", "laughing", "smile"), broader words find narrower ones only ("animal" finds cats, "cat" never finds dogs); a query of 3 letters or more expands by prefix, a shorter one only on an exact word ("ok"). Each sticker keeps up to 8 auto tags (`tags.TagPicking`: at least 3, dropping any more than 0.05 below the best; was a fixed 3), tagger version 2, so every sticker is tagged again once. They update at each key; the last results stay up until the new ones arrive. No matches: "No stickers". A tap sends the sticker as from the panel and search stays open; a copy hint shows over the results row.
- Close: the back chevron, Done or the sticker key go back to the sticker panel; a new field or hiding the keyboard closes search too (the keyboard then comes back on the stickers). A restart of the same field (some apps do after taking a sticker) keeps it open. The query is forgotten.
- Privacy: the query lives in memory only while search is open; it is never typed into the field, saved or logged.

### Swipe typing (M7)

- Settings, Keyboard, "Swipe typing" (default on, `kb_swipe`; user's call). Read when a finger goes down, so a change applies at once. Only on the letters page of plain text fields (never in passwords, email or web address fields), with one finger, the accents closed and TalkBack not exploring by touch.
- Gesture (`TypingView.onInterceptTouchEvent`, `SwipeTracker`): a finger that goes down on a letter and travels 0.8 of a key width onto another key becomes a swipe; the key gets CANCEL and types nothing; a second finger cancels it. A lime trail follows the finger; only its last 250 ms show, fading and thinning toward the tail, and it fades out the same way after the finger lifts (`SwipeTrail`; user's call). Its width at the head is "Trail thickness" in Settings: Thin 8 dp, Medium 12 dp (default), Thick 18 dp (user's call), read when a swipe starts. Key centres are read from the live views when the finger goes down (number row, height and the top row move them).
- Matching (`shared:core` `words.SwipeMatcher`, off the main thread): only words whose first and last letters are near where the finger went down and lifted; doubled letters trace one key; offensive words never. The finger path is smoothed (points closer than a quarter key dropped, as jitter stretches it) and every letter must lie within 1.3 keys of it; both paths are resampled to 32 points and compared with dynamic time warping in a band (order kept, jitter absorbed), dropping a word early once it can't win; score = frequency - 220 per key of mean distance - 70 per key between the finger's start or end and the word's first or last key ("hello" over the more common "help").
- Text (`Composer.swipe`): the best word goes in underlined, with a space first unless the cursor follows a space, a new line, the field start or an opening character (`@ # ( / [ { < " ' -`); a word being typed is kept, with a space after it. Shift applies as for typing. The other matches show in the strip until the next key. Backspace removes a swiped word whole.
- Speed (Redmi M2103K19G, debug build, `SpellerTimingTest`): 16 ms median and 31 ms at worst per swipe; the first version took 179 and 490 ms, fixed by the "letters near the path" check, the band and giving up early.

## Components

All in `app/ui/android/src/main/java/app/kisscut/keys/keyboard/`:

- `StickerImeService : InputMethodService`: builds both views in `onCreateInputView()` inside a frame sized to the sticker panel, picks the view and page for each field in `onStartInputView()`, sends keys and stickers. All coroutines live in a scope cancelled on rebuild and in `onDestroy`.
- `TypingView` + `TypingLayout.kt`: the letters (see Typing layout), the toolbar, the clipboard chip, the clipboard panel (Clipboard history) and the password chips' row. `InlinePasswordChips` (Android 11+) asks for and draws the password chips; `PasswordChipSizes.kt` their sizes. `TypingLayout.kt` holds the pure rules (rows, Shift, Enter action, which view a field opens on, alternates and popup placement), unit-tested on the JVM. `KeyPopups`: the preview and alternates bubbles (touch-through `PopupWindow`s anchored to the key, closed when the keyboard hides).
- `StickerSearchView`: the results row (and, with no top row, the search line) shown above the letters while searching (Sticker search).
- `StickerPanelView`: tab row (the search button, Emoji, Recents, Favorites, top-level collections, Unsorted while non-empty), subcollection chip row (emoji categories on the Emoji tab; a chip whose folder has subfolders reads "Name ›" and opens that level in the same row, with a "‹ Name" back chip first, then All and its subfolders; back goes up one level and keeps the folder just left selected; user's call, 2026-11-28), `RecyclerView` with `GridLayoutManager`, bottom bar (ABC, All/Static/GIF, Backspace). ABC returns to the letters; long-press opens the system keyboard list.
- `KeyboardModel`: the sticker panel's state (tab, chip, kind, stickers), unit-tested with the fake library.
- `EmojiCatalog.kt` (`EmojiCategory`): the built-in emoji list by category, JVM-tested. `EmojiAdapter`: the emoji grid; drops emoji the phone's font cannot draw (`Paint.hasGlyph`).
- `StickerAdapter`: binds thumbnails with Coil (ImageViews). Animated stickers show their first frame; playback while visible is ROADMAP MX.
- `SuggestionStrip.kt`: slot layout (`stripSlots`, `nextWordSlots`), JVM-tested.
- `KeyFeedback`: key sound and vibration as set in Settings. Settings live in `settings/KeyboardSettings.kt`.
- `StickerInserter`: sends a sticker (see Inserting a sticker). `InputFields.kt`: password detection. `KeyboardPalette`: Theme.kt tokens as ARGB ints.
- Shared rules in `app/shared/core`: `InsertPlan.kt` (MIME matching and the insert route), `KeyboardTabs.kt` (tabs, chips, start tab), `autofill/` (`PasswordChips`, and `TopRow.kt`: what the top row shows) and `clipboard/` (`ClipboardHistory`, and `ClipDisplay.kt`: the empty-field check, preview and ages).
- Manifest: service with `android.permission.BIND_INPUT_METHOD`, intent filter `android.view.InputMethod`, `meta-data` pointing at `res/xml/method.xml`.
- `FileProvider` with authority `<APP_ID>.fileprovider` exposing `files/stickers/` and `cache/send/` (PNG copies). Debug builds add `files/ime-test/` for the keyboard tests.

## Data

Reads through the same repositories as the app, via `AppContainer`. Observe `Flow`s with a coroutine scope tied to the service lifecycle; cancel in `onDestroy`. Never keep a second database.

## Inserting a sticker

1. Check the target supports images:

```kotlin
val types = EditorInfoCompat.getContentMimeTypes(currentInputEditorInfo)
val supported = types.any { ClipDescription.compareMimeTypes(sticker.mimeType, it) }
```

2. If supported, build a content URI with `FileProvider.getUriForFile(...)` and commit:

```kotlin
val info = InputContentInfoCompat(uri, ClipDescription(label, arrayOf(sticker.mimeType)), null)
var flags = 0
if (Build.VERSION.SDK_INT >= 25) flags = flags or InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
InputConnectionCompat.commitContent(currentInputConnection, currentInputEditorInfo, info, flags, null)
```

3. If not supported, copy the URI to the clipboard as a `ClipData` with the image and show a short hint ("Paste to send"). Do not claim success.
4. Only when `commitContent` returns true, call `markUsed(id)`.

Still stickers are stored mostly as lossless WebP, which some apps do not accept. Before falling back to the clipboard, if the target accepts `image/png` but not the stored type, convert that one sticker to PNG (lossless, same pixels) into `cache/send/`, commit that, and clear the folder on the next send. Never change the stored file.

The clipboard fallback copies still stickers (other than stored PNGs) as a PNG copy too, since pasting WebP fails in some apps. That copy is named `clip-<hash>.png` in `cache/send/`: the next send leaves it alone, so the clipboard does not point at a deleted file; the next clipboard copy replaces it. If the copy cannot be made (over 4096x4096 px or undecodable), the stored file goes on the clipboard.

Animated stickers (GIF, animated WebP) are sent in their stored format. If the target rejects the type, tell the user in the same hint.

## Performance

- Thumbnails everywhere; originals only for animation.
- Panel appears in under 150ms on a warm start. Build the adapter and tab data lazily.
- Opening the keyboard (measured on the user's Redmi, 2026-11-26, after Discord felt slow): 2 to 5 ms when it was open before, about 290 ms on the first open after the process starts (was 270 to 330 ms and about 1.2 s). Three causes, all fixed: setting a weight on each key's body-font TextView built a new font from the variable font every time (about 270 ms per rebuild), so `KeyboardFonts` makes each weight once and keys share it; `setEnter` rebuilt every key on every field even when the Enter key was the same; and the first build used the default settings because the saved ones load lazily, so the keyboard was built twice. The service now reads the saved theme and settings when it starts and builds with those.
- Animate only visible items; pause when the panel hides (`onFinishInputView`).
- Keep memory bounded: Coil memory cache limited; do not hold bitmaps for off-screen tabs.

## States to handle

- No stickers yet: panel shows a message and a button that opens the app.
- Tab with zero items: empty text.
- Password fields: open on letters, the sticker key is off (dimmed). If the sticker panel is somehow shown, it says stickers are off.
- Fields that take no images: stickers go to the clipboard with "Copied. Paste to send."
- Dark and light: follow the Settings theme (System, Dark, Light), not only the system; the panel reads the same tokens (see UI_SPEC). A theme changed while the keyboard is alive rebuilds the views at the next field.
- Landscape and split screen: panel adapts column count.

## Testing

See TESTING.md. The debug-only `ImeTestActivity` has five fields: any image, PNG only, plain text, password, and a Send-action field. Image fields wrap their input connection with `InputConnectionCompat.createWrapper` and record what they receive, so insertion is verified without a chat app. The password chips use the debug-only `LoginTestActivity` (username, password, and a notes field autofill ignores) and `FakeAutofillService` (made-up logins), never a real password manager.

Enable and select the IME via adb: `adb shell ime enable <APP_ID>/<service class>` then `adb shell ime set <APP_ID>/<service class>`.

## Known unknowns

- Behavior differs per target app (WhatsApp, Telegram, Messenger, Gmail). Real-app behavior must be checked on a device the user owns later; the emulator can't cover it.
- Some apps accept only PNG or only static images. Record findings in a table under this section as they are discovered.

| App | Device | Date | Build | Typing | Still sticker | GIF | Notes |
|---|---|---|---|---|---|---|---|
| Discord | Xiaomi M2103K19G (user's phone) | 2026-11-21 | M4.1 (stickers stored as received: PNG/WebP/GIF) | works | works | works | Direct insert vs clipboard paste not noted; re-check after M4.2 makes WebP the stored format |

Types each app's message box accepts from keyboards, read with the debug-only `FieldTypesLog` (`adb logcat -s StickerFieldTypes`; on the user's phone run `adb logcat -G 16M` first, the default 256 KB buffer drops lines). Same phone, 2026-11-22.

| App | Accepts | Stored still WebP goes as |
|---|---|---|
| Discord | `image/*` | WebP |
| Telegram | `image/gif`, `image/*`, `image/jpg`, `image/png`, `image/webp` | WebP |
| Viber | `image/*` | WebP |
| Facebook Lite | `image/*` | WebP |
| Google Messages | `image/*`, `video/*`, `audio/*`, documents | WebP |
| WhatsApp | `image/gif`, `video/x.looping_mp4`, `image/jpeg`, `image/jpg`, `image/png`, `image/webp.wasticker` | PNG copy (no plain `image/webp`) |
| Instagram | `image/png`, `image/jpeg`, `image/gif` | PNG copy |

Animated WebP has no accepted type in WhatsApp or Instagram, so it gets the "can't send" hint there. WhatsApp's `image/webp.wasticker` is its own sticker type (WebP, 512x512); sending as it is not built.
