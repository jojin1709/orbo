# Orbo Services - Play-compatible layer (microG-style) - design + feasibility

**Status (2026-12-30): design note only. Nothing here is implemented or
verified.** Written after a request for "a microG of our own so people can use
Play Store / YouTube". Read this before deciding whether to fund the work.

## Short answer

A working microG replacement cannot be added to the launcher and cannot be
built in one step. microG is a community reimplementation of Google Play
services (GMS) that has taken more than a decade, and even it cannot pass
Google Play Integrity (hardware-backed attestation) - banking apps and some
Google apps deliberately refuse it. Play Store and YouTube are Google's
proprietary apps: Orbo cannot bundle or redistribute them, and using them
means accepting Google's terms and sending data to Google.

What a real "Orbo Services" layer needs:

1. **OS-level signature spoofing.** Apps check that the package
   `com.google.android.gms` is signed by Google. Only an OS build we control
   can let our own service app (signed with the Orbo OS key) present Google's
   signature to those checks. That is a PackageManager patch in the OS source
   tree - possible only in **Stage 7b** (needs a Linux builder with >=32 GB
   RAM / >=400 GB disk; see [`PLAN.md`](PLAN.md)).
2. **A system app that reimplements the Play services surface.** Installed
   under the package name `com.google.android.gms` as a privileged system app,
   implementing the AIDL service interfaces that the Play services client
   libraries bundled inside third-party apps bind to: availability checks,
   sign-in / OAuth token brokering against a real Google account, check-in and
   push (GCM/FCM) transport, location providers, licensing, etc. This is the
   bulk of the work and depends on Google's private server protocols.
3. **The user's own Google apps.** Play Store / YouTube APKs would have to be
   installed by the user from their own Google account/device. They are not
   part of this repo and never go into git or the installer catalog.
4. **A privacy and policy decision.** Today Orbo promises "no GMS" in
   `ECOSYSTEM.md`, `README.md`, the website and every app's About screen. An
   optional Play-compatible layer changes that promise for users who turn it
   on: Play Store, YouTube and Google's endpoints receive device and account
   data that Orbo cannot police or strip. Orbo's own apps would still never
   require it.

## What is realistic when

| Step | What | Needs | Verifiable here? |
| :--- | :--- | :--- | :--- |
| S0 | **Compatibility probe** - a small test-only APK (no GMS dependency, uses `PackageManager` + reflection) that reports whether the device has a `com.google.android.gms` package, its version, declared services, and whether the OS accepts a spoofed signature. Baseline on `orbo-test`: no GMS, no spoofing. | Nothing new | Yes, on `orbo-test` today |
| S1 | **Signature-spoofing OS patch** - PackageManager trusts a system-configured "fake signature" for packages listed in a config file, so our `com.google.android.gms` app passes Google-signature checks. | Stage 7b OS source tree + Linux builder | Only after 7b exists; no OS build exists yet |
| S2 | **Orbo Services skeleton** - privileged system app under `com.google.android.gms`, own key + fake-signature declaration, minimal consent/settings UI, stub services. S0 probe then reports "compatible service present" on our OS build. | S1 + 7b image | No (needs S1) |
| S3 | **Core compatibility** - availability checks, sign-in/OAuth with user consent, check-in, push registration/receive, location provider. Hardest part; Google's server protocols are not documented. | S2 | No; long multi-stage effort |
| S4 | **Play Store / YouTube bring-your-own-APK test** - the user installs the apps from their own account; record what works and what does not. Play Integrity-protected features (banking apps, some newer Google features) will still refuse; microG has the same limit and we must not claim otherwise. | S3 + a real 7b device | No |
| S5 | **Privacy/policy update** - opt-in only, off by default, docs + website updated: "no GMS by default; optional compatibility layer". Core apps never depend on it. | Before any release that ships S2+ | Docs work only |

## Recommended order

1. Keep Orbo's own apps and the default OS **Google-free**: Orbo Store, Orbo
   apps and the open web remain the supported path.
2. Treat the Play-compatible layer as a separate, opt-in Stage 8 after
   Stage 7b exists (a booting Orbo OS build). Start with S0 (probe) and S1
   (spoofing patch) on the OS tree; S2-S4 only after that works.
3. Never bundle Google APKs, never add GMS libraries to Orbo app dependencies,
   never claim Play Integrity-protected apps work.

## Decisions to take first

- **D-S1:** Is an opt-in Play-compatible layer wanted at all, given it changes
  the "no GMS" promise and needs a Linux builder for Stage 7b?
- **D-S2:** If yes, is the scope acceptable: own implementation only, no
  Google binaries in the repo, apps installed by the user, best-effort only
  (Play Integrity apps may refuse)?
