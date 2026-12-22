# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Hard rules

- Skills operating under the 10xDevs chain must never write to `context/archive/`. Archived changes are immutable; if a resolved target path starts with `context/archive/`, stop with: "This change is archived. Open a new change with `/10x-new` instead."
- When the bootstrapper merges scaffold output into the working tree, the existing file always wins for `package.json`, `README.md`, `CLAUDE.md`, `AGENTS.md`, and root-level `*.md` — the scaffold's copy is set aside as a `<filename>.scaffold` sibling instead of overwriting.

## Project overview

GymTrack: a workout-tracking MVP. Spring Boot (Java) REST API backend at the
repo root, paired with a React + TypeScript SPA frontend in `frontend/`. Product
background (Polish) is in `idea-notes.md`; the derived PRD/shaping docs live in
`context/foundation/` (see the 10xDevs skill-chain section below).

## Commands

### Backend (repo root, Maven wrapper)
- Run the API: `./mvnw spring-boot:run -Dspring-boot.run.profiles=local` (listens on port 8080;
  the `local` profile supplies a dev-only `JWT_SECRET`, without which startup fails)
- Run all tests: `./mvnw test`
- Run a single test class: `./mvnw test -Dtest=ApplicationTests`
- Build the jar: `./mvnw package`
- Dependency vulnerability scan (on-demand; see the `org.owasp:dependency-check-maven` plugin comment in `pom.xml` for the exact Maven goal)

### Frontend (run from `frontend/`)
- Dev server: `npm run dev` (Vite, port 5173 — must match the CORS origin in `WebConfig.java`)
- Build: `npm run build` (`tsc -b && vite build`)
- Lint: `npm run lint` (oxlint)
- Preview built output: `npm run preview`
- Hard-coded value guard: `npm run check:tokens` (fails on literal colours / arbitrary values in the dashboard and workout files)
- End-to-end tests (Playwright, Chromium): `npm run test:e2e`. Needs Postgres running (`podman-compose up -d` or `docker-compose up -d`); the config starts the backend (`local` profile) and Vite itself, or reuses them if already running. Unset `CI` locally, otherwise server reuse is disabled. Specs live in `frontend/e2e/`.

### Local database
`podman-compose up -d` starts a local Postgres container with connection
settings matching the backend's defaults — see `podman-compose.yml` for the
exact db name/user/password/port. `docker-compose` works identically if
preferred.

## Architecture

- Backend package root is `com.example.gymtrack`. Currently minimal:
  `Application.java` (entrypoint), `HealthController.java` (`GET /api/health`),
  and `config/WebConfig.java` (CORS, scoped to `/api/**`, allowing only the Vite
  dev origin `http://localhost:5173`).
- Persistence: Spring Data JPA + PostgreSQL. Flyway migrations
  (`src/main/resources/db/migration`) own the schema everywhere (local, tests, production)
  and Hibernate only validates it (`spring.jpa.hibernate.ddl-auto=validate` in
  `application.properties`).
  DB connection is overridable via `DB_HOST`/`DB_PORT`/`DB_NAME`/`DB_USER`/`DB_PASSWORD`
  env vars, defaulting to the `podman-compose.yml` values above.
- Flyway also runs in production (`fly.toml` has no Flyway/ddl-auto overrides): every
  deploy applies pending migrations to the Supabase DB on startup. The production schema was
  first created by Hibernate `ddl-auto=update` and was then reset, so Flyway owns it from V1.
  If the Supabase DB ever holds app tables without a `flyway_schema_history` table, drop those
  tables first: `baseline-on-migrate` would otherwise baseline at V1 and skip migrations.
  Never edit applied migrations; add a new `V<n>` (next is V23) instead.
  Never point a local run at the Supabase DB (a local run would execute migrations there).
