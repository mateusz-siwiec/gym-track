---
date: 2026-12-16T11:38:02+01:00
researcher: Claude Sonnet 5.5
git_commit: a9fcbda976a522c813e5b7d081fe2cdf789512b7
branch: main
repository: gym-track
topic: "Weryfikacja e-maila przy rejestracji i reset hasła mailem"
tags: [research, codebase, auth, jwt, email, flyway, e2e]
status: complete
last_updated: 2026-12-16
last_updated_by: Claude Sonnet 5.5
last_updated_note: "Dodano wybór dostawcy: Gmail SMTP"
---

# Research: weryfikacja e-maila przy rejestracji i reset hasła mailem

**Date**: 2026-12-16T11:38:02+01:00
**Researcher**: Claude Sonnet 5.5
**Git Commit**: a9fcbda976a522c813e5b7d081fe2cdf789512b7 (nie znaleziono na żadnej gałęzi zdalnej, stąd lokalne referencje zamiast permalinków)
**Branch**: main
**Repository**: gym-track

## Research Question

Z `change.md`: potwierdzenie rejestracji linkiem z maila (verify-email, resend-verification, logowanie zablokowane do weryfikacji, istniejący użytkownicy oznaczeni jako zweryfikowani) oraz reset hasła mailem (forgot-password, reset-password). Co istnieje, czego brakuje, co się zepsuje, jaki dostawca maili.

## Summary

Funkcja jest wykonalna, ale w sprawdzonym kodzie nie ma żadnej infrastruktury mailowej (`pom.xml:32-112`), a pięć rzeczy wpływa na kształt planu:

1. **Sam reset hasła nie wylogowałby napastnika.** JWT żyje domyślnie 30 dni (`src/main/java/com/example/gymtrack/auth/JwtService.java:32`), a filtr buduje użytkownika z samych claimów, bez zapytania do bazy (`src/main/java/com/example/gymtrack/auth/JwtAuthenticationFilter.java:43-47`). Potrzebny mechanizm unieważniania, np. `token_version` w `users` i w JWT.
2. **Rejestracja dziś wydaje token** (`src/main/java/com/example/gymtrack/user/AuthController.java:35`). Zablokowanie samego `login` nie wystarczy: `register` musi przestać zwracać token, co zmienia kontrakt API i frontend.
3. **E2E się wysypią.** 21 plików spec zależy od rejestracji z natychmiastowym dostępem (`frontend/e2e/helpers.ts:15-23`, `frontend/e2e/log-set.spec.ts:9-13`). Potrzebny testowy sposób weryfikacji konta w profilu używanym przez Playwright (`frontend/playwright.config.ts:22-23`).
4. **Frontend i backend są na różnych hostach** (Netlify i Fly). Linki w mailach muszą wskazywać na origin SPA, a właściwości z tym adresem dziś nie ma (origin jest wpisany w `src/main/java/com/example/gymtrack/config/WebConfig.java:13`).
5. **Dostawca zależy od tego, czy jest własna domena.** W repo żadnej nie znaleziono; hosty to `gym-track-dev.netlify.app` i `gym-track-mateusz.fly.dev` (`README.md:6-7`).

## Detailed Findings

### Model użytkownika i endpointy

- `users`: `id`, `email unique`, `password_hash`, `created_at` nullable (`src/main/resources/db/migration/V1__create_users.sql:1-6`), później `weekly_goal` (V9) i `target_weight_kg` (V19). Brak kolumny weryfikacji.
- E-mail jest normalizowany przez `toLowerCase()` bez `trim` i bez `Locale.ROOT` w register i login (`AuthController.java:27,43`). Nowe endpointy przyjmujące e-mail muszą normalizować tak samo.
- Publiczne są preflight, `GET /api/health`, `POST /api/auth/register`, `POST /api/auth/login` (`src/main/java/com/example/gymtrack/config/SecurityConfig.java:45-47`). Nowe publiczne endpointy trzeba tam dopisać.
- W przejrzanych mappingach `src/main` nie ma zmiany hasła, zmiany e-maila ani usuwania konta.
- Format błędu: `{error, code, field?, rule?, min?, max?}` (`src/main/java/com/example/gymtrack/common/ErrorBody.java:12-41`). Każdy nowy `ErrorCode` wymaga klucza `errors.<CODE>` w en i pl (`frontend/src/i18n/locales.test.ts:109-127`).

