# F10 — Travel packing lists

Baseline: `13147a6bdeb3785b52f5317e4aa27db6f6b19865` (F09 and unified navigation). This update is not accepted until the Android build, lint and regression suites pass. Comprehensive manual F06–F10 acceptance is deferred.

## Workflow

- Open Planner, select Packing lists, and choose New trip. The central Add menu also offers New trip.
- Enter a required name (1–120 characters), optional departure/return dates, and optional notes (up to 1000 characters). Dates are chosen from the system date picker and may be cleared. Return may not precede departure.
- Open a trip and choose Add clothing. Search the existing wardrobe by name, category or color and select multiple garments. Existing entries are excluded; re-selecting an existing item is idempotent.
- Mark garments packed/unpacked and observe the computed progress. Each trip has independent checklist state. Remove an entry without deleting clothing. Edit trip metadata or delete the trip with confirmation.
- Local writes persist in account-specific Room v6, use the existing outbox, and sync through the existing WorkManager/REST protocol. No new server migration is needed for the audited `packing_lists` and `packing_items` tables. Supabase policies, revisions and active-pair constraints remain authoritative.
- Local parent deletions archive dependent links atomically; remote parent tombstones reconcile on sync. Pending revision conflicts are retained rather than overwritten. Concurrent offline duplicate additions may temporarily appear in local data; the server rejects duplicate active pairs, the UI shows the conflict, and progress counts unique garments. Removing the redundant pending entry resolves that case. General revision-conflict resolution is still the existing shared sync behavior (pending changes retained, no automatic overwrite).

## Automated acceptance

Run `clean assembleDebug testDebugUnitTest lintDebug connectedDebugAndroidTest` on the standard 4 KB Android 15 test emulator. Expected inventory: 62 unit and 49 instrumentation tests (111 total), zero failures/skips/duplicates, no lint errors. These are targets, not pre-reported results. Room KSP generates `app/schemas/com.kaporvia.android.data.local.WardrobeDatabase/6.json` during the build; review and include that generated schema in the F10 commit. Never fabricate an identity hash. The migration test creates a real v5 database from the previously exported schema included as an androidTest asset, then opens it through Room v6. Tests also cover validation, owner isolation, stale editing, persistence, independent trips, deletion, upload/pull, lost response, revision conflicts and concurrent duplicate recovery.

## Manual acceptance (deferred)

Use only a dedicated test account and test emulator. Create two trips, add overlapping garments, pack one trip independently, search/filter the picker, update dates and notes, remove/re-add items, restart, toggle light/dark mode, verify offline edits reconnect and synchronize to a second test device. Verify deletion of a garment or a trip archives links while preserving unrelated wardrobe data. Test profile switch and F06–F09 workflows. Actual live Supabase behavior, appearance, accessibility and 16 KB compatibility are not yet certified.

Source rollback alone does not downgrade a Room v6 database. Preserve the original emulator and use a separate test emulator; do not run v5 on the upgraded v6 test database or wipe original application data.

## Automated verification results - December 8, 2026

- Clean Gradle build: successful.
- Unit tests: 62/62 passed.
- Instrumentation tests: 49/49 passed.
- Total automated tests: 111/111 passed.
- Failed, skipped or duplicate tests: 0.
- Android lint task: passed.
- Room schema v6: generated successfully by KSP.
- Room migration v5 to v6: automated tests passed.
- Test environment: Android 15, API 35, x86_64, standard 4 KB emulator.
- All 96 previous regression tests retained and passed.
- Comprehensive manual and live Supabase acceptance remain pending.
- Full 16 KB runtime compatibility remains unverified.
