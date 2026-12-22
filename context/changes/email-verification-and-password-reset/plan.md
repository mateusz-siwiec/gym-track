# Weryfikacja e-maila i reset hasła mailem — plan implementacji

## Overview

Dodajemy potwierdzenie adresu e-mail przy rejestracji (link z maila + hasło) oraz reset hasła linkiem z maila. Maile wychodzą z `supportgymtracker2@gmail.com` przez Gmail SMTP. Blokada logowania niezweryfikowanych kont jest za wyłącznikiem w env, domyślnie wyłączonym.

## Current State Analysis

- `register` i `login` są w kontrolerze, bez serwisu; oba od razu wydają JWT (`src/main/java/com/example/gymtrack/user/AuthController.java:25-55`).
- JWT żyje 30 dni i jest sprawdzany wyłącznie po podpisie i `exp`, bez odczytu z bazy (`JwtAuthenticationFilter.java:43-47`). Unieważniania nie ma.
- Brak klienta poczty, rate limitingu, `@Async` i beana `Clock`.
- SPA jest na Netlify, API na Fly; backend nie ma właściwości z adresem SPA.
- Deploy backendu jest ręczny, workflow nie deployuje SPA.

## Desired End State

Przy włączonej blokadzie: nowy użytkownik po rejestracji widzi "sprawdź skrzynkę", klika link, wpisuje hasło z rejestracji i ląduje na Dashboardzie. Przed potwierdzeniem logowanie z poprawnym hasłem zwraca 403 `EMAIL_NOT_VERIFIED`. Niezależnie od blokady: "Nie pamiętam hasła" wysyła link, po ustawieniu nowego hasła wszystkie wcześniejsze sesje są nieważne. Konta istniejące przed V22 działają bez żadnej akcji.

### Key Discoveries:

- 17 klas testów zapisuje prawdziwego `User` i woła `generateToken(id, email)`; jeśli brak wersji oznacza 0, sprawdzanie wersji w filtrze ich nie psuje.
- 6 klas testów wstawia do `users` tylko `(id, email, password_hash)`; nowe kolumny muszą mieć `DEFAULT`.
- `DashboardService.java:83-86` zapisuje całą encję `User` i mógłby cofnąć nowe hasło. Wzorzec jednokolumnowego update jest w `UserRepository.java:16-18`.
- Każdy nowy `ErrorCode` wymaga kluczy en i pl (`frontend/src/i18n/locales.test.ts:109-127`); enum parsuje regex oczekujący jednej stałej na linię.
- 20 speców e2e rejestruje się przez `frontend/e2e/helpers.ts:15-23`.

## What We're NOT Doing

- Ukrywanie zajętego adresu przy rejestracji (409 `EMAIL_ALREADY_EXISTS` zostaje).
- Wyrównywanie czasu odpowiedzi `login` dla nieznanego e-maila.
- Refresh tokeny, zmiana hasła z poziomu ustawień, zmiana e-maila, usuwanie konta.
- Czyszczenie niezweryfikowanych kont (cron).
- Weryfikowanie adresów istniejących kont.
- Limity per IP, CAPTCHA, globalny dzienny limit maili.
- Kolejka maili z ponowieniami; nieudana wysyłka jest logowana, użytkownik prosi o link ponownie.
- Własna domena, inny dostawca (Brevo tylko jeśli test z kroku 1.5 nie przejdzie, po powrocie do planu).

## Implementation Approach

Najpierw ryzyko zewnętrzne (SMTP z Fly) i fundament sesji, potem reset hasła, który sam w sobie jest użyteczny, potem weryfikacja za wyłącznikiem. Frontend obsługuje oba kształty odpowiedzi `register`, więc działa przed i po włączeniu blokady.

Ustalone parametry: link weryfikacyjny 24 h, link resetu 1 h; per konto i per cel maksymalnie 1 mail na minutę i 5 na godzinę (mail z rejestracji się liczy); nowy link unieważnia poprzedni tego samego celu.