### Sesje i JWT

- Claimy: `sub`, `email`, `iat`, `exp`, bez `jti` i bez wersji (`JwtService.java:52-61`). Parsowanie sprawdza podpis i ważność (`JwtService.java:64-78`).
- `token_version` sprawdzany w filtrze dodaje jeden odczyt z bazy na uwierzytelnione żądanie, wbrew obecnemu założeniu "no database round-trip" (`JwtAuthenticationFilter.java:17-18`). Alternatywa: krótki TTL + refresh tokeny, znacznie większy zakres. (Wniosek, nie zmierzono.)

### Enumeracja kont

- Register zwraca 409 `EMAIL_ALREADY_EXISTS` dla zajętego adresu (`AuthController.java:29-31`, `AuthExceptionHandler.java:48-50`).
- Login zwraca ten sam błąd dla obu przypadków, ale dla nieznanego e-maila nie liczy BCrypt (`AuthController.java:45-48`), co daje różnicę czasową.
- `forgot-password` i `resend-verification` powinny odpowiadać jednakowo niezależnie od istnienia konta, z wysyłką asynchroniczną.
- Komunikat "konto niezweryfikowane" powinien pojawiać się dopiero po poprawnym haśle, inaczej login staje się nową wyrocznią. (Wniosek.)

### Pułapki w zapisie i migracji

- `DashboardService.updateWeeklyGoal` zapisuje całą encję po `findById` (`src/main/java/com/example/gymtrack/workout/DashboardService.java:83-86`), a encja nie ma `@Version` ani `@DynamicUpdate` (`User.java:14-42`). Równoległy zapis celu może cofnąć nowe `password_hash`, flagę weryfikacji lub `token_version`. Wzorzec jednokolumnowego update już istnieje (`UserRepository.java:16-18`).
- Następna migracja to V22 i wykona się na produkcji przy starcie. Backfill powinien objąć wszystkie istniejące wiersze; predykat po `created_at` mógłby pominąć NULL-e.
- 6 klas testów wstawia do `users` tylko `(id, email, password_hash)` (BodyMeasurementSchemaTest:41, SplitChestMigrationTest:34, SplitShouldersMigrationTest:34, LegacyTimedPlanEntriesMigrationTest:35, TrainingPlanSchemaTest:39, WorkoutSchemaTest:39). Nowa kolumna NOT NULL bez DEFAULT je zepsuje.

### Brakująca infrastruktura

- W przeszukanym `src/main` i `pom.xml` brak: klienta poczty, rate limitingu, obsługi IP klienta za proxy, `@Async`, `@Scheduled`, beana `Clock`.
- `min_machines_running = 1` to minimum, maszyny są auto start/stop (`fly.toml:20-25`). Limiter w pamięci byłby per maszyna i ginąłby przy restarcie; limity per konto da się oprzeć na tabeli tokenów w Postgresie. Niedokończona wysyłka async może zginąć przy zatrzymaniu maszyny.
- Wzorzec wymaganego sekretu: sentinel + wyjątek na starcie (`JwtService.java:25,31-39`). Nowa wymagana zmienna musi mieć wartość dla profilu `local` i dla testów.
- Podejrzenie, niesprawdzone w runtime: nieobsłużony wyjątek na publicznym endpoincie (np. błąd wysyłki) może wyjść jako pusty 401, bo `/error` nie jest w permitAll (`SecurityConfig.java:45-49`).

### Frontend

