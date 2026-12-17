# InkMotion 1.0.7 (v8) — Final Production Checklist (Simple Version)

> Easy words version. Tick boxes as you finish. App + server side is done — only Play Console items are left for you.

---

## 1. Ready — Done from our side

| # | Item | Status | Simple meaning |
|---|------|--------|----------------|
| 1 | App version | ✅ Done | `1.0.7`, versionCode `8` |
| 2 | Signed AAB | ✅ Done | `app/build/outputs/bundle/release/app-release.aab` |
| 3 | Unit tests | ✅ Done | 18/18 tests pass |
| 4 | Whiteboard style | ✅ Done | Every generated video uses the same clean style as Abraham Lincoln v2 demo |
| 5 | Highlight markers | ✅ Removed | No yellow highlight box / no dimming anywhere (old saved videos too) |
| 6 | Demos row fixed | ✅ Done | 2 demos only: History 3m: Lincoln + Photosynthesis (responsive layout) |
| 7 | First-launch Terms & Privacy consent | ✅ Done | User must tick "I agree" before using app |
| 8 | File & media permission prompt | ✅ Done | Asks nicely on first launch |
| 9 | How-to-use tour | ✅ Done | Coach marks point at real buttons (English + Hindi) |
| 10 | Account delete inside app | ✅ Done | Profile → Delete Account. Server endpoint live (401 without login) |
| 11 | Legal pages on website | ✅ Live | Privacy Policy, Terms, Account Deletion pages open (HTTP 200) |
| 12 | Cloud proxy server (Worker) | ✅ Live | `/health` returns OK |
| 13 | Secrets hidden | ✅ Verified | DeepSeek key, MongoDB link, RevenueCat secret, Supabase secret — none inside AAB |
| 14 | Database security | ✅ Done | Public RPC holes closed (checked in Supabase) |
| 15 | Purchase → seconds | ✅ Verified | Test purchase gave seconds instantly; 3-min video charged exactly 180 seconds |
| 16 | Reviewer demo account | ✅ Ready | `play.reviewer@primadex.online` confirmed, more than 1 hour demo time left |

---

## 2. You need to do in Play Console / RevenueCat

### 2.1 Upload build
- [ ] Upload `app-release.aab` to **Internal testing** first
- [ ] Add release notes (copy from below)
- [ ] Install from test link on a phone (not a license-tester account) and do one real-like purchase
- [ ] Promote Internal testing → **Production**

**Release notes (copy-paste, under 500 characters):**

```
What's new in 1.0.7:
• New cleaner whiteboard animation style for all videos
• Smarter layouts: 3-step flows, side panels, 2x2 grids and big visuals
• Real Wikipedia photos and portraits used more often
• Timeline Recap and Your Turn ending scenes
• More readable frames; moving highlight markers removed
• Fixed Demos bar layout on home screen
```

### 2.2 RevenueCat Dashboard (check once)
- [ ] Webhook URL is `https://inkmotion-api.primadex-online.workers.dev/v1/webhooks/revenuecat`
- [ ] Webhook **Authorization** value is exactly the same as `.env` → `REVENUECAT_WEBHOOK_SECRET`
- [ ] 3 products (`inkmotion_pack_15m`, `inkmotion_pack_35m`, `inkmotion_pack_60m`) are **Consumable**

### 2.3 Play Console — Store listing
- [ ] App icon 512×512 (already have)
- [ ] Feature graphic 1024×500 (see Part 3 below)
- [ ] 2–8 phone screenshots (see Part 3 below)
- [ ] App name, short description, full description (copy from `PLAYSTORE_PRODUCTION_GUIDE.md` Section 2)
- [ ] Category, tags, contact email, website `https://www.primadex.online`
- [ ] Privacy Policy URL: `https://www.primadex.online/inkmotion/privacy-policy`
- [ ] Account deletion URL: `https://www.primadex.online/inkmotion/account-deletion`

### 2.4 Play Console — App content (forms)
- [ ] Data Safety form
- [ ] Content rating questionnaire
- [ ] Target audience: 13+
- [ ] Ads: No | Financial / Health / Government / News: No
- [ ] App access: give demo account email + password (password only in Play Console, never in git)
- [ ] Photo & Video permission declaration (app lets user attach images/videos as reference)
- [ ] Managed publishing: your choice (ON = you press Publish after approval)