## Critical Implementation Details

**State sequencing.** Zużycie tokenu, zmiana hasła, `email_verified = true` i podbicie `token_version` to jedna transakcja. Sprawdzenie limitu i wstawienie tokenu wymaga blokady wiersza użytkownika, inaczej równoległe żądania przejdą limit. Mail wysyłamy dopiero po commicie.

**Wyłącznik a nowe konta.** Przy wyłączonej blokadzie `register` tworzy konto z `email_verified = true`. W przeciwnym razie włączenie blokady odcięłoby wszystkich zarejestrowanych w międzyczasie.

**Kolejność e2e.** Blokady w profilu `local` nie włączamy przed fazą 5, bo dopiero tam `registerViaApi` umie potwierdzić konto.

## Phase 1: Test SMTP i fundament sesji

### Overview

Sprawdzamy, czy Gmail jest osiągalny z Fly, i dodajemy unieważnianie sesji bez zmiany zachowania widocznego dla użytkownika.

### Changes Required:

#### 1. Migracja

**File**: `src/main/resources/db/migration/V22__add_email_verification_and_auth_tokens.sql`

**Intent**: Dodać stan weryfikacji, wersję tokenów sesji i tabelę jednorazowych tokenów. Wszystkie istniejące wiersze mają zostać zweryfikowane.

**Contract**: `users.email_verified boolean not null default true`, `users.token_version integer not null default 0`. Tabela `auth_tokens(id uuid pk, user_id uuid not null references users on delete cascade, purpose varchar(32) not null, token_hash varchar(64) not null unique, created_at, expires_at not null, used_at, revoked_at, failed_attempts integer not null default 0)` z indeksem `(user_id, purpose, created_at)`. Backfill wynika z DEFAULT, bez predykatu po `created_at`.

#### 2. Test migracji

**File**: `src/test/java/com/example/gymtrack/user/EmailVerificationMigrationTest.java`

**Intent**: Udowodnić, że obecne konta przeżywają V22. Wzorować się na `SplitChestMigrationTest`.

**Contract**: Migracja do 21, wstawienie użytkowników (w tym z `created_at` NULL), migracja do latest; każdy ma `email_verified = true`, `token_version = 0` i niezmieniony `password_hash`.

#### 3. Wersja sesji w JWT

**File**: `auth/JwtService.java`, `auth/JwtAuthenticationFilter.java`, `auth/JwtClaims.java`, `user/User.java`, `user/UserRepository.java`, `user/AuthController.java`

**Intent**: Token ma przestawać działać, gdy `users.token_version` się zmieni albo użytkownik zniknie.

**Contract**: Claim `ver` (int); brak claimu = 0. `generateToken(id, email)` zostaje jako wersja 0, dochodzi wariant z wersją, którego używają miejsca wydające token. Filtr uwierzytelnia tylko, gdy projekcja `token_version` po id istnieje i jest równa `ver`. Javadoc filtra o braku odczytu z bazy do poprawienia.

#### 4. Zapis celu tygodniowego

**File**: `workout/DashboardService.java`, `user/UserRepository.java`

**Intent**: Usunąć zapis całej encji `User`, który mógłby cofnąć równoległy reset hasła.

**Contract**: Jednokolumnowy `@Modifying` update `weekly_goal` wzorowany na `updateTargetWeight`; 404 `USER_NOT_FOUND` gdy zaktualizowano 0 wierszy.

#### 5. Test osiągalności SMTP

**File**: brak (krok ręczny)

**Intent**: Dowiedzieć się przed pisaniem mailera, czy port 587 przechodzi z produkcyjnej maszyny.

**Contract**: `fly ssh console -a gym-track-mateusz -C "bash -c 'timeout 10 bash -c \"exec 3<>/dev/tcp/smtp.gmail.com/587; head -1 <&3\"'"` zwraca linię zaczynającą się od `220`. Jeśli nie, zatrzymać się i wrócić do wyboru dostawcy przed fazą 2.