- Publiczne trasy to `/login` i `/register` (`frontend/src/App.tsx:22-23`). Fallback SPA na Netlify istnieje (`netlify.toml:14-17`), więc deep linki zadziałają.
- `AuthContext.register` zapisuje token i ustawia użytkownika (`frontend/src/auth/AuthContext.tsx:71-76`). W `client.ts` nie ma globalnej obsługi 401, więc po unieważnieniu tokenu użytkownik widziałby błędy na stronach zamiast trafić na `/login`; to trzeba dodać.
- Hydratacja kasuje token przy dowolnym błędzie `getMe`, także sieciowym lub 5xx (`AuthContext.tsx:38-43`).
- Nowe strony mogą kopiować szkielet `LoginPage.tsx:37-77`. W `page.css` nie zauważono klasy na komunikat sukcesu.
- Guard tokenów działa na liście plików (`frontend/scripts/check-hardcoded-values.mjs:10-41`); nowe strony trzeba dopisać.
- Język jest znany po stronie klienta (`frontend/src/i18n/index.ts:15-24`), backend go nie dostaje. Maile PL/EN wymagają przesłania języka w żądaniu.

### Testy

- 17 klas testów kontrolerów zapisuje `User` i generuje JWT bezpośrednio. Sama bramka na loginie ich nie psuje; sprawdzanie `token_version` w bazie albo zmiana sygnatury `generateToken` mogą.
- `AuthControllerLoginTest:42-50` zepsuje bramka, jeśli zapisany user będzie domyślnie niezweryfikowany. `AuthControllerRegisterTest` wymaga przeglądu pod nowy kontrakt.
- E2E: 21 plików spec; 20 używa `registerViaApi`, 19 loguje się przez UI (w większości zduplikowanym lokalnym helperem), 2 rejestrują się przez UI.

### Dostawca maili (stan z 2026-12-16, źródła zewnętrzne)

