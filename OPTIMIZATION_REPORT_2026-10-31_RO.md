# Raport de Optimizare — 2026-10-31

## Context
Cerere: „update de performanță". Audit complet peste traseele fierbinți rămase:
sortarea/filtrarea torrentelor agregate, clasificarea calității, ordinea naturală a
`UnifiedTorrent`, tierurile de postere pentru grilă vs. detalii și compoziția grilei pe TV.

Rapoartele anterioare (2026-08-29, 2026-10-09) au eliminat deja regex-urile compilate
per-apel, `SimpleDateFormat` per-comparație, cheile de sortare nememorizate și au extins
Baseline Profile. Acest pas elimină **alocările din buclele de comparație**, **traversările
redundante** și **octeții de rețea nenecesari** — adică exact clasele de cost care rămăseseră.

Fiecare modificare de mai jos este o **reducere strictă de lucru** (mai puține obiecte, mai
puține scanări, mai puțini octeți), fără nicio schimbare de comportament: ordinea de sortare,
lista de calități și URL-urile valide sunt identice, ceea ce este confirmat de cele 141 de
teste unitare existente, nemodificate.

## Modificări aplicate

### 1. `model/UnifiedTorrent.kt` — `compareTo` fără alocări (CRITIC)
- **Problemă:** `compareValuesBy(this, other, {…}, {…}, {…}, {…})` primește cheile ca
  `vararg selectors`. Deși funcția este `inline`, parametrul `vararg` **alocă un `Object[]`
  plus patru instanțe de lambda la fiecare comparație**. `compareTo` este ordinea naturală
  folosită de `sorted()` în `TorrentResultFilter`, `TorrentRepository.deduplicate` și
  `MultiSourceScraper.collectResults`: la ~800 de rânduri agregate asta înseamnă ~8.000 de
  comparații per reîmprospătare, adică **~40.000 de obiecte aruncate per sortare**, repetat
  la fiecare emisie a fiecărui provider.
- **Soluție:** scară de comparație scrisă explicit, care compară direct cheile deja
  memorizate (`qualityScore`, `seeds`, `sortSeasonEpisode`, `sortTitle`). Cheile descendente
  sunt comparate invers (`other.x.compareTo(this.x)`) în loc să fie negate, deci scade și
  riscul de overflow al negației. `seasonEpisode ?: "ZZZ"` este materializat o singură dată
  per instanță (`sortSeasonEpisode`).
- **Impact:** zero alocări pe calea de comparație; presiune GC mult mai mică pe TV-urile
  entry-level la fiecare reîmprospătare a listei de torrente.

### 2. `viewmodel/TorrentResultFilter.kt` — o traversare în loc de trei + comparatori precompilați
- **Problemă A:** pasajul de filter/sortare făcea **trei traversări complete** ale listei
  (`filter` pentru limbă, `any` pentru `seriesMode`, `map` pentru lista de calități), iar
  `normalizeQualityLabel` era rulat **de două ori per rând** (o dată în filtrul de calitate,
  o dată în lista de chip-uri), fiecare rulare însemnând până la 6 scanări regex. Pasajul
  rulează pe `Dispatchers.Default` la **fiecare emisie** a căutării multi-sursă.
- **Soluție A:** o singură buclă produce simultan rândurile sobrevivente, etichetele de
  calitate și flag-ul `seriesMode`. Filtrul de calitate consumă etichetele deja calculate
  (pe index), iar lista de chip-uri este doar `labels.distinct()` — a doua clasificare a
  dispărut complet.
- **Problemă B:** fiecare comparator era construit ca
  `compareBy { … }.thenByDescending { … }.thenByDescending { … }`. Fiecare nivel ajunge în
  `compareValuesBy(a, b, selector)`, deci **aloca un array per comparație per nivel** —
  ~24.000 de array-uri aruncate pentru o singură sortare de 800 de rânduri.
- **Soluție B:** cinci comparatori `private val` precompilați, cu scări explicite care nu
  alocă nimic, plus un tail partajat `compareQualityThenSeeds`. Sentinelul `"ZZZ"` și
  fallback-ul `Long.MAX_VALUE` pentru dimensiuni neparsabile sunt păstrate exact.
- **Impact:** pasajul de filter/sortare trece de la ~2×6 scanări regex per rând și ~24k
  alocări per sortare la o singură traversare cu chei memorizate și zero alocări.

