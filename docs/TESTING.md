# TESTING.md

Goal: Claude Code can verify its own work without a human. Cheapest checks first.

## Layers

| Layer | Where | Runs with | What it covers |
|---|---|---|---|
| Unit (JVM) | `app/shared/*/src/commonTest`, `app/ui/android/src/test` | `gradlew test` | repositories with fakes, nesting rules, import/export logic, ViewModels |
| Database | `app/shared/db/src/androidInstrumentedTest` (or JVM with Room KMP in-memory where supported) | `gradlew test` or `connectedAndroidTest` | DAOs, recursive CTE, FK behavior, migrations |
| Instrumented UI | `app/ui/android/src/androidTest` | `gradlew connectedAndroidTest` | Compose screens, navigation, share-sheet intent |
| Keyboard | same, with `ImeTestActivity` | `connectedAndroidTest` + adb | panel shows, insertion commits, fallback |

On GitHub (`.github/workflows/build.yml`): every push to `main` and every pull request runs `gradlew test`, `:ui:android:lintDebug` and `assembleDebug` on Ubuntu with JDK 21; reports are kept for 7 days when it fails. Device tests need a phone and stay local.
| Visual check | emulator + screenshot | adb | compare against the artifact designs |

## Order of work

1. Write or update unit tests first for logic changes.
2. Run `.\gradlew.bat test` from `app/`. Fix before moving on.
3. For UI or keyboard changes, boot the emulator, run `installDebug`, then the instrumented tests, then take screenshots.

## What must be tested (minimum)

### Database and repositories
- Insert duplicate hash returns existing sticker, no second row.
- Delete collection "only": children re-parented, stickers moved up, nothing lost.
- Delete collection "everything": descendants and stickers gone, files removed.
- Depth cap 3 enforced on create and move; cycle rejected.
- `totalStickerCount` counts descendants.
- Unsorted / favorites / recents queries and ordering.
- Migration tests for every schema version bump.

