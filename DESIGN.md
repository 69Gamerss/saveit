# SaveIt design

Mode: Operate. **The block fills with colour.** A download is a block that fills from edge to edge as data arrives. When
it is saved, the colour shrinks into the tile at its start. Nothing else in the app shows progress another way.

- **Colour says what a thing is.** Citron: video, and the paste field. Sky: audio. Lilac: hidden. Red: failures only.
  Everything else is ink navy on a cool pale ground, or the reverse in the dark. Tokens in `Theme.kt`; take format colours
  from `LocalFormats`, never as hex in a screen. `fill` is for tiles, `wash` for colour behind ordinary text. No dynamic colour, since the colours carry meaning.
- **Photos** share the colour of video, since both go to the gallery. The icon tells them apart.
  Two sheets stand for a post that is not read yet, since it can hold both.
- **Shape says it too.** Video tile: wide rounded block. Audio tile: circle. A hidden file shows a crossed-out eye.
  Colour is never the only sign.
- **Lists are segmented groups** (`Segment`): 24dp outer corners, 6dp inner ones, 2dp apart. No dividers, no nested cards,
  no shadows. Buttons are pills.
- **Type:** the phone's own font, heavy for headings and numbers, regular for text. Scale in `Theme.kt`.
- **Icons:** own set in `res/drawable`, 24dp, 2dp round strokes. The mark is a play triangle that points down onto a tray.
  No site logos: sites get their first letter.
- **Motion:** the fill, its shrink into the tile, and one short slide between pages. All of it follows the phone's
  "remove animations" setting.
- **Pictures** appear only while choosing, where a name says nothing. Dark ink under citron marks, so they show on any picture.
- **Discreet:** no thumbnails in the list of downloads, since others may see it. Notifications show a count, never titles.
- One main action per view, in ink (citron in the dark). A failed download carries its next step on the card.
- Targets are at least 48dp. Layouts hold at 1.6x text and 320dp. From 720dp the paste panel stands beside the list.
