# Changelog

## Unreleased — 2026-12-22

### Fixed

- **TPB title search skipped HD and UHD categories.** It now queries 201/207/211 for movies and
  205/208/212 for series ("Oppenheimer": 5 rows before, 91 now). The TPB series fallback
  catalogue accepts the same three categories.
- **EZTV read only the newest 100 releases.** All pages are read, up to 20 ("Grey's Anatomy":
  1,549 rows in about 2 s instead of 100). A failed page does not discard the others.
- **"DDP5.1 x264" was read as S01E264**, so season packs were filed under a fake episode.
- **"1080p UHD BluRay" was labelled 2160p**, the film "Cam" and `.ts` files were labelled CAM, and
  "DV" was not recognised as HDR.
- **Titles with apostrophes, hyphens or initials were rejected** when the release spelled them
  differently (Schindlers List, Spiderman, SWAT).
- **Non-English app languages now also search and match the English title.** One TMDB request
  returns it together with the IMDb id.
- **Obscure titles were listed above the film searched for** when the app was not in English
  ("spirited away": a 7-vote documentary first). Votes, popularity and title match now decide,
  and the first English results are added when missing ("parasite": the film was on page 3).
- **The same film had two cards**, one from YTS ("Heat") and one from TMDB ("Obsesia"). Original and
  English titles are now compared too. Different films with the same title and year stay separate.
- **"S01 S20" packs were listed under season 1.** Multi-season packs whose dash was stripped by
  the index now go to the complete-series group.
- **A torrent named after one episode could play another one.** When it holds several files, the
  episode in the title is now chosen before the largest file.

- **Playback failures were hidden**: the magnet was silently sent to another app. A dialog now says
  whether TorrServer is off, wants a login, rejected the torrent, found no peers or found no video,
  with Retry and "Open in another app".
- **Slow packs failed after 20 s.** The file list is now awaited for 35 s (one pack with 17 seeds
  needed 18 s).
- **The TorrServer address field trapped the remote** in the on-screen keyboard. It now shares the
  login screen's field, and the settings dialog shrinks above the keyboard.
- **The play icon of a torrent row ignored touch**; only the text started playback.

- **A film and a series with the same TMDB number were one title** in My List and the history.
  Series now have their own ids; saved lists are converted.
- **One press erased My List or the history.** Both now ask first.
- **The TMDB settings showed the built-in key** to anyone who opened them. The field now holds only
  a key you entered yourself; empty means the built-in one is in use.
- **The poster on the film page was cut to a strip** when the description and the buttons left
  little height. It is now always shown whole, and My List and Trailer share one row.
- **Programs named like films were listed** ("….264-FLUX.exe"), usually malware. Torrents whose
  name ends in `.exe`, `.scr`, `.msi` and the like are now left out.
- **"Continue from" could show the old position** after a film was closed from the small
  picture-in-picture window. The position is now collected when the app opens and before playing.
- **Browsing skipped up to 40 films per page.** YTS and TMDB return up to 88 together, but only 48
  were shown and the next page moved on. A page now shows all of them.
- **The wait after wrong PINs followed the clock of the TV**, so changing the date ended it or made
  it last for years. It now counts uptime; a restart begins the wait again.
- **CI and the release workflow could not pass**: the repository check crashed without a local
  release folder and expected older AGP and Gradle versions.
- **Without a video player, Android TV's empty stub was remembered as the player**, so one
  installed later never opened. The stub is now ignored, also when an older version saved it, and
  the "install a player" message is shown. Players that accept only `http` links are now found.

### Performance

- **YTS is asked through one host instead of six.** The next mirror starts only when one fails or
  takes over 2 s, and the one that answered is used first by both the catalogue and the search.
- **Partial torrent results are cached.** When a source fails, or the user leaves early, only the
  missing sources are asked again.
- **A slow catalogue source no longer hides the other one.** After 1.2 s (5 s for TMDB in a search)
  the ready films are shown, and late ones are added without moving the cards on screen.
- **One TorrServer scan at a time**, with its own connection limit, so it cannot hold up posters
  and searches.
- Season tags are parsed without a regex, since long series now list over 1,700 rows.

### Added

- **Continue watching.** Players that report where they stopped, in the MX Player or VLC form, get a
  "Continue from 12:34 / Start over" choice, also from another torrent of the same title. It works
  after the app has closed itself: a small activity waits for the player's result. OxigenPlayer
  up to 2.3.0 reports nothing, but remembers the place itself for the same torrent.
- **The episode list shows what was watched** and opens on the episode to watch next.
- **"Watch Next" on the Android TV home screen.** Up to five cards: unfinished titles, and the next
  episode once it was broadcast. A card opens the title, and continues it when a TorrServer is
  set. Signing out removes the cards; a card the viewer removed returns only after watching again.
- **Continue button** on the title page: same torrent, file and position.
- **Descriptions and running time** from TMDB, in the app language or else in English. OK on the
  description opens all of it.
- **Episode names** in the results and in the episode list, with a tick on watched episodes. A
  series opens on the season being watched instead of the first.
- **Backup** (menu): My List, history, progress and recent searches are saved to a file and
  restored from it. Passwords and server addresses are never included. Without a system file
  picker, as on many TVs, the file goes to the app's own folder.
