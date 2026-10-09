# Raport de Optimizare — 2026-10-09 (v2.1.1)

## Context
Cerere: „optimizare ultra performanta". Audit complet peste toate straturile
sensibile la performanță: rețea, încărcare imagini, orchestrarea căutării
(catalog + torrente pe 7 provideri), sortări, UI Compose pe TV și build.

## Concluzia auditului — codul este deja ultra-optimizat
Fiecare traseu fierbinte examinat are deja inginerie de performanță deliberată,
documentată prin comentarii:

- **Rețea (`NetworkManager`):** client OkHttp unic partajat, `ConnectionPool`
  8/5min, `Dispatcher` 32/8, cache 32 MiB, limită 16 MiB/răspuns, fără downgrade
  TLS la redirect, timeout-uri conectate.
- **Imagini (`MovieTorrentApplication` / Coil):** cache mem/disc dimensionat după
  `memoryClass`, `RGB_565` + `allowRgb565` pe low-RAM, paralelism fetch/decode
  limitat, `crossfade(false)` în grile, `DeDupeConcurrentRequestStrategy`,
  dispatcher dedicat pentru postere (separat de traficul de catalog).
- **Căutare catalog (`MovieViewModel`):** anulare pe generații (anti-race),
  `LruCache` API, racing paralel pe mirror-urile YTS cu mirror preferat memorat,
  YTS+TMDB în paralel, timeout-uri mărginite.
- **Căutare torrente (`AggregatedTorrentViewModel`):** streaming per-sursă cu
  merge incremental, dedup per infohash, concurență limitată, filter/sort într-un
  modul pur testat.
- **Sortări (`UnifiedTorrent`):** regex-uri precompilate, chei derivate memoizate
  cu `lazy(PUBLICATION)`, `SimpleDateFormat` reutilizat prin `ThreadLocal`,
  cache pentru scorul de calitate.
- **UI Compose:** chei stabile peste tot (`key = { it.id }`, `contentType`),
  `graphicsLayer` pentru scalare (fără recompoziție de layout), `remember` pentru
  `ImageRequest`/stare derivată, callback-uri de focus `remember` per item,
  modele `@Immutable`/`@Stable`, un singur draw pass pentru border.
- **Build:** R8 full mode + resource shrinking, `localeFilters` pentru cele 9
  limbi suportate, infrastructură Baseline Profile (modul `:benchmark`).

Nu au rămas hotspot-uri algoritmice sau de alocare semnificative.

## Singura pârghie structurală neutilizată: Baseline Profile
`app/src/main/baseline-prof.txt` conținea doar **3 metode** (un „seed" conservator).
Acesta este cel mai mare levier de startup disponibil și era aproape nefolosit.

### Ce am făcut
Am extins profilul de la **3 la 33 de metode** ale aplicației, acoperind traseul
complet: **cold-start → primul frame → prima căutare → primul scroll**, organizat
pe 5 faze:

1. Crearea Application/Activity + lanțul `setContent` (lambda-urile de compoziție).
2. Inițializarea grea a rețelei/API/imagini (`NetworkManager.buildOptimizedClient`,
   `RetrofitClient.getInstance`, `newImageLoader`).
3. Primul frame Compose: temă → `MovieTorrentApp` → `AppNavGraph` → `MovieSearchApp`
   → `HomeHeader` → `MovieGrid`.
4. Grila de postere: `NetflixMovieCard`, `MoviePosterCard` (rulează pentru fiecare
   item vizibil la scroll).
5. Prima căutare de catalog: construcția `MovieViewModel` + pipeline-ul de fetch
   (`loadPopularMovies`, `executeSearch`, `fetchMovies`, `raceYtsMirrors`,
   `fetchYtsFromMirror`, `fetchTmdbMovies`, `cacheKey`, `mergeCatalogues` etc.).

Semnăturile JVM sunt **exacte**, extrase cu `javap -s` din clasele compilate
(neofuscate), deci regulile se potrivesc cu metodele reale.

### De ce ajută
La instalare, ART (`dex2oat`) compilează AOT metodele listate în loc să le
interpreteze/JIT-compileze la primele rulări → pornire la rece mai rapidă și
scroll mai fluid pe build-urile release. Bibliotecile androidx/Compose își
livrează propriile profiluri baseline (AGP le mergează automat), așa că profilul
aplicației trebuie să acopere doar metodele proprii — exact ce face acum.

### Siguranță
Intrările care nu se mai rezolvă după un refactor sunt ignorate de ART (fără
crash, fără schimbare de comportament). Pentru rezultate maxime, profilul se
poate regenera pe dispozitiv fizic: `:benchmark:connectedBenchmarkAndroidTest`.

## Verificare
- `:app:assemblePlayRelease` → **BUILD SUCCESSFUL** (3m 5s). Task-ul
  `compilePlayReleaseArtProfile` a compilat profilul fără erori.
- APK-ul release conține profilul împachetat:
  `assets/dexopt/baseline.prof` (8491 bytes) + `baseline.profm` (1022 bytes),
  plus `androidx.profileinstaller` care îl aplică la instalare.
- `:app:testPlayDebugUnitTest` → **BUILD SUCCESSFUL** (fără regresii; schimbarea
  este exclusiv un artefact de build, nu afectează logica).
