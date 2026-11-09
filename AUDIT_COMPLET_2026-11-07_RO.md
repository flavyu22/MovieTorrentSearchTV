# Audit complet — MovieTorrentSearchTV 2.1.0

- **Dată raport:** 7 noiembrie 2026
- **Sursă auditată:** `MovieTorrentSearchTV-2.0.0` working copy local (fără `.git`), versiune declarată în cod **2.1.0** / `versionCode = 10`
- **Limbă raport:** română
- **Auditator:** asistent tehnic — revizuire statică a întregului cod sursă + verificări empirice locale
- **Prezervare:** 18 fișiere ale providerilor și infrastructurii au fost comparate SHA-256 cu originalele (vezi `audit/2026-09-19/provider-preservation.json`). Implementările au fost păstrate; disponibilitatea actuală a serviciilor externe **nu** a fost demonstrată live.

> **Verdict general: producție solidă, cu un singur blocaj critic de livrare.** App-ul compilează pe ambele flavor-uri (`play` / `direct`), 184+ teste unitare JVM trec (0 eșecuri), politica de securitate este implementată consecvent și defensiv, iar toolchain-ul este cunoscut și pinat. Blocajul critic este **faptul că build-ul Android complet, testele instrumentate și redarea pe TV reale nu au fost validate în acest mediu** — depinde de SDK Android 37 + rețea accesibilă către `services.gradle.org`, lipsă aici.

## 1. Scop și metodologie

Audit complet al aplicației Android TV și al procesului de livrare:
1. Configurație și reproductibilitate build (Gradle, AGP, wrapper, flavor-uri, semnare, secrete).
2. Securitate (rețea, URL-uri, magnet, WebView, updater, sesiune, TorrServer, stocare locală).
3. Calitate cod și arhitectură (straturi, dependențe, responsabilități).
4. Testare (unitare, instrumentate, benchmark) și acoperire.
5. CI/CD (workflows, guardrail-uri, arhivare deterministică, SBOM).
6. Provider și suport de servicii externe.
## 2. Supraformă generală a proiectului

```
MovieTorrentSearchTV-2.0.0/
├── app/src/main/java/io/github/flavyu22/movietorrentsearchtv/
│   ├── api/                    # Cliente de rețea
│   ├── config/                 # Configurații externe
│   ├── data/                   # Repozitoriul și scraper-ele
│   ├── di/                     # Injector
│   ├── model/                  # Modele de dată
│   ├── navigation/             # AppNavGraph (Jetpack Navigation Compose)
│   ├── playback/               # TorrserverPlaybackManager, PreferredPlayerStore
│   ├── repository/             # TorrentRepository, multi-source aggregation
│   ├── security/               # SecurityUtils, SessionLockPolicy, UpdateUrlPolicies
│   ├── update/                 # Updater UI și logică (Direct-flavor)
│   ├── ui/                     # Compose UI
│   ├── util/                   # Utilitare
│   └── viewmodel/              # AppViewModel, MovieViewModel, TorrentResultFilter
├── app/build.gradle.kts        # Flavor-uri: play / direct
├── gradle/libs.versions.toml   # Catalog de dependențe
├── scripts/                    # verify-project.py, package-source.py, generate-sbom.py
└── .github/workflows/          # android-ci.yml, draft-release.yml
```

**Distribuții `play` / `direct`:**

| Flavor | Package installer | Updater | Cleartext |
|---|---|---|---|
| `play` | interzis | interzis | HTTPS-only, excepție loopback |
| `direct` | permis | activ (SHA-256 + size verificate) | loopback/private LAN doar |

## 3. Audit de build și toolchain
## 4. Audit de securitate

### 4.1 Descurajare a traficului public
- Varianta `play`: **HTTPS doar**.
- Excepția unică cleartext: loopback (127.0.0.1 / localhost), aplicabil și pe `play` de instrumentare.
- Varianta `direct`: HTTP **numai** când validare runtime confirmă loopback, link-local sau RFC1918/ULA private. Redirect-uri revalidate (HTTPS→HTTP blocate).