- Auth and mail:
  - `APP_MAIL_MODE`: `disabled` (default, sends nothing) | `outbox` (kept in memory and printed to the log, links
    included; the `local` profile and tests) | `smtp` (needs `MAIL_USERNAME`, `MAIL_PASSWORD`, `APP_FRONTEND_URL`,
    otherwise startup fails). Production must never use `outbox`: it logs live links.
  - `APP_AUTH_REQUIRE_EMAIL_VERIFICATION`: `false` by default, `true` in the `local` profile. When off, new accounts
    are created already verified.
  - The dev outbox `GET /api/dev/outbox?email=` exists only with the `local` profile and `outbox` mode; e2e helpers
    read the mailed links from it. It is unauthenticated, so never widen that condition.
  - A password reset bumps `users.token_version`, which invalidates earlier JWTs. Change single `users` columns with
    targeted updates; saving the whole `User` entity can revert a concurrent reset.
  - CORS comes from `WebConfig.java` and is applied in the security filter chain too (`SecurityConfig`); without that
    the SPA cannot read a 401.
- Exercise catalog: 460 seeded exercises (`owner_id` null) — the original 50 plus 410 added by `V20__seed_atlas_exercises.sql`
  from the muscle-group categories (first 9 tiles) of the public Polish exercise atlas at fabrykasily.pl/atlas-cwiczen.
  Only the exercise *names* come from that site; slugs (English kebab-case), primary/secondary muscle groups,
  `weight_mode` and `measure` are our own rule-based mapping, so some are best guesses (e.g. `hip-drop`).
  The site's descriptions, images and videos are deliberately not copied. Not imported: the atlas's non-muscle
  categories (Street Workout, home, Crossfit, Kettlebell, stretching, mobilisation, foam rolling).
  - Display names are translated in the frontend by slug (`exercises.<slug>` in `frontend/src/i18n/locales/{en,pl}.json`,
    see `exerciseName()` in `utils/exercises.ts`); the DB `name` is the English fallback. Every new seeded slug needs
    an entry in both files (`locales.test.ts` enforces it).
  - Every seeded slug needs 3-4 `exerciseTechnique` cues in both locale files (`locales.test.ts` enforces it). The V20
    exercises' cues are movement-pattern templates plus one equipment cue, not hand-tailored per exercise, so refine
    individual ones when you notice a poor fit. V21 corrected six front raises that V20 had filed under rear delts.
  - With ~460 exercises, e2e specs must not assume a built-in exercise is on page 1 of the Exercises list: reach it
    through the search box, and match row/option names anchored at the start (`^Barbell Row`), because a bare
    `hasText: 'Barbell Row'` also matches "Bent over barbell row". `Exercise.secondaryMuscleGroups` is `@BatchSize`d
    to avoid an N+1 on `/api/exercises`; keep that when touching the mapping.
  - Several backend tests hard-code the catalog size (`ExerciseSeedTest`, `ExerciseControllerTest`,
    `CustomExerciseControllerTest`: 460, or 461 with one custom exercise). Update them when seeding more exercises.
  - Browsing the catalog: the Exercises page lists 25 per page (`PAGE_SIZE` in `ExercisesPage.tsx`; 460 built-ins = 19 pages)
    and filters by muscle through the same `MuscleFilter` dropdown as the picker (areas plus specific muscles, primary muscle
    only; secondary muscles do not match). `ExercisePicker` (used by `WorkoutPage` and `PlanEditorPage`) groups its list as
    Favourites, then Recent (up to 5, from `lastLoggedAt`), then Other; each exercise appears once and the selected exercise
    is always kept in the list.
  - `ExerciseResponse.lastLoggedAt` is derived per user at read time from logged sets (no migration, no stored column).
  - `getExercises()` in `frontend/src/api/client.ts` is a shared client cache: 5-minute TTL, each caller gets a copy, a failed
    fetch is not cached. `invalidateExercises()` runs after `createExercise`, `updateExercise`, `deleteExercise`,
    `setExerciseFavorite`, `logSet`, `deleteSet`, `deleteWorkout`, and on login/register/logout in `AuthContext`. Any new
    call that changes exercises or logged sets must invalidate too; callers must treat the returned list as read-only.
  - Custom exercises are capped at 100 per user (`ExerciseService.MAX_CUSTOM_EXERCISES`; create returns 409
    `EXERCISE_LIMIT_REACHED`; a soft cap, not enforced against concurrent creates). Payload re-measured with `lastLoggedAt`
    in the response: `/api/exercises` is ~122.7 KB raw and ~19.2 KB gzipped (`server.compression.enabled=true`), ~30 ms warm locally.
