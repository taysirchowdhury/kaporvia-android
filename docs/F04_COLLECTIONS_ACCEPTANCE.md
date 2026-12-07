# F04 Seasonal Collections - acceptance guide

Status: implementation checkpoint; terminal verification first; run all runtime checks after F05. Keep the F01-F03 acceptance guides as regression tests. Do not merge into main before combined acceptance. Never clear app data to test a migration.

## 1. Terminal-only verification now

1. Keep the emulator and Android Studio closed. Apply the package from PowerShell using Apply-Collection-Feature.ps1 with the existing repository path.
2. Run Verify-Collection-Feature.ps1 with the repository path and existing JDK path. It compiles both APKs, runs local unit tests and Lint, checks schema history, and expects 21 passing unit tests. It does not start an emulator or execute instrumentation.
3. Confirm schema versions 1.json and 2.json match Git and 3.json contains five entities. Do not edit generated schema JSON manually. If a task fails, stop and save the full output. Do not commit yet.

## 2. Runtime setup after F05

1. Start Kaporvia_Test. Run the combined Gradle instrumentation suite and install the final APK with adb install -r (preserves app data). Use the existing F01 account on the same emulator.
2. Sign in online if necessary. Open Wardrobe; confirm your prior clothes, categories and photos remain. The migration from 2 to 3 must not delete existing items, images or pending changes. Old local DB versions must migrate through all steps automatically.
3. Create three QA garments through the plus button (use existing categories): QA-F04 Linen Shirt (blue), QA-F04 Jeans (navy), QA-F04 Coat (black). Add a photo to the shirt if available. Save each and wait until no pending changes. Keep your real clothes intact. Note the garment UUIDs in the Supabase clothing_items table.

## 3. Create, view and validate collections

1. Press Collections on the Wardrobe screen. If no collections exist, expect an empty state, 0 collections, and a New collection button. Do not expect sample collections.
2. Press New collection. Set Collection name to QA-F04 Summer and Season to Summer. Tick the QA-F04 Linen Shirt and QA-F04 Jeans checkboxes. Press Save. Expect one new collection tile, 2 pieces, both garment names, and a thumbnail if a cached photo is available.
3. Tap the collection tile. Confirm the name and season are prefilled and the same two checkboxes are selected. Cancel without editing. Go back to Wardrobe. Confirm the original garment count is unchanged.
4. Open Collections and create QA-F04 Travel; leave Season blank, tick QA-F04 Linen Shirt and QA-F04 Coat. Save. The same shirt can belong to both collections. Counts should be 2 pieces each.
5. Create QA-F04 Empty with no selected garments. Save. Expect 0 pieces, not a dummy photo.
6. Try a new collection with an empty name; expect validation error and no record. Cancel. Try `qa-f04 summer` with leading/trailing spaces; expect duplicate rejection. Cancel. Try a season longer than 40 characters; expect an invalid field error. Cancel.

## 4. Verify Supabase online

1. On the laptop, open the existing Supabase dashboard, Table Editor > seasonal_collections. Find QA-F04 Summer, Travel and Empty. Each row must have its own UUID, the current account user_id, correct title and season_label, revision >= 1 and deleted_at NULL. Record the Summer UUID and revision.
2. Open collection_items. Filter collection_id to the Summer UUID. Expect two active rows (deleted_at NULL), each referencing one of the correct clothing_item_id values. Record the membership UUIDs. Compare user_id with the collection and clothing user_id. Repeat for Travel and confirm the shirt UUID is reused, not duplicated in clothing_items. Empty has no active links.
3. Verify the application reports No pending changes. If pending remains, press Sync now once and inspect logs rather than clearing data.

## 5. Edit and remove membership

1. Tap Summer. Rename to QA-F04 Summer Edited, change season to Warm weather, uncheck Jeans, and check Coat. Save.
2. Check the collection tile and reopen. Expect shirt and coat selected, 2 pieces, new title and season. Travel stays unchanged. Wardrobe still contains all three garments.
3. Refresh seasonal_collections: UUID unchanged, revision increased and title changed. Refresh collection_items: old Jeans membership has deleted_at populated; Coat membership exists and has deleted_at NULL. The unchanged shirt link retains its UUID. There must be no duplicate active pair.
4. Open again, uncheck Coat and press Cancel. Reopen: Coat remains selected. No pending change should be created just by canceling.

## 6. Offline edit and durable outbox

1. In PowerShell set `$adb = "D:\AndroidDev\Sdk\platform-tools\adb.exe"`. Execute `& $adb -e shell svc wifi disable` and `& $adb -e shell svc data disable`. Verify Offline mode.
2. Create QA-F04 Offline, season Winter, selecting Coat. Save. Expect visible tile and pending changes. Edit Summer Edited to QA-F04 Offline Edit; uncheck Shirt and reselect Jeans. Save. On the laptop refresh Supabase: the new collection must not be present, the edited collection still shows the previous server values.
3. In PowerShell execute `& $adb -e shell am force-stop com.kaporvia.android`, then `& $adb -e shell am start -W -n "com.kaporvia.android/.MainActivity"`. While offline, open Collections again. Expect both offline changes and memberships preserved.
4. Restore emulator internet: `& $adb -e shell svc wifi enable` and `& $adb -e shell svc data enable`. Observe automatic reconnection, then pending changes. Use Sync now if necessary and record if required.
5. Refresh both Supabase tables. The offline collection and its Coat membership must now exist. The edited Summer record retains its UUID and increases its revision. Its membership set must match the current app; removed links are tombstones. Verify no duplicate active pairs and no lost garments.

## 7. Delete collections without deleting garments

1. Open QA-F04 Empty, press Delete, then Cancel. Check that the collection is still visible. Reopen it and confirm Delete. Expect it to disappear.
2. Delete QA-F04 Travel and confirm. Check the Wardrobe screen; all three QA garments must still be available. Refresh seasonal_collections and collection_items: Travel has deleted_at timestamp and its formerly active links have deleted_at timestamps. Clothing records are not deleted.
3. Delete QA-F04 Coat from Wardrobe. Open Collections; QA-F04 Offline should now show 0 pieces if Coat was its only garment. Check Supabase after sync: Coat and locally known active collection links are soft-deleted, not physically removed. Other garments and collections remain.

## 8. Account isolation, navigation and themes

1. Test Back to wardrobe, Android Back, bottom Wardrobe, Profile and Add buttons from Collections. Add opens the normal wardrobe editor. Verify collection counts are preserved across screen changes.
2. Toggle Appearance to Dark, inspect collection cards and editor. Switch back to Light. No unreadable text or inaccessible controls.
3. Sign out online. Sign into your second QA account. Open Collections: the first user's collections, garments and photos must not appear. Create a different QA collection in the second account; sign back into the original account and ensure it is not shown.
4. Run all F01-F03 manual acceptance tests and all instrumentation tests. Capture failed tests and screenshots of any defects, not every passing action.

## 9. Cleanup

Delete remaining QA-F04 collections and garments through the app. Do not delete real clothing, clear app data, or use SQL DELETE to bypass application tombstones. Check that no pending changes remain. Existing data and F01-F03 functionality must be intact.

## Scope limits

Collections use one representative cached clothing photo, not generated collages. Season is an optional free-text label. Membership edits are one local transaction but the server sync consists of separate revision-guarded REST writes, so multi-device concurrent conflicts may leave pending changes. A remotely archived parent/garment hides related memberships; no cross-device cascade guarantee is provided by this version. Full conflict resolution is deferred. The previous photo retention limitation still applies. All runtime and live Supabase acceptance remains pending until the combined phase.