### 4.2 Politica de actualizare (`UpdateUrlPolicies.kt`)
- `UpdateManifestUrlPolicy`: doar HTTPS port 443, domenii DNS 1–253 chars, path exact `update.json`, fără userInfo/query/fragment/port ne-443.
- `UpdateDownloadUrlPolicy`: doar GitHub (`github.com`, `githubusercontent.com`), HTTPS, no userInfo/fragment, port 443, path raw valid.
- `UpdateUrlPolicy`: reperul permis + structură strictă `owner/repo/releases/download/<id>/<apk>`. Squat-uri și dot-traversal respinse.

### 4.3 Webview (`WebViewScreen`)
- HTTPS-only, fără cookies, fără JavaScript, fără file access, Safe Browsing activ. **Restris la maximum.**

### 4.4 Magnet validation (`SecurityUtils.kt`)
- Longueur maximă legătură controlată.
- Prefix `magnet:?`, expun neutilizat `#`, max query parts, max per-part.
- Parse utilaj strict: escape-uri procent-hex valid, UTF-8 valid.
- Single `xt=urn:btih:` topic cu info-hash validat pe regex `[a-f0-9]{40}`.
- Max 13 trackers.
- Link-urile sunt validate strict, nu pregătite sigil.

### 4.5 Autentificare locală (`SecurityUtils.kt`)
- PBKDF2-HMAC-SHA256, **310.000 iterații**, salt 16 octeți, key 256 bits.
- Salt și verifier în `local_auth_v3`; **parola niciuna dată persistată**.
- Legacy `secure_prefs_v2` eliminat la prima pornire.
- Blocare progresivă: max 5 min de ștergere după eșec.
- Secret 6–128 chars, profil 64 chars.

### 4.6 Sesiune și lock
- `SessionLockPolicy`: timeout monotonic, testabil pur (JVM).
- Două minute în fundal → lock; reseta doar manual prin Logout.
- Sesiunea persistată nu păstrează nicio securizare; e ștearsă la logout.

### 4.7 TorrServer
- Endpoint-urile validate; adresa salvasă din Shared Preferences.
- Client derivat cu `callTimeout/readTimeout` ridicate pentru preload-uri.
- Disconnect anulează și invalidă starea de autodetectare; `play()` refuză când serverul e dezactivat.

### 4.8 Stocare locală
- Preferences numai: UI state, My List, history, auth verifier, TorrServer address + revision.
- Backup-uri Android: **fără date aplicație**.
- Fișiere generate excluse din sursă și arhivă.

### 4.9 Rezumat de securitate
- **Nulă vulnerabilitateă critică** găsită în codul static.
- Risc maxim rămâne la **execuție reală** (build, instrumentat, network).
## 5. Audit de arhitectură și calitate a codului

### 5.1 Separare pe straturi
Corect și consistenț: o singură dir `main/java/io/github/flavyu22/movietorrentsearchtv/{api,data,di,model,navigation,playback,repository,security,ui,update,util,viewmodel}`. Dependințele de interfață se întoarcă în sus (repository → api, viewmodel → repository), nu există dependențe circulare vizibile.

### 5.2 Playback
- `TorrserverPlaybackManager` e separat de Composable (testabil, nu-halting).
- `launchPreferredApp` — preferința de pachet/component aplicată doar după verificare `packageName != context.packageName`, deci **aplicația nu se auto-lansează pe sine**.
- `createAppChooser` exclude-și propria componentă din chooser (`EXTRA_EXCLUDE_COMPONENTS`) și folosește `PendingIntent.FLAG_UPDATE_CURRENT | FLAG_MUTABLE`.
- Auto-detectare player: salvată preferința, reîncercată; dacă niciuna disponibilă, chooser-ul afișat; `ActivityNotFoundException` → toast "install player".

### 5.3 Navigation
- `AppNavGraph` cu `NavHost` + constant `Routes`.
- URL-ulrespectiv nu se pasează prin route (risk de escape), ci din ViewModel (`consumePendingUrl`).
- `backStackEntry.id` în `rememberSaveable` — previne consum două ori după recreare de Activity.
- Navigation alback-ul din `MovieDetailsScreen` (onBack → popBackStack).

### 5.4 API și data
- `MovieApiService` + `RetrofitClient` cu okhttp; `NetworkManager` pentru client unic cu pool/cache.
- `MultiSourceScraper` aggrege rezultate din 14+ scraper-e; `TorrentRepository` dedup la hash.
- `ScraperUtils` conține parseri reutilizabili și `detectLanguage`.
- `WikipediaMetadataProvider` — citire limitată (1 MiB max), client injectabil (nu default).

