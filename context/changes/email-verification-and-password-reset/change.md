---
change_id: email-verification-and-password-reset
title: Email verification and password reset via mail
status: implementing
created: 2026-11-19
updated: 2026-12-16
archived_at: null
---

## Notes

confirm registration via email link (verify-email, resend-verification, login gated until verified, existing users backfilled as verified) and password reset via email (forgot-password, reset-password). Needs transactional mail provider, token table (hashed single-use tokens, TTLs), rate limiting, new frontend pages (/verify-email, /forgot-password, /reset-password), i18n, tests. Analysis was done in the previous conversation turn.
