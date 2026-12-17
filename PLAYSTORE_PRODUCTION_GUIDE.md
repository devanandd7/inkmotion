# InkMotion — Google Play Production Release Guide

**App:** InkMotion — AI Whiteboard Video
**Package:** `com.primadex.drawingandstory`
**Developer:** Primadex (`primadex.online@gmail.com`)
**Release:** `1.0.6` (versionCode `7`)
**AAB:** `app/build/outputs/bundle/release/app-release.aab`
**Last updated:** 2026-12-17

---

## 0. What changed

### 1.0.6 (v7) — latest
- **Whiteboard animation upgrade:** circular portrait frame removed → hand-drawn **rectangular photo card** (rounded corners, soft shadow, left→right wipe); `circle_loop` oval highlights & TOC oval removed → translucent **marker highlighter swipe** + active-chapter accent bar + underline callouts.
- **Real whiteboard feel:** lifted-hand travel gaps between strokes, ease-in-out per stroke, tapered marker pressure, **eraser wipe scene transitions**, subtle paper grain + vignette background.
- **Contrast:** text auto-darkened for ≥4.5:1 contrast on white; pastel highlighter palette behind text (yellow/mint/sky/peach/pink); formula "equation card" frame.
- **Subject-wise structure:** Math / Physics / Chemistry / Biology / History / Geography teaching templates injected into AI storyboard prompts (Given→Formula→Steps→Answer, reactants→conditions→products, timeline/portrait/map, bioicons flow, etc.).
- **Wikipedia smart integration:** larger lead image (960px), Hindi Wikipedia grounding for Hindi voice, Wikipedia source credit footer in video, credits even when only text facts are grounded.

### 1.0.5 (v6)
- **In-UI coach-mark pointing tour** replaces the slide onboarding: dims the app, highlights the real
  UI element (spotlight) and shows a pointing info card in English + Hindi for: `≡` Menu, Wallet/Profile
  chip, `+` Files/Voice/Settings, Topic/Script input, AI Model selector, Mic/Send button, and a final
  plans/logout/delete-account card. Replayable from Profile → *How to use InkMotion*.
- **Security hardening:** release APK/AAB no longer embeds the DeepSeek API key or the MongoDB Atlas
  connection string (both are stripped from `BuildConfig` in release); `android:allowBackup="false"`.

### 1.0.4 (v5)
- First-launch **Terms & Privacy consent** dialog (blocking, explicit "I agree" checkbox).
- First-launch **File & Media permission** prompt (Android runtime permission request).
- **In-app Account Deletion** (Profile → Delete Account) wired to Cloudflare Worker `POST /v1/account/delete`.
- **Instant purchase → seconds credit**: serialized wallet sync (no overlapping requests), lifetime-granted
  based verification, single active billing operation, no stale-overwrite race.
- Profile sheet now links **Terms & Conditions**, **Privacy Policy**, **Delete Account**.
- Explicit startup state machine: `TERMS → PERMISSIONS → READY` (persisted in prefs, no hidden state).

---

## 0.1 Security hardening — required before Production

**Shipped in release build (done in 1.0.5):**
- Release build AndroidManifest: `allowBackup="false"` (auth session tokens are not backed up).
- Release `BuildConfig.DEEPSEEK_API_KEY = ""` and `BuildConfig.MONGODB_CLUSTER_INKMOTION_LOG_URL = ""`
  — these were extractable from v4/v5 APKs and MUST NOT ship again.
- Safe-to-ship client values (by design public): Supabase URL + `sb_publishable_...` key (protected by RLS),
  RevenueCat public Android SDK key (`goog_...`), Worker base URL.
- Server-only values (never in app): Supabase service-role/secret key, RevenueCat secret API key,
  RevenueCat webhook auth secret, DeepSeek admin keys.

**Rotate leaked credentials (were present in earlier test APKs v4 / v5):**
- [ ] DeepSeek platform → API Keys → delete old key, create new → update `.env` + Worker secret
      `DEEPSEEK_API_KEY` (or admin key in `inkmotion_api_keys`).
