# Security Summary

End-to-end security hardening was completed across the WeApp Node.js/Express/MongoDB API (`/server`), Firebase Firestore security rules (`/firestore.rules`), and Jetpack Compose Android application (`/app`). All client-trusted balances, authentication gaps, upload weaknesses, missing authorization boundaries, and data privacy exposures were remediated without introducing unrelated features.

| Domain | Risk Remediated | Enforcement Implemented |
| :--- | :--- | :--- |
| **Authentication & Session Security** | Weak passwords, unlimited brute-force retries, client-side Google login trust, missing server logout revocation, optional 2FA gap | Password policy (`>= 8` chars, `1` uppercase, `1` digit) in `PasswordSecurity.kt` & `auth.js`; `bcryptjs` cost 12; 5 failed logins trigger 15-min lockout (`"Too many attempts, try again later"`); `POST /api/auth/logout` revokes `jti` (`RevokedToken` TTL) & increments `tokenVersion`; Google ID tokens verified server-side via Google `tokeninfo` + `aud` check; optional email OTP 2FA via 5-min `2fa_login` challenge tokens. |
| **Email Verification Gate** | Unverified users able to post/withdraw or mark `emailVerified` directly from client | Removed client `emailVerified` parameter from `UpdateAccountRequest`; `PUT /api/users/me/email-verified` requires signed `email_verified_proof` token or valid OTP; `requireEmailVerified` middleware blocks `POST /api/feed/posts`, `POST /api/feed/stories`, `POST /api/videos`, and `POST /api/wallet/withdraw`. |
| **Firestore & MongoDB Access Control** | Over-permissive reads/writes, PII leakage (`email`, `phone`, `coins`), unauthorized edits/deletes, blocked user bypass | Zero-trust `/firestore.rules` (owner-only `/users/{userId}`, secret-free `/public_profiles/{userId}`, participant-only `/chats/{chatId}/messages`, server-only writes for `wallet_transactions`, `withdraw_requests`, and `security_audit_logs`, plus `isBlockedPair()` checks and catch-all deny); MongoDB API enforces `requireAuth`, ownership checks, server-side `getBlockedUserIdsFor()` / `areUsersBlocked()`, and `toPublicUser()` projection stripping PII. |
| **Coins, Wallet & Game Anti-Cheat** | Client coin injection (`addCoins`, `coins`, `walletBalance`), replay double-claiming, unverified plan upgrades, unsafe withdrawals, self-challenge farming | `rejectSuspiciousPayload()` rejects & logs tampered coin/verification fields (`400`); server-only coin awards with MongoDB `idempotencyKey` unique index (`claim-daily`, `watch-video`, `upgrade-plan`, `withdraw`, post/challenge rewards); `upgrade-plan` requires server-verified Paystack reference; `POST /api/wallet/withdraw` enforces `coins >= 1000`, `emailVerified == true`, account age `>= 24h`, atomic `$inc: { coins: -amountCoins }`, masked destination, and IP/device audit log; `games.js` blocks same-user, same-IP, and same-`X-Device-Key` challenge accepts/completions. |
| **Input Validation, Uploads & Rate Limits** | XSS/`<script>`/SQL/NoSQL injection, oversized content, dangerous upload extensions (`.exe`, `.js`, `.html`, `.svg`), spam flooding | `sanitizeInputs` strips `$`-keys, `__proto__`, and dotted keys; `cleanString()` blocks HTML/XSS/SQL patterns; length limits (`5000` posts/reels, `1000` comments/messages); `POST /api/upload` & `CloudinaryUploader` validate JPG/PNG/MP4 magic bytes/MIME, cap images at `5MB`, reject `.exe/.js/.html/.svg`, and assign UUID filenames (`weapp_<uuid>.ext`); rate limiters enforce `10 posts/hr`, `50 comments/hr`, `20 msgs/min`, `5 withdraws/15m`, and global API throttling. |
| **Transport, CORS & Privacy** | Plaintext `http://` URLs, open CORS, hardcoded secrets, missing account deletion/export | `ENFORCE_HTTPS` middleware + `normalizeApiBaseUrl()` (`http://` -> `https://`); `helmet` HSTS/no-referrer; strict `CORS_ORIGIN` allowlist; all secrets read exclusively from environment variables (`.env.example` cleaned); `DELETE /api/users/me` permanently deletes all user collections and revokes active JWTs; `GET /api/users/me/export` exports user-owned data without `passwordHash` or internal IPs/device keys. |

## PoC Verification

### 1. Automated Verification Commands & Results