### 2.5 Play Console — Products
- [ ] 3 in-app products are **Active** at ₹49 / ₹99 / ₹149 (you already tested purchase earlier)

---

## 3. Screenshots & Feature Graphic — What to use

### Short answer
- **Phone screenshots = REAL app screenshots only.** Do not use AI pictures as screenshots — Google can reject.
- **Feature graphic (1024×500) = AI illustration is fine**, then add app name + tagline on top in Canva.

### A. Phone screenshots — take these 6–8 from the phone
Save each on a **1080×1920 (9:16)** canvas (screenshot in middle, small headline on top, soft blue/white background). Real phone is 1080×2400 (20:9) which is too tall for Play — put it on 9:16 canvas or crop.

| # | Screen to capture | Headline on top (suggested) |
|---|-------------------|------------------------------|
| 1 | Home chat showing a finished video card | "Type a topic. Get a whiteboard video." |
| 2 | Video frame from Lincoln v2 demo — 3-col-flow scene ("HUMBLE BEGINNINGS") | "Clean, classroom-style whiteboard scenes" |
| 3 | Video frame — map or real Wikipedia photo scene | "Real photos, maps & portraits" |
| 4 | Video frame — Timed Recap (timeline) or Your Turn scene | "Recap + question at the end" |
| 5 | AI writing/generating screen | "AI writes the script & scenes" |
| 6 | Demos menu (3 demo videos) | "Try ready-made demos first" |
| 7 | Plans sheet (15m / 35m / 60m packs) | "Simple packs. No monthly stress." |
| 8 | Coach-mark pointing tour overlay | "Guided tour in English + Hindi" |

Tip: In Canva → search "Play Store screenshot 1080x1920" → drop screenshot in the middle → type headline in bold → export PNG.

### B. Feature graphic 1024×500 — AI prompt (copy-paste)
Generate **without text** (text AI garbles letters), then add "InkMotion" + tagline in Canva.

**Prompt 1 — main recommendation:**
> Wide 1024x500 banner illustration for a whiteboard explainer video app. Clean warm off-white whiteboard background with a faint dot grid and subtle paper grain. Left side: a hand holding a black marker drawing a friendly doodle flow — lightbulb, book, rocket, trophy — connected by hand-drawn arrows. Right side: three small tidy storyboard cards showing a framed portrait photo card, a colorful world map, and a simple molecule diagram. Flat modern vector style. Bright accent colors only: royal blue #2563EB, red #DC2626, green #059669, purple #7C3AED, amber #D97706. Keep the center-top area mostly empty for a logo and tagline. No text, no letters, no numbers, no watermark. Crisp, high quality, generous spacing.

**Prompt 2 — alternative (more white space for text):**
> Wide 1024x500 horizontal banner for an AI whiteboard video maker app. Left half: charming flat vector illustration of a hand with a black maker pen drawing colorful doodles on a whiteboard — lightbulb, open book, globe, paper plane, star — with hand-drawn arrows. Right half: clean white empty space for title text. Soft off-white background, faint dot grid, accent palette royal blue #2563EB, red #DC2626, green #059669, purple #7C3AED, amber #D97706. Modern, friendly, minimal, lots of breathing room. No text, no letters, no watermark.

**Prompt 3 — optional Play Store promo banner (not required, for social media):**
> Square 1080x1080 illustration for a whiteboard explainer video app. A tablet on a desk showing a whiteboard scene with a hand drawing a world map and portrait card, surrounded by small icon bubbles: lightbulb, formula, molecule, timeline, book. Flat vector style, off-white paper background with dot grid, accent colors #2563EB #DC2626 #059669 #7C3AED #D97706, clean, bright, modern. No text, no letters, no watermark.

**After generating (simple steps):**
1. Open Canva → create custom size **1024 × 500** → upload AI image and fit full size.
2. Add text **"InkMotion"** (big, bold, dark navy `#111C2D`) and small line **"AI Whiteboard Explainers"** (or "Turn any topic into a whiteboard video").
3. Download as PNG. Done.

---

## 4. Final Answer — Can we publish?

**Yes — no technical problem found.** App, server, database security, payments sync and legal pages are checked and working.

Order to follow:
1. Upload `app-release.aab` (1.0.7, v8) to Internal testing → quick install + one test purchase.
2. Finish the checkboxes in Part 2 (listing, screenshots, feature graphic, forms, RevenueCat header).
3. Promote to Production → wait for review (1–7 days).