| Dostawca | Darmowy plan | Bez własnej domeny? | Uwagi |
|---|---|---|---|
| Resend | 3000/mies., 100/dzień (źródło wtórne) | Nie ([docs](https://resend.com/docs/knowledge-base/403-error-resend-dev-domain)) | proste HTTP API; dane konta i logi w USA ([docs](https://resend.com/docs/dashboard/domains/regions)) |
| Brevo | 300/dzień ([cennik](https://www.brevo.com/free-smtp-server/)) | Tak, zweryfikowany pojedynczy nadawca ([help](https://help.brevo.com/hc/en-us/articles/14925263522578), czytane z wyciągu wyszukiwarki) | From z darmowej poczty bywa przepisywany na `@brevosend.com`; ryzyko spamu; end-to-end nietestowane |
| Postmark | 100/mies. ([cennik](https://postmarkapp.com/pricing)) | W praktyce nie | |
| Amazon SES | kredyty dla nowych kont ([cennik](https://aws.amazon.com/ses/pricing/)) | Niepotwierdzone, wyjście z sandboxa wymaga review | najwięcej konfiguracji |

Na `*.fly.dev` i `*.netlify.app` nie da się ustawić rekordów DKIM jako właściciel strefy (wniosek). Fly dokumentuje problemy z SMTP na porcie 25 ([docs](https://docs.fly.io/getting-started/troubleshooting)), a 587/465 są niezweryfikowane, więc HTTP API jest bezpieczniejszym wyborem.

Rekomendacja: z własną domeną Resend, bez domeny Brevo jako rozwiązanie przejściowe. W obu przypadkach nadawca za interfejsem, z implementacją logującą link dla `local` i testów.

Wymagania z [OWASP Forgot Password Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html): tokeny z CSPRNG, przechowywane bezpiecznie, jednorazowe, z wygasaniem; jednakowa odpowiedź i czas; limity per konto; link z konfigurowanego base URL, nie z nagłówka `Host`; brak auto-logowania po resecie.

## Code References

- `src/main/java/com/example/gymtrack/user/AuthController.java:25-55` - register i login
- `src/main/java/com/example/gymtrack/auth/JwtService.java:25-78` - sekret, TTL, claimy
- `src/main/java/com/example/gymtrack/auth/JwtAuthenticationFilter.java:33-52` - uwierzytelnianie z claimów
- `src/main/java/com/example/gymtrack/config/SecurityConfig.java:42-55` - permitAll, stateless
- `src/main/java/com/example/gymtrack/workout/DashboardService.java:83-86` - zapis całej encji User
- `frontend/src/auth/AuthContext.tsx:38-81` - hydratacja, login, register, logout
- `frontend/src/api/client.ts:54-136` - błędy, auth, `authFetch`
- `frontend/e2e/helpers.ts:15-23` - `registerViaApi`

## Architecture Insights

- Auth jest bezstanowy i cienki (logika w kontrolerze, bez serwisu i bez `@Transactional`). Zużycie tokenu + zmiana hasła + podbicie `token_version` powinny być jedną transakcją, więc naturalnie pojawia się serwis.
- Deploy backendu jest ręczny (`.github/workflows/deploy.yml:5-11`), a workflow nie deployuje SPA. Zmiana kontraktu `register` wymaga zaplanowanej kolejności wdrożenia frontu i backendu.

## Historical Context (from prior changes)

- Reset hasła był świadomie poza zakresem MVP, z powodu braku infrastruktury mailowej (`context/archive/2026-10-21-minimal-auth/plan-brief.md:40`): potwierdzone, infrastruktury nadal nie ma.
- Refresh tokeny były poza zakresem (`context/archive/2026-10-21-minimal-auth/plan.md:80`): potwierdzone w obecnym kodzie.
- Niespójność enumeracji (register 409, login generyczny 401) odnotowano w review (`context/archive/2026-10-21-minimal-auth/reviews/impl-review.md:83-89`): nadal aktualna.
- `context/foundation/infrastructure.md` jest częściowo nieaktualny (nazwa aplikacji, auto-deploy, `ddl-auto=update`, linie 67, 81, 87); w planie opierać się na `fly.toml` i workflowach.

## Related Research

Nie dotyczy.

## Open Questions

Decyzje produktowe do rozstrzygnięcia w `/10x-plan`:

1. Czy jest (albo będzie kupiona) własna domena? To wybiera dostawcę.
2. Czy reset hasła ma wylogowywać wszystkie sesje? Rekomendacja: tak, przez `token_version`.
3. Czy zamykamy enumerację na rejestracji (zawsze "sprawdź skrzynkę"), czy zostaje 409? Rekomendacja: 409 zostaje w tej zmianie, mniejszy zakres.
4. Maile po polsku i angielsku czy w jednym języku?
5. Niezweryfikowane konto na cudzy adres blokuje ten adres przy 409. Czy wygasza się, czy wystarcza ścieżka przez reset hasła?

Niesprawdzone (nie blokują planu): faktyczna liczba maszyn na Fly, dane produkcyjne w `users`, sposób triggerowania buildów na Netlify, nagłówek z IP klienta za proxy Fly.

## Follow-up 2026-12-16: wybór dostawcy

Zastępuje rekomendację Resend/Brevo z sekcji "Dostawca maili" i zamyka Open Question 1.

- Decyzja użytkownika: wysyłka z Gmaila, konto `supportgymtracker2@gmail.com`, bez własnej domeny.
- Planowany sposób: SMTP `smtp.gmail.com:587` + hasło aplikacji (wymaga 2FA), `spring-boot-starter-mail`, dane w `fly secrets`, nadawca za interfejsem (implementacja logująca link dla `local` i testów).
- Limit około 500 odbiorców dziennie dla zwykłego konta (z wiedzy ogólnej, nie sprawdzano w źródle w tej sesji).
- Do sprawdzenia jako pierwszy krok planu: czy połączenie na 587 przechodzi z produkcyjnej maszyny Fly. Fallback: Brevo po HTTPS.
- Open Questions 2-5 pozostają z rekomendacjami; użytkownik nie odniósł się do nich osobno.