1. **Backend Syntax Verification (`npm run check --prefix server`)**:
   - Verified all 21 backend JavaScript files (`src/index.js`, config, middleware, models, utils, routes) with `node --check`.
   - Result: **Passed (exit code 0)**.
2. **Backend Security Unit Suite (`npm test --prefix server`)**:
   - Executed `node --test test/security.test.js` (`7/7` passing):
     - Prototype pollution & NoSQL `$ne`/`$where`/`__proto__`/dotted-key stripping (`sanitizeInputs`).
     - XSS `<script>` and SQL injection detection & sanitization (`hasAttackSignature`, `cleanString`).
     - HTTPS-only media policy, dangerous extension blocking (`.exe`, `.js`, `.html`, `.svg`), and `> 5MB` image rejection.
     - Magic-byte verification (`JPEG`, `PNG`, `MP4`), MIME matching, and UUID filename generation (`weapp_<uuid>.ext`).
     - `toPublicUser` and `serializeEntity` stripping of `email`, `phone`, `coins`, `passwordHash`, `creatorIp`, `opponentIp`, `deviceKey`, and `completionIdempotencyKey`.
     - JWT access token (`jti`, `tv`) vs. purpose-bound challenge tokens (`2fa_login`, `email_verified_proof`).
     - Server tampering rejection (`rejectSuspiciousPayload` rejecting `addCoins: 1000` with HTTP `400` and logging a `CLIENT_TAMPERING_REJECTED` audit event).
   - Result: **7/7 passed, 0 failed**.
3. **Backend Dependency Audit (`npm audit --prefix server`)**:
   - Result: **found 0 vulnerabilities**.
4. **Android JVM Security & API Unit Tests (`gradle :app:testDebugUnitTest --tests ...`)**:
   - Ran `PasswordSecurityTest`, `WeAppApiServiceTest`, `EmailVerificationTest`, `EfficiencyAndPaginationTest`, `ExampleUnitTest`, `GlobalCountriesTest`, and `PhoneVerificationTest`.
   - Verified 8-char/uppercase/digit password validation, HTTPS API URL normalization, absence of `emailVerified` bypass fields on profile update DTOs, and `VerifyTwoFactorRequest` / `LogoutRequest` / `WithdrawRequest` contracts.
   - Result: **BUILD SUCCESSFUL**. *(Note: `ExampleRobolectricTest` was excluded from the offline run because the sandbox blocks Maven Central downloads for Robolectric's runtime JAR.)*
5. **Android Full Build Verification (`compile_applet`)**:
   - Result: **Build succeeded - the applet is compiled**.
6. **Secret & Hygiene Scans**:
   - `grep -rnE "TODO|FIXME" server/src app/src firestore.rules` -> **0 matches**.
   - `grep -rnE "AIza|sk_live|sk_test|mongodb\+srv://|CLOUDINARY_API_SECRET=." server/src app/src` -> **0 hardcoded secrets**.

### 2. Before vs. After Database Rules Summary

- **Firebase Firestore Rules (`/firestore.rules`)**:
  - **Before:** No `/firestore.rules` existed in the repository; client SDK operations lacked zero-trust rules, field-level server immutability (`coins`, `emailVerified`, `plan`), cross-user privacy isolation, chat participant guards, and server-side block filtering.
  - **After:** Default deny (`match /{document=**} { allow read, write: if false; }`); `/users/{userId}` is strictly owner-only with immutable server-managed fields; `/public_profiles/{userId}` forbids storing `email`, `phone`, `coins`, `passwordHash`, or `blockedUsers`; `/posts/{postId}` and `/videos/{videoId}` require `isEmailVerified()` on creation, enforce length/HTTPS checks, and exclude blocked pairs (`isBlockedPair()`); `/chats/{chatId}/messages/{messageId}` restricts reads/writes strictly to `participantIds`; `/wallet_transactions`, `/withdraw_requests`, and `/security_audit_logs` deny all client writes.
- **MongoDB / Express API (`/server`)**:
  - **Before:** Permissive projections and partial route validation could leak PII/IP metadata or accept client-supplied balances/verification flags, and lacked rate limiters, JWT revocation, server-side block filtering across feeds/chats/games, magic-byte upload checks, and account export/deletion cleanup.
  - **After:** Every sensitive route enforces `requireAuth` (JWT `jti` + `tokenVersion` check), `requireEmailVerified` on publishing/withdrawals, `rejectSuspiciousPayload` on server-managed fields, `toPublicUser()`/`serializeEntity()` stripping PII and IP/device metadata, server-side `getBlockedUserIdsFor()` / `areUsersBlocked()` filtering, idempotent server-computed wallet ledgers, and atomic balance checks.