- [ ] MongoDB Atlas → Database Access → change password for the `inkmotionlogs001` cluster user →
      update `.env`. Direct device Mongo upload is disabled in release builds.

**CRITICAL database fix — run in Supabase SQL Editor (project `elnuqpygkubwwztvbcaq`):**
The public RPC functions (`grant_seconds`, `reserve_seconds`, `settle_seconds`) were executable by
`anon` / `authenticated` (PostgREST `/rest/v1/rpc/...` with the public key), which would let anyone
mint free Pro seconds. The Worker only uses `service_role`, so run:

```sql
revoke execute on function public.grant_seconds(uuid, bigint, text, text, text, text, text, timestamp with time zone, jsonb) from public, anon, authenticated;
revoke execute on function public.reserve_seconds(uuid, bigint, text, text, text, text, integer) from public, anon, authenticated;
revoke execute on function public.settle_seconds(uuid, text, bigint, integer, integer, numeric, integer, text, text) from public, anon, authenticated;
revoke execute on function public.handle_new_user() from public, anon, authenticated;
revoke execute on function public.rls_auto_enable() from public, anon, authenticated;
grant execute on function public.grant_seconds(uuid, bigint, text, text, text, text, text, timestamp with time zone, jsonb) to service_role;
grant execute on function public.reserve_seconds(uuid, bigint, text, text, text, text, integer) to service_role;
grant execute on function public.settle_seconds(uuid, text, bigint, integer, integer, numeric, integer, text, text) to service_role;
```

RLS on all `public` tables is enabled and write policies are restricted to own profile only — verified OK.

---

## 1. Backend / Billing — MUST DO before accepting real payments

### 1.1 Deploy the Cloudflare Worker (new `/v1/account/delete` endpoint)

Worker source is updated on the website branch `claude-ai-deepseek-website-change-for-inkmotion`
(`workers/inkmotion-api/src/index.ts`). Deploy it:

```bash
cd workers/inkmotion-api
npx wrangler login
npm run deploy
```

Or paste `workers/inkmotion-api/src/index.ts` into Cloudflare Dashboard → Workers & Pages →
`inkmotion-api` → Edit code → Deploy.

Verify after deploy:

```bash
curl https://inkmotion-api.primadex-online.workers.dev/health
# {"ok":true,"service":"inkmotion-api",...}

curl -X POST https://inkmotion-api.primadex-online.workers.dev/v1/account/delete \
  -H "Authorization: Bearer invalid" -H "Content-Type: application/json" -d '{}'
# {"error":"Unauthorized: invalid Supabase token"}  (HTTP 401)
```

### 1.2 Add RevenueCat Secret API Key to the Worker (for instant credit)

Right now the Worker has no `REVENUECAT_SECRET_API_KEY` binding, so `POST /v1/billing/sync`
returns `verified_via: "webhook_pending"` and credit depends only on the RevenueCat webhook.
Adding this secret lets `/v1/billing/sync` verify the purchase directly with RevenueCat and
grant seconds **immediately**, even if the webhook is delayed (idempotent via `grant_seconds`
dedupe — no double credit).

1. RevenueCat Dashboard → Project Settings → **API Keys** → copy **Secret API key** (`sk_...`).
2. Add it to the Worker (choose one):
   - CLI: `cd workers/inkmotion-api && npx wrangler secret put REVENUECAT_SECRET_API_KEY`
   - Dashboard: Workers & Pages → `inkmotion-api` → Settings → Variables and Secrets → Add secret
     name `REVENUECAT_SECRET_API_KEY`, paste `sk_...` value.

### 1.3 RevenueCat Dashboard checklist

- [ ] Products `inkmotion_pack_15m`, `inkmotion_pack_35m`, `inkmotion_pack_60m` exist and are
      attached to the matching Google Play product IDs.