### Success Criteria:

#### Automated Verification:

- Test V22 potwierdza, że istniejące konta są zweryfikowane i mają niezmienione hasła: `./mvnw test -Dtest=EmailVerificationMigrationTest`
- Testy: token ze starą wersją i token usuniętego użytkownika dają 401, token bez claimu `ver` działa przy wersji 0
- Test: zmiana celu tygodniowego nie nadpisuje `password_hash` ani `token_version`
- Cały backend przechodzi: `./mvnw test`

#### Manual Verification:

- Połączenie z produkcyjnej maszyny Fly na `smtp.gmail.com:587` zwraca `220`

**Implementation Note**: Po tej fazie zatrzymać się na ręczne potwierdzenie.

---

## Phase 2: Reset hasła (backend)

### Overview

Mailer, serwis tokenów i dwa publiczne endpointy resetu.

### Changes Required:

#### 1. Mailer

**File**: `pom.xml`, `src/main/java/com/example/gymtrack/mail/` (nowy pakiet), `application.properties`, `application-local.properties`

**Intent**: Wysyłka za interfejsem, asynchronicznie, z trzema trybami. Produkcja bez sekretów ma się uruchomić i nigdy nie logować linków.

**Contract**: `spring-boot-starter-mail`. `APP_MAIL_MODE` = `disabled` (domyślny, nic nie wysyła) | `outbox` (pamięć + log, profil `local` i testy) | `smtp`. W trybie `smtp` wymagane `MAIL_USERNAME`, `MAIL_PASSWORD`, `APP_FRONTEND_URL`, brak któregokolwiek zatrzymuje start. STARTTLS wymagany, timeouty połączenia/odczytu/zapisu ustawione. Błąd wysyłki jest logowany bez tokenu i nie wpływa na odpowiedź HTTP.

#### 2. Treści maili

**File**: `src/main/java/com/example/gymtrack/mail/`

**Intent**: Mail weryfikacyjny i mail resetu, każdy po polsku i angielsku, z informacją "jeśli to nie Ty, zignoruj".

**Contract**: Język `pl` albo `en`, każda inna lub brakująca wartość = `en`. Link: `${APP_FRONTEND_URL}/reset-password#token=...` oraz `/verify-email#token=...` (token we fragmencie, żeby nie trafiał do logów serwera ani nagłówka Referer). Nigdy z nagłówka `Host`.

#### 3. Serwis tokenów

**File**: `src/main/java/com/example/gymtrack/user/` (nowe: encja, repozytorium, serwis)

**Intent**: Jedno miejsce wydające i zużywające tokeny obu celów, z TTL i limitami.

**Contract**: Token 32 bajty z `SecureRandom`, w bazie tylko SHA-256. Wstrzykiwany `Clock` dla testów TTL. Wydanie: blokada wiersza usera, sprawdzenie 1/min i 5/h po `created_at`, unieważnienie poprzednich tego samego celu. Zużycie: odrzucić użyty, unieważniony, wygasły lub o innym celu.

#### 4. Endpointy

**File**: `user/AuthController.java` + serwis, `config/SecurityConfig.java`, `common/ErrorCode.java`, `user/AuthExceptionHandler.java`, `frontend/src/i18n/locales/{en,pl}.json`

**Intent**: Poprosić o link i ustawić nowe hasło, bez zdradzania, czy konto istnieje.

**Contract**: `POST /api/auth/forgot-password {email, lang?}` zawsze 202 z pustym body dla poprawnego żądania, także dla nieznanego adresu i po przekroczeniu limitu. `POST /api/auth/reset-password {token, password}` zwraca 204, bez auto-logowania; ustawia hash, `email_verified = true`, podbija `token_version`, unieważnia pozostałe tokeny usera. Zły token: 400 `INVALID_OR_EXPIRED_TOKEN`. Walidacja hasła jak w `RegisterRequest`. Oba w `permitAll`. E-mail normalizowany jak w login. Klucze nowych kodów w en i pl w tej samej fazie.