- My List, history and progress now live in a Room database (`library.db`). The old lists are
  copied on first start and removed from the preferences on the next one.
- **"Recommended" sort, now the default**: seeders, resolution, app language and size combined.
- **Episode list for packs.** A season or series pack asks which episode to play, instead of
  starting the largest file.
- **Password-protected TorrServer.** The login is stored per server address, private to the app and
  outside backups, and is never put in the link given to the external player.

### Changed

- **The release workflow runs all tests and lint** before the signing key is restored.
- The largest files are split without behaviour changes: the catalogue loading left
  `MovieViewModel` for `CatalogueRepository`, and the torrent list, film grid, home header and
  settings dialogs have their own files.

## Unreleased — 2026-11-26

### Added

- **New torrent provider: TheRARBG** (`therarbg.to`). It is keyless and uses the JSON listing
  endpoint, for movies, series and IMDb-id search.
  - For "Iron Man 2008", 34 of its 50 hashes were not in TPB. On the emulator the Iron Man
    page went from 27 to 178 torrents.
  - Rows outside Movies/TV/Anime are dropped.
  - Hashes are validated and magnets are built locally.
  - `:` in queries is neutralised because the path syntax treats it as a filter separator.
  - The "open page" link includes a title slug: the site returns 404 for `/post-detail/{key}/` alone.
  - Covered by `TheRarbgScraperTest`. Verified on the Huawei tablet: Iron Man lists 178 torrents, the TheRARBG page opens, and a TheRARBG release plays through TorrServer in OxigenPlayer.

### Performance

- **No more double SharedPreferences writes.** Ten `edit { …; commit() }` blocks also ran the
  KTX extension's trailing `apply()`. They now use `edit(commit = true) { … }`: still one
  synchronous commit, without the extra commit and `QueuedWork` entry.
- **Superseded history/favourites/selection writes skip Gson serialization** (the generation
  is checked before `toJson`, not only under the write mutex).
- **`QualityBadge` no longer compiles a Regex on every focus move.** Colour and label are
  remembered per quality, and the unused `isFocused` parameter is gone so the badge is skipped
  on focus-only recompositions.
- **One shared `Gson` instance** (`api/AppGson.kt`) for Retrofit and catalogue persistence.
- `SecurityUtils.hexToBytes` validates hex without compiling a Regex per call.

### Fixed

