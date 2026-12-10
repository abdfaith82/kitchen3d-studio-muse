# Kitchen Validator — Blender add-on

`kitchen_validator.py` is the Blender-side twin of the in-app
pre-export validator
(`app/src/main/java/com/example/core/export/ExportValidator.kt`).
Same categories, same naming rules, same transform split, same
roughness range. A scene that passes here passes there and vice
versa — keep the two in sync when a rule changes.

## Install

1. In Blender: **Edit → Preferences → Add-ons → Install…**, pick
   `kitchen_validator.py`, enable **Kitchen Validator**.
2. The panel appears in the 3D Viewport sidebar under the
   **Kitchen** tab.
3. Preferences (same place, add-on entry): default export folder
   and whether fix buttons default to dry-run (on by default).

## Use

1. Open the scene (e.g. import the app's `.gltf` export).
2. Set **Export collection** if only one collection should export
   (empty = whole scene).
3. **Validate Scene** — lists every problem, grouped by category.
   The first 10 issues show in the panel; the full list is stored
   on the scene and written into the export manifest.
4. Fix buttons (explicit — nothing is automatic):
   - **Fix Naming** — trim, spaces → underscores, strip `.001`
     suffixes, de-duplicate deterministically.
   - **Fix Export Settings** — clamp roughness into `[0.04, 1.0]`,
     set glass materials to `BLEND`.
   - Both default to **dry run**: renames/changes are printed to
     the console first; switch dry run off to apply them.
   - Transforms and collection placement are **manual** — the issue
     text says what to do (snap positions to whole millimetres,
     rotate to multiples of 90°, unhide or delete hidden objects).
     Transforms are never applied blindly.
5. **Export glTF** — fixed rules (Y-up, UVs, normals, materials,
   no transform-apply, source scene preserved), deterministic path
   `<export-dir>/<scene-name>.gltf`, plus a manifest JSON
   `<scene-name>.manifest.json` alongside it with the validation
   result (issue count, categories, per-issue label/message).

## Rules

| Category | Rule | Fix |
|---|---|---|
| NAMING | Leading/trailing whitespace in a name | Fix Naming |
| NAMING | Spaces in a name | Fix Naming |
| NAMING | Blender duplicate suffix (`.001`, `.002`) | Fix Naming |
| NAMING | Two objects identical apart from a `.001` suffix | Fix Naming |
| UNAPPLIED_TRANSFORM | Location not whole millimetres (sub-mm) | Manual — snap to mm |
| UNAPPLIED_TRANSFORM | Z rotation not a multiple of 90° | Manual — rotate |
| UNAPPLIED_TRANSFORM | Scale not 1.0 (or ≤ 0) | Manual — apply/reset scale |
| COLLECTION_PLACEMENT | Object hidden from render but still exported | Manual — unhide/delete |
| COLLECTION_PLACEMENT | Mesh not in the export collection | Manual — move/exclude |
| EXPORT_SETTINGS | No mesh objects in the scene | Manual |
| EXPORT_SETTINGS | No camera in the scene | Manual |
| EXPORT_SETTINGS | Material roughness outside `[0.04, 1.0]` | Fix Export Settings |
| EXPORT_SETTINGS | Glass material with blend method ≠ `BLEND` (finish is glass: transmission > 0, "glass" in the name, or `finishId`/`materialClass` = glass in the glTF extras — a pre-v1.6 export named its opaque glass materials `finish_d7e3ea_2` / `finish_1e252d_6`, so the extras check is what catches them) | Fix Export Settings, or re-export with app v2.2 (exporter v1.6), which exports every glass finish as `BLEND` |
| EXPORT_SETTINGS | Mesh with no UV layer — no `TEXCOORD_0`, textures render as one flat colour (royal v2 root cause) | Manual — add UV map |
| MISSING_OR_DUPLICATE_PART | Mesh with no material / empty material slot | Manual |
| MISSING_OR_DUPLICATE_PART | Mesh with no polygons | Manual |

Operators: `kitchen.validate`, `kitchen.fix_naming`,
`kitchen.fix_export_settings`, `kitchen.export_gltf`. Every
operator fails with an actionable message and never silently
succeeds while the scene is ambiguous.

## Notes

- Blender CPU rendering is a working video route for this user.
- Muse Video generation is NOT available for this account in its
  region and returns 403 — do not present it as a working route.
- The in-app exporter (v1.6) writes `extras.validation` into the
  `.gltf` (issue count + categories + per-issue messages); this
  add-on reads the same shape in its manifest.
- v1.6 glass rule (app v2.2): the exporter writes `BLEND` (alpha
  0.45) for every part whose finish is glass — a real glass part or
  a finish id containing "glass" (`live_glass_front`,
  `smoked_glass`) — whatever the part type (door, carcass, shelf,
  window pane). The in-app validator no longer flags glass
  finishes, because a fresh export cannot get them wrong; this
  add-on still flags already-exported pre-v1.6 files, where the
  permanent fix is a re-export with app v2.2+.