- [ ] Each product type is set to **Consumable** (one-time consumable). This lets a user buy the
      same pack again. If set to non-consumable, repeat purchase shows "already owned".
- [ ] Offering / packages (optional) include the 3 packs.
- [ ] Webhook: RevenueCat → Integrations → Webhooks → URL
      `https://inkmotion-api.primadex-online.workers.dev/v1/webhooks/revenuecat`
      with the Authorization header value matching the Worker secret `REVENUECAT_WEBHOOK_AUTH`.
      (Already proven working — see ledger evidence below.)
- [ ] Access token auth header is enabled on the webhook.

### 1.4 Google Play Console — products & payments

- [ ] Payments profile / tax / bank details complete in Play Console.
- [ ] Monetize → Products → **In-app products**: create/activate:
  - `inkmotion_pack_15m` — ₹49 (Starter 15 Min)
  - `inkmotion_pack_35m` — ₹99 (Creator 35 Min)
  - `inkmotion_pack_60m` — ₹149 (Pro 1 Hour)
- [ ] All 3 products are **Active** and the Play Console prices match the in-app display.

### 1.5 Billing test status (already verified)

Supabase `credit_ledger` already shows a real Google Play test purchase successfully credited:

```
tx_type: purchase | delta: +900s | reference: GPA.3332-6060-5311-47610
description: RevenueCat NON_RENEWING_PURCHASE (inkmotion_pack_15m)
```

The user has also purchased all three packs (₹49 / ₹99 / ₹149) in internal testing.
Before production, verify once more after deploying the Worker update:

- [ ] Buy a pack → status message shows "✅ Payment verified! +900s added to your wallet".
- [ ] Profile/wallet chip immediately shows the new minutes (no app restart needed).
- [ ] Buy the **same pack twice** → both purchases credit (consumable works).
- [ ] **Restore** button → restores/credits any missing purchases.
- [ ] Failed generation refunds seconds (worker `/v1/ai/settle` failure path).

---

## 2. Play Console Store Listing (copy-paste)

### App name (max 30 characters)

**InkMotion: AI Whiteboard Video** (30 chars — exact limit)

Alternatives:
- `InkMotion AI Whiteboard` (23)
- `InkMotion – Whiteboard AI` (25)

### Short description (max 80 characters)

```
Turn any topic into an AI whiteboard explainer video in seconds.
```
(64 characters)

### Full description (max 4000 characters)

```
InkMotion turns any topic, script, or idea into an engaging whiteboard explainer video with AI-generated drawings, diagrams, and natural voice narration — right on your Android phone.

Create educational videos, study notes, teacher-style explanations, or social media clips in minutes. Just type a topic, speak it with your voice, or attach a script file, and InkMotion builds a complete storyboard with scenes, visuals, equations, maps, timelines, and narration.

TWO AI MODES
• Offline Gemma 4 E2B — runs completely on your device, works without internet, and is 100% free with unlimited local videos.
• Cloud DeepSeek Flash — a powerful cloud model for long-form, detailed whiteboard videos. Uses Pro Video seconds from your wallet.

HOW IT WORKS
1. Type a topic or paste a script, use the mic for voice input, or attach a .txt/.md/.json file.
2. Choose your AI model and video duration.
3. Tap send — InkMotion generates the storyboard, drawings, and voice-over.
4. Play the auto-generated whiteboard video, download it as MP4 to Movies/InkMotion, or share it with any app.

FEATURES
• AI storyboards with hand-drawn whiteboard animation
• Hindi and English voice narration (male and female voices)
• Diagrams, chemistry molecules, LaTeX formulas, timelines, country maps, portraits, and 8,000+ icons
• Offline TTS voices and local HD MP4 video export
• Voice narration, duration (30s–3m), and playback speed controls
• Chat history and saved creations
• Google Sign-In and Email/Password accounts
• Secure Google Play payments via UPI, cards, or Play balance

PRO VIDEO PACKS
• Starter 15 Minutes — ₹49 (900 seconds)
• Creator 35 Minutes — ₹99 (2,100 seconds)
• Pro 1 Hour — ₹149 (3,600 seconds)
Cloud DeepSeek video generations charge a minimum of 60 seconds per video. Failed generations are refunded automatically. Offline Gemma videos never use seconds.

PRIVACY & ACCOUNT
Your account data is stored securely with Supabase, and purchases are handled by Google Play. Read our Privacy Policy at https://www.primadex.online/inkmotion/privacy-policy and Terms & Conditions at https://www.primadex.online/inkmotion/terms. You can delete your account and data anytime in the app (Profile → Delete Account) or at https://www.primadex.online/inkmotion/account-deletion.

Note: AI-generated content may occasionally contain inaccuracies. Always review generated videos before sharing or teaching.

InkMotion is developed by Primadex.
```

