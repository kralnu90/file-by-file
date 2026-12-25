# NOTES: handover

**Status:** v0.5.0, fifth build: aimed tidying and visible bulk moves. Kris moved 30,000 files to the trash with v0.4.0 on a real phone. What was missing: progress, choosing a folder, and a floor not full of tiny files. **v0.5.0 is tested by robots only so far.** Not announced, not on the hub, not on the Play Store.

## Who worked on it
- Kris: ideas, design, testing
- Claude (Anthropic): code, pixel art, sounds
- Muse (Meta): producer, design brief
- Gemini: not used, so not credited

No third-party art or sound. The Brick Pixel font and the room style come from Brick by Brick. The logo in Credits is Kralnu's own.

## The one rule
A bug here deletes family photos. So:

- `core/TrashGate.kt` is the only thing that can make a `TrashPlan`, and `data/Mover.kt` is the only code that touches a real file, and it accepts nothing but a `TrashPlan`. Don't add another way in.
- The gate checks, in order: the bin is exactly what was on the review screen; no protected or favourite files; permanent deletes had their own yes; and for every single file, asked of Android that second, that it still exists, hasn't changed, isn't a favourite now, and (for duplicates) that a surviving copy is still there.
- After Android says yes, each file is looked up again before the app claims it moved.
- No answer from Android is never read as "gone" or "moved". `askAndroid` retries for a few seconds, then throws `NoAnswer`, and the app says it couldn't check. `NoAnswerTest` breaks the media service on purpose to prove it.
- Android can give a file a new address when it rebuilds its list. Trashed files are remembered by folder, name and size too, and a note is only dropped once the file is seen back in place (or after 40 days).
- Decisions store the file's place, size and date. If any changes, the decision is dropped, so a stale "bin" can't land on a different file.
- A file seen both through the gallery and through a shared folder is one file (`PathKey`). Otherwise it would look like its own duplicate.

## Folders, crates and big moves
- `core/Folders.kt`: a crate is one tile for a folder of over 500 files (setting: 200, 500, 1,000 or never), most under 100 KB. Camera and chat folders are never crated, nor are shared shelves like Download itself. The outermost folder that qualifies wins.
- A crate is a tile, not a shortcut. Binning it writes the same per-file decisions, so the review, the gate and undo work as for single files. A protected file inside stops "Bin whole folder"; "Bin the other N" leaves it where it is.
- Folder tidy ignores the new-files rule on purpose, because Kris picked the folder. Protected files still stay.
- Quick Tidy: up to 3 crates (not from a folder with anything new in it), 12 stacks giving back 100 KB or more, 8 Laters, 2 big videos, 14 oldest screenshots, 12 biggest old downloads and documents, then the biggest old files. At most 5 small files. It stops short rather than pad with crumbs.
- A big move is written down first (`job`, `jobfile`), then done in lots: 100 at a time where Android doesn't ask, 1,000 where it does. Each lot is looked for in the trash before it's counted. If the app dies, `Model.recover` checks every file on the list at the next opening. If Android can't answer, the list is kept and asked about again next time.
- There's no background service, because that needs a new permission. Leaving the app may pause a move.

## All-files access
- Off by default, switched on by hand in Android's settings. Kris approved it after v0.2.0; the first brief had ruled it out. Google reviews it strictly, so think again before any Play Store release.
- It adds a third `Source`, `FILE`: things Android's gallery view doesn't cover. They go to Android's own trash by setting `IS_TRASHED`, never to deletion. Android doesn't ask about those, so `Way.UNASKED` in the gate demands the app's own tick first.
- `PathKey.leaveAlone` keeps hidden files, everything under `Android/`, and backups and databases out of the lists entirely. A WhatsApp backup looks like clutter and isn't.
- Copies outside Download and Documents are listed as duplicates but start unticked, because an app may need them.
- The same file has a different address with the switch on and off, so protection is matched by where the file lives too. With it off, those files in the trash can't be seen, which isn't the same as gone (`Scanner.canAsk`).

## Apps
- `core/Apps.kt`: `AppGate` decides what may be offered (never a system app, never this one) and is the only thing that can make an `UninstallPlan`. `data/Apps.kt` lists apps and builds Android's uninstall request from a plan, nothing else.
- Uninstalling has no trash and takes the app's data, so it has its own warning and tick box, then Android asks about each app. Saying no stops the run. An app is only called gone once Android no longer has it.
- `REQUEST_DELETE_PACKAGES` lets us ask. `PACKAGE_USAGE_STATS` (Usage access) is optional and gives full sizes and last opened; without it, sizes say "at least". `<queries>` lists launcher apps, keyboards, widgets and wallpapers instead of asking for `QUERY_ALL_PACKAGES`, which Google restricts. Apps with none of those aren't listed.
- With Usage access, `Apps.measure` also gets Android's totals for all apps and all shared files, and `Breakdown.unseen` splits the "not visible" share with them. Sizes only: it can't say which files.
- Nothing about apps is saved. App caches can't be cleared by another app, so Info opens Android's own page.