### Success Criteria:

#### Automated Verification:

- Testy resetu: sukces, stare JWT dają 401, stare hasło nie działa, nowe działa
- Testy tokenów: użyty, wygasły (po 1 h), zastąpiony nowszym i o innym celu są odrzucane
- Testy limitów: drugi mail w ciągu minuty i szósty w ciągu godziny nie są wysyłane, odpowiedź pozostaje 202
- Test: nieznany e-mail daje tę samą odpowiedź co znany; błąd SMTP nie zmienia odpowiedzi
- Cały backend przechodzi: `./mvnw test`
- Testy kluczy i18n przechodzą: `npm test` w `frontend/`

#### Manual Verification:

- Lokalnie żądanie resetu wypisuje w logu link, którym da się ustawić nowe hasło

**Implementation Note**: Po tej fazie zatrzymać się na ręczne potwierdzenie.

---

## Phase 3: Weryfikacja e-maila (backend)

### Overview

Rejestracja z potwierdzeniem, bramka na logowaniu, wszystko za wyłącznikiem.

### Changes Required:

#### 1. Wyłącznik

**File**: `src/main/resources/application.properties`

**Intent**: Umożliwić wdrożenie kodu bez zmiany zachowania i wyłączenie blokady bez redeployu kodu.

**Contract**: `APP_AUTH_REQUIRE_EMAIL_VERIFICATION`, domyślnie `false`. Wartość `true` przy `APP_MAIL_MODE=disabled` zatrzymuje start.

#### 2. Rejestracja i logowanie

**File**: `user/AuthController.java` + serwis, `user/RegisterRequest.java`, `user/AuthResponse.java`

**Intent**: Przy włączonej blokadzie nie wydawać tokenu przed potwierdzeniem i nie wpuszczać niezweryfikowanych.

**Contract**: Blokada off: odpowiedź `register` jak dziś, konto `email_verified = true`. Blokada on: 201 `{email, verificationRequired: true}` bez `token`, konto `email_verified = false`, mail po commicie (awaria maila nie cofa konta). `RegisterRequest.lang` opcjonalne. `login` sprawdza weryfikację dopiero po poprawnym haśle: 403 `EMAIL_NOT_VERIFIED`; złe hasło to nadal 401 `INVALID_CREDENTIALS`.

#### 3. Potwierdzenie i ponowna wysyłka

**File**: `user/AuthController.java` + serwis, `config/SecurityConfig.java`, `common/ErrorCode.java`, `frontend/src/i18n/locales/{en,pl}.json`

**Intent**: Konto aktywuje tylko osoba, która ma link i zna hasło z rejestracji.

**Contract**: `POST /api/auth/verify-email {token, password}`: sukces ustawia `email_verified = true`, zużywa token i zwraca 200 `AuthResponse` z JWT. Złe hasło: 401 `INVALID_CREDENTIALS`, token zostaje ważny, `failed_attempts + 1` (zapis musi przetrwać odpowiedź błędem); po 5 nieudanych token jest unieważniony. Zły token: 400 `INVALID_OR_EXPIRED_TOKEN`. `POST /api/auth/resend-verification {email, lang?}` zawsze 202; mail tylko dla istniejącego niezweryfikowanego konta, z limitami z fazy 2. Oba w `permitAll`.

### Success Criteria:

#### Automated Verification:

- Testy z blokadą off: `register` i `login` zachowują się jak przed zmianą, nowe konto jest zweryfikowane
- Testy z blokadą on: `register` bez tokenu, `login` daje 403 po poprawnym haśle i 401 po złym
- Testy `verify-email`: poprawne hasło zwraca działający JWT, złe nie weryfikuje, po 5 złych token jest martwy, link wygasa po 24 h
- Testy `resend-verification`: identyczna odpowiedź dla nieznanego, zweryfikowanego i niezweryfikowanego adresu
- Test: konto niezweryfikowane po resecie hasła jest zweryfikowane i loguje się
- Cały backend przechodzi: `./mvnw test`