### Category, tags, contact

- **App category:** Education (recommended) — alternative: Tools
- **Tags:** Education, Video, Productivity (choose closest available in Play Console)
- **Contact email (required):** `primadex.online@gmail.com`
- **Website:** `https://www.primadex.online`
- **Privacy Policy URL (required):** `https://www.primadex.online/inkmotion/privacy-policy`
- **Terms & Conditions URL:** `https://www.primadex.online/inkmotion/terms`
- **Account deletion URL (required):** `https://www.primadex.online/inkmotion/account-deletion`

All three legal URLs are live (HTTP 200) on `www.primadex.online`.

---

## 3. Graphics & Store Assets

| Asset | Required | Spec | Status |
|---|---|---|---|
| App icon | Yes | 512 × 512 px, 32-bit PNG/JPEG, ≤ 1 MB (no rounded corners) | Uploaded by you (512×512) |
| Feature graphic | Yes | 1024 × 500 px, PNG/JPEG, ≤ 15 MB | **To upload** |
| Phone screenshots | Yes | 16:9 or 9:16, 320–3840 px, min 2, max 8 (no alpha) | **To upload** (capture from app: onboarding, composer, generated video, Pro plans sheet, profile) |
| 7"/10" tablet screenshots | Optional | Same ratios | Optional |
| Promotional video | Optional | YouTube URL, 30s–2m | Optional |

---

## 4. Data Safety Form (Play Console → Policy → App content → Data safety)

**Does your app collect or share any of the required user data types?** → **Yes**

| Data type | Collected | Shared | Purposes |
|---|---|---|---|
| Personal info → Email address | Yes (required) | No | App functionality, Account management, Fraud prevention & security |
| Personal info → Name | Yes (Google sign-in / signup) | No | App functionality, Account management |
| Personal info → User IDs (Supabase UUID, RevenueCat app user ID) | Yes (required) | No | App functionality, Fraud prevention & security |
| Financial info → Purchase history (product ID, Play order/transaction ID, status) | Yes | No | App functionality (processed by Google Play & RevenueCat) |
| Location → Approximate location | Yes (optional — only if permission granted; coarse region/timezone for crash diagnostics) | No | Analytics |
| App activity → Other actions (feature usage counts, AI generation logs) | Yes | No | App functionality, Analytics |
| App activity → Other user-generated content (prompts sent to Cloud DeepSeek) | Yes | Yes — sent to our AI processor (DeepSeek API) | App functionality |
| App info & performance → Crash logs, Diagnostics (device model, Android version, app version, latency) | Yes | No | Analytics, App functionality |
| Device or other IDs → App install ID (random UUID) | Yes | No | App functionality, Analytics, Fraud prevention |
| Photos and videos | No | No | Media permissions are only used locally on-device to manage/share your exported videos |

- **Is all of the user data encrypted in transit?** → **Yes**
- **Do you provide a way for users to request that their data is deleted?** → **Yes** →
  `https://www.primadex.online/inkmotion/account-deletion` (plus in-app Profile → Delete Account)
- **Is data sold or used for advertising?** → **No** (no ads SDK, no Advertising ID)
- **Data collected is required / optional** as noted above (Location optional; everything else required for login/cloud features).