### Import / export
- Packs (`.stickerpack`): JVM tests in `shared/core` `pack` (hostile zips, manifest rules, collection planning, round trip, rollback on failure and cancel, limits); device tests in `AndroidPackBackendTest` (real zip, converters and content uris) and `SettingsUiTest` (screen and dialogs).
- Stored format: a large still image is stored at 512px on the longest side as lossless WebP (PNG on API 26-28), and its decoded pixels equal the source scaled to 512 (lossless check, not "looks close"; semi-transparent pixels may differ by the premultiplied-alpha rounding, about 255/alpha per channel).
- Small images are never scaled up; a small JPEG or lossy WebP whose original is smaller is kept as-is.
- JPEG is accepted (opaque tile, no cut line); a JPEG with an EXIF rotation is stored upright; animated WebP and GIFs at 512px or smaller are stored unchanged.
- GIFs over 512px are stored as a 512px GIF with the same frames, delays and loop count; replaying it matches the scaled source; kept as received when shrinking would not make it smaller or the GIF is broken or over the limits; progress is reported per frame and cancelling stores nothing. The `gif` package is tested against hand-built GIFs (LZW edge cases, disposal, interlace, damaged and hostile files) and against ImageIO in both directions.
- Word list: `WordListTest` (parsing, case, malformed lines) and `BundledWordListTest` (the shipped asset: 50,000 words, most common first, fix pairs); `SpellerTest` (costs, ranking, every "never" case, two lists at once) and `BundledSpellerTest` (everyday typos fixed and real words left alone on the shipped list); `ComposerTest` and `CursorTrackerTest` (the word being typed, autocorrect and undo, the word before it and what drops it, cursor moves told apart from our edits), `InputFieldsTest` (which fields get suggestions); `KeyboardTest` on a phone covers autocorrect on space, Backspace undo, off by default and in passwords, no undo after the cursor moved, and no doubled word when the app drops the underline; `SuggestionStripTest` (slot arrangement); `KeyboardTest` on a phone also covers the strip (tap the middle word, keep the typed word); `SwipeMatcherTest` and `BundledSwipeTest` (traced words with jitter come back first; 20 everyday words in the top two on the real list), `ComposerTest` swipe cases (spaces, backspace); `KeyboardTest` on a phone drives real finger events over the live keys (two swipes give "hello world", a drifting tap stays a tap, none in passwords or with the switch off). `adb shell input motionevent` is too slow to make a swipe, so screenshots of one need a real finger; `SpellerTimingTest` on a phone (one keystroke under a frame at the 95th percentile); Word pairs (M7.2): `WordPairsTest` (parsing, case, scores, malformed lines), `SpellerTest` (the word before breaks a tie, never changes a known or undone word, survives learned words), `BundledSpellerTest` (close calls settled on the real list, real words and plain typos unchanged, the word before outranking a rare typed word and completing from the first letter, no acronyms for a lowercase prefix, next-word guesses), `SpellerTest` and `ComposerTest` (guesses: known and never offensive, inserted with a space only between words, chained), `SuggestionStripTest` (guess slots), `KeyboardTest` on a phone ("thank" then Space shows "you" in the middle, a tap types it, Enter clears the guesses), `SpellerTimingTest` on a phone (table load and keystrokes with the word before) and `BundledWordPairsTest` (the shipped table: every word in the word list, most likely first, no offensive next words, everyday pairs). `LicensesViewModelTest` checks every listed license file ships, `LicensesUiTest` opens one from Settings.
- Learned words: `PersonalWordsTest` (learn after two, undo learns at once, case, never-kept words, 30-day expiry, caps), `LearnedWordsRepositoryTest` (save and load, order, clear deletes the file, one save per batch, unreadable file and failed saves), `DiskLearnedWordsFileTest` (replace and delete), `ComposerTest` (which words reach the learner), `InputFieldsTest` (`allowsLearning`), and `PackRoundTripTest` (learned words never in a pack).
- Clipboard history: `ClipboardHistoryTest` (repeated and no-clip events, only a repeat of the last clip ignored, clock set back (at most one more hour), timestamp 0, future timestamp, an image copy ending the sensitive one, a sensitive copy taking its text out of the history, same text moves up, non-text and own writes ignored, 1-hour boundary, cap, sensitive first and never in the history, used once, replaced and expired, the chip only while the field is empty (gone with a draft, back after deleting everything), the panel's list (normal copies whatever the field holds, never the sensitive one), `hasCopies`, clear). `ClipDisplayTest`: the empty-field check (the cursor alone when it can tell, else one character read on each side, null reads count as not empty), the one-line preview (whitespace collapsed, huge copies cut first), ages in whole minutes from 1 to 60. `SuggestionStripTest`: where the chip goes (toolbar, alone in the strip, hidden while words show).
- Saving the same file twice is a no-op (hash of received bytes); restoring an exported pack into the same library adds no duplicates.
See `docs/IMPORT_EXPORT.md` Tests. Use small fixture files (a few KB) in `src/test/resources`; generate zips in test code rather than committing binaries where possible.

### UI
- Library shows stickers, filter chips filter, select mode counts selection.
- Save sheet: nested picker selects the right collection, "New collection" works, multiple images save.
- Theme: render key screens in dark and light.
- Font scale 2.0: no clipped text on Library and Save.

### Keyboard
- IME enabled and selected via adb; `ImeTestActivity` field focused; panel visible.
- Tap a sticker; field receives the content (listener fires with the right MIME type) and the sticker lands in Recents.
- PNG-only field gets a PNG copy of a WebP sticker; an animated sticker it rejects is copied with the hint.
- Field that does not accept images triggers the clipboard fallback and hint.
- Password field opens on letters with the sticker key off.
- Switching tabs and chips shows the right stickers; a folder two levels down is reached through its parent's chip, and the back chip goes up.
- Typing: Shift, letters, space and Backspace produce the right text; Enter runs a Send action (and on the JVM, `TypingLayoutTest`: a multi-line search box still searches, the no-Enter-action flag types a new line); the sticker and ABC keys swap views; the toolbar's one Stickers and emoji button reopens the panel on the tab used last; the toolbar has no Switch keyboard button and the space bar's TalkBack action still opens the keyboard list.
- Clipboard history (M7.4, run on the phone in step 6): a copied text shows as a chip in an empty field and pastes on tap; the chip goes when text is typed, stays away with a draft and comes back after deleting everything; a sensitive copy (Android 13+) shows eight dots and is gone after one paste; the Clipboard button opens the panel in place of the letters, newest first, a tapped row pastes and shows "Pasted" for 2 seconds, ABC goes back; with the setting off nothing listens and no chip or Clipboard button shows; turning it off while the keyboard is up (same field, no new copy) stops listening, empties the history (test hook), hides the chip and the Clipboard button and closes the panel at once, and turning it on again brings nothing old back but shows the next copy. `SettingsUiTest`: the Clipboard history switch starts off and turns the setting on and off; `SettingsViewModelTest` (JVM): off by default and saved. The tests turn the setting on in memory and put real clips on the phone's clipboard; afterwards each one clears the clipboard and the keyboard's history (what was on the clipboard before is still replaced). Also on the phone: with a copied password held (Android 13+), the sticker fallback's own clipboard copy neither shows nor ends it (the file provider match).
- Learned words (M7.1): an undone correction is learned and not corrected in the next field, and saved to the file; Clear applies to the running keyboard at once; words typed twice are learned, but never in the incognito field (`IME_FLAG_NO_PERSONALIZED_LEARNING`), the password field, or with Learn new words off. The tests point the learned-words file at `files/ime-test/no_backup/`.
- Capitals and fast typing (issue 8): `CapsTrackerTest` (JVM: the rule, the word replaced or deleted, unknown places) and `CapsTrackerAndroidTest` (same answers as Android's `TextUtils.getCapsMode` on 20,000 random texts); `KeyboardTest` on a phone: typing sentences never asks the app about capitals, a cursor move does, the first letter after the app empties the field reads nothing on the main thread, also with a copy held, and overlapping fingers type in the order they land, twice on one key. `ComposerTest`: no check after the keyboard's own new line; `CursorTrackerTest`: when the cursor counts as at the start.
- Speed (`SpellerTimingTest`, on the phone): keystroke p95 under 16 ms with the bundled list alone and with the full 5,000 learned words; a swipe under 250 ms.
- Password chips (M7.5, Android 11+; skipped below): `PasswordChipsTest` on a phone focuses the username field of the debug-only `LoginTestActivity`, waits for the chips by count (test hook `passwordChipCountForTest`, never their content), checks they replace the toolbar, taps the first chip on screen (`input tap`: the chip's content lives in Android's process, so a click on the view doesn't reach it) and checks both fields got the made-up login; moving to the notes field clears the chips and brings the toolbar back; turning Password suggestions off (in memory) while chips show clears them at once, and a new login field then shows none and keeps the toolbar; leaving the login at any moment while the chips are on their way never shows them in the next field; a slow manager's answer (`answerDelayMs`) after the login was left shows only back in the login. `SettingsUiTest`: the Password suggestions switch starts on and turns the setting off and on (Android 11+; absent below); `SettingsViewModelTest` (JVM): on by default and saved. JVM: `PasswordChipSizesTest` (chip sizes and their range), and in `shared:core` `PasswordChipsTest`/`TopRowTest` (tickets, pinned split, the row rule).

How the keyboard tests run (`KeyboardTest`):
- They swap `App.container` for an in-memory database and `files/ime-test/`, so the real library is never touched, and select the IME once per class (switching per test races with the old keyboard).
- Password chips never touch the phone's real password manager (the user's phone uses Bitwarden): `PasswordChipsTest` remembers the autofill service (`settings get secure autofill_service`), selects the debug-only `FakeAutofillService` (made-up logins, never saves), and puts the remembered one back after every test and again after the class, whatever happened (`settings delete` if none was set). Debug builds list the fake service in the phone's autofill settings as "Kisscut test autofill (debug)"; it is never picked otherwise. The class brings the keyboard up once in a plain field first, because of the Android limit in KEYBOARD.md (Field end). `ImeTestActivity` opts out of autofill, or the real manager's "Save password?" prompt covers the next test's screen. If a run is killed mid-test, pick the real one again in Settings, Passwords and autofill.
- The emulator gives tests a blanked-out text clip, so the clipboard test checks what the inserter copied (`lastCopied`), not the system clipboard. Real clipboard behavior is checked by hand on a phone.
- With a phone plugged in, Gradle runs device tests on every device. The app and its library stay installed afterwards (`app/gradle.properties`, `leaveApksInstalledAfterRun`). Set `$env:ANDROID_SERIAL = 'emulator-5554'` first.

## Test data

- A debug-only `SeedData` builder (in `androidTest` and debug source set, never release) that creates N collections (nested) and M stickers from generated bitmaps: transparent PNG, opaque PNG, static WebP, GIF (generated frames). Do not download images.
- Keep fixtures tiny so tests stay fast.

## Driving the emulator

Commands are in `SETUP.md`. For UI inspection prefer `uiautomator dump` over screenshots; use screenshots for visual judgement. Save screenshots under `artifacts/` named `<screen>-<dark|light>.png`.

Useful toggles:

```powershell
adb shell cmd uimode night yes     # dark
adb shell cmd uimode night no      # light
adb shell settings put system font_scale 2.0
adb shell settings put system font_scale 1.0
adb shell settings put global animator_duration_scale 0   # speed up UI tests (reset to 1)
```

## Reporting

When a task finishes, report: tests added, command run, pass/fail counts, screenshots taken (paths), and anything not verified (for example, real chat apps).

## Not testable on the emulator

Real chat app behavior (WhatsApp, Telegram) and Play Store billing. List these as manual checks for the user in the milestone notes.
