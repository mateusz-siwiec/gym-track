# Weryfikacja e-maila i reset hasła mailem — Plan Brief

> Full plan: `context/changes/email-verification-and-password-reset/plan.md`
> Research: `context/changes/email-verification-and-password-reset/research.md`

## What & Why

Dziś każdy może założyć konto na dowolny adres i od razu wejść do apki, a kto zapomni hasła, traci konto. Dodajemy potwierdzenie adresu linkiem z maila i reset hasła linkiem z maila.

## Starting Point

Rejestracja i logowanie od razu wydają JWT ważny 30 dni, którego nie da się unieważnić. W projekcie nie ma żadnej wysyłki maili. Front jest na Netlify, backend na Fly z ręcznym deployem.

## Desired End State

Nowy użytkownik klika link z maila, wpisuje hasło z rejestracji i jest w apce. "Nie pamiętam hasła" wysyła link, a po zmianie hasła wszystkie stare sesje przestają działać. Obecni użytkownicy nic nie zauważają.

## Key Decisions Made

| Decision | Choice | Why | Source |
| --- | --- | --- | --- |
| Wysyłka | Gmail SMTP, `supportgymtracker2@gmail.com` | Brak własnej domeny, mała skala | Research |
| Obecne konta | Zweryfikowane w migracji V22 | Nikt nie może zostać odcięty | Research |
| Unieważnianie sesji | `token_version` sprawdzany w filtrze JWT | Bez tego reset nie wylogowuje napastnika | Research |
| Zajęty e-mail | Zostaje 409 | Mniejszy zakres | Research |
| Język maili | PL i EN | Apka jest dwujęzyczna | Research |
| Cudzy adres | Potwierdzenie wymaga linku **i hasła** | Właściciel skrzynki nie aktywuje przypadkiem cudzego konta | Plan |
| Po potwierdzeniu | Od razu w apce | Hasło właśnie zostało podane | Plan |
| Awaria Gmaila | Konto zostaje, mail async | Rejestracja nie zależy od SMTP | Plan |
| Linki i limity | 24 h weryfikacja, 1 h reset; 1/min i 5/h per konto i cel | Typowe wartości, chronią limit Gmaila | Plan |
| Wdrożenie | Wyłącznik w env, domyślnie off | Front i backend nie wychodzą jednocześnie | Plan |

## Scope

**In scope:** migracja V22, unieważnianie sesji, mailer, reset hasła, weryfikacja e-maila, trzy nowe strony, PL/EN, e2e, wdrożenie.

**Out of scope:** ukrywanie zajętego adresu, refresh tokeny, zmiana hasła w ustawieniach, zmiana e-maila, czyszczenie niezweryfikowanych kont, limity per IP, CAPTCHA, ponawianie wysyłki.

## Architecture / Approach

Jednorazowe tokeny (w bazie tylko hash) w nowej tabeli `auth_tokens`, obsługiwane przez jeden serwis dla obu celów. Mailer za interfejsem w trzech trybach: `disabled` (domyślny), `outbox` (lokalnie i testy), `smtp` (produkcja). JWT dostaje claim `ver`, porównywany z `users.token_version` przy każdym żądaniu; brak claimu to 0, więc obecne sesje przeżywają deploy.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Test SMTP i fundament sesji | V22, `token_version` | Port 587 może nie przechodzić z Fly |
| 2. Reset hasła (backend) | Mailer, tokeny, `forgot` / `reset` | Limity przy równoległych żądaniach |
| 3. Weryfikacja (backend) | `verify-email`, `resend`, bramka za wyłącznikiem | Odcięcie kont, które powinny działać |
| 4. Frontend | 3 strony, login/register, obsługa 401 | Globalne 401 łapiące błędne hasło |
| 5. E2E | Dev-owa skrzynka, poprawiony suite | 20 speców zależy od jednego helpera |
| 6. Wdrożenie | Maile na produkcji, włączona blokada | Gmail może wrzucać do spamu |

**Prerequisites:** 2FA i hasło aplikacji na koncie Gmail (potrzebne dopiero w fazie 6), dostęp do `fly`, lokalny Postgres.
**Estimated effort:** 6 faz z zatrzymaniem na ręczną weryfikację po każdej.

## Open Risks & Assumptions

- Zakładamy, że `smtp.gmail.com:587` działa z Fly. Faza 1 to sprawdza; jeśli nie, wracamy do wyboru dostawcy (Brevo po HTTPS).
- Limity są per konto. Masowe rejestracje na różne adresy mogą wyczerpać dzienny limit Gmaila.
- Google może zablokować konto za automatyczną wysyłkę.
- Cofnięcie kodu do wersji sprzed fazy 1 ożywiłoby sesje unieważnione resetem.

## Success Criteria (Summary)

- Nowe konto przechodzi rejestrację, link z maila i logowanie na produkcji.
- Po resecie hasła stare sesje są wylogowane.
- Każde konto istniejące przed zmianą loguje się jak dotąd.