#### Manual Verification:

- Lokalnie, z blokadą włączoną ręcznie: rejestracja, link z logu, potwierdzenie hasłem, dostęp do `/api/users/me`

**Implementation Note**: Po tej fazie zatrzymać się na ręczne potwierdzenie.

---

## Phase 4: Frontend

### Overview

Trzy nowe strony i dopasowanie istniejących do nowego kontraktu.

### Changes Required:

#### 1. Klient API i AuthContext

**File**: `frontend/src/api/client.ts`, `frontend/src/auth/AuthContext.tsx`

**Intent**: Obsłużyć oba kształty odpowiedzi `register`, nowe endpointy i sesję unieważnioną w trakcie używania apki.

**Contract**: `register` zwraca informację, czy wymagana jest weryfikacja, i loguje tylko gdy przyszedł `token`. Requesty register/forgot/resend wysyłają `lang` z i18n. 401 w `authFetch` czyści token i użytkownika (efekt: `RequireAuth` przenosi na `/login`); 401 z publicznych endpointów auth tego nie robi. Hydratacja kasuje token tylko przy 401, nie przy błędzie sieci lub 5xx.

#### 2. Nowe strony

**File**: `frontend/src/pages/` (`ForgotPasswordPage`, `ResetPasswordPage`, `VerifyEmailPage`), `frontend/src/App.tsx`

**Intent**: Publiczne strony obu przepływów na szkielecie `LoginPage`.

**Contract**: `/forgot-password`: pole e-mail, po wysłaniu neutralny komunikat. `/reset-password`: token z fragmentu URL, nowe hasło, po sukcesie `/login` z komunikatem; wyczyszczenie lokalnej sesji. `/verify-email`: token z fragmentu, pole hasła, po sukcesie zalogowanie i `/`; link do `/forgot-password` dla kogoś, kto nie zna hasła. Brak tokenu lub `INVALID_OR_EXPIRED_TOKEN`: komunikat i droga do nowego linku.

#### 3. Login i rejestracja

**File**: `frontend/src/pages/LoginPage.tsx`, `frontend/src/pages/RegisterPage.tsx`

**Intent**: Dać wejście do resetu i stan "sprawdź skrzynkę".

**Contract**: Na loginie link "Nie pamiętam hasła"; przy `EMAIL_NOT_VERIFIED` komunikat i przycisk ponownej wysyłki. Po rejestracji z weryfikacją: ekran z adresem i przyciskiem ponownej wysyłki, zablokowanym na 60 s po kliknięciu.

#### 4. Style, teksty, guard

**File**: `frontend/src/styles/page.css`, `frontend/src/i18n/locales/{en,pl}.json`, `frontend/scripts/check-hardcoded-values.mjs`

**Intent**: Klasa na komunikat sukcesu z tokenów projektu, komplet tekstów w obu językach, nowe strony objęte guardem.

**Contract**: Nowa klasa w `page.css` bez literalnych kolorów; nowe kontrolki mają hover, focus-visible i disabled; trzy strony dopisane do listy plików guarda.

### Success Criteria:

#### Automated Verification:

- Build przechodzi: `npm run build`
- Lint przechodzi: `npm run lint`
- Testy jednostkowe i i18n przechodzą: `npm test`
- Guard wartości przechodzi: `npm run check:tokens`

#### Manual Verification:

- Reset hasła przechodzi w przeglądarce od linku na loginie do zalogowania nowym hasłem
- Z blokadą włączoną ręcznie: rejestracja, "sprawdź skrzynkę", link, hasło, Dashboard
- Po resecie hasła druga otwarta karta ląduje na `/login` przy następnym żądaniu
- Nowe strony wyglądają spójnie z loginem, po polsku i po angielsku

**Implementation Note**: Po tej fazie zatrzymać się na ręczne potwierdzenie.