- Previous-workout hint (`PreviousWorkoutHint` on `WorkoutPage`): `/api/exercises/{id}/previous-workout?planId=` returns the
  latest ended session of that plan containing the exercise, plus `earlier` (up to 2 before it). The UI shows one at a time
  with its date; arrows or a swipe page between them. See `context/changes/previous-workouts-history/change.md`.
- Frontend and backend are decoupled: the SPA under `frontend/` talks to the
  backend only via `/api/**` REST calls. There is no server-side templating.
- Deployment: multi-stage `Dockerfile` (builds with `eclipse-temurin:21-jdk`,
  runs on `eclipse-temurin:21-jre`, exposes 8080) deployed to Fly.io per
  `fly.toml` (app `gym-track`); secrets are set with `fly secrets set KEY=value`,
  not committed.
- `context/foundation/` holds the course-generated planning chain for this
  project — `shape-notes.md`, `prd.md`, `tech-stack.md` — produced by the
  10xDevs skills referenced below; treat these as the source of truth for
  product scope and architecture decisions over `idea-notes.md`, which is the
  original raw idea draft they were derived from.

## UI conventions

- Design tokens (colours, radii, chart colours, shadow) live in `frontend/src/index.css`; the value record is
  `context/changes/dashboard-ui-contract/tokens.md`.
- Shared classes (buttons, `.card`, `.stat-*`, `.skeleton`, fields) live in `frontend/src/styles/page.css`.
  Shared primitives such as `.btn-danger` and `.workout-select` also live in `page.css`.
  Check there before adding a new button, card or field style.
- No literal colours, radii or arbitrary values (`[12px]`, hex, `rgb()`, Tailwind palette classes) in views or
  component CSS; use tokens. `npm run check:tokens` (from `frontend/`) scans the dashboard and workout files and fails on hits.
- Any new interactive control needs hover, focus-visible and disabled states.
- Visual and state specs: `frontend/e2e/dashboard-ui.spec.ts` and `frontend/e2e/workout-ui.spec.ts` (baselines are platform-specific; never refresh
  them without an explained visual delta).

<!-- BEGIN @przeprogramowani/10x-cli -->

## Zestaw narzędzi AI 10xDevs — Moduł 1, Lekcja 3

Przygotuj szkielet projektu dla stosu wybranego w Lekcji 2, używając **łańcucha bootstrap**:

```
(/10x-init  →  /10x-shape  →  /10x-prd)  →  /10x-tech-stack-selector  →  /10x-bootstrapper
```

Łańcuch PRD pochodzi z Lekcji 1, a selektor stosu technologicznego z Lekcji 2 — oba zostały ponownie uwzględnione w tej lekcji, aby można było poprawić PRD lub zmienić stos w trakcie pracy. `/10x-bootstrapper` jest głównym tematem lekcji. Łańcuch kończy się tutaj w v1; przyszła Lekcja 4 skonfiguruje kontekst agenta (`CLAUDE.md`, `AGENTS.md`).

### Router zadań — od czego zacząć

| Skill | Użyj go, gdy |
| --- | --- |
| **Bootstrap (główny temat lekcji)** | |
| `/10x-bootstrapper` | Masz przekazanie w `context/foundation/tech-stack.md` (utworzone przez `/10x-tech-stack-selector`) i jesteś gotowy przygotować szkielet projektu w bieżącym katalogu. Skill odczytuje przekazanie, wyszukuje wybraną kartę w rejestrze starterów, uruchamia jej CLI za pomocą jednej z trzech strategii cwd (utworzenie szkieletu w katalogu tymczasowym, a następnie przeniesienie plików wyżej; utworzenie szkieletu bezpośrednio w bieżącym katalogu; klonowanie repozytorium startera bez zachowywania jego historii git), zawsze zachowuje `context/`, odkłada inne kolizje jako rodzeństwo `.scaffold`, wykonuje lekką kontrolę aktualności przed utworzeniem szkieletu i pogłębiony audyt po jego utworzeniu oraz zapisuje dziennik weryfikacji w `context/changes/bootstrap-verification/verification.md`. Użyj PO `/10x-tech-stack-selector`. |
| **W razie potrzeby uruchom ponownie wcześniejszy etap** | |
| `/10x-init` / `/10x-shape` / `/10x-prd` / `/10x-tech-stack-selector` | Dołączone, aby można było poprawić PRD lub zmienić stos w trakcie pracy. Jeśli `/10x-bootstrapper` zgłosi odmowę z powodu rozbieżności rejestru albo zmienisz zdanie co do startera, uruchom ponownie `/10x-tech-stack-selector`, aby ponownie wygenerować `tech-stack.md`, a następnie wywołaj ponownie. |

