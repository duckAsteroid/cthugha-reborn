---
type: feature
status: designed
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
- **Q2** Yes: `contact_sheet(path, group?, from?, count?)` returns one image, a grid of a selector's options, each cell labelled with its option index and name so the agent can go straight to `set_value(path, index)`. A library is split by group and by paging: `group` limits the sheet to options in one group (images: their folder, `FlashPhase.groupOf`; videos: their primary theme, `VideoLibrary.primaryTheme`), and `from`/`count` page through the rest. `count` defaults to 24 thumbnails (6×4 grid) for images and videos and about 32 stacked strips for palettes. The answer's text part lists the indices on the sheet and the total, so the agent knows if there are more pages. No tag filter for now: groups cover the images' folders and the videos' main theme (current libraries: 73 palettes, 45 images in 8 folders, 109 videos).
- **Q3** Yes, as sampled colours: `palette_colours(path, option?, samples? = 16)` returns index→hex pairs at evenly spaced indices, always including 0 and the last entry, e.g. `{0: "#000000", 17: "#1a0400", …, 255: "#fff4c0"}` (~100 tokens). `samples` equal to the palette size gives every entry. It reads the palette with `MapFileReader.load`, so describing one doesn't make it active. Indices matter: fade drives pixels toward index 0 (the background), and a wave draws in the entry its `index` parameter picks, so the agent needs the colour at an index, not only an overall impression. No computed summary (dominant hue etc.): the agent reads the ramp from the samples.
- **Q4** `contact_sheet` shows one frame per video (the existing thumbnail, `VideoLibrary.thumbnailFile`, taken 10% in), so a 24-cell sheet stays readable. A single-item `preview` of a video returns a filmstrip: where the video has chapters, one thumbnail per chapter (taken 10% of the way into the chapter, as the whole-video thumbnail skips the opening), labelled with the chapter name, up to 6; a video without chapters gets 4 evenly spaced frames. Chapters are what an agent can select (`describe` lists them per option via `withChapters`), so their thumbnails show what each choice looks like. Each extra frame costs an FFmpeg seek and decode, so the filmstrip is generated once and cached beside the existing thumbnail.

## Open questions

- **Q5** (implementation) Thumbnail size and encoding for agent previews: reuse the REST thumbnails' 240 px cap (`RemoteServer.THUMBNAIL_MAX_DIM`) and PNG, or encode JPEG as `screenshot` does; and how a contact sheet labels each cell.

## Acceptance criteria

- [ ] MCP `preview(path, option?)` returns image content for one option of any `EnumParameter` whose options carry preview URLs (palette `Map`, `Image`, `Video` today), by option index, or the current value when `option` is left out; a selector without previews, or an index out of range, answers an error with the REST-style code (covered by a test).
- [ ] `preview` of a video returns a filmstrip: one thumbnail per chapter (10% into the chapter, labelled with its name, up to 6), or 4 evenly spaced frames for a video without chapters, generated once and cached beside the existing thumbnail.
- [ ] MCP `contact_sheet(path, group?, from?, count?)` returns one image, a grid of the selector's options, each cell labelled with its option index and name; `group` limits it to one image folder or video primary theme; `count` defaults to 24 for images and videos and 32 strips for palettes; the text part lists the indices shown and the total (covered by a test).
- [ ] MCP `palette_colours(path, option?, samples? = 16)` returns index→hex pairs at evenly spaced indices including 0 and the last entry, all entries when `samples` is the palette size, without making the palette active (covered by a test).
- [ ] Previews reuse the REST thumbnail code (`MapFileReader.writePreview`, `RandomImageSource.loadThumbnail`, `VideoLibrary.thumbnailFile`); Q5 is settled and recorded.
- [ ] `docs/REMOTE_CONTROL.md` (MCP tools table) and `CLAUDE.md` describe the new tools.
- [ ] `./gradlew test` passes.
