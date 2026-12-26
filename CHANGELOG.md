# Changelog

## 1.4.6 — 2026-12-26

### Added

- Offline perspective correction in Full screen: **Align** suggests the four
  corners of a tilted photo, supports manual corner editing with zoom and pan,
  warps the image, and reruns OCR and translation on the straightened result.
  The original photo is preserved and **Reset** restores it.
- Hybrid auto-align before OCR/translation: a confident quadrilateral is applied
  automatically; otherwise the original image is processed and the alignment
  hint is kept for manual use.
- Automatic text orientation (0°/90°/180°/270°) before OCR using dominant text
  cluster probes, rotating layout boxes together with the image.
- Frame editing is available even when OCR finds no blocks: add a frame on the
  aligned photo, recognize the crop again, and get a translated block.

### Changed and fixed

- **Align** and **Reset** remain available while background OCR/translation is
  running; **Apply** cancels the previous job and starts a new pass on the
  rectified crop.
- Tapping **Align** again during Apply cancels the apply and resumes interrupted
  OCR/translation; alignment waits for metadata readiness and reports progress.
- Improved paragraph and block separation on rectified photos; a single row
  from a neighboring column is no longer merged into a block.
- Clamped snapped quadrilateral corners to image bounds and gated auto-align by
  text coverage, cut text, and edge-snap confidence.
- Clearer disabled-button states and statuses, including "no text found" after
  blocks are filtered; a new photo can be selected during background work.

## 1.4.5 — 2026-12-16

- First public release on GitHub.