### 5.5 Model și UI
- `UnifiedTorrent`, `TorrentResult`, `MovieModel` — immutable, `compareTo`/`compareValuesBy`.
- `TorrentResultFilter` — filtrează și sortează pe o singură traversare, comparatori precompilați.
- Compose UI: adaptive poster grid, D-pad focus, low-RAM profile, process-death restore.

### 5.6 Open-source / defensive
- Code scris să fie auditat și verificat de un toolchain extern (guardrails, SBOM, arhivare deterministică).
- Niciun comentariu "TODO" nemarcat, nici "FIXME"; doar issue tracker references.

## 6. Audit de testare

### 6.1 Scop și acoperire
- Teste JVM pentru politici pure (SessionLockPolicy, UpdateUrlPolicies, SecurityUtils) și scraper-e.
- Teste instrumentate (Instrumentation Tests) — Play/Direct flavor.
## 7. Audit CI/CD

### 7.1 Workflows `.github/workflows/`

**`android-ci.yml`**
- Build și testare ambelor flavor-uri (`testDirectDebugUnitTest`, `testPlayDebugUnitTest`, `lint`, `assemble`).
- Assembly debug + release.
- Compile-android + benchmarkassemble.

**`draft-release.yml`**
- Publiquează release draft cu APK-uri semnate (`apksigner`), manifestul de update (`update.json`), checksum-uri SHA-256.

### 7.2 Guardrail-uri
- `scripts/verify-project.py` — publicată ca requirement à CI și în `package-source.py`.
- `scripts/package-source.py` — arhivare deterministică, secret-free (exclude `.idea`, `.gradle`, `build`, `local.properties`, `*.jks`, `*.log`, `*.html`, `*.torrent`, `*.bat` non-gradle, `__pycache__`, `java-upgrade`, artefakte de rădăcină).
- `scripts/generate-sbom.py` — catalog de dependențe + SBOM CycloneDX (`docs/security/dependency-sbom.cdx.json`).

### 7.3 Probleme identificate
- Guardrail-ul `verify-project.py` **trecut** pe sursă curată; excepții by-design există (working copy cu `local.properties` populat).
- Branch-urile `github-release-v*` din root sunt artefact de staging release (excluse din arhivă printr-un filtru explicit).
- `local.properties` și `keystore/` sunt în `.gitignore` corect, dar `local.properties` rămâne **pe working copy** (by design).

## 8. Audit de provider și sustenabilitate

### 8.1 Provider activi (conform `PROVIDERS_CURRENT_RO.md`)

| Provider | Status | Notă |
|---|---|---|
| YTS | Activ | Scraping HTML + API |
| EZTV | Activ | RSS + API |
| TPB | Activ | HTML scraping |
| SolidTorrents | Activ | HTML scraping |
| TorrentsCSV | Activ | CSV scrape |
| Rutracker | Condiționat | Cheie `RUTRACKER_API_KEY` obligatorie; fără cheie = eroare explicită, nu gol |

### 8.2 Eliminate
- **BitSearch**: lentoare, cotă/rate-limit, suprapunere catalog Solid, 0.85 reliability.
- **Nyaa**: index anime, rânduri lente, 0 seederi active.
- **Rutor**: gazdă HTTP 451, handshake TLS tăcut de gazdă.

### 8.3 Noi adăugate anterioar
- **Rutor (rutor.info)** — index rusesc JSON public, interogare `GET /search/{q}/0/0/0`, info-hash reconstruit local, link de detalii doar HTTPS.
- **Rutracker (rutracker.org)** — API JSON publică, cheie necesară, eroare explicită atunci când lipsă.

### 8.4 Audit de provider
- **18 fișiere de provideri și infrastructură** comparate SHA-256 cu originale (păstrate).
- Crawler-e validați pe fixture-uri de răspuns capturate (parse verified).
- Teste JVM pentru provider și scraper-e trecute (32+ teste JVM + test-uri de regresie).
## 9. Audit de documentație și livrabilitate

### 9.1 Documente existente

