# Kitchen 3D Studio v1.19 — "Sketch board, finally bigger + materials board fixes"

Fixes for Abd's screenshots (2026-11-29): the sketch board "did not change
and was not enlarged", and the materials board "needs modification".

## 1. Sketch board (لوحة الاسكتش) — the v1.14 fix was a no-op in practice

Root cause found in `SketchCanvasDialog.kt`: the live 3D preview toggle
`showLive3DSplitPreview` defaulted to `true` (line 80). The v1.14 fix only
freed the preview's 180dp when the toggle was OFF — but it was ON by
default, so the preview strip was always reserved and the canvas stayed
exactly the same size as before. Abd was right: nothing had changed.

Fix:
- The preview now defaults to **OFF** — the sketch board fills the whole
  dialog on open. The "معاينة 3D حي" chip in the toggles row turns the
  live preview back on whenever it is wanted.
- When the preview IS on, its strip is now **150dp** instead of 180dp,
  giving the canvas 30dp more.

No other sketch behaviour changed (magnetic snap, instant 3D, templates,
calibration, camera/gallery import all untouched).

## 2. Materials board (لوحة حساب المواد) — two layout defects

What the screenshot showed: the dims chip + close button floating in the
middle of a tall header, and the standard-dimensions card's area looking
empty/hollow on open.

Fixes in `AluminumMelamineCalculatorDialog.kt`:
- **Header alignment**: the header Row used `Alignment.CenterVertically`,
  which left the "الأبعاد القياسية للمواد" chip + the ✕ button floating
  mid-header because the title wraps to several lines. Changed to
  `Alignment.Top` — the chip and the close button now sit at the top next
  to the title's first line.
- **Standard-dimensions card**: it was wrapped in `AnimatedVisibility`
  inside the LazyColumn; the animated wrapper could leave the card's area
  collapsed/empty on open, so the board looked hollow. Replaced with a
  plain `if` — the card now renders directly whenever it is expanded
  (expanded is still the default).

The board's content itself is unchanged and already complete in v1.18:
KPI summary row (bars / H-V split / sheets), the standard-dimensions
control card, the dimension inputs with presets, the profile-system
selector, the cut results, and the nesting / apply-to-3D action bar.

## Tests

No new tests — both fixes are UI defaults/layout only (no engine logic
changed). Existing tests are unaffected; the build (unit tests + assemble)
is the verification.

## Phone checks owed by Abd

1. Sketch dialog: open it — the board must now fill the dialog (no 3D
   preview strip at the bottom). Tap "معاينة 3D حي" — the preview strip
   appears (smaller than before); tap again — the board fills again.
2. Materials board: open it — the chip + ✕ must be at the top next to
   the title (not floating mid-header), and the standard-dimensions card
   with the sheet presets must be visible immediately below the KPI row,
   with no hollow gap. If the board still needs a different modification,
   tell me exactly what (which part / what should change) and I will do it.
