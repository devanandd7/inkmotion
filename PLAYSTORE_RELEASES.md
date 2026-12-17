<!--
INSTRUCTIONS FOR FUTURE RELEASES (DO NOT EDIT OR DELETE EXISTING ENTRIES):
1. Whenever a new Play Store release (.aab) is created/uploaded, ONLY APPEND the new release entry at the bottom of this file (below the latest entry).
2. Do NOT modify, overwrite, or remove earlier release names or release notes above.
3. Keep each new entry in the same format: Release name, Track/Date, and Release notes.
-->

# Google Play Store Release Log

## Release: 1.0
- **Version Code:** `1`
- **Track:** Internal Testing
- **Date:** 2026-12-16
- **Release Notes:**
Initial internal testing release of InkMotion with offline Gemma 4 E2B, Supabase authentication, cloud DeepSeek AI support, and Google Play Billing integration.

## Release: 1.0.1
- **Version Code:** `2`
- **Track:** Internal Testing
- **Date:** 2026-12-16
- **Release Notes:**
Fixed release build startup crash caused by partial R8 package-scope optimization in WorkManagerInitializer.

## Release: 1.0.2
- **Version Code:** `3`
- **Track:** Internal Testing
- **Date:** 2026-12-16
- **Release Notes:**
Enforced pre-checkout RevenueCat user ID verification and added dual-layer instant billing verification (/v1/billing/sync) after Google Play purchase.

## Release: 1.0.3
- **Version Code:** `4`
- **Track:** Internal Testing
- **Date:** 2026-12-16
- **Release Notes:**
Activated live RevenueCat Android SDK configuration from REVENUECAT_INKMOTION_API_KEY and secured Cloudflare webhook authorization for Google Play Billing.

## Release: 1.0.4
- **Version Code:** `5`
- **Track:** Production (promote / upload)
- **Date:** 2026-12-17
- **Release Notes:**
Added first-launch Terms & Privacy consent, media permission prompt, and bilingual (English + Hindi) step-by-step onboarding guide. Added in-app account deletion, profile legal links, and hardened instant purchase-to-seconds sync with serialized wallet updates.

## Release: 1.0.5
- **Version Code:** `6`
- **Track:** Production (promote / upload)
- **Date:** 2026-12-17
- **Release Notes:**
Replaced slide onboarding with in-UI coach-mark pointing tour (spotlights real buttons with English + Hindi tips). Security hardening: removed DeepSeek API key and MongoDB credentials from release builds, disabled app data backup.

## Release: 1.0.6
- **Version Code:** `7`
- **Track:** Production (promote / upload)
- **Date:** 2026-12-17
- **Release Notes:**
Whiteboard animation upgrade: rectangular photo cards replace circular portrait frames, marker highlighter swipes replace oval circle highlights, natural hand travel and eased strokes, eraser wipe scene transitions, paper-grain background, higher-contrast text, subject-wise teaching structure for Math, Physics, Chemistry, Biology and History, and richer Wikipedia image/fact/source credit integration.

## Release: 1.0.7
- **Version Code:** `8`
- **Track:** Production (promote / upload)
- **Date:** 2026-12-18
- **Release Notes:**
Applied the Abraham Lincoln v2 storyboard style to every generated whiteboard video: airy 3-col-flow / 2-panel / 2x2-grid / wide-visual layout rotation, highlighter headline, fixed caption and callout colours, crisp short narration, real Wikipedia photo cards, Timeline Recap and Your Turn ending scenes. Removed the old highlight-beat markers completely. Added the 14-scene Lincoln v2 demo for comparison.
