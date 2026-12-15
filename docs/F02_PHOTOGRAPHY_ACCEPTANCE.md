# F02 — Clothing photography acceptance

Baseline: 039725b (verified F01). Existing Room schema v2 and deployed private `wardrobe-photos` bucket are unchanged. No new dependencies. Camera uses Android's delegated camera and FileProvider; gallery uses AndroidX Photo Picker. Selected pictures are normalized to JPEG with maximum edge 1600 px, output <=2 MiB, input <=32 MiB, and source metadata is not copied. App-private no-backup storage is owner/item scoped; it is not a separately encrypted image vault. Photo choice is committed only when the clothing form is saved. An unsaved dialog can be lost on process death/activity recreation; no saved clothing is lost. Use a new QA item rather than deleting original clothing.

## Automated tests
Run Verify-Photo-Feature.ps1 with the project root, JDK and Android SDK arguments. Expect 36 passing tests (14 unit, 22 instrumentation), including 3 new row/object-sync tests, 2 codec tests and 2 policy tests. Check both build and install success. These tests use simulated object/row transports; they are not live Supabase tests.

## 1. Prepare test images
1. Start Kaporvia_Test (only one emulator). Keep the laptop internet available.
2. On the emulator open Camera, take two different test pictures, accept any device camera prompts, then return to Kaporvia. Alternatively transfer two non-sensitive JPEG/PNG pictures via Android Studio Device Explorer or emulator file drag/drop. The Android system photo picker should list them in Photos/Albums. If imported files do not appear, take test images with the emulator camera instead.
3. Sign in to the existing account. Confirm original F01 items and categories appear. Do not clear app data.

## 2. Gallery/create/preview/cancel
1. Tap +. Select an existing category (create one first if none exist). At the top of the editor tap Gallery, select the first picture, then check the preview. If photo picker has no photos, use Camera instead or prepare images as above.
2. Enter name `QA-F02 Photo Shirt`, select category, tap Choose color swatch, choose Blue, add optional brand/notes. The Color field should show Blue; no hexadecimal text entry is required. Save.
3. Verify a real picture is visible on the new card and count increases by one. Reopen the card; verify preview and values. Tap Gallery, pick the other image, then Cancel the editor (not Save). Reopen: original picture should remain.
4. Wait for No pending changes; press Sync now if needed. Record whether automatic sync worked. No pending alone is not proof; verify cloud below.

## 3. Live Supabase object/reference
1. Open Supabase dashboard -> Table Editor -> public.clothing_items. Filter name `QA-F02 Photo Shirt`. Copy `id`, `user_id`, `photo_storage_path`, `revision` for comparison; path must be `<user UUID>/<clothing UUID>/<photo UUID>.jpg`.
2. Open Storage -> Buckets -> wardrobe-photos. Confirm bucket is private. Open the folder named user_id, then the item id folder, then the exact jpg filename. Open/preview it (admin dashboard access is expected); check correct picture and size <=2 MiB. Keep the path and revision for replacement verification.
3. Optional read-only SQL: SELECT id,user_id,name,photo_storage_path,revision,deleted_at FROM public.clothing_items WHERE name LIKE 'QA-F02%' ORDER BY created_at DESC;

## 4. Camera / replace / cancel
1. Tap the QA card, tap Camera, capture a new image in the external camera app and confirm the capture. Verify preview appears. Save.
2. Confirm new picture on card. Wait for sync and refresh Supabase row. Same item id, increased revision and different photo_storage_path; Storage should contain the new object. Old object retention is intentional at this stage (safe orphan cleanup deferred). Reopen card, verify new preview.
3. Tap Camera again, then Back/cancel without taking a picture. Verify existing image remains; Cancel editor. No extra row/object should be published.

