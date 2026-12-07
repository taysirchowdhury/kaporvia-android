# F05.2 — Studio visual polish

This is a drawing/resource-only refinement on top of F05.1 (baseline commit dda8095 plus uncommitted F05/F05.1). No gestures, history logic, storage, sync, schemas, strings or navigation are changed. The existing controller owns enabled/disabled state; selectors make it visible. Remove acts on a selected garment in the draft, not on the garment in Wardrobe.

## Verification

Run Verify-Studio-Polish.ps1 with ProjectRoot, JavaHome and AndroidSdk and the Kaporvia_Test emulator booted. Expected existing suite: 31 unit and 32 instrumentation tests. Room schemas 1–4 must be unchanged. The script installs without clearing data. No new automated tests are claimed for this visual-only change.

## Quick manual acceptance

1. Open Studio, choose New outfit (confirm discarding a draft only if appropriate). Inspect the empty canvas: rounded corners, subtle grid, centered hanger and existing instruction. The top section still scrolls as before. Undo, Redo, Remove are muted and inactive. Repeat in light and dark mode.
2. Add a QA garment. Undo and Remove should become active when history and selection exist. Redo stays muted. Enabled Remove is the theme error color. Verify icons and labels are visible and not clipped on the narrow emulator screen.
3. Drag/resize/rotate the selected garment, then Undo once: the complete gesture reverses, Redo becomes active. Redo restores the gesture. Undo again and make a new edit: Redo becomes disabled. Verify one-finger drag, pinch/spread, twist, corner handles and pointer handoff as in the F05.1 guide.
4. Tap an empty part of the canvas: Remove is disabled. Select the garment, tap Remove: only the draft placement disappears; Undo restores it. Confirm the clothing still exists in Wardrobe.
5. Open a previously saved QA outfit; confirm its layout and photographs are intact. Edit/save/reopen, verify layout persists, and check that pending changes clear online. Do not clear app data or remove real clothing.
6. Check landscape and both themes, including icon/label visibility, normal scrolling and a garment near the rounded boundary. The logical canvas remains square, so a few corner pixels are visually clipped; existing coordinate limits are unchanged.

Record actual results before committing F05, F05.1 and F05.2. The visual polish does not implement automatic photo background removal or redesign other screens.
