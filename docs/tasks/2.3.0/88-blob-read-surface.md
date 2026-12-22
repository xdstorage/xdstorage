---
title: "[2.3.0][IMAGES] The blob read surface — memory_read_image + the paragraph image metadata"
labels: [2.3.0-train, kb, images, api]
status: done (2026-12-22) — landed the same day; the external user's grey-path feedback closed
---

## The feedback (2026-12-22, the external user's live test)

«The whole tool set is text-based by construction. The only way to get the
image = the YAML regex + the blob files copy — the grey filesystem path,
not the API. The engine needs storage_read_blob(paragraphId) or the
data-URL delivery.» THE OWNER: «Надо дорабатывать! Нефиг по папкам
гулять :)»

## The landed (2026-12-22)

- **memory_read** (the MCP + the sidecar /document): the paragraphs carry
  the image METADATA by default (`hasImage`/`imageMime`/`imageHash`/
  `imageBytes`) — the bytes never ride uninvited; `include_images=data`
  inlines the data-URLs;
- **memory_read_image {paragraph_id}** (the MCP): the single illustration
  as the data-URL (the 4 MB cap, the honest refusal naming the size);
- **the live proof**: the apocalipsis gallery-tarot = 78/78 paragraphs
  with `hasImage=true` (the Fool jpeg 148 685 bytes); `include_images=data`
  = the 198 KB data-URL.

## The traps

- the stale sidecar held the lock and answered the old jar (the silent
  /labels déjà vu) — the hard kill + the lock removal + the restart;
- the toJson paren lost in the param append — the raw javac pointed where
  the checkstyle's parse error obscured.