## How it works
- `core/` is plain Kotlin with no Android in it: sizes, buckets, duplicates, sessions, undo, the gate. Test it with `./gradlew :core:test`.
- `app/data/`: `Scanner` lists files (MediaStore, plus folders picked by hand). `Analyser` reads them: files of equal size have both ends compared, then a full SHA-256. Lookalikes use a 128-bit picture fingerprint. Results are cached against place + size + date, so nothing is read twice. It rests in battery saver, below 20% battery, when the phone is warm, and whenever the app isn't on screen.
- `Db` is plain SQLite. Every decision is saved as it happens; a floor is rebuilt from its tile list plus the decisions, so there's no separate "progress" to go wrong.
- `Model` ties it together. `ui/` is Compose. `ui/Pixel.kt` holds all the art, drawn in code at 1 pixel = 1 art pixel.
- Floor: at most 50 tiles exist at once, however many files are waiting. Each is a small bitmap frame with a 256 px thumbnail from a fixed-size memory cache. At most 12 fly at a time. As a wave empties, fewer are dug up, so the rug shows through.

## The full-screen preview
- `ui/Viewer.kt` (pages, zoom, buttons), `ui/Player.kt` (video and audio), `data/Viewing.kt` (opens files). All Android's own parts: `ImageDecoder`, `MediaPlayer`, `PdfRenderer`. No permission, no library.
- It can only read files and choose a pile. In a bucket, Bin still asks the same question as ticking does, and the copy marked "Staying" can't be binned from there.
- Photos open at up to 10 million pixels (4 on small phones), decoded off the main thread. Only the page on show and its neighbour during a swipe are held, and nothing is kept after closing.
- Videos open paused, and pause when the app leaves the screen or another app takes the sound.
- The list and its "12 of 50" are fixed while it's open. On the floor it covers every tile left in this wave, not just the ones dug up.

## Speed: what was slow, and why
- Every earlier APK was a **debug build**, which Android runs much slower. `playtest` is built like the release but keeps the `.test` name and key. Always hand that one over.
- Every move went over every tile about ten times and every file twice. `Session.view` looks once and remembers. The Overview, which the floor never shows, waits until things go quiet.
- Shadows and stack edges were redrawn pixel by pixel for each tile, on the main thread. They're now made once per kind of tile (`TileArt`).
- Picking up, dragging or landing one tile recomposed the whole floor. `FloorTile` and `Flying` keep that to themselves, and `Lay`s are reused when nothing about them changed.
- The whole room was repainted on the main thread at every tenth tidied. Now it's painted aside and swapped in.
- Every opening listed every file again, with the tidy buttons greyed out meanwhile, because same-size files whose ends differ were never counted as finished. `Duplicates.stillToRead` knows better.
- While scanning, the library was rebuilt on the main thread every few seconds. Now it's worked out aside (`rebuildAside`), and not at all mid-tidy until a stage ends.

## Decisions worth knowing
- **minSdk 30 (Android 11):** the first Android with a system trash for photos, videos and audio. targetSdk 36.
- **No in-app updater.** The Kralnu Standard asks for one, but it needs internet permission and the brief says no internet. The brief won. New versions are installed by hand.
- **Phone storage only.** Memory cards and cloud folders are refused, so the percentages stay about one thing.
- **"Recent" uses the newest of taken, changed and arrived.** If a phone was set up in the last 30 days, everything copied over counts as recent, so buckets start out nearly empty. Settings can shorten it, or use Big Mess with recent files included.
- **Undo starts afresh** after a trip to the trash and when a new tidy starts.
- Bins over 1,000 files need more than one Android confirmation, because Android passes the list in one parcel with a size limit.

## Android's limits, not ours
- Without all-files access, Android won't let an app see PDFs, zips and the like in Download, or let anyone share the whole Download folder. You can pick a folder inside it, or pick files (hold one, Select all).
- Without all-files access, folders shared by hand have no trash. Deleting there is permanent, so it has its own list, warning and tick box.
- Trashed files still take up space until Android clears them after about 30 days, or you empty the trash in your gallery or files app. There's no standard "open trash" button, so the app says so and offers "In the trash", where files can be put back.
- Favourites are only known if your gallery app tells Android. Google Photos often doesn't.

## Tests
- `:core:test`: the maths and the safety gate.
- `:app:testDebugUnitTest`: draws every screen with made-up files on a normal phone, a tiny one with large text, and a short wide window. Look at `app/build/pictures` after changing any layout. It caught the room not being drawn at all while every behaviour test passed.
- `tests/device_test.py`: plays the app on Android 11 to 16 emulators with throwaway files and checks the answers against the disk. One run uses the shrunken release build.
- Never edit Android's media database on Android 16, even with Android stopped: its media service dies of disk errors. The test turns the clock back while copying files instead.
- Emulators draw in software, so their speeds only mean something next to each other. `crowd` plays the last version and this one on the same emulator with the same 6,000 extra photos, and updates one to the other on the way. How it feels needs a real phone.
- `tests/clip.mp4` is a test card with a tone, made with ffmpeg.
- Test builds from different machines are signed with different throwaway keys, so uninstall one before installing the next.

## Releasing
1. Bump `versionNameNow` and `versionCode` in `app/build.gradle.kts`, and add a What's New line in `ui/Screens.kt`.
2. Push. GitHub runs everything, including `tests/device_test.py` on every Android version from 11 to 16.
3. Signed builds need the key: [docs/SIGNING.md](docs/SIGNING.md).
