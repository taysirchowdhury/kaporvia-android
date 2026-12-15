# F08 — Outfit ratings and notes

Manual acceptance is deferred until F10. Use existing saved outfits and actual photographs. Do not create mock production records.

1. Open Wardrobe → Outfit Studio → Saved outfits. Select an outfit → Ratings & notes. Set 4 stars and write a distinctive note; save. Reopen library and verify card rating and note preview; reopen feedback to see the full text.
2. Change to 5 stars and edit the note; save. Cancel another edit and confirm unchanged values. Clear rating separately; remove notes by clearing text. Both are optional. Reject more than 1,000 Unicode code points or null characters. Validate theme and font size.
3. Rate several outfits (including one unrated), search by note text and garment name, sort by highest rating, and enable the 4–5 stars filter. Confirm deterministic ties, unrated last and empty states.
4. Edit composition after rating and verify rating/notes survive. Duplicate an outfit and save the copy: no feedback copied. Delete an outfit: garment records remain. A stale feedback edit must not silently overwrite another feedback edit. A local composition edit does not overwrite feedback.
5. Disable network; update feedback, restart, reopen, reconnect and wait for no pending changes. Verify same outfit UUID in Supabase outfits, rating 1–5 or NULL, notes text or NULL, revision advances and outfit_items unchanged. Check other account cannot see the feedback. No new migration: existing schema already supports rating and notes.
6. Review failed sync status if a concurrent remote revision changes. No automatic conflict overwrite; dedicated conflict resolution remains outside current scope.

Automated suite: 46 unit and 36 instrumentation tests expected (82 total). Fake transport exercises round-trip, clearing and revision conflicts; it does not replace actual Supabase manual acceptance.