### 3. `data/scraper/ScraperUtils.kt` — memo pentru `normalizeQualityLabel`
- **Problemă:** etichetele de calitate provin dintr-un set foarte mic de valori
  („1080p", „720p x265 HDR" …) care se repetă pe toți providerii, dar fiecare clasificare
  rula 6 scanări regex. Emisiile 2..N ale aceleiași căutări reclasificau tot setul.
- **Soluție:** `ConcurrentHashMap` mărginit (512 intrări) în fața clasificării. Doar
  intrările scurte (≤ 48 caractere) sunt memorate: `extractQuality()` trimite și **titluri
  complete** prin această funcție, iar acelea sunt unice per rând — memorarea lor ar fi
  produs doar churn (un `clear()` per insert) fără nicio potrivire.
- **Impact:** emisiile repetate ale aceleiași căutări rezolvă etichetele prin map hit.

### 4. `viewmodel/AggregatedTorrentViewModel.kt` — comparator de dedup hoisted
- **Problemă:** `preferredTorrent()` reconstruia lanțul
  `compareBy { … }.thenBy { … }.thenBy { … }` **la fiecare rând duplicat** întâlnit în
  timpul merge-ului, pe lângă alocarea per comparație descrisă mai sus.
- **Soluție:** comparatorul `DUPLICATE_PREFERENCE` mutat în companion object (o singură
  instanță), cu scară explicită.
- **Impact:** merge-ul pe infohash nu mai alocă comparatori și array-uri.

### 5. Tieruri de postere: grilă w342 / detalii w500 (cea mai mare reducere de rețea)
- **Problemă:** `RemoteHosts.TMDB_POSTER_BASE_URL` (w500) era folosit pentru **toate** cele
  trei câmpuri de poster ale intrărilor TMDB, iar `mergeDuplicateMovies()` făcea *collapse*
  pe toate trei câmpuri la cel mai mare URL disponibil. Grila alegea apoi
  `preferredPosterUrl(large, medium, small)` → **întotdeauna tierul cel mai mare**, deși
  cardul decodează într-o cutie fixă de 300×450 (220×330 pe low-RAM).
  - TMDB: w500 (500×750) pentru un decode de 300×450 → ~2,2× mai mulți octeți.
  - YTS: `large_cover_image` (800×1200, ~120-250 KB) în loc de `medium_cover_image`
    (400×600, ~40-70 KB) → **~4× mai mulți octeți și ~4× mai mult lucru de decodare JPEG**
    per card, pentru pixeli pe care cardul îi aruncă la downsample.
  La o pagină de 20-40 de postere asta este diferența dintre ~4 MB și ~1,2 MB descărcați —
  costul dominant al populării grilei pe un TV.
- **Soluție:**
  - `RemoteHosts.TMDB_POSTER_GRID_BASE_URL` = `…/t/p/w342/` (342×513 acoperă exact cutia de
    decode); `TMDB_POSTER_BASE_URL` (w500) rămâne rezervat panoului de detalii.
  - `Mapper.mapTmdbToMovie` setează `posterPath`/`mediumPosterPath` pe w342 și
    `largePosterPath` pe w500.
  - `mergeDuplicateMovies()` **păstrează tierurile separate**: `largePosterPath` primește
    `detailPoster` (exact lanțul anterior), iar `posterPath`/`mediumPosterPath` primesc
    `gridPoster` = tierul mediu când există, altfel `detailPoster`.
  - Helper nou `gridPosterUrl(medium, large, small)` în `CommonComponents.kt`, folosit de
    **ambele** call-site-uri din grilă (card + prefetch).
- **Siguranță vizuală:** ordinea medium → large → small nu alege niciodată o imagine mai
  mică decât cea folosită înainte; sursele fără tier mediu (still-urile EZTV, rândurile din
  `SeriesCatalogBuilder`) primesc exact URL-ul pe care îl aveau.
- **Notă de corectitudine:** prefetch-ul și cardul **trebuie** să rezolve același tier —
  Coil cheiează memory cache-ul după URL *și* dimensiune, deci un prefetch pe alt tier ar
  descărca artwork pe care cardul nu îl folosește niciodată. Helper-ul comun garantează asta.

