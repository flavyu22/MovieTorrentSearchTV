# Raport de Optimizare — 2026-11-26

## Context
Cerere: „Optimizează aplicația". Rundele anterioare (08-29, 10-09, 10-31) au acoperit deja
sortările, regex-urile din parsare, tierurile de postere, Coil și Baseline Profile. Acest pas
ține de costurile care rămăseseră: **scrieri duble pe disc**, **muncă în recompoziția pe focus**
și **serializări JSON aruncate**. Nicio modificare nu schimbă comportamentul.

## Modificări aplicate

### 1. SharedPreferences — `edit { …; commit() }` → `edit(commit = true) { … }` (10 locuri)
- **Problemă:** extensia KTX `edit { }` apelează **`apply()` după bloc**. Codul apela `commit()`
  în interiorul blocului, deci fiecare scriere făcea `commit()` **și apoi** încă un `apply()`:
  încă un commit în memorie, încă un task pe firul de scriere și încă o intrare în
  `QueuedWork`, pe care Android o așteaptă sincron în `onPause`/`onStop`/`onReceive`.
- **Fișiere:** `MovieViewModel` (istoric, favorite, căutări, film selectat — 7),
  `PreferredPlayerStore.save`, `SecurityUtils` (resetarea și incrementarea lockout-ului — 2).
- **Garanția de durabilitate rămâne aceeași:** scrierea este în continuare un `commit()`
  sincron, exact ce cer comentariile de securitate (lockout PIN, BroadcastReceiver).

### 2. `MovieViewModel` — fără serializare JSON pentru scrierile deja înlocuite
- `persistHistory`, `persistFavorites`, `persistSelectedMovie`, `persistSearchHistory`
  serializau toată lista cu Gson **înainte** să verifice generația. La deschideri rapide de
  filme, scrierile intermediare construiau un JSON de până la sute de KB, apoi îl aruncau.
- Acum generația este verificată **înainte** de `toJson`; verificarea de sub mutex rămâne,
  deci ordinea și rezultatul final sunt identice.

### 3. `QualityBadge` — fără `Regex` compilat la fiecare compoziție
- Badge-ul apare în fiecare rând de torrent, iar rândul se recompune la **fiecare mișcare de
  focus D-pad**. La fiecare trecere se compila un `Regex` nou și se rula `lowercase()`.
- Regex-ul este acum un `private val` la nivel de fișier, iar culoarea și eticheta sunt
  `remember(quality)`.
- Parametrul `isFocused` (nefolosit, marcat `@Suppress`) a fost eliminat: fiind parametru,
  forța recompunerea badge-ului la fiecare schimbare de focus. Acum Compose îl poate sări.

### 4. O singură instanță `Gson` (`api/AppGson.kt`)
- Retrofit și `MovieViewModel` aveau fiecare propriul `Gson()`. Gson construiește adaptorii
  reflectivi **per instanță**, deci pentru `Movie` warm-up-ul de reflecție se plătea de două ori
  la pornire. Un `Gson` implicit este imutabil și thread-safe, așa că o singură instanță
  produce exact același rezultat.

### 5. `SecurityUtils.hexToBytes` — verificare hex fără `Regex`
- Folosea `matches(Regex("[0-9a-fA-F]+"))`, compilat la fiecare apel. Acum este o verificare pe
  caractere ASCII, cu exact aceleași caractere acceptate (șirul gol era deja respins).

## Verificare
- `:app:testPlayDebugUnitTest` → **BUILD SUCCESSFUL**: **152 de teste, 0 eșecuri, 0 erori,
  0 sărite**.
- `:app:compilePlayReleaseKotlin`, `:app:compileDirectReleaseKotlin` → **BUILD SUCCESSFUL**.
- Neverificat pe dispozitiv: nu s-a rulat aplicația pe TV/emulator în acest pas.