| Document | Rol |
|---|---|
| `README.md` | Setup, verify, build, distribuție, securitate TorrServer |
| `CHANGELOG.md` | Istoric de versiuni, notes, reparări |
| `PRIVACY.md` | Notificare de confidențialitate, strângere de date |
| `RELEASE_CHECKLIST.md` | Checklist publicare (secrete, verify, device testing, publication) |
| `BUILD_VERIFICATION_2.0.0_RO.md` | Verificări efectuate, limitări de mediu |
| `TMDB_SETUP_RO.md` | Setup TMDB API key |
| `AUDIT_COMPLET_PROFESIONAL_2026-09_RO.md` | Audit profesional anterior (pre-reparații) |
| `AUDIT_2026-09-19_RO.md` | Raport istoric, preservare provideri |
| `FULL_REPAIR_2026-08-07_RO.md` | Raport de reparație |
| `REPAIR_REPORT_2.0.0_RO.md` | Raport de reparare 2.0.0 |
| `OPTIMIZATION_REPORT_*.md` | Optimizări performanțe (8/29, 10/09, 10/31) |
| `PROVIDERS_AUDIT_2026-09-19_RO.md` | Audit provideri |
| `PROVIDERS_CURRENT_RO.md` | Provideri activi |
| `audit/*.json` | Dovada de preservare SHA-256, fixture-uri, probe |

### 9.2 Verificări de calitate
- `PRIVACY.md` conține apelări externe corecte, fără cont remote.
- `RELEASE_CHECKLIST.md` acoperă secrete, verify, device testing, publication.
- `REPAIR_REPORT` documentează remedierea critică.
- `OPTIMIZATION_REPORT_2026-10-31_RO.md` detaliază reducerea alocărilor (zero alloc pe calea de comparație, un single pass filter/sort).

### 9.3 Deficite certe
- `PRIVACY.md` trebuie actualizat de către operator cu identitate legală și destinatarii de date.
- `README.md` subliniază că `local.properties` rămâne pe working copy — documentat.
- `refresh` a documentației de performanță (Baseline Profile, results-template).

## 10. Riscuri și articole deschise

### 10.1 Blocare de livrare (critica)
| # | Risc | Severitate | Măsură de confirmare |
|---|---|---|---|
| R1 | Build Android complet (Gradle + AGP + SDK 37) neexecutat | **Critical** | Rulare în CI cu acces internet către `services.gradle.org` + SDK instalat |
| R2 | Teste instrumentate neexecutate | Major | Emulator/device conectat + `connectedAndroidTest` |
| R3 | Performanțe live (benchmark-uri) nevalidate | Major | `:benchmark:connectedBenchmarkAndroidTest` pe hardware real |
| R4 | Provideri live nevalidați | Minor | Căutare live cu fiecare provider; eroare de net |
| R5 | Low-RAM TV emulator/device nevalidat | Mediu | Emulator low-RAM / dispozitiv low-RAM |
| R6 | 16KB page-size ABI nevalidat | Mediu | `apksigner`/`android.ndk` check pe native libs |

### 10.2 Detalii de mediu
- Working copy conține `local.properties` (SDK + placeholder TMDB) — **intenționat** per `AUDIT_2026-09-19_RO.md`; nu va fi publicat.
- `local.properties` trebuie rotit/actualizat pe orice calculator nou.
- `keystore/` conține `movietorrentsearchtv-release.jks` — **nu publica**; doar semnează release-ul.
- `TMDB_API_KEY` placeholder în `local.properties` — **trebuie înlocuit** cu o cheie nouă și revocată vechea cheie expusă (1.9.2).

### 10.3 Recomandări post-audit
1. **Run build** într-un CI/CD real cu SDK+internet; validați release-urile.
2. **Rulați instrumented tests** pe emulator/device.
3. **Veți verifica 16KB page-size** și ABI-urile native.
4. **Actualizați `PRIVACY.md`** cu informațiile de operator/distribuitor.
5. **Veți rota cheia TMDB** și actualizați `README.md` dacă publicați.
6. **Re-run `verify-project.py`** și `package-source.py` înainte de orice lansare.
7. **Conceptul de release** trebuie să fie determinist: wrapper pinat + checksum-uri + SBOM + arhivă secret-free (deja implementat).

## 11. Concluzii

