# Integration Note (Google AI Studio)

Copy `res/` into the app module. Do not edit the visual XMLs; bind logic by ID only.

| ID | Purpose |
|---|---|
| `edit_tile_root` | Drag source and the view whose LayoutParams change on resize. Parent grid needs `clipChildren=false`, `clipToPadding=false`. |
| `edit_tile_content` | Add the real control (slider, toggle, icon) here. |
| `edit_tile_glass_overlay` | Passive visual; no logic. |
| `edit_tile_badge` | "Edit" pill; passive. |
| `edit_tile_remove_badge` | `setOnClickListener` removes the tile and turns its cell into an empty slot. |
| `edit_tile_drag_shadow` | Lifted-state visual. |
| `edit_tile_resize_handle` | Resize grip. |
| `edit_empty_slot_view` | Drop target for every empty cell. |

## (a) Hold and drag
- `edit_tile_root.setOnLongClickListener` calls `startDragAndDrop(...)` with a `DragShadowBuilder`.
- On start: show `edit_tile_drag_shadow`, set `elevation=edit_tile_drag_elevation`, `scaleX/Y=edit_tile_drag_scale`, `alpha=edit_tile_drag_alpha`. Reverse these on `ACTION_DRAG_ENDED`.
- Do not start the drag from `edit_tile_resize_handle` or `edit_tile_remove_badge`; they consume their own touches.

## (b) Drop into empty slots
- Set an `OnDragListener` on each `edit_empty_slot_view`.
- `ACTION_DRAG_ENTERED`: `setActivated(true)`. `ACTION_DRAG_EXITED`/`ENDED`: `setActivated(false)`.
- `ACTION_DROP`: move the tile's model to that cell, rebind, and put an empty slot in the vacated cell.
- Return `true` for `ACTION_DRAG_STARTED` only when `view.getTag()` equals `"edit_empty_slot"`.

## (c) Smooth bottom-right resize
- On `ACTION_DOWN` in `edit_tile_resize_handle`: `parent.requestDisallowInterceptTouchEvent(true)`, store start width/height and `rawX/rawY`.
- On `ACTION_MOVE`: set `edit_tile_root` LayoutParams to start size + (raw delta), clamped to `edit_tile_min_width/height` and the grid bounds. Call `requestLayout()` only; badges, rim and handle follow via gravity.
- On `ACTION_UP`/`CANCEL`: snap to the nearest cell span with `ValueAnimator` or `animate()`, update the model's span, and reflow the grid.
- Keep `android:layout_width/height` as `wrap_content` with min sizes only in XML; override in code.
