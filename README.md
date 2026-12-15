# Kaporvia

Kaporvia is a native Android team project for organizing a wardrobe, planning outfits, and packing for trips. The app is written in Kotlin and uses Room for local storage and WorkManager for background synchronization.

## Travel packing

In Planner → Packing lists, create a trip, add garments from the wardrobe, and mark each garment packed or unpacked. Trips have independent packing progress. Removing an item from a packing list does not remove it from the wardrobe. The app keeps local changes pending if the network drops.

## Verification

The [December 8 acceptance report](https://github.com/taysirchowdhury/kaporvia-android/blob/fbbd6b29722c5c61e1913742b95405e18703b9aa/docs/F10_TRAVEL_PACKING_ACCEPTANCE.md#automated-verification-results---december-8-2026) records **111 automated tests passing** (62 unit and 49 instrumentation), including the Room v5-to-v6 migration, on an Android 15 emulator. Build and lint also passed. The report separates these checks from deferred manual device testing and live cloud-sync verification.

## Browse the work

- [Packing-list implementation](https://github.com/taysirchowdhury/kaporvia-android/commit/fbbd6b29722c5c61e1913742b95405e18703b9aa)
- [Wardrobe and offline-sync walkthrough](https://github.com/taysirchowdhury/kaporvia-android/blob/039725b/docs/F01_WARDROBE_ACCEPTANCE.md)
- [Packing-list acceptance report](https://github.com/taysirchowdhury/kaporvia-android/blob/fbbd6b29722c5c61e1913742b95405e18703b9aa/docs/F10_TRAVEL_PACKING_ACCEPTANCE.md)

These links point to fixed revisions of the Android coursework. This README does not represent a Play Store release.