Processors: Supabase (auth/DB), Cloudflare (Worker proxy), RevenueCat + Google Play (billing),
DeepSeek (cloud AI generation), MongoDB Atlas (monthly app diagnostics).

---

## 5. App Content Declarations

- **App access:** *All functionality requires sign-in* → add demo credentials in Play Console
  (see Section 6).
- **Ads:** No, the app does **not** contain ads.
- **Content rating (IARC questionnaire):** Category Reference/Education; answer honestly:
  No violence / sexual content / profanity / gambling / drugs / alcohol. App contains
  AI-generated educational content that users can create and share — declare user-generated/
  AI content honestly. Expected rating: 3+ / Everyone (final rating comes from IARC).
- **Target audience:** **13+** (Terms require 13+). Do **not** select under-13 / Families.
- **Financial features:** No (only Google Play Billing).
- **Health apps:** No. **Government apps:** No. **News apps:** No.
- **Data deletion URL:** `https://www.primadex.online/inkmotion/account-deletion`
- **Photo and video permissions declaration** (required because manifest declares
  `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`):
  - Core use case: managing and sharing the user's own exported whiteboard videos and letting
    them select local files/media. The app does **not** upload photos or videos.
  - Complete the declaration; if Play rejects any part of it, the alternative is removing the
    broad media permissions (file import uses the system document picker and export uses
    MediaStore, which need no permission).

---

## 6. Demo Review Account (App Access)

For Google reviewers, an email/password account is required because the app requires login.

Do **not** commit the demo password to this public repo. Recommended setup:

1. Create a dedicated demo account (either sign up inside the InkMotion app with a strong
   password and verify the email, or create it in Supabase Dashboard → Authentication → Users).
2. Optionally give it demo Pro seconds so reviewers can test Cloud DeepSeek. In Supabase SQL
   Editor (project `elnuqpygkubwwztvbcaq`), replace `<DEMO_USER_UUID>`:

```sql
SELECT public.grant_seconds(
  '<DEMO_USER_UUID>'::uuid,
  900,
  'demo_grant',
  'play_reviewer_demo_2026',
  'Play Store reviewer demo quota',
  'demo',
  'active',
  NULL,
  '{"source":"play_store_review_setup"}'::jsonb
);
```

3. In Play Console → App content → **App access** → *All or some functionality is restricted*
   → provide the demo email + password (kept only in Play Console, not in git) and note:
   "InkMotion requires sign-in. Use the demo account above. Offline Gemma 4 E2B videos are
   free; Cloud DeepSeek uses the 900 demo seconds. Pro packs are purchasable via Google Play."

> Note: an unconfirmed auth user `play.reviewer@primadex.online` was created during setup
> (0 seconds, email not confirmed). Either confirm it in Supabase Dashboard, set a new
> password for it, and run the `grant_seconds` SQL above with its UUID, or delete it and
> create a fresh demo account.

---

## 7. Testing → Production (Play Console process)

1. **Organizational account:** No 12-testers / 14-days closed-testing requirement. You can go
   from Internal testing directly to Production.
2. **New AAB required here:** Code changed since 1.0.3 (versionCode 4), so upload the new
   `app-release.aab` (`versionCode 5`, `versionName 1.0.4`).
   - *Promote vs new upload:* Promote the existing release only if the `.aab` is unchanged.
     Since we bumped `versionCode` to 5 and added consent/onboarding/account-deletion/billing
     hardening, upload the **new** AAB.
3. **Internal testing:** Create a new release on Internal testing track, upload AAB, add release
   notes, roll out. Install via the opt-in link and verify all checks in Section 8 (use a
   non-license-tester Google account for a real-like purchase check).
4. **Promote to Production:** Testing → Internal testing → release menu → **Promote release →
   Production**. Complete the Store listing, App content and Pricing steps if Play asks.
5. **Review:** Play review usually takes **1–7 days** for a new app.
   - Optional: **Publishing overview → Managed publishing ON** to hold the approved release
     until you press "Publish".