---

## Phase 5: E2E

### Overview

Włączamy blokadę w profilu `local` i dostosowujemy suite tak, żeby działał z nią.

### Changes Required:

#### 1. Dev-owa skrzynka

**File**: `src/main/java/com/example/gymtrack/mail/`, `config/SecurityConfig.java`, `application-local.properties`

**Intent**: Dać Playwrightowi dostęp do wysłanego linku, bez takiej możliwości na produkcji.

**Contract**: `GET /api/dev/outbox?email=` istnieje tylko przy profilu `local` i `APP_MAIL_MODE=outbox`; `permitAll` tylko w tym wariancie. Profil `local` ustawia tryb `outbox`, blokadę `true`, `APP_FRONTEND_URL=http://localhost:5173`.

#### 2. Istniejące specy

**File**: `frontend/e2e/helpers.ts`, `frontend/e2e/log-set.spec.ts`, `frontend/e2e/data-isolation.spec.ts`

**Intent**: Zachować kontrakt "helper oddaje gotowego użytkownika z tokenem", żeby pozostałe specy nie wymagały zmian.

**Contract**: `registerViaApi` rejestruje, odczytuje link (z pollingiem, bo wysyłka jest async), woła `verify-email` i zwraca `{email, token}`. Dwa specy rejestrujące przez UI potwierdzają konto przez stronę `/verify-email`.

#### 3. Nowe specy

**File**: `frontend/e2e/email-auth.spec.ts`

**Intent**: Pokryć ścieżki, których nie widać w testach backendu.

**Contract**: Rejestracja → blokada logowania → ponowna wysyłka (lub komunikat) → link + hasło → Dashboard; reset hasła → stara sesja wylogowana → logowanie nowym hasłem; zużyty link pokazuje błąd.

### Success Criteria:

#### Automated Verification:

- Nowe specy przechodzą: `npm run test:e2e -- email-auth.spec.ts`
- Cały suite e2e przechodzi: `npm run test:e2e`
- Test: bez profilu `local` endpoint `/api/dev/outbox` nie jest dostępny
- Cały backend przechodzi: `./mvnw test`

#### Manual Verification:

- CI na PR jest zielone, łącznie z jobem Playwright

**Implementation Note**: Po tej fazie zatrzymać się na ręczne potwierdzenie.

---

## Phase 6: Wdrożenie

### Overview

Wypuszczamy kod z wyłączoną blokadą, sprawdzamy maile na produkcji i dopiero potem ją włączamy.

### Changes Required:

#### 1. Dokumentacja

**File**: `fly.toml`, `CLAUDE.md`, `README.md`

**Intent**: Zapisać nowe sekrety, tryby maila i wyłącznik tam, gdzie następna osoba ich poszuka.

**Contract**: Lista zmiennych w komentarzu `fly.toml` bez wartości; w `CLAUDE.md` następna migracja to V23 oraz opis trybów maila i dev-owej skrzynki.

#### 2. Kolejność na produkcji

**File**: brak (kroki ręczne, wykonuje lub zatwierdza właściciel)

**Intent**: Ani przez chwilę nie mieć zepsutej rejestracji.

**Contract**:

1. Deploy backendu (workflow `deploy.yml`), bez nowych zmiennych: V22 się wykonuje, zachowanie bez zmian.
2. Sprawdzić w Supabase: `select count(*) from users where not email_verified` zwraca 0.
3. Deploy frontendu na Netlify (jeśli Netlify buduje sam z `main`, merge nastąpi przed krokiem 1 i front pokaże reset, który do kroku 4 nic nie wysyła).
4. `fly secrets set` dla `APP_MAIL_MODE=smtp`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `APP_FRONTEND_URL=https://gym-track-dev.netlify.app`. Hasło aplikacji wpisuje właściciel.
5. Reset hasła na własnym koncie produkcyjnym: mail dochodzi (sprawdzić też spam), link działa.
6. `fly secrets set APP_AUTH_REQUIRE_EMAIL_VERIFICATION=true`, potem rejestracja nowego konta testowego od początku do końca.

