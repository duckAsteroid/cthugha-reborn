---
type: feature
status: draft
tags: [agent-control]
updated: 2026-12-28
---
# Let agents see palettes, images and videos over MCP

## Goal

Give an agent a way to see what it is choosing between before it chooses. Over MCP it knows the palettes, images and videos only by name: palette names (each option also carries a `preview` URL, `map/PaletteLibraryNode.java:31`, which is just a string to the agent), image names (`img/ImagesLibraryNode.java:27`), and video titles, tags and chapters (`video/VideosLibraryNode.java`). Today the only way to see one is to select it and call `screenshot`, which costs a frame per item and changes what is on screen.

The REST API already renders all three previews, so the new tools can reuse that code and return MCP image content:

- palette strips: `MapFileReader.writePreview` / `GET /api/v1/maps/preview/{name}`;
- image thumbnails: `RandomImageSource.loadThumbnail` / `GET /api/v1/images/preview/{name}`;
- video thumbnails: `VideoLibrary.thumbnailFile` / `GET /api/v1/videos/preview/{file}`.

The likely shape is a contact sheet per library (one image with a labelled grid of thumbnails, so an agent can browse a whole library in one call at a modest image-token cost), plus single-item previews. Palettes could also be returned as data: their colours as hex text, or a summary, may be easier for an agent to reason about (e.g. which palettes run from dark to hot) than a strip image.

## Dependencies

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md) — builds on its MCP endpoint and tool set (`mcp/McpTools`)

## Decisions

- **Q1** By selector path and option index, e.g. `preview(path: "Render/…/Palette/Map", option: 12)`: the same index `set_value` takes, so there is no name lookup and no ambiguity between video titles (the video selector shows `VideoEntry::title`, which need not be unique, while its preview is keyed by `file()`). It works for any `EnumParameter` with preview URLs (palette `Map`, `Image`, `Video` today), so a new previewable selector needs no new tool code. Leaving `option` out previews the current value.

## Open questions

- **Q2** Is there a contact-sheet tool (one image with a labelled grid of a whole library's thumbnails), and if so, how is a large library split up? E.g. pages of N items, or a filter by tag (videos and images have tags).
- **Q3** Are palettes also returned as data, and in what form: the full list of colours as hex (256 entries for every shipped `.MAP`), a reduced form (e.g. 16 evenly spaced colours), or a computed summary (brightness ramp, dominant hues)?
- **Q4** Does a video preview show one frame (the existing thumbnail) or several (e.g. one per chapter, or a few evenly spaced frames), given that a single frame may not represent a video's motion or content?
- **Q5** (implementation) Thumbnail size and encoding for agent previews: reuse the REST thumbnails' 240 px cap (`RemoteServer.THUMBNAIL_MAX_DIM`) and PNG, or encode JPEG as `screenshot` does; and how a contact sheet labels each cell.

## Acceptance criteria

_What must be true when this is done._