### 6. `viewmodel/MovieViewModel.kt` — `todayUtc()` memorizat pe zi
- **Problemă:** `SimpleDateFormat("yyyy-MM-dd")` + `TimeZone.getTimeZone("UTC")` erau
  construite la fiecare cerere de catalog TMDB (formatter-ul reparsează pattern-ul și alocă
  o pereche calendar/DateFormatSymbols).
- **Soluție:** valoarea este memorată pe indexul de zi UTC într-un `AtomicReference`
  (race-free, fără blocare), formatter-ul rămâne `ThreadLocal` pentru că `SimpleDateFormat`
  nu este thread-safe iar fetch-urile de catalog rulează în paralel.

## Ce NU a fost modificat (auditat, decizie deliberată)

### `beyondViewportItemCount` pe `LazyVerticalGrid` — indisponibil, înlocuitor experimental
Grila avea comentariul „Ultra-Optimization: Pre-încărcăm itemii pentru scroll fluid", dar
parametrul **nu era setat**. Verificat pe artefactul real (`foundation-android:1.12.1`,
`javap` peste `classes.jar`):
- `LazyVerticalGrid` **nu mai are** parametrul `beyondViewportItemCount`
  (eroare de compilare: „No parameter with name 'beyondViewportItemCount' found").
- Înlocuitorul din 1.12 este `LazyLayoutCacheWindow(ahead, behind)` +
  `rememberLazyGridState(cacheWindow = …)` / `LazyGridPrefetchStrategy(cacheWindow)`.
  Toate sunt annotate **`@ExperimentalFoundationApi`** (confirmat din
  `RuntimeVisibleAnnotations` ale claselor).

Decizie: **nu** adoptăm un API experimental într-o aplicație de producție pentru un câștig
de jank. Mai important, a ține carduri compuse permanent în afara viewport-ului este exact
munca speculativă pe care acest ecran o evită pe hardware TV (autorul a eliminat deja
posterele animate, dublul glow și prefetch-ul pe low-RAM din același motiv). Comentariul
înșelător a fost înlocuit cu unul corect, care documentează situația API-ului și motivul.
Artwork-ul din afara viewport-ului este în continuare încălzit de efectul de prefetch
mărginit și anulabil, care costă doar lățime de bandă și nu reține stare de compoziție.

### Deja optime (reverificate, neatinse)
- `NetworkManager`: client OkHttp unic, pool 8/5min, dispatcher 32/8, cache 32 MiB.
- Coil: cache mem/disc după `memoryClass`, RGB_565 pe low-RAM, paralelism limitat,
  `crossfade(false)` în grile, `DeDupeConcurrentRequestStrategy`, dispatcher dedicat.
- `TorrentMatcher`: cache-uri mărginite pentru relevanță și tokenizare, `RELEASE_NOISE` ca
  `Set`, anul curent memorizat cu TTL.
- `AppStrings`: `LazyTranslationMap` — fiecare limbă este construită doar la prima utilizare.
- `TorrentRepository.deduplicate`, chei stabile + `contentType` în liste, `graphicsLayer`
  pentru focus, R8 full mode + resource shrinking + `localeFilters`, Baseline Profile (33
  de metode).

## Verificare
- `:app:testPlayDebugUnitTest` → **BUILD SUCCESSFUL**: **141 teste, 0 eșecuri, 0 erori,
  0 sărite**, inclusiv cele care validează direct comportamentul neschimbat:
  `TorrentResultFilterTest` (9 — ordine de sortare, lista de calități, starea
  „filtrele au ascuns tot"), `UnifiedTorrentTest` (4 — ordinea naturală),
  `PosterUrlPolicyTest` (3), `ScraperUtilsTest` (5), `TorrentMatcherTest` (11).
- `:app:compilePlayReleaseKotlin` → **BUILD SUCCESSFUL**.
- **Zero warning-uri de compilare** (import-ul `java.util.Locale` devenit nefolosit în
  `TorrentResultFilter` a fost eliminat).
- `scripts/verify-project.py`: toate gardurile de cod sursă trec (token-urile cerute din
  `MovieViewModel` și `HomeScreen` sunt intacte, fără URL-uri cleartext noi). Eșecurile
  raportate sunt exclusiv de mediu — scriptul verifică un arbore sursă **împachetat** și
  semnalează prezența `.gradle/`, `app/build/`, `.idea/` și `local.properties` în tree-ul
  de dezvoltare; aceleași eșecuri existau înainte de aceste modificări.