Rollback: ustawić wyłącznik na `false`. Schematu nie cofamy.

### Success Criteria:

#### Automated Verification:

- CI na `main` po merge jest zielone
- Health check po deployu przechodzi: `GET https://gym-track-mateusz.fly.dev/api/health`

#### Manual Verification:

- Po pierwszym deployu istniejące konto loguje się bez zmian, a zapytanie o niezweryfikowane konta zwraca 0
- Mail z resetem dochodzi na produkcji i link ustawia nowe hasło
- Po włączeniu blokady nowe konto przechodzi rejestrację, potwierdzenie i logowanie
- Po włączeniu blokady istniejące konto nadal loguje się bez maila

---

## Testing Strategy

### Unit Tests:

- TTL (tuż przed i tuż po granicy, na wstrzykniętym `Clock`), limity 1/min i 5/h, wybór języka maila, JWT bez claimu `ver`.

### Integration Tests:

- Endpointy na Testcontainers w obu stanach wyłącznika; migracja V22 na istniejących danych; pełne przepływy w Playwright.

### Manual Testing Steps:

1. Zalogować się istniejącym kontem przed i po włączeniu blokady.
2. Zresetować hasło mając otwartą sesję w drugiej przeglądarce; druga ma zostać wylogowana.
3. Zarejestrować się, spróbować potwierdzić złym hasłem, potem dobrym.

## Performance Considerations

Każde uwierzytelnione żądanie dostaje jeden odczyt `token_version` po kluczu głównym. Przy obecnej skali bez cache; unieważnienie ma działać od razu.

## Migration Notes

V22 tylko dodaje kolumny z DEFAULT i tabelę, więc stary kod działa na nowym schemacie. Uwaga przy cofaniu kodu do wersji sprzed fazy 1: stary kod nie sprawdza `token_version`, więc sesje unieważnione resetem znów by działały do końca swojego TTL. Przy wyłączeniu blokady konta niezweryfikowane mogą się logować.

## References

- Research: `context/changes/email-verification-and-password-reset/research.md`
- Wzorzec jednokolumnowego update: `src/main/java/com/example/gymtrack/user/UserRepository.java:16-18`
- Wzorzec testu migracji: `SplitChestMigrationTest`
- Wzorzec strony auth: `frontend/src/pages/LoginPage.tsx:37-77`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles.

### Phase 1: Test SMTP i fundament sesji

#### Automated

- [x] 1.1 Test V22 potwierdza, że istniejące konta są zweryfikowane i mają niezmienione hasła: `./mvnw test -Dtest=EmailVerificationMigrationTest` — 2bbd975
- [x] 1.2 Testy: token ze starą wersją i token usuniętego użytkownika dają 401, token bez claimu `ver` działa przy wersji 0 — 2bbd975
- [x] 1.3 Test: zmiana celu tygodniowego nie nadpisuje `password_hash` ani `token_version` — 2bbd975
- [x] 1.4 Cały backend przechodzi: `./mvnw test` — 2bbd975

#### Manual

- [x] 1.5 Połączenie z produkcyjnej maszyny Fly na `smtp.gmail.com:587` zwraca `220` — 2bbd975

### Phase 2: Reset hasła (backend)

#### Automated

- [x] 2.1 Testy resetu: sukces, stare JWT dają 401, stare hasło nie działa, nowe działa — 72ee3b7
- [x] 2.2 Testy tokenów: użyty, wygasły (po 1 h), zastąpiony nowszym i o innym celu są odrzucane — 72ee3b7
- [x] 2.3 Testy limitów: drugi mail w ciągu minuty i szósty w ciągu godziny nie są wysyłane, odpowiedź pozostaje 202 — 72ee3b7
- [x] 2.4 Test: nieznany e-mail daje tę samą odpowiedź co znany; błąd SMTP nie zmienia odpowiedzi — 72ee3b7
- [x] 2.5 Cały backend przechodzi: `./mvnw test` — 72ee3b7
- [x] 2.6 Testy kluczy i18n przechodzą: `npm test` w `frontend/` — 72ee3b7