## 5. Offline photo creation and restoration
1. In PowerShell set $adb = 'D:\AndroidDev\Sdk\platform-tools\adb.exe'. Run & $adb -e shell svc wifi disable; then & $adb -e shell svc data disable.
2. In Kaporvia verify Offline mode (restart if needed). Tap +, select a category, enter `QA-F02 Offline Photo`, choose a picture already on emulator from Gallery or use Camera, Save.
3. Verify image and item are visible immediately. In Supabase from laptop verify row does not exist yet. Do not press Sync now offline.
4. Run & $adb -e shell am force-stop com.kaporvia.android; then & $adb -e shell am start -W -n 'com.kaporvia.android/.MainActivity'. Both test pictures should remain visible offline. Open the offline item's editor to verify its preview, change the name to `QA-F02 Offline Photo Updated`, Save. Verify no cloud row yet.
5. Run & $adb -e shell svc wifi enable; then & $adb -e shell svc data enable. Observe automatic reconnect/sync. If needed use Reconnect or Sync now, noting manual fallback. Refresh Supabase; offline item exists with updated name and matching non-null path. Verify the exact object exists under correct UUID folder. Count must be unchanged from local and no duplicate rows.

## 6. Download on cache miss
1. Only perform this on the QA item after successful sync and after confirming the actual server object is present. Do not delete Room DB, tokens, other local files or clear app data.
2. Force-stop app. Set $photo to the exact `photo_storage_path` from the QA row; verify it matches `^[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\.jpg$` and the QA item UUID. Run & $adb -e shell run-as com.kaporvia.android ls "no_backup/wardrobe-photos/$photo". Only if it lists that exact file, run & $adb -e shell run-as com.kaporvia.android rm "no_backup/wardrobe-photos/$photo". Do not use recursive rm.
3. Relaunch online, press Sync now if needed. Photo should reappear. Repeat ls; it should exist again. Turn internet off and restart to verify restored photo persists. Restore internet.

## 7. Remove photo and delete item
1. Tap QA-F02 Photo Shirt. Tap Remove photo, verify preview clears. Cancel: saved picture stays. Reopen, tap Remove photo, Save. Verify placeholder returns. After sync, photo_storage_path must be NULL, original item id unchanged, revision increased. The old private object may remain; this is a known storage-retention limitation, not a public URL.
2. Reattach a photo to the same QA item, Save, sync, then delete it using the confirmation. The card disappears, row remains with deleted_at non-NULL and photo_storage_path NULL. Repeat for QA-F02 Offline Photo Updated, including offline deletion if desired. Original F01 clothing must remain.

## 8. Account / theme / failure regressions
1. Verify photos and dialogs in Light and Dark modes. Editor surface should use theme surface rather than purple. Check scrolling with keyboard and long notes. Check swatch selection and custom color name entry; manually changing color name clears stale swatch on Save.
2. Verify an invalid/unsupported image cannot be saved as a photo, if available in picker; otherwise rely on automated codec test. Cancel gallery with Back; existing photo remains.
3. Sign out, sign in to existing QA account B. Account A photos/records must not appear. Create one QA photo in B; switch to A and verify it is not visible. Do not publish credentials or personal photos in Git.
4. Verify the public URL is not accessible without authorization. From laptop open `https://<project-ref>.supabase.co/storage/v1/object/public/wardrobe-photos/<exact-QA-path>` in a private browser tab. An error is expected; no image bytes. Dashboard admin preview does not prove public access.
5. Sign back into original account; confirm F01 data and previously retained photos. If sync fails, keep local data; run & $adb -e logcat -d -s 'KaporviaSync:V' 'KaporviaNet:V' '*:S' | Select-Object -Last 100. Redact UUIDs and personal data before sharing.

## Known limits
Old objects and unreferenced local files are retained rather than destructively deleted before metadata acknowledgement. Safe orphan cleanup and a conflict-resolution UI remain future work, including storage quota maintenance before public release. WorkManager is eventual, not instant. On process recreation while camera/picker is open, reopen editor and choose again. No extra permissions, public bucket, privileged key or destructive DB migration are introduced.