6. **Tester list / License testing:** You do not need to remove tester emails. But if your
   account is in **License testing**, Play Billing shows a **test card** instead of real
   UPI/payment. To test like a real user: use a different Google account (not in tester list
   or license testing) or leave the testing program, uninstall, clear Play Store cache and
   reinstall. Also ensure the Production `versionCode` ≥ any Internal testing `versionCode`.
7. **Release notes (Play Console, ≤ 500 chars):**

```
What's new in 1.0.4:
• New first-launch Terms & Privacy consent
• Bilingual (English + Hindi) step-by-step onboarding guide
• Media permission prompt at app start
• Faster, more reliable purchase-to-seconds credit
• In-app Account Deletion + profile legal links
```

---

## 8. Pre-Production Checklist

### Build & signing
- [x] `versionCode` = 7, `versionName` = "1.0.6"
- [x] Signed release AAB built with upload keystore (`keystore.properties` + `keystores/inkmotion-upload.jks`)
- [x] `PLAYSTORE_RELEASES.md` updated (append-only)
- [ ] Upload new AAB to Internal testing

### App UX / legal
- [x] Terms & Privacy consent on first launch (blocking, explicit checkbox)
- [x] English + Hindi in-UI coach-mark pointing tour (replayable from Profile)
- [x] Media permission dialog on first launch + runtime request
- [x] Profile links: Terms, Privacy, How to use, Delete Account, Sign Out
- [x] In-app Account Deletion flow (needs Worker 1.1 deployed)
- [x] Privacy Policy / Terms / Account Deletion pages live on primadex.online

### Store listing
- [ ] App icon 512×512 uploaded (you have this)
- [ ] Feature graphic 1024×500 uploaded
- [ ] 2–8 phone screenshots uploaded (no alpha)
- [ ] App name / short / full description pasted
- [ ] Category, tags, contact email, website set
- [ ] Privacy Policy URL + Account deletion URL set

### Play Console declarations
- [ ] Data Safety form submitted
- [ ] Content rating (IARC) completed
- [ ] Target audience 13+ set
- [ ] Ads = No; Financial/Health/Government/News = No
- [ ] App access demo credentials provided (Section 6)
- [ ] Photo & Video permissions declaration completed
- [ ] Managed publishing setting chosen

### Billing / backend (critical)
- [x] Worker deployed with `/v1/account/delete` (Section 1.1)
- [x] `REVENUECAT_SECRET_API_KEY` secret added to Worker & verified (`verified_via: "revenuecat_api"`)
- [ ] Supabase RPC privilege fix SQL run (Section 0.1) **← CRITICAL**
- [ ] DeepSeek API key + MongoDB Atlas password rotated (Section 0.1)
- [ ] RevenueCat: 3 products → **Consumable**, webhook URL + Authorization header verified
- [ ] Play Console: 3 in-app products Active at ₹49 / ₹99 / ₹149
- [ ] Test purchase (each pack) → seconds appear instantly in wallet
- [ ] Repeat purchase of same pack → credits again
- [ ] Restore purchases works
- [ ] Delete Account works (test on a throwaway account)
- [ ] Worker `/health` returns ok; `/v1/account/delete` returns 401 without token

---

## 9. Post-Release Verification (after production goes live)

1. Install from Play Store using a **non-tester** Google account.
2. Sign in → complete Terms → Permissions → Onboarding → generate a video.
3. Buy ₹49 pack with real UPI/card → confirm:
   - Play receipt received
   - App shows "✅ Payment verified! +900s added to your wallet" within ~1–3 seconds
   - Supabase: `credit_ledger` has new row `purchase` + `user_wallets.seconds_balance` increased
   - RevenueCat: customer has `non_subscriptions.inkmotion_pack_15m`
4. Test Profile → Delete Account on a throwaway account → Supabase auth user + public rows gone.
5. Monitor Crash/ANR in Play Console and Worker logs for 24–48h; roll out staged if desired.
