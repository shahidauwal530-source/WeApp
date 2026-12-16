# Security Summary

**Reviewed Files**: 48
**Issues Resolved**: 7

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Google Sign-In Audience & Email Check | `server/src/routes/auth.js` | 148 | Google ID token validation allowed tokens without an `azp` claim to skip audience matching and did not require `email_verified` before account lookup. | High | Fixed | Required at least one of `aud` or `azp` to match WeApp's configured Google client IDs, required `email_verified` before proceeding, and gated email-based account linking on verified emails. |
| Firebase Phone Token Binding | `server/src/routes/auth.js` | 632 | The phone verification endpoint accepted any valid project Firebase token without verifying that the token's `phone_number` matched the requested phone number. | High | Fixed | Normalized and verified `decoded.phone_number === phone` before authenticating or linking the phone account, and enforced deleted-account rejection. |
| Membership Upgrade Payment Gate | `server/src/routes/wallet.js` | 21 | Paid PRO/VIP plan upgrades defaulted to verified when the Paystack secret key was unset and lacked receipt replay protection. | High | Fixed | Failed closed with a server error when the payment gateway secret is unconfigured, required a valid payment reference, and recorded a unique idempotency key per reference to prevent replay coin minting. |
| Game Challenge Same-Device Farming | `server/src/routes/games.js` | 79 | Accepting a public coin challenge recorded device identifiers without blocking acceptance from the creator's own device. | Medium | Fixed | Rejected challenge acceptance when both the creator and opponent carry matching `X-Device-Key` headers. |
| Blocked User Live Interaction & Password Reset Sessions | `server/src/routes/live.js` | 55 | Live room viewer count updates did not check block status against the host, and password resets incremented token version without deactivating stored login sessions. | Medium | Fixed | Added bidirectional block validation on live viewer updates (`server/src/routes/live.js`) and marked all active login sessions inactive upon password reset (`server/src/routes/auth.js:1012`). |
| Profile Avatar Inline Data URL Policy | `server/src/routes/users.js` | 97 | Account registration and profile updates still permitted inline base64 data images alongside Cloudinary URLs. | Low | Fixed | Restricted avatar and cover media URLs in both `server/src/routes/users.js` and `server/src/routes/auth.js` to strict HTTPS URLs (`allowDataImage: false`). |
| Server Dependency Vulnerabilities | `server/package.json` | 19 | Transitive `mongodb` and `uuid` versions in lockfile carried known high/critical and moderate advisories. | High | Fixed | Updated `mongoose` (`^9.13.6`) and `firebase-admin` (`^14.7.0`) and refreshed `server/package-lock.json`; `npm audit` now reports 0 vulnerabilities. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| API Keys & Secrets | `.env.example` | All private secrets, database URIs, JWT secrets, Paystack keys, and Cloudinary API secrets are injected strictly via server environment variables (`process.env`) and never embedded in Android code or Git-tracked templates. |
| Authentication & Sessions | `server/src/middleware/auth.js` | Signs `HS256` session tokens (`30d`) with `jti` revocation tracking and `tokenVersion` invalidation on logout or password change, alongside brute-force login lockouts and optional email 2FA challenges. |
| Input Sanitization & Anti-Tampering | `server/src/middleware/sanitize.js` | Strips `$`-prefixed operator keys, `__proto__`/`constructor`/`prototype`, and dotted keys from body, query, and params; strips HTML/script/event handlers; blocks XSS/SQL patterns; and rejects client attempts to inject `coins`, `addCoins`, `emailVerified`, or `rankPoints`. |
| Media Upload Validation | `server/src/services/cloudinaryService.js` | Verifies JPEG, PNG, WebP, and MP4 binary magic bytes and declared MIME types, blocks `.exe`/`.js`/`.html`/`.svg`/`.apk`, enforces `5MB` image / `50MB` video limits, and assigns random `weapp_<uuid>` filenames on Cloudinary HTTPS. |
| Transport & Privacy Boundaries | `app/src/main/java/com/example/data/UserPreferencesDataStore.kt` | Enforces `https://` and `wss://` (`WeAppSocketManager.kt`), enables `cleartextTrafficPermitted="false"` and `allowBackup="false"` in Android manifest/network config, strips `email`/`phone`/`coins`/`passwordHash`/IPs from public API responses (`server/src/models/User.js`), and enforces Firestore owner/participant/block rules (`/firestore.rules`). |

## PoC Verification

### 1. Google Sign-In Foreign Audience & Unverified Email Rejection

#### Summary
| Field | Value |
|---|---|
| Issue Type | Insufficient Token Audience & Email Verification Check |
| Impact | High |
| Affected File | `server/src/routes/auth.js:148` |
| Test Scenario | `POST /api/auth/google` with an ID token issued for an unrelated OAuth client (missing `azp`, foreign `aud`) or `email_verified: false`. |

#### How It Was Fixed
Updated `verifyGoogleIdToken` so a token is accepted only when either `aud` or `azp` explicitly matches WeApp's configured Google client IDs, and rejected tokens whose `email_verified` claim is not true.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | ID token arrives at `POST /api/auth/google` (`server/src/routes/auth.js:464`) | Forwarded to `verifyGoogleIdToken` |
| 2 | `audOk || azpOk` evaluates false for foreign `aud` (`server/src/routes/auth.js:148-152`) | Throws audience error immediately |
| 3 | Catch handler maps error to HTTP `401 Unauthorized` | **Handled Safely** |