#### Manual

- [x] 2.7 Lokalnie żądanie resetu wypisuje w logu link, którym da się ustawić nowe hasło — 72ee3b7

### Phase 3: Weryfikacja e-maila (backend)

#### Automated

- [x] 3.1 Testy z blokadą off: `register` i `login` zachowują się jak przed zmianą, nowe konto jest zweryfikowane — 9d7a19b
- [x] 3.2 Testy z blokadą on: `register` bez tokenu, `login` daje 403 po poprawnym haśle i 401 po złym — 9d7a19b
- [x] 3.3 Testy `verify-email`: poprawne hasło zwraca działający JWT, złe nie weryfikuje, po 5 złych token jest martwy, link wygasa po 24 h — 9d7a19b
- [x] 3.4 Testy `resend-verification`: identyczna odpowiedź dla nieznanego, zweryfikowanego i niezweryfikowanego adresu — 9d7a19b
- [x] 3.5 Test: konto niezweryfikowane po resecie hasła jest zweryfikowane i loguje się — 9d7a19b
- [x] 3.6 Cały backend przechodzi: `./mvnw test` — 9d7a19b

#### Manual

- [x] 3.7 Lokalnie, z blokadą włączoną ręcznie: rejestracja, link z logu, potwierdzenie hasłem, dostęp do `/api/users/me` — 9d7a19b

### Phase 4: Frontend

#### Automated

- [x] 4.1 Build przechodzi: `npm run build` — 06abbc6
- [x] 4.2 Lint przechodzi: `npm run lint` — 06abbc6
- [x] 4.3 Testy jednostkowe i i18n przechodzą: `npm test` — 06abbc6
- [x] 4.4 Guard wartości przechodzi: `npm run check:tokens` — 06abbc6

#### Manual

- [x] 4.5 Reset hasła przechodzi w przeglądarce od linku na loginie do zalogowania nowym hasłem — 06abbc6
- [x] 4.6 Z blokadą włączoną ręcznie: rejestracja, "sprawdź skrzynkę", link, hasło, Dashboard — 06abbc6
- [x] 4.7 Po resecie hasła druga otwarta karta ląduje na `/login` przy następnym żądaniu — 06abbc6
- [x] 4.8 Nowe strony wyglądają spójnie z loginem, po polsku i po angielsku — 06abbc6

### Phase 5: E2E

#### Automated

- [x] 5.1 Nowe specy przechodzą: `npm run test:e2e -- email-auth.spec.ts` — bb21db0
- [x] 5.2 Cały suite e2e przechodzi: `npm run test:e2e` — bb21db0
- [x] 5.3 Test: bez profilu `local` endpoint `/api/dev/outbox` nie jest dostępny — bb21db0
- [x] 5.4 Cały backend przechodzi: `./mvnw test` — bb21db0

#### Manual

- [x] 5.5 CI na PR jest zielone, łącznie z jobem Playwright — bb21db0

### Phase 6: Wdrożenie

#### Automated

- [ ] 6.1 CI na `main` po merge jest zielone
- [ ] 6.2 Health check po deployu przechodzi: `GET https://gym-track-mateusz.fly.dev/api/health`

#### Manual

- [ ] 6.3 Po pierwszym deployu istniejące konto loguje się bez zmian, a zapytanie o niezweryfikowane konta zwraca 0
- [ ] 6.4 Mail z resetem dochodzi na produkcji i link ustawia nowe hasło
- [ ] 6.5 Po włączeniu blokady nowe konto przechodzi rejestrację, potwierdzenie i logowanie
- [ ] 6.6 Po włączeniu blokady istniejące konto nadal loguje się bez maila