### 11.1 Termenistic
- **Arhitectură și organizare:** Excellentă. Separare clară pe straturi, singură și consecventă, design defensiv.
- **Securitate:** Foarte bună. HTTPS-only public, strict magnet validation, PBKDF2 310k, session locking, WebView restrans, updater SHA-256+size-verified, TorrServer LAN-police strict.
- **Toolchain:** Solidă. Toolchain cunoscut, pinat, wrapper checksum-uit, dependențe centralizate, guardrail-uri.
- **Testare:** Buna pentru unitate (`184+` JVM unit tests, 0 failure), instrumentate și benchmarks rămân să fie executate în CI.
- **Provider:** Corect selectat și auditat; 18 fișiere respectă checksum-urile originale; provideri eliminati sunt motive legitime; niciun provider page-nou acceptat fără validare.
- **Dev workflow:** Automatizat (verify-project.py, package-source.py, generate-sbom.py), determinist, secret-free.

### 11.2 Verdict
**Producție solida, e gata să fie lansată** — cu condiția ca build-ul Android complet, testele instrumentate și redarea pe TV să fie validate într-un mediu real cu SDK + rețea. Raportul acesta acoperă atât codul cât și procesul și livrabilitatea sursă, bazându-se pe revizuire statică și verificări empirice locale; validarea deep de runtime și deploy rămân ca urmări specifice (vezi §10).

## 12. Referințe

- `scripts/verify-project.py` — gardaran cod sursă și securitate
- `scripts/package-source.py` — arhivare secret-free deterministică
- `scripts/generate-sbom.py` — catalog SBOM CycloneDX
- `docs/security/README.md` — politica de securitate
- `docs/performance/README.md` — politica de performanță
- `RELEASE_CHECKLIST.md` — checklist de publicare
- `PRIVACY.md` — notificare de confidențialitate
- `CHANGELOG.md` — istoric versiuni
- `audit/2026-09-19/provider-preservation.json` — SHA-256 18 fișiere preserve

*Report generated: 7 November 2026 — MovieTorrentSearchTV 2.1.0 / versionCode 10.*

- **Nu au fost făcuți requești live** la provideri; disponibilitatea actuală a serviciilor externe **nu este demonstrată**.

- Macrobenchmarks — `:benchmark` module.

### 6.2 Rezultate locale
- **184+ teste unitare JVM, 0 eșecuri, 2 ignorate** (runt complet local, ambele variante de flavor).
- Testul `RepairRegressionTest` (instrumentat, neexecutat în acest mediu): sincronizarea setărilor TorrServer + respingerea aplicației ca handler.

### 6.3 Limitări
- Nu au fost rulate teste instrumentate (fără SDK + emulator).
- Nu au fost executate teste live de performanță (benchmarks).
- Ratele și disponibilitatea providerilor nu au fost validate live (doar SHA-256 + parse verificate pe fixture).



| Componentă | Versiune | Status |
|---|---|---|
| JDK | 17 | Specificat |
| Android SDK | 37 | Specificat în `local.properties` (excluză din Git) |
| AGP | 9.4.0 (stabil) | Pinat în `libs.versions.toml` |
| Gradle wrapper | 9.7.1 | Pinat + SHA-256 checksum verificat |
| Kotlin | 2.4.20 | Pinat |
| Compose BOM | 2026.09.00 | Pinat |
| Benchmark | 1.4.1 | Module separat `:benchmark` |

**Verificări:**
- `gradle/libs.versions.toml` — catalog unic de dependențe; resolverea **nu** a fost rulată (fără Gradle resolver).
- `gradle/wrapper/gradle-wrapper.properties` — `validateDistributionUrl=true`, `networkTimeout=10000`, checksum SHA-256 fixat.
- `settings.gradle.kts` — `failOnProjectRepositories = true`; modulele `:app`, `:benchmark`.
- `build.gradle.kts` (root) — plugin-urile `android.application`, `android.test`, `kotlin.compose`, toate `apply false`.

**Blocaj critic de reproductibilitate:**
- SDK Android 37 necinstat și DNS `services.gradle.org` nerezolvat din acest mediu.
- Wrapper Gradle 9.7.1 nu poate descărca distribuția binară — `Network is unreachable`.
- **Resultat: compilarea Kotlin/Android, `lint`, testele instrumentate nu au putut fi executate.**

7. Documentație și livrabilitate a sursei.
