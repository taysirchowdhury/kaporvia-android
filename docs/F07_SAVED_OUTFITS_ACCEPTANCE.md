# F07 — Saved outfit library acceptance

Run after F10 with F05/F06 fixtures retained. Automated verification uses isolated test data; actual device UI and live Supabase checks are separate.

1. Open Wardrobe → Outfit Studio → Saved outfits. The library is a full-height dialog with a scrollable card grid. Check real composition previews, titles, counts and close/back behavior. Empty account: show meaningful empty state.
2. Search case-insensitively by outfit title, garment name and multiple tokens. Unknown text shows no matching outfits. Clear the search; all return. Verify name ascending/descending and most/fewest pieces; titles tie-break deterministically.
3. Tap a card → Open in Studio. If a draft exists, cancel the replace confirmation first and verify it was preserved. Open again, confirm, and check coordinates, scale, rotation and layer order. Edit/save, reopen library and confirm the preview updates without a duplicate record.
4. Tap a card → Duplicate as new outfit. Confirm replacement if prompted; check the new draft title ending (copy), identical composition and no new record before saving. Save under a chosen title. Confirm independent outfit and membership UUIDs; modifying the copy must not change the original.
5. Tap a card → Delete outfit. Cancel first. Then confirm. Check the outfit and its membership tombstones in Supabase. Garments and other outfits must remain. If deleting the currently open outfit, the editor is cleared; an unrelated draft must be retained.
6. Remove a garment from the wardrobe; affected library previews/counts must reflect available pieces. A saved outfit with no active garments remains visible and deletable but cannot be duplicated until populated.
7. Disable Wi-Fi and mobile data while signed in. Open, search, duplicate, edit and delete saved outfits; save the duplicate, restart offline and check persistence. Reconnect and verify UUIDs and tombstones without duplicate cloud rows.
8. Test both themes, keyboard, small screen scroll, rotation, and a second account. No previous account's cards/photos should appear. Open library again after rotation (search and sort are dialog-local).

## Limits
- Uses cached garment photos and the existing resolution-independent canvas. Missing photos show existing canvas placeholders; no image export/background removal.
- Duplicate copies composition only, not record identity or rating/notes/occasion metadata. It becomes persistent only when Save outfit is pressed.
- The library shows name and piece-count sorts; server timestamps are not a reliable local modification-time ordering for unsynced drafts.
- Existing offline authorization expiry and revision-conflict policy are unchanged. Full-height dialog is an interim Studio entry point before final navigation refinement.