- **Empty History said "No sources found."** It now shows its own message ("Your watch
  history is empty.", new `historyEmpty` string in all nine languages). My List already had
  `myListEmpty`; the catalogue keeps `noSources`.

## Unreleased — 2026-11-18

### Fixed

- **Posters missing for YTS titles.** The YTS mirrors yts.gg / yts.lt / yts.bz / yts.ag now
  only 301-redirect to `yts.pw`, and the API returns every cover on `yts.pw` (which redirects
  to `img.yts.pw`). That host was not in the catalogue image allow-list, so the sanitizer
  dropped all three poster fields. `yts.pw` is now an allowed YTS host suffix, the API base
  URL moved to `movies-api.accel.li` (announced by the API itself), and the mirror list is
  re-ordered with the two live JSON endpoints first (`config/RemoteHosts.kt`).
- **Magnet display names with `+` instead of spaces.** BitSearch, Nyaa, PirateBay and YTS
  built the `dn` parameter with form encoding, so clients that do not map `+` to a space
  showed "Movie+Name+2024". All providers now share `encodeMagnetName` (spaces as `%20`).
  New tests: `ScraperUtilsTest.magnetNameUsesPercentTwentyAndRoundTrips`,
  `PosterUrlPolicyTest.acceptsCurrentYtsCoverHosts`, plus a `dn` check in `YtsScraperTest`.

### Changed

- **Dependency update:** Gradle 9.7.1 → 9.9.1 (wrapper checksum updated), AGP 9.4.0 → 9.5.1,
  Kotlin 2.4.20 → 2.4.21, core-ktx 1.19.1, navigation 2.10.2, datastore 1.3.0,
  OkHttp/mockwebserver3 5.5.1, Okio 3.18.2, Coil 3.6.3, benchmark-macro 1.5.0,
  uiautomator 2.4.1. All other libraries were already on the latest stable release.

## Unreleased — 2026-10-31

### Added

- **TorrServer update awareness** — an informational notice, not a self-update mechanism.
  The TorrServer settings screen now shows the connected server's `/echo` version and
  compares it with the canonical upstream release (`YouROK/TorrServer`, `releases/latest`
  via the GitHub API): "up to date" or "update available: <tag>". Nothing is ever
  downloaded or installed — the feed exposes only the newest tag name.
  - `TorrserverReleaseUrlPolicy` pins the feed to one exact HTTPS URL (host, path, no
    query/credentials/redirects); the dedicated client revalidates every network hop and
    never follows redirects (`security/UpdateUrlPolicies.kt`).
  - `TorrserverReleaseRepository` bounds the response (512 KB), accepts only tags the
    version grammar can compare, and memoizes the answer for 6 h
    (`repository/TorrserverReleaseRepository.kt`).
  - `TorrServerVersion` parses/compares the `MatriX.NNN[.N]` grammar shared by `/echo` and
    release tags; unparseable input keeps the notice silent (`util/TorrServerVersion.kt`).
  - `DiscoveredServer` carries the probed version, `TorrserverViewModel` exposes
    `serverVersion`/`serverUpdate` states (reset on disable/re-save), and the notice is
    translated into all 9 app languages.
  - JVM tests: `TorrServerVersionTest` (grammar/ordering), `TorrserverReleaseUrlPolicyTest`
    (allow-list), `TorrserverReleaseRepositoryTest` (loopback mockwebserver3: parsing,
    malformed/hostile payloads, redirects, size cap, cache TTL).

### Changed

- **Performance pass over the aggregated-torrent hot path** (`OPTIMIZATION_REPORT_2026-10-31_RO.md`).
  Every change is a strict reduction in work with no behaviour change; the existing 141 unit
  tests pass unmodified.
  - `UnifiedTorrent.compareTo` no longer routes through `compareValuesBy(…)`, whose
    `vararg selectors` parameter allocated an `Object[]` plus four lambdas **per comparison**
    (~40k throw-away objects per 800-row sort, repeated on every provider emission). It is now
    an allocation-free ladder over the already-memoized keys, with `seasonEpisode ?: "ZZZ"`
    materialized once per instance.
  - `TorrentResultFilter.filterAndSort` collapsed three full list traversals into one, and
    `normalizeQualityLabel` — up to six regex scans — now runs **once** per row per emission
    instead of twice. Its five sort comparators are precompiled allocation-free ladders: the
    previous `compareBy { … }.thenByDescending { … }` chains allocated one array per comparison
    *per level* (~24k per sort).
  - `normalizeQualityLabel` gained a bounded memo (512 entries, short inputs only, so the whole
    torrent titles `extractQuality` funnels through it cannot churn the map).
  - `AggregatedTorrentViewModel.preferredTorrent` no longer rebuilds its three-level comparator
    for every duplicate row; it is hoisted into the companion object.
- **The catalogue grid now downloads grid-sized artwork instead of full-size artwork.** Grid
  cards decode into a fixed 300×450 box (220×330 on low-RAM) but always resolved the *largest*
  poster tier: TMDB entries published w500 for all three fields, and `mergeDuplicateMovies`
  collapsed all three to the largest URL — so every card pulled a YTS `large_cover_image`
  (800×1200, ~120-250 KB) where `medium_cover_image` (400×600, ~40-70 KB) is pixel-identical
  after downsampling, roughly **4× the bytes and 4× the JPEG decode work per card**.
  - New `RemoteHosts.TMDB_POSTER_GRID_BASE_URL` (`…/t/p/w342/`) for the grid; w500 stays
    reserved for the details pane.
  - `mergeDuplicateMovies` keeps the poster tiers separate instead of collapsing them.
  - New `gridPosterUrl(medium, large, small)` helper is used by **both** grid call sites (card
    and prefetch): Coil keys its memory cache on URL *and* size, so a prefetch resolving a
    different tier than the card would spend bandwidth on artwork never displayed.
  - Sources without a medium tier (EZTV episode stills, series-catalogue rows) fall back to
    exactly the artwork they already used, so nothing is downscaled below its previous size.
- `MovieViewModel.todayUtc()` is memoized per UTC day instead of constructing a
  `SimpleDateFormat` and looking up the UTC `TimeZone` on every TMDB catalogue request.
- **Coil decode parallelism raised from 2 to 4 on TV-class devices**
  (`MovieTorrentApplication.TV_DECODE_PARALLELISM`): TV hardware typically exposes 4-8
  cores, so doubling decoder concurrency shortens poster decode bursts during grid
  population; fetch parallelism keeps its existing cap of 4 and low-RAM devices still
  decode on a single thread (`LOW_MEMORY_DECODE_PARALLELISM = 1`).
- **Details-screen D-pad and layout polish** (`MovieDetailsScreen`): walking Left out of
  the torrent list now jumps straight to the top bar's Back button
  (`focusProperties { exit = … }`) instead of stepping through every side-pane button;
  Back still reaches those buttons with Down. The genres/rating line moved back above
  the poster, and the poster now owns the pane's leftover height (`weight(1f)`) so it
  renders as large as the TV allows. The rounded stroke around the artwork was removed:
  `Modifier.border` over `Modifier.clip` forced an extra offscreen layer on every redraw.

### Fixed

- **Launcher icon restored to square app artwork.** The `.webp → .png` icon swap had
  replaced `app_icon.png` with a byte-identical copy of `tv_banner.png` (320×180): in the
  square launcher slots (`android:icon`, `android:roundIcon`,
  `windowSplashScreenAnimatedIcon`) the 16:9 art was shrunk to 176×100 and re-upscaled
  ~1.94×, shipping a visibly soft logo, and lint's `IconDuplicates` flagged the pair.
  `app_icon.png` is now regenerated at its original 176×176 from
  `app/src/main/ic_launcher-playstore.png` (the canonical 512×512 artwork of the same
  logo); `tv_banner.png` is unchanged.

- **Full verification / repair pass (2026-11-15).**
  - *TorrServer settings no longer disable auto-discovery.* Opening the settings dialog
    wrote `config.primaryAddress` back through `MovieViewModel.saveTorrserverAddress` every
    time. With no server configured that stored an explicit "disabled" selection revision
    (auto-discovery never ran again), and it could wipe an address discovery had just
    found. `TorrserverViewModel` already persists the selection and `MovieViewModel`
    observes the same preference, so the write is gone; `TorrserverViewModel` now also
    listens to the preference and shows an auto-discovered server (`HomeScreen.kt`,
    `TorrserverViewModel.kt`).
  - *No "update failed" dialog for a silent background check.* The update check runs at
    start-up and on every return to the foreground; an unreachable or malformed manifest
    set `UpdateState.Error`, which opens a dialog — an offline TV got it after every
    playback. Failed checks now fall back to `Idle` and retry; `Error` is reserved for a
    download/install the user started. A declined release is remembered for the process
    lifetime so the same prompt does not return after each playback (`AppViewModel.kt`).
  - *History / My List can no longer be overwritten during start-up.* An entry added while
    the stored collections were still being parsed replaced the whole saved list; early
    entries are now merged with the restored ones (`MovieViewModel.kt`).
  - *Emptying the TMDB key restores the built-in key* instead of persisting an empty
    string that shadowed `BuildConfig.TMDB_API_KEY`; the dialog's helper text is translated
    into all 9 languages (it was hard-coded Romanian) (`AppViewModel.kt`, `AppStrings.kt`).
  - *Torrent search starts immediately for non-English languages.* The Wikipedia/Wikidata
    localized-title lookup ran before any provider was queried and used a blocking
    `execute()` that `withTimeoutOrNull` could not interrupt (a stalled connection held the
    search for the client's 45 s call timeout). It is now a cancellable call running next
    to the primary queries; the TMDB IMDb-id lookup is bounded to 6 s
    (`AggregatedTorrentViewModel.kt`, `WikipediaMetadataProvider.kt`).
  - *Smaller fixes:* plain `HDR` labels earn the HDR sort bonus (`UnifiedTorrent.kt`); an
    unknown size is shown as `N/A` instead of `0` (`ScraperUtils.kt`); the YTS mirror race
    collects failures in a thread-safe list (`MovieViewModel.kt`); one shared OkHttp client
    for TorrServer playback instead of one per manager (`TorrserverPlaybackManager.kt`);
    the scraper set is no longer rebuilt for every details screen (`TorrentRepository.kt`);
    the immersive-mode listener keeps a single pending hide request (`MainActivity.kt`).
  - *Details poster falls back to the next artwork tier.* The pane requested only the
    large tier; the YTS image host regularly answers HTTP 522 for `large-cover.jpg` while
    `medium-cover.jpg` loads, which left the poster area empty (seen on a real TV). The
    base image now uses the tiers the grid already cached (instant) and steps to the next
    one on error; the large tier is only a sharper overlay that may fail harmlessly
    (`MovieDetailsScreen.kt`).
  - *Instrumented tests compile again.* `TorrserverUIAutomationHelper.kt` called methods
    that do not exist (`injectKeyEvent`, `addStatusListener`, `KeyEvent.keyCodeForChar`, …),
    which failed the whole androidTest source set; it is rewritten on the real
    `Instrumentation` / `UiAutomation` APIs.

### Notes

- `LazyVerticalGrid`'s `beyondViewportItemCount` (which the grid's comment claimed but never
  set) **no longer exists** in Compose Foundation 1.12. Its replacement
  (`LazyLayoutCacheWindow` / `rememberLazyGridState(cacheWindow = …)` /
  `LazyGridPrefetchStrategy(cacheWindow)`) is still `@ExperimentalFoundationApi`, so it is
  deliberately not adopted in a production build — permanently composing offscreen cards is the
  same speculative work this app already removes elsewhere for TV hardware. The misleading
  comment was replaced with an accurate one documenting the API status and the decision.

## 2.1.1 — 2026-10-05 (versionCode 11)

### Fixed

- **The in-app updater now actually reaches installed users.** Three separate defects
  broke the Direct-flavour update path end to end:
  - `checkForUpdates()` was called only once from `init` and its guard
    (`_updateState.value != UpdateState.Idle`) made every later call a no-op, so a
    single transient network failure or a dismissed dialog disabled update checks for
    the whole process lifetime. The guard now only blocks while a check is already
    running or an update is downloading, and `onAppForegrounded()` re-checks so a
    release published while the app was closed or backgrounded is still picked up.
  - The published `update.json` advertised `versionCode` 10 — identical to the build
    being shipped — so `updateInfo.versionCode > Constants.BUILD_NUMBER` was false and
    every install was told "UpToDate". The version is bumped to 2.1.1 / 11 so users on
    2.1.0 receive a real "Update available" prompt.
  - The committed manifest carried the SHA-256 of a superseded build
    (`8c7eed3c…`) while the release asset hashed to `dd77ec15…`;
    `UpdateInstaller` compares the digest with `MessageDigest.isEqual`, so the
    downloaded APK was discarded as an integrity failure. The manifest now carries the
    digest and byte length of the APK the release actually serves.
- `scripts/verify-project.py` locates the staged release directory by globbing
  `github-release-v*` instead of hardcoding `github-release-v2.1.0`, so the
  manifest-versus-asset cross-check keeps protecting every future release rather than
  silently reverting to a no-op after the next version bump.

### Changed

- The About dialog credits **OxigenForFlowers by B.P** in all nine supported locales
  (RO, EN, IT, ES, FR, DE, PT, RU, EL).

## Unreleased — 2026-10-04

### Changed

- **The active provider set was trimmed from nine to six** to cut movie-details latency. Every
  provider is queried on each detail screen once per title variant the ViewModel builds
  (primary, localized, original), so an extra provider *multiplies* the concurrent request
  count rather than adding one — the previous set cost roughly 30-36 concurrent HTTP requests
  per screen. `BitSearch` was dropped (public quota and rate limits, its catalogue overlaps
  Solid so the existing per-infohash dedup discarded most of it anyway, lowest reliability at
  0.85) and `Nyaa` was dropped (anime-only index, queried for every film and series, mostly
  returning nothing, and its own probe reported 0 seeders). Films now query YTS, TPB, Solid
  and TorrentsCSV; series query EZTV, TPB, Solid and TorrentsCSV.
- **`Rutor` was removed because its host is gone.** Verified live 2026-10-03:
  `http://rutor.info/...` returns **HTTP 451 Unavailable For Legal Reasons** and the HTTPS
  connection is forcibly closed by the remote host mid-TLS-handshake. In-app it failed
  every search with "Network error" after ~0.6s, spending a request and a permanent
  source-error entry to deliver nothing. `RutorScraper` and its parser tests are kept in the
  tree, so it can be restored if the index ever returns.
- **Every remaining provider was verified to answer a live query** on 2026-10-03: YTS
  (`/api/v2/list_movies.json`, 1 match), EZTV (`/api/get-torrents`, 30 torrents),
  TPB/apibay (`/q.php`, many rows with valid infohashes), Solid (40 `/torrent/` links in
  the search HTML) and TorrentsCSV (`/service/search`, 25 rows).
- `Rutracker` is now registered **only when `RUTRACKER_API_KEY` is configured**. Unconfigured it
  threw on every call, which spent a request per search and pushed a permanent "API key not
  configured" entry into the source-error list. `RutrackerScraper.isConfigured` was made public
  so the registration can be conditional. The scraper class and its tests are unchanged and the
  provider comes back automatically once a key is supplied.
- Audit M1/M3 (build hygiene): the two remaining compiler warnings were removed, so
  `compileDirectDebugKotlin` is warning-free and the OPTIMIZATION_REPORT's "zero
  warnings" claim holds again. `ScraperUtils.formatTwoDecimals` now uses
  `roundToLong()` instead of `Math.round(value * 100).toLong()` (both round half-up,
  and torrent sizes are non-negative, so the rendered size is unchanged), and
  `YtsScraper.withoutTrailingYear` dropped two safe calls on a non-null
  `String.replace` result. A new `ScraperUtilsTest` case pins the two-decimal output,
  the zero-padded fraction and every unit threshold so the rounding change is locked.
- Audit H4: the stale build logs that had accumulated in the project root
  (`apk-out.log`, `test-out.log`, `e2.log`, `t2.log` and their `-err` counterparts)
  were deleted. `package-source.py` already excluded `*.log`, but they were
  polluting the working copy.
- Audit guard fix: the KDoc in `MultiSourceScraper` documenting the Rutor removal
  spelled out its URL with the `http` scheme, which `verify-project.py` reads as a
  cleartext-traffic violation in production source. The host is now named without
  the scheme, so the guard no longer fires on a comment while keeping its severity
  for real endpoints.
- `BitSearchScraper` and `NyaaScraper` remain in the source tree with their tests, so either can
  be restored by adding one line back to `defaultScrapers()`.
- Removed the duplicated empty-result branch: `isEmptyResult` and `!isLoading` rendered
  byte-identical markup. The now-unused `isEmptyResult` parameter was dropped from the results
  column.

### Fixed

- **The published `update.json` shipped a stale SHA-256, which broke the in-app updater for
  every Direct-flavour install.** The manifest committed at the repository root carried the
  digest of a superseded build (`8c7eed3c…`) while the APK actually attached to the release
  hashes to `dd77ec15…`. `AppViewModel.checkForUpdates` correctly rejects a manifest whose
  digest does not match the downloaded asset, so a user polling for updates would download
  the new APK and then discard it — surfacing as an updater that never succeeds, with no
  actionable error. The manifest now carries the digest and byte length of the APK the
  release really serves. `verify-project.py` gained a guard that cross-checks the committed
  manifest against the staged release directory (sha256 *and* `sizeBytes`) and fails the
  build on a mismatch, so the two can no longer drift apart unnoticed. The script also now
  fails when the root manifest is missing entirely, which is the other way this silently
  breaks: the raw URL would 404 and every check would fail closed.
- **`.gitignore` no longer leaks machine-specific files into the repository.** The IDE
  project directory (`.idea/`, including per-developer run configurations, Gradle sync state
  and the deployment-target selector) and CPython bytecode caches (`__pycache__/`, `*.pyc`)
  are now ignored in full. Previously only five individual `.idea` paths were listed, so
  every new IDE version added another tracked-but-machine-specific file, and running the
  `scripts/` helpers left `.pyc` files showing up as untracked noise.
- **`YtsScraper` now recovers from YTS's year-suffixed-query degradation.** When `query_term`
  ends in a 4-digit year the endpoint answers **HTTP 200 with `status="ok"` and a non-zero
  `movie_count`, but omits the `movies` array entirely** (verified live 2026-10-03 on every
  configured mirror). The movie-details screen appends the year to the title it queries with,
  so YTS silently looked like a dead provider on most titles. Two changes:
  - `parseYtsResponse` treats a missing `movies` array as a **valid empty page** instead of
    throwing. It is not a transport or protocol failure, and reporting it as a network error
    put a bogus "Network error" entry in the source-error list. Genuine failures still
    surface: a non-`ok` `status`, a missing `data` object and malformed JSON all still throw
    `IOException`.
  - `searchDomains` retries once **without the trailing year** when the first attempt came
    back empty (`"Dune Part Two 2024"` → `"Dune Part Two"`), so the year-appended query
    resolves to real rows. The retry is bounded to two attempts, is skipped entirely when the
    first query already returned rows, and never rewrites an IMDb-id lookup
    (`searchByImdb` still sends `tt15239678` verbatim).
- Movie details: the trailing **copy magnet** and **open source page** controls are now real
  focus targets. They were `Box(Modifier.clickable)` nodes whose icon tint was driven by the
  *row's* focus state, so moving D-pad focus onto them turned the row dark while the button
  itself never highlighted — focus landed on an invisible control and the selected action could
  not be identified. Each button now owns its `MutableInteractionSource` and paints a white disc
  with a dark glyph when focused (no animation, so no extra per-row interpolator on entry-level
  TVs).
- Movie details: the row no longer sets `semantics(mergeDescendants = true)`, which folded the two
  action buttons into the row's own description and made them unreachable for a screen reader.
  The spoken description moved to the text block, leaving the actions as separate buttons.
- Movie details: focus recovery after a search no longer parks on the back button when the
  active filters hid every result. That case renders the filter-reset state, whose only button
  now receives focus.
- Movie details: the sort option is resolved by index instead of by comparing localized label
  strings. Two options sharing a label in some translation previously selected the wrong order,
  and the label list was rebuilt on every recomposition, re-triggering the open menu's
  scroll-to-item effect on each frame.
- Movie details: the trailing **copy magnet** and **open source page** controls were in fact
  unreachable with a D-pad, so the fix that gave them their own focus indicator never took effect
  in practice. Each action already owned a `MutableInteractionSource` and painted its own white
  disc, but both were children of the clickable row, and Compose's directional focus search only
  offers focus to a target lying outside the focused node's bounds — RIGHT therefore had no
  destination and focus stayed on the row. Confirmed on the emulator: the node reported as
  `focused` kept the row's bounds across three RIGHT presses, while DOWN and LEFT moved normally.
  The row is now a non-clickable visual `Surface` and the play action moved onto the text block, so
  the actions sit outside the focus target's bounds. D-pad-right now reaches each action, LEFT
  returns to the row, and the pill keeps its shape, border and colours.

### Added

- Movie details now surfaces release data that every scraper already parsed but this screen
  discarded: **peers (leechers)**, **upload day** (`yyyy-MM-dd`, UTC) and **audio language**.
  Leechers matter because a release with no seeders can still be playable; the day separates a
  fresh 2160p WEB-DL from a stale CAM rip at a glance.
- Movie details shows a result-provenance line above the list — results and the search
  duration — plus a `+N` count of rows hidden by the active filters. It reuses
  `resultsSummary`, which was already translated into all nine supported locales but was
  never rendered. The line's source count (`3/8 sources`) was subsequently removed: the
  provider total is an implementation detail of `defaultScrapers()`, it changed with every
  provider trim, and reporting how many indexes were configured told the user nothing they
  could act on. The two `%d` placeholders were dropped from `resultsSummary` in all nine
  locales, and the now-unused `SearchStats.totalSources`/`activeSources` fields were removed.
- New distinct empty state when sources answered but the quality/language filters excluded every
  row: it explains the filter and offers an **All** reset. It previously blamed the providers with
  "no sources found", and its retry button re-ran the same search with the same filters, which
  could not clear the state.
- `peers`, `uploadedOn`, `torrentRowDescription` and `noResultsForFilter` added to `AppStrings`
  with translations for all nine locales (RO, EN, IT, ES, FR, DE, PT, RU, EL). The row's spoken
  description uses positional placeholders because its arguments mix `String` and `Int`.

## Unreleased — 2026-09-19

### Added

- Two multilingual magnet providers, bringing Cyrillic/Russian results to a set that was
  previously English- and Spanish-only:
  - `RutorScraper` (`rutor.info`) — keyless public JSON index. The magnet is always
    rebuilt locally from a validated `[a-f0-9]{40}` `torrent_id`; the remote detail URL is
    surfaced only when it is a same-host HTTPS URL.
  - `RutrackerScraper` (`rutracker.org`) — documented public JSON API. Requires a key,
    supplied through the existing protected-configuration chain as `RUTRACKER_API_KEY`
    (Gradle property → environment variable → `local.properties`). Without a key the
    provider reports an explicit error instead of silently returning zero results, and
    `error_code` envelopes returned with HTTP 200 are treated as failures.
- `MultilingualProvidersTest` — 8 JVM tests covering request construction, Cyrillic
  parsing, magnet reconstruction, unsupported categories, missing API key, API error
  envelopes and foreign/cleartext/non-numeric link rejection.

### Performance

- Hoisted four per-call `Regex` compilations out of hot loops: the whitespace pattern in
  `ScraperUtils.stripTags()` (runs once per scraped anchor), the info-hash pattern in
  `BitSearchScraper.parseResponse()` (once per result row), the Nyaa view-URL pattern
  (once per row) and the two title-cleaning patterns in `MovieViewModel.cleanTitle()`.
  These previously recompiled the pattern on every invocation during live searches.

## Unreleased — 2026-09-03

### Changed

- Audit follow-up (C1 resolved): migrated the toolchain from the `9.5.0-alpha03`
  derogation to the stable **AGP 9.4.0** release (requires Gradle ≥ 9.6.0; the
  pinned 9.7.1 wrapper satisfies it). Preview versions are forbidden again by
  `verify-project.py`, which now pins the stable toolchain.

### Added

- Audit follow-up: `UpdateInstallerTest` — JVM tests for the verified updater's
  download/verify pipeline against a loopback `mockwebserver3` server: SHA-256 and
  exact-size enforcement, declared/streamed size mismatches, allow-list-scoped
  redirect revalidation, HTTP failure and malformed-metadata rejection.
- `UpdateInstaller` is now testable without the Android framework: the
  download/verify half was split from installer launch, and the transport client
  plus URL validator are injectable internal hooks (production defaults unchanged).

### Security

- Audit H2: pinned the official SHA-256 of `gradle-9.7.1-bin.zip`
  (`acd53f1eda…804d20a`, cross-checked against gradle.org/release-checksums) in the
  wrapper and enabled `validateDistributionUrl` + `networkTimeout`.
- Audit H5: `WikipediaMetadataProvider` no longer creates its own implicit
  `OkHttpClient()` — a policy-enforced client must be injected — and the Wikidata
  payload is now read with a hard 1 MiB byte cap instead of an unbounded
  `body.string()`.

### Fixed

- Audit C1: `verify-project.py` no longer contradicts the actual toolchain; the AGP pin and the
  Gradle wrapper pin (9.7.1, mandatory checksum) are asserted against the versions actually
  declared. Superseded further down this release by the migration from the `9.5.0-alpha03`
  derogation to stable AGP 9.4.0.
- Audit C2: the `MainActivity` guardrail now checks the intentional plain
  `lifecycleScope` collection of `uiEvents` (the two-minute auto-exit must fire while
  the activity is STOPPED behind the external player) instead of demanding
  `repeatOnLifecycle`, which would have broken the documented auto-exit behavior.
- Audit H4: removed stray build/debug artifacts from the repository root (`$err`,
  `$log`, `*.log`, `*.pid`, sample HTML/torrent captures, hardcoded test `.bat`
  helpers, `.github/java-upgrade` logs); `package-source.py` and `verify-project.py`
  now reject these patterns so they can never reach a source archive again.
- Audit M1: documentation realigned with reality (toolchain statement, SBOM source of
  truth); `generate-sbom.py` now reads the app version from `app/build.gradle.kts`
  instead of a hardcoded `2.0.0`.
- Audit M2: replaced the deprecated `setOnSystemUiVisibilityChangeListener` /
  `SYSTEM_UI_FLAG_FULLSCREEN` immersive-mode handling in `MainActivity` with
  `ViewCompat.setOnApplyWindowInsetsListener` + `WindowInsetsCompat` (zero new
  compile warnings).
- Audit M3: removed the duplicate, unused `Constants.PLAYBACK_EXIT_DELAY_MS` (the
  authoritative constant lives in `AppViewModel`).

## Unreleased — 2026-08-21

### Security

- Removed the real TMDB v3 API key that had leaked back into a source snapshot via
  `local.properties`. The file is gone from the tree; the SDK resolves through
  `ANDROID_HOME` and the key must be supplied again (rotated!) via `TMDB_API_KEY`
  in a fresh `local.properties`, `~/.gradle/gradle.properties` or the environment.
- Replaced the broad `QUERY_ALL_PACKAGES` permission with explicit `<queries><package>`
  entries for the two supported TorrServer apps (Google Play policy compliance).
  The only package-visibility API used is `getLaunchIntentForPackage`.

### Removed

- Stray third-party web pages (`detail.html`, `tomadivx.html`, `tomaform.html`) and an
  empty `solidnet.json` from the repository root; no code referenced them.
- Generated IDE/build cache directories (`.gradle/`, `.idea/`, `.kotlin/`, `build/`,
  `app/build/`, `.artifacts/`) so `scripts/verify-project.py` passes on the tree.

### Changed

- `NOTICE` now lists the license of every direct dependency declared in the version catalog.

## Unreleased — 2026-08-20

### Changed

- The authenticated session is now persisted on the device. On cold start the app no longer asks for the username/password again if the profile was unlocked previously; the credential is requested again **only after a manual Logout** (or a credential reset). The persisted session flag holds no secret material — the PBKDF2 verifier-only credential storage is unchanged.
- The application now closes itself completely **two minutes after a movie starts playing** (external player handoff). If you return to the app within those two minutes, the auto-exit is cancelled and the app stays open; otherwise it exits on its own.
- `verify-project.py` session guardrail realigned with the new behavior: the legacy `is_logged_in` key is still forbidden, and the checks now require the persisted session to be cleared on logout.

## 2.1.0 — 2026-08-18

### Added

- Persistent **search history** (up to 12 recent queries): focusable TV chips on the Home screen re-run a previous search with the active filters; a dedicated chip clears the history. Stored locally only.
- **Sort menu** in the title details torrent list (date, seeds, quality, size, source). The `AggregatedTorrentViewModel.SortOption` engine already existed; it is now reachable from the D-pad UI.
- **Copy magnet link** action on every torrent row, with clipboard confirmation toast. Useful for TorrServer setups and external download managers.
- Automatic TorrServer discovery: the loopback endpoint is probed at startup in every distribution; the Direct distribution additionally performs a bounded local-subnet scan until a server is configured.

### Security

- Restored the documented session posture: a cold start always requires the local credential again. The short-lived persisted session flag is removed from storage on first launch of this revision, and returning to the app after the two-minute background window now locks the session even if the background exit job did not fire.
- Play builds keep HTTPS-only public traffic but now permit cleartext loopback for an on-device TorrServer (runtime policy and a loopback-scoped network-security domain exception). All non-loopback cleartext hosts remain rejected.

### Changed

- Dependency refresh to the latest stable releases: Compose BOM 2026.08.00, OkHttp 5.5.0, Okio 3.18.1, compose-shimmer 1.5.0, org.json 20260814 (tests), UIAutomator 2.4.0.
- Gradle wrapper 9.5.0 → 9.7.0 (pinned SHA-256 verified).
- AGP 9.3.1, Kotlin 2.4.10, Lifecycle 2.11.0, Activity 1.13.0, Navigation 2.9.8, Retrofit 3.0.0, Coroutines 1.11.0, Coil 3.5.0 and DataStore 1.2.1 verified as the newest stable releases.
- Launcher icon converted from a 968 KB PNG to WebP (~125 KB) to shrink every APK.
- Removed the unused TLS pre-warm hooks (`NetworkManager.prewarm`, `MultiSourceScraper.prewarm`) and their metadata host list; no caller existed and launch-time requests stay opt-in.

### Fixed

- Source guardrails (`verify-project.py`) realigned with the 2.1.0 toolchain: version pin, Gradle 9.7.0 wrapper pin, TorrServer LAN exception list and a strengthened no-persistent-session check that also covers the renamed session key.
- Signed-release workflow now derives the required release tag from `appVersionName` instead of a hardcoded tag, so releases are producible again for the current version.
- Deterministic source packaging now excludes Python bytecode caches (`__pycache__`, `*.pyc`).

## 2.0.0 repair revision — 2026-08-07

### Fixed

- TMDB text searches now honor genre, rating and year filters consistently for both movies and series.
- Catalogue page arguments are clamped to the supported 1–500 range, preventing invalid/overflow page requests.
- Android TV filter popups now close competing menus reliably; Rating can no longer remain open behind Genre or the main menu.
- Activity UI-event collection is lifecycle-aware and no longer remains active while the Activity is stopped.
- Low-memory detection now also checks the runtime memory class, not only the OEM `isLowRamDevice` flag.
- Detail posters use smaller decode targets and no crossfade on constrained televisions to reduce heap pressure and frame drops.
- The SBOM generator now accepts an explicit output path, avoiding unnecessary repository build artifacts during external verification.

## 2.0.0 — 2026-08-05

### Added

- Persistent multilingual **My List** for Android TV.
- Add/remove favorite action in title details.
- Adaptive TV poster grid and low-RAM image-preload profile.
- Process-death restoration for the selected title and collection mode.
- `play` and `direct` distribution flavors with independent security capabilities.
- Session-lock policy unit tests and distribution-policy instrumentation tests.
- Deterministic secret-free source packaging command.

### Security

- Removed the exposed TMDB credential and all generated Gradle/IDE caches from the distributable project.
- Cold starts no longer restore a persisted authenticated state.
- Added a two-minute background lock and cancellation of pending external magnet requests.
- Public cleartext HTTP is rejected centrally; only private LAN TorrServer endpoints are eligible in the Direct flavor.
- Self-update and `REQUEST_INSTALL_PACKAGES` are unavailable in the Play flavor.
- Remote URLs require HTTPS on port 443, no embedded credentials and an allowlisted host.

### Changed

- Stable toolchain: AGP 9.3.1, Gradle 9.5.0, JDK 17, compile/target SDK 37.
- Android TV banner normalized to 320 × 180.
- Preferred-player intent handling migrated to `IntentCompat`.
- CI and release workflows now build and validate both distribution flavors.
- Removed stale pre-flavor Gradle lockfiles and replaced the old lockfile-based SBOM with a deterministic version-catalog inventory.

### Fixed

- Invalid Gradle Kotlin DSL in the update-manifest task.
- Collection restoration accidentally falling through to an online catalogue search.
- Selected-title loss after Android process recreation.
- Fixed seven-column layout that scaled poorly across television resolutions.