### Jak łańcuch przekazuje pracę

- `/10x-tech-stack-selector` (Lekcja 2) zapisuje `context/foundation/tech-stack.md` z frontmatterem zawierającym 4 klucze (`starter_id`, `package_manager`, `project_name`, `hints`) oraz jedn akapit treści `## Why this stack`.
- `/10x-bootstrapper` odczytuje ten plik W CAŁOŚCI (bez fallbacku do historii rozmowy). Jeśli go nie ma, skill odmawia, podając jednolinijkowe przekierowanie do `/10x-tech-stack-selector`, i zatrzymuje się — bez wbudowanego mini-przekazania, bez trybu samodzielnego w v1.
- Wybrane `starter_id` jest wyszukiwane w `/skills/10x-tech-stack-selector/references/starter-registry.yaml`. Skill korzysta z tego rejestru; nie jest jego właścicielem. Walidator CI (`scripts/validate-starter-registry-sync.mjs`) zapobiega odwoływaniu się przez bootstrapper do `starter_id`, którego nie ma w rejestrze.
- Skill zapisuje `context/changes/bootstrap-verification/verification.md` jako dziennik ścieżki audytowej uruchomienia. Schemat znajduje się w `/skills/10x-bootstrapper/references/verification-log-schema.md`.

### Co bootstrapper obejmuje (a czego NIE obejmuje)

- **Obejmuje (v1)**: tworzenie szkieletu przez `cmd_template` wybranej karty (delegowanie do CLI, nie generowanie plików inline), trzy strategie cwd wybierane z `bootstrapper-config.yaml` (`subdir-then-move`, `native-cwd`, `git-clone`), rygorystyczną politykę konfliktów tworzącą rodzeństwo `.scaffold` + zawsze zachowującą `context/`, dwa etapy weryfikacji (lekka kontrola aktualności przed utworzeniem szkieletu + pogłębiony audyt zależny od języka po jego utworzeniu), podsumowanie audytu według poziomów istotności, pełny dziennik weryfikacji na dysku.
- **NIE obejmuje w v1 (celowo)**: generowania `AGENTS.md` / `CLAUDE.md` (odroczone do przyszłej Lekcji 4 — „Architektura pamięci”); nakładek rozmieszczenia elementów certyfikacyjnych dla poszczególnych starterów (należą do przyszłego skilla kontekstu agenta, nie tutaj); plików workflow CI; fallbacku AI-as-bridge dla stosów spoza rejestru (odroczone do v2 — w v1 tech-stack-selector w trybie łańcuchowym już ogranicza wybór do rejestru, więc taki przypadek nie może wystąpić); trybu samodzielnego, w którym użytkownik podaje stos inline bez przekazania (odroczone do v2); działań kompensacyjnych dla `bootstrapper_confidence: best-effort` lub `quality_override: true` (widoczne w rozmowie, ale bez automatycznego działania następczego — to również zadanie przyszłego skilla architektury pamięci).

### Polityka konfliktów

Gdy skill przenosi pliki z tymczasowego katalogu szkieletu do bieżącego katalogu roboczego, stosuje rygorystyczną macierz:

- **`context/**`** — wszystko, co szkielet próbował zapisać w `context/`, jest **odrzucane**. Twoje `context/` jest źródłem prawdy dla łańcucha bootstrap (PRD, przekazanie tech-stack, plany, ramy) i nigdy nie jest nadpisywane.
- **`.gitignore`** — scalanie przez dopisanie: istniejące linie pozostają w kolejności, a następnie linie ze szkieletu są odduplikowywane względem Twojego zestawu i dopisywane z komentarzem-separatorem. Semantyka ignorowania Git jest addytywna, więc łączenie jest bezpieczne.
- **`package.json`, `README.md`, `CLAUDE.md`, `AGENTS.md`, root-level `*.md`** — zobacz „Hard rules" na początku tego pliku. Możesz użyć `diff README.md README.md.scaffold`, aby zobaczyć, co dostarczył starter, a co już było.
- **Wszystko inne** — jest przenoszone bez komunikatu, jeśli nie ma konfliktu, albo odkładane jako `<filename>.scaffold`, jeśli konflikt występuje. Macierz nigdy nie usuwa plików użytkownika.

Dla strategii `git-clone` (10x-astro-starter i podobne): sklonowane `.git/` jest usuwane przed przeniesieniem wyżej, dzięki czemu historia upstreamowego startera nie przedostaje się do Twojego repozytorium. Następnie inicjalizujesz własną historię (`git init`).

### Dziennik weryfikacji

Każde uruchomienie zapisuje `context/changes/bootstrap-verification/verification.md`. Sekcje:

- **`## Hand-off`** — dosłowna kopia frontmatteru tech-stack.md oraz treści `## Why this stack`.
- **`## Pre-scaffold verification`** — tabela ustaleń dotyczących aktualności (wersja pakietu npm + `time.modified` dla starterów JS; GitHub `pushed_at` dla każdego startera z GitHub `docs_url`).
- **`## Scaffold log`** — rozstrzygnięte wywołanie CLI, kod wyjścia, przeniesione pliki, konflikty przedstawione jako rodzeństwo `.scaffold`, obsługa `.gitignore`.
- **`## Post-scaffold audit`** — pełne dane wyjściowe audytu dla każdego języka (`npm audit --json` dla JS, `pip-audit` dla Python, `cargo audit` dla Rust itd.). Podział według poziomów istotności: CRITICAL i HIGH są prezentowane inline na czacie, MODERATE i LOW tylko w dzienniku. Podział na bezpośrednie i przechodnie zależności, jeśli narzędzie go obsługuje.
- **`## Hints recorded but not acted on`** — każda wskazówka z przekazania, którą bootstrapper odczytał, ale na której nie działał w v1. Kompletność ścieżki audytowej dla przyszłego skilla architektury pamięci.
- **`## Next steps`** — tekst wskazujący dalsze kroki. v1 podaje „your project is scaffolded and verified — happy hacking” i oznacza przyszły skill z Lekcji 4 jako następne ogniwo łańcucha.

Folder (`context/changes/bootstrap-verification/`) celowo nie zawiera `change.md`. Uruchomienia bootstrap są jednorazowymi artefaktami, a nie śledzonymi zmianami workflow — folder zawiera dziennik i nic więcej. Ponowne uruchomienia stosują zabezpieczenie ostrzegające i wymagające potwierdzenia przed nadpisaniem; furtką awaryjną jest `verification-v2.md` (i tak dalej).

### Ścieżki foundation używane przez tę lekcję

- `context/foundation/tech-stack.md` — wejście (z Lekcji 2)
- `context/changes/bootstrap-verification/verification.md` — wyjście (dziennik ścieżki audytowej)
- `context/foundation/lessons.md` — powtarzające się reguły i pułapki
- `docs/reference/contract-surfaces.md` — rejestr kluczowych nazw

### Uniwersalny język

Dostarczony skill nie zawiera odniesień do 10xDevs / kohort / certyfikacji. Audyt po utworzeniu szkieletu jest wybierany według `language_family` na podstawie niewielkiej tabeli wyszukiwania; kohorty, których stos trafia do `java`, `php`, `dart` lub kombinacji wielu języków, zobaczą w dzienniku linię „no built-in audit tool for this ecosystem” oraz rekomendowane narzędzie zewnętrzne, a nie fałszywy wpis „0 findings”.

Zobacz „Hard rules” na początku tego pliku: skille nie mogą zapisywać do `context/archive/`.

<!-- END @przeprogramowani/10x-cli -->