#### Conclusion
**Fix Verified** - Tokens from third-party Google apps or unverified email addresses can no longer sign in or link to existing WeApp accounts.

### 2. Firebase Phone Token Mismatch Rejection

#### Summary
| Field | Value |
|---|---|
| Issue Type | Missing Token-to-Phone Binding |
| Impact | High |
| Affected File | `server/src/routes/auth.js:632` |
| Test Scenario | `POST /api/auth/verify-phone-otp` submitting victim `phone` paired with a valid Firebase ID token belonging to a different account or unverified phone number. |

#### How It Was Fixed
Added strict comparison between normalized `decoded.phone_number` from the verified Firebase ID token and the normalized `phone` field in the request body.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Request arrives at `POST /api/auth/verify-phone-otp` (`server/src/routes/auth.js:615`) | Calls `verifyFirebaseIdTokenStrict` |
| 2 | `tokenPhone !== phone` or empty `tokenPhone` (`server/src/routes/auth.js:632-636`) | `verified` remains `false` |
| 3 | Reaches `if (!verified)` guard (`server/src/routes/auth.js:660`) | Returns HTTP `401 Phone verification failed` |

#### Conclusion
**Fix Verified** - A Firebase ID token can authenticate or link only the exact phone number certified inside that token.

### 3. Paystack Plan Upgrade Gateway Fail-Closed & Replay Prevention

#### Summary
| Field | Value |
|---|---|
| Issue Type | Missing Payment Verification Gate & Replay Prevention |
| Impact | High |
| Affected File | `server/src/routes/wallet.js:21` |
| Test Scenario | `POST /api/wallet/upgrade-plan` with `{ "plan": "VIP", "paystackReference": "ref_replayed_1" }` when `PAYSTACK_SECRET_KEY` is unset or when reusing a previously credited reference. |

#### How It Was Fixed
Removed the fail-open fallback when `PAYSTACK_SECRET_KEY` is absent (returning HTTP `503`), required a non-empty `paystackReference`, and enforced unique ledger deduplication using `idempotencyKey = "paystack_<reference>"`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Request enters `POST /api/wallet/upgrade-plan` (`server/src/routes/wallet.js:147`) | Cleans `paystackReference` and checks `WalletTransaction.exists({ idempotencyKey })` |
| 2 | Replayed reference matches existing record (`server/src/routes/wallet.js:155-158`) or unset key fails closed (`server/src/routes/wallet.js:23-28`) | Returns HTTP `409 Conflict` or `503 Service Unavailable` |
| 3 | Account `plan` and bonus coins are never updated without a fresh, verified receipt | **Handled Safely** |

#### Conclusion
**Fix Verified** - Users cannot obtain free PRO/VIP upgrades or replay a single payment receipt to mint duplicate bonus coins.

### 4. Same-Device Game Challenge Anti-Farming Check

#### Summary
| Field | Value |
|---|---|
| Issue Type | Insufficient Anti-Cheat Device Enforcement |
| Impact | Medium |
| Affected File | `server/src/routes/games.js:79` |
| Test Scenario | Second account on the same device (`X-Device-Key: dev_shared_1`) calls `POST /api/games/challenges/:challengeId/accept` on a challenge created by another account from `dev_shared_1`. |

#### How It Was Fixed
Added an explicit comparison between the stored `challenge.creatorDeviceKey` and the requester's `X-Device-Key` before allowing stake matching or challenge acceptance.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Authenticated user calls `/challenges/:challengeId/accept` (`server/src/routes/games.js:67`) | Loads challenge and extracts `oppDeviceKey` |
| 2 | `challenge.creatorDeviceKey === oppDeviceKey` evaluates true (`server/src/routes/games.js:79-82`) | Execution stops before coin stake debit or status update |
| 3 | Returns HTTP `403 Challenges cannot be accepted from the same device` | **Handled Safely** |

#### Conclusion
**Fix Verified** - Multiple accounts operating on the same device can no longer match each other's challenges to farm prize coins.

### 5. Automated Test & Audit Results
- **Backend Dependency Audit (`npm --prefix server audit`)**: `found 0 vulnerabilities` (critical MongoDB driver and moderate `uuid` advisories resolved).
- **Backend Syntax & Security Tests (`npm --prefix server run check && npm --prefix server test`)**: All 33 backend `.js` files passed syntax verification; 8/8 automated security tests passed (NoSQL/prototype stripping, XSS/SQLi & coin tampering rejection, upload magic-byte/extension/size validation, PII/IP stripping, and all patched route regression checks).
- **Android Unit & Security Tests (`./gradlew :app:testDebugUnitTest --tests "com.example.*"`)**: All unit tests passed (including `PasswordSecurityTest`, `EmailVerificationTest`, `PhoneVerificationTest`, `WeAppApiServiceTest`, and `wss://` / HTTPS host / upload / DTO privilege checks).
- **Android Compilation (`compile_applet`)**: Build succeeded cleanly.
