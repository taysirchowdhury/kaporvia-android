# F09 — Calendar and reminders

Manual acceptance deferred until F10. Use existing saved outfits and actual data.

1. Open Planner from the bottom navigation. Browse months, leap February, year boundaries, select days. Choose a saved outfit and note. The calendar marks planned days; upcoming plans are chronological. One active plan per date matches the existing Supabase unique index. Select a planned date to edit or delete it.
2. Change the scheduled date, outfit and note. Cancel another edit. Reject a duplicate date, invalid note and a reminder in the past or after the wear date. Delete a plan and confirm outfit remains. Deleting an outfit locally archives its known plans; a remotely archived outfit is shown as unavailable and cannot trigger its reminder.
3. Set reminder for a future time a few minutes ahead. Grant notification permission using the planner button. Return to home or leave the app normally (do not force-stop). Check the generic Kaporvia notification appears and opens the app. Repeat with network disconnected. Android WorkManager is best-effort, not an exact alarm; delays are possible. Deny permissions and check plan still saves, with prompt to enable notifications. Re-enable permissions in Android settings. Expired reminders are not recreated. Check edits and deletion cancel obsolete work; sign-out cancels owner-tagged work.
4. Offline create/edit/delete, restart, reconnect. Verify calendar_plans records in Supabase (same UUID, outfit_id, wear_date, note, reminder_enabled, reminder_at, revision, deleted_at). Check other account cannot see plans. For timezone changes reminder_at stays an absolute instant; the displayed time uses the device zone.
5. Compare dark/light themes, calendar touch targets and empty states. Check planner list after rotation. Upcoming list shows first 50 plans, other dates via calendar.

Automated suite: 56 unit and 40 instrumentation tests passed (96 total), including actual delayed work scheduling, replacement and cancellation for an isolated test owner. Room v5 adds calendar_plans without changing historical schemas. Fake transport verifies protocol, not a live cloud session. Notification delivery, runtime permission behavior and OEM battery restrictions require real device/emulator acceptance. Local reminder worker checks persisted owner and current plan/outfit and shows no private details; it does not contact Supabase and cannot discover a remote deletion until local sync. A notification already delivered cannot be recalled from another device instantly. Delivery after Android force-stop is not guaranteed until app relaunch.

## Navigation integration and verification

- Bottom navigation: Wardrobe | Studio | Add | Planner | Profile.
- Wardrobe retains All clothing and Collections.
- Original light and dark appearance retained.
- Clean build and lint verification passed on December 8, 2026.
- 56 unit tests and 40 instrumentation tests passed in the integrated original project.
- Instrumentation environment: Android 15, API 35, x86_64, standard 4 KB system image.
- Zero lint errors.
- Comprehensive manual acceptance and live Supabase verification remain deferred until F10.
- Full 16 KB runtime compatibility remains unverified.
