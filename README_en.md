<p align="center">
  <img src="screenshots/icon.png" width="120" alt="engCamera icon" />
</p>

<h1 align="center">engCamera · Engineering Watermark Camera</h1>

<p align="center">
  <a href="https://dl.mlmm.eu.org/releases/v0.6.85/engCamera-v0.6.85-410.apk?sha256=afe2a9a6776e11d4c23057ae5d9e67795ab1f50a75dd49b06e1a89cb64ebefdc">⬇️ Download v0.6.85 for Android (Cloudflare mirror)</a>
  <br/>
  <a href="https://github.com/zy8270/engCamera/releases/latest">GitHub Releases (fallback)</a>
  ·
  <a href="https://engcamera.vgcad.com/download">Official download page</a>
  ·
  <a href="README.md">🇨🇳 中文说明</a>
</p>

A personal-use Android camera for engineering work: watermarks are previewed live before you shoot and **burned into** the final JPEG / MP4. It can also batch-watermark existing photos and videos from your gallery, multiple **project profiles** switch the whole watermark set in one tap, and bursts of shots can be **stitched into a single red-header record sheet**. No ads, no sign-in, no cloud sync.

**v0.6.85 · 410** · 2026-12-31 · [engCamera-v0.6.85-410.apk](https://github.com/zy8270/engCamera/releases/download/v0.6.85/engCamera-v0.6.85-410.apk) · [User guide in Chinese](https://engcamera.vgcad.com/wiki/start) · [Version history in Chinese](交付说明.md)

## Using v0.6.85

**How do I resize the anti-forgery code?** Use the slider below the code input to adjust its size from 40% to 200% independently of the brand badge.

**How do I pin a field to the bottom?** In any of the four engineering templates, edit a note or custom text field, enable field highlights and choose the first preset, **Row background**. Pick a background color. Pinned rows keep their relative order, and adjacent rows of the same color share a continuous background.

**Does the smaller preview affect photo quality?** When you save a large photo, the app reads the original JPEG in strips and draws watermarks and annotations at full resolution. If processing fails, the app lets you know and saves at the preview resolution.

**Choose Watermark Clock-in** in the template picker just before Patrol. Upgrading keeps the other templates in their previous relative order. You can edit or hide the verification line. This editable caption cannot certify when a photo was taken.

**Upgrading from a web template?** Projects using Film Slate, Magazine or imported web templates switch to Classic Blue and retain their field contents. Use JSON to share templates between devices. To add the new camera badge, open the brand badge picker and choose the camera icon from the online images.

**Renaming photos or videos?** Select files in the gallery and tap **Rename**. For a batch, enter the prefix `Site`, start at `01` and set the step to `2` to get `Site_01.jpg`, `Site_03.jpg` and `Site_05.jpg` in selection order. Continue from the previous batch or use Advanced to insert the date, capture time or original name. Tap **Show all** to preview the results. Each file keeps its extension.

- `{num}` starts at 001 in selection order. The app appends it if you omit both placeholders.
- `{time}` uses capture time or, if unavailable, the time the file was added. Include `{num}` to distinguish photos taken in the same second.
- If a name conflicts with another file in the folder or batch, edit the name shown in the warning and try again. Renaming can affect project filters.

**Is your finger covering an annotation?** Press and drag on the photo confirmation screen. A square magnifier shows the area under your finger at 2× and stays above your fingertip, even beyond the top edge of the photo. The window shrinks near the top of the screen. It disappears when you lift your finger or pinch to zoom. It stays out of saved photos.

**Editing a long name?** Drag the cursor toward either edge to scroll through file names, project names, searches and watermark text.

**Want to change the bottom-right badge?** Open **Brand badge → Select image** and pick an online badge or tap **Choose from device**. If the online badge is unavailable, the app temporarily displays a text badge.

**Want the time to change with each photo?** Open **Time → Rule**, set a start time, then choose **Add** or **Subtract** and a fixed or random interval. Each successful photo save advances the time. A random interval of 1–5 minutes can be 2 minutes and 37 seconds. Choose **Live** to return to the device clock.

**Want the time centered at the bottom of your photo?** Select **Today Clock-in 3**. The date, weekday and location appear below the large clock. Use the template options to change the colon color, text color and watermark width. On upgrade, the new template appears after Today Clock-in 2 and keeps the rest of your list in order.

**Moving between inspection points?** Tap the watermark, open **Location** and turn on **Continuous** below **Coordinates**. Review the battery warning, tap **Enable**, then **OK & Save**. Each project remembers its own setting, which defaults to off. When using automatic location, the label changes to **Continuous** and a slowly pulsing pin replaces the refresh button. Selected places, typed addresses and custom coordinates stay in place.

**Reusing a note?** Swipe left or right along **Recent** to reach every saved entry, up to 50 per label. Tap **All** to read longer notes. Selecting an entry scrolls back to the top so you can review and edit the full text before saving.

| Continuous location | Last recent note | Selected note in the editor |
| --- | --- | --- |
| ![Switch below Coordinates](screenshots/continuous-location.webp) | ![End of the recent notes row](screenshots/note-history.webp) | ![Two lines filled in after selection](screenshots/note-selected.webp) |

**Want to direct your team to a specific entrance?** Turn on **Navigation QR code** and enter the coordinates of that entrance. Tap the watermark, open **Location**, switch on **Coordinates** and select **Custom**. Enter latitude and longitude in WGS-84 decimal degrees. For example, enter `23.1291` for latitude and `113.2644` for longitude. Use **±** for southern or western coordinates. Check the preview and tap **OK & Save**.

**The navigation QR code now uses the project's custom coordinates first**, including those saved in the previous version. Check for **Custom coordinates** in the QR settings. Hiding the text still shares the destination in the code. Select **Use location** and save to return to the selected place or capture coordinates. The address and original photo metadata stay unchanged.

<details>
<summary>View the coordinate editor</summary>
<p align="center"><img src="screenshots/自定义经纬度.webp" alt="Coordinate entry and preview with sample data" width="300" /></p>
</details>

**Need to hand off today’s photos by job site?** Tap the camera thumbnail, choose **Photos**, then filter by **Projects**. Tap the circle beside a date to select the day. Under **More**, choose **Export by project and date** and pick a folder. The app copies the files and leaves the originals in place.

| Filter by project and day | Select a range | Inspect a photo |
| --- | --- | --- |
| ![Gallery with date groups and media filters](screenshots/相册浏览.webp) | ![Seven selected items and batch actions](screenshots/相册多选.webp) | ![Photo viewer with time and file details](screenshots/相册大图.webp) |

**Keep a nameplate or meter reading in full view.** Tap the watermark, open **Template options → Position** and select **Below photo** under the grid. The app extends the image just enough to fit the watermark. Choose **Colors → Footer color** to change the background. Tap any grid position to put the watermark back inside the frame.

| Choose Below photo | Set the background | Check the finished photo |
| --- | --- | --- |
| ![Position grid and opacity shortcuts](screenshots/水印位置.webp) | ![Footer color shown only in Below photo mode](screenshots/底栏配色.webp) | ![Photo with the badge and verification code at the bottom right of the footer](screenshots/图外成片.webp) |

The screenshots use sample photos and data. Guides in Chinese cover [gallery actions](https://engcamera.vgcad.com/wiki/gallery), [footer settings](https://engcamera.vgcad.com/wiki/position#below) and [coordinate formats](https://engcamera.vgcad.com/wiki/fields#coordinates).

### Collage

**Need a site report and the original camera shots?** Take two photos and add two more from the gallery. Open **Collage template**, choose a layout and turn on **Keep camera originals**. When you create the collage, you get one report and the two unwatermarked camera photos. The app skips gallery imports.

| Pick a template and columns | Check the complete page | Reorder or remove photos |
|---|---|---|
| ![Client visit with two columns and two originals to save](screenshots/拼图模板设置.png) | ![Four photos in a two-column inspection report](screenshots/连拍预览.png) | ![The two photos on the right have Gallery badges](screenshots/拼图排序.png) |

These screens show the new layout with demo photos. [Illustrated collage guide in Chinese](https://engcamera.vgcad.com/wiki/collage)

### Common tasks

| Task | Where to start |
|---|---|
| Check the collage | Tap the bottom-left thumbnail to open **Preview**. In **Template**, tap the preview and then **2×** to inspect details. |
| Change the order | Select **Reorder & delete**. Hold and drag a photo, or tap its trash icon and confirm removal. |
| Keep only the collage | Leave **Keep camera originals** off in the collage settings. The camera’s regular originals setting is independent. |
| Reorder watermark templates | Tap the preview at the top of the watermark editor. Hold a card and drag it across rows. Pause at the top or bottom edge to scroll automatically. Release to save the order. |
| Delete an imported template | Tap the trash icon in the upper-right corner of the card and confirm deletion. |
| Change the project after taking a photo | Turn on **Settings → Review after capture**. After taking a photo, tap the **Projects** icon to the left of the annotation tools. Select a project, check the watermark and tap **Save photo**. |
| Add directions to a photo | Tap the watermark and turn on **Navigation QR code** below **Location**. Tap the field name to adjust position, size and style. |
| Shoot a tall, wide or square frame | Open **Settings → Aspect ratio**. It is the first tile in the second row. Choose 3:4, 9:16 or 1:1 in portrait. In landscape the labels read 4:3, 16:9 and 1:1. |
| Find a nearby convenience store | Tap the watermark → **Location** → magnifier → **Convenience store**. With a location fix, stores within 5 km appear in distance order. |
| Switch projects by preview | Open **Projects** from the camera or editor. Tap a card to switch, or hold and drag it to reorder. Release to save. |
| Pin a logo to the top right | Edit an image field, tap the top-right cell in the **Position in viewfinder** grid. You can move the main watermark separately. |
| Read QR codes and barcodes | Open **Settings → Plugins → CatScan · QR scanner**. Scanning requires Android 8.0 or later and is off by default. |

### Share directions to a site

[Open the illustrated guide in Chinese](https://engcamera.vgcad.com/wiki/fields#navigation-qr)

1. In **Location**, enter custom coordinates or select **Use location** to follow a selected place or automatic fix. A typed address alone cannot generate a code. The QR code, scan page and clipboard use the WGS-84 coordinates from the watermark. Only the map links convert coordinates to GCJ-02 where needed.
2. Turn on **Navigation QR code**. This permanent field starts turned off. Tap its name to choose a position inside the photo or adjust the size from 17% to 36%. The defaults are the top right and 19%. Use the same panel to change opacity (30%–100%, default 50%), color and the caption. Edit or clear the default caption “扫码导航” (“Scan for directions”). Captions can contain up to 12 characters. Saving the style leaves the switch unchanged.
3. Check the preview for the code before shooting. If a busy background or image compression makes scanning difficult, move the code to a clearer area, enlarge it or raise opacity to 70% or more.
4. The recipient can scan the code in WeChat or press and hold the photo to recognize it. The engCamera website offers Amap, Baidu Maps, Tencent Maps and Apple Maps. Choose a map, check the destination and start navigation. In Baidu Maps, tap **到这去** (“Directions to here”) on the destination marker. If WeChat cannot launch the map app, use its top-right menu to open the page in a browser.

**Check the destination before sharing.** engCamera creates the code on the phone without CatScan. The code contains a link with the destination coordinates. It excludes the photo, project name and notes. Anyone with the photo can read the coordinates even if you hide the Location text. Opening the link sends the coordinates to the website. Choosing a map sends them to that map service. Turn off **Navigation QR code** before shooting to keep the destination out of the code.

For existing gallery photos, automatic mode uses only the original photo’s readable location data. If the photo lacks coordinates, enter custom coordinates or select a place in **Location**. The app never substitutes your phone’s current location for the original capture location.

### Scan offline with CatScan

The scanner now runs in [CatScan](https://github.com/diulilaomu/CatScan). This version pairs with **CatScan v4.3.6 (53)**. If a compatible copy is already installed, go straight to step 3.

1. Open **Plugins** just above **Storage** in Settings. Tap **Download from GitHub** to get a build for your device. You can see progress, bytes received and transfer speed, or cancel the download. To use a local file, tap **Select APK**.
2. After verification, if **Allow installation** appears, tap it, grant permission in Android and return to the app. Tap **Install CatScan** and confirm in the system prompt.
3. Under **Settings → Plugins**, turn on the switch next to **CatScan · QR scanner**. Aim at a code in Photo mode. Tap the bubble above the camera controls to copy the full result.

Downloads and update checks need internet access. Recognition runs on the device and leaves no entry in CatScan's collection history. Turning scanning off keeps CatScan and its data on your phone. See the [scanner guide in Chinese](https://engcamera.vgcad.com/wiki/qr-scanner).

## Screenshots

| Main screen (live WYSIWYG watermark) | Watermark editor | Confirm · annotate |
|---|---|---|
| ![Main](screenshots/主界面.png) | ![Editor](screenshots/水印编辑器.webp) | ![Annotate](screenshots/照片标注.png) |

| Burst collage | Watermark gallery photos | Settings drawer |
|---|---|---|
| ![Collage mode](screenshots/连拍拼图.png) | ![Add watermark](screenshots/编辑添加水印.png) | ![Settings](screenshots/设置.webp) |

| Project groups | Template picker |
|---|---|
| ![Groups](screenshots/工程组.png) | ![Template picker](screenshots/模板选择器.png) |

*Some screenshots in this section show earlier versions. The new gallery, watermark and collage screens appear at the top of this page. See the [user guide in Chinese](https://engcamera.vgcad.com/wiki/start) for other controls.*

## Features

### Capture

- **Live watermark preview + burned output**: what you see before pressing the shutter is what gets burned into the file — no metadata tricks
- **Photo confirmation and annotation** are on by default. The canvas fits the photo's orientation and aspect ratio. Tall 9:16 shots fill the frame vertically and landscape shots can use its full width. Pinch to zoom, then draw arrows, rectangles or brush strokes with single-step undo. Tap to add text, drag to move, or use the handle to rotate and scale. Five text styles and color presets retain your last choice. Hold and drag the watermark to move it for this shot only.
- **Switch projects after capture** from the review screen or the editor. The template, manual entries, images, logo and badge follow the selected project. Automatic time, location, weather and navigation coordinates stay as captured. The new project's position and rotation settings apply. If you've already moved the watermark on this photo, it stays where you placed it.
- **Saving a reviewed photo** uses the project selected when you tap **Save photo**. Its name goes into the filename and its counter, if enabled, advances once after a successful save. Discarding a photo leaves the count unchanged. The selected project stays active for the next shot.
- **Bilingual UI (Chinese / English)**: follow system / Chinese / English, switchable in settings — template names, field labels and prompts all switch instantly
- **Aspect ratio** defaults to 3:4 and applies to photos, burst shots and video. The top bar and shutter stay put. A tall frame extends downward behind the controls as needed. In 9:16, the icons have no individual backplates, the shutter has an open center and the translucent control strip follows the light or dark theme. Tap the preview watermark to edit or drag to reposition it.
- **Photo and video quality** can be selected separately in **Settings → Quality**. The menu shows cropped dimensions for the current lens and aspect ratio. Final dimensions may vary slightly with device and encoder alignment. Changing the ratio preserves the quality tier. Both settings persist across launches.
- **Electronic zoom & multi-lens**: pinch to zoom, tap the badge for 1×/2× quick toggle; on multi-lens devices, pinching below 1× auto-switches to a wider lens (e.g. 0.6× ultra-wide); focal capsule cycles on tap, long-press expands the full focal panel (hidden on single-lens devices). **Lens lock** (v0.6.39): the panel opened by long-pressing the focal capsule has a lock at the bottom — once locked, pinching stays inside that lens (digital zoom only) and never auto-switches to a wider one (a small lock shows before the capsule number); the lock persists across restarts. **Zoom level survives navigation** (v0.6.50): coming back from the gallery / watermark editor / confirm page / collage preview keeps the zoom you left with instead of snapping back to 1.0×
- **Tap to focus & meter**: tap anywhere to focus + meter + white balance, auto-return to continuous after 4 s
- **Front / back camera mirror** (v0.6.52): in the "Camera mirror" group of the settings drawer. **The front camera defaults to matching the phone's own selfie behaviour** (mirrored viewfinder and mirrored saved photo); turn it on to flip left/right. The back camera is unmirrored by default; turning it on flips viewfinder and photo together. Viewfinder and output always agree
- **Follow gravity** keeps text upright and positions the watermark relative to gravity. Turn it off to lock text, images, QR codes, verification codes and badges in place in the viewfinder.
- **Shutter blackout feedback**: the preview flashes black for an instant on success, like a mechanical shutter; burst-friendly
- **Video watermark: ticking time + rotation sync**: in videos the watermark clock ticks with the recording, and **a time you typed in the editor ticks too** (it starts at the moment you typed and advances with playback; photos still freeze at the typed value); rotating mid-recording keeps position and angle in sync with what the preview showed
- **Uninterrupted recording + burn-in-proof screen saver** (v0.6.39): the screen stays on while recording so an automatic lock never cuts the clip; after 60 s without touch during a recording the screen goes black except one line — red camcorder icon + "Recording: hh:mm:ss" — with system bars hidden (saves power, avoids burn-in). That line drifts through four positions within the middle quarter of the screen (every 20 s); any touch dismisses the saver
- **Gravity-rotating UI chrome**: zoom badge / focal capsule / REC badge / flash icon rotate with device orientation without overflowing
- **Save originals** (setting, off by default): keep an un-watermarked copy alongside; both galleries order watermarked-newest first, original second
- **Project name in the file name**: saved as `engCamera_<project>_<time>.jpg` (videos: `.mp4`), so shots from different projects stay distinguishable; illegal characters are stripped, whitespace becomes `_`, capped at 24 chars, and an empty project name falls back to `engCamera_<time>`
- **Save location** defaults to `DCIM/Camera`. Choose a local work folder and turn on **Show only the save folder in Gallery** to see indexed photos and videos directly in that folder. This setting is off by default and excludes subfolders when enabled.
- **Shutter sound / volume-key shutter** (settings): shutter sound off by default (enable where local law requires); volume keys act as shutter, on by default
- **Daily update check**: every launch compares the app version with the latest GitHub Release once a day; when a newer version exists the settings footer shows an update notice with a red dot that links straight to the download page

### Burst collage

1. **Add photos.** Tap the grid icon at the right of the camera toolbar. Take photos or tap ⊕ to select several gallery images. Filled cells turn yellow in the viewfinder grid. Each camera shot keeps the watermark settings from the moment of capture. Gallery images retain their existing content.
2. **Pick a layout.** Open **Collage template** and tap 1–4 columns. The default is one. **No template**, **Client visit** and **Work report** follow photo proportions. The last two have red headers. **Mark · Work** uses 3:4 cells with blurred backgrounds. **Today · Client** and **Today · Work** fill spare space with light gray.
3. **Review the details.** Check the fields you need and enter any notes. Clearing the title restores the template default. Four sample images let you compare templates until you add your first photo. Samples are never saved. Tap the preview to enlarge it, use **2×** for details and scroll down long pages. Automatic verification codes use placeholders until export.
4. **Check the page.** Tap the bottom-left thumbnail for **Preview**. Switch to **Reorder & delete** to drag photos or remove them. Check automatic dates and locations after changing the first photo. **Apply current watermark** only changes camera shots. Images marked **Gallery** keep their original appearance.
5. **Save.** **Keep camera originals** is off by default. The app remembers your choice, and you can turn it on after taking the photos. Tap **Save collage** or ✓, review the count and tap **Create**. Cancel an export to retry. Discarding the session clears the temporary shots.

When enabled, the app copies the remaining camera JPEGs to the collage folder in their final order. Filenames end in `_original_001.jpg`, `_original_002.jpg` and so on. The files keep their EXIF data without extra watermarks or recompression. A gallery-only collage creates one file.

### Watermark

- **Liquid Glass template**: an iOS-style liquid glass card rendered live by the bundled [AndroidLiquidGlassView](https://github.com/QmDeve/AndroidLiquidGlassView) (MIT) — edge refraction + dispersion sampled from the live camera feed, WYSIWYG in preview and burned with the same shader; **videos get true refraction too** (a custom GPU frame effect samples the video itself frame by frame); **gallery-photo watermarking and the confirm page get true refraction as well** (full-resolution static rendering — it refracts wherever you drag it); corner radius (percent of the short side, 50% = full semicircle) / refraction height & offset / tint / dispersion / blur are adjustable, as are text colors, shadow (size / spread / opacity / offset), watermark width and record point; all four orientations run the GPU path at full frame rate (requires Android 13+; older versions fall back to a translucent glass base)
- **Watermark templates** include 17 native layouts. Classic Engineering Blue appears at the bottom left by default. Watermark Clock-in appears immediately before Patrol. Each project saves its own settings. Export fields, styling and placement as JSON to the clipboard or a file for import on another device.
- **Template order** is independent of the active watermark. Tap a card to apply it. New imports appear at the end of the list and can be moved between built-in templates.
- **Bundled fonts** keep text weight consistent across phones and Android bold text settings in eight Today, Mark and Patrol templates. Adding the fonts in v0.6.66 increased the APK size from 22.50 MiB to 28.55 MiB. Most of the extra 6.05 MiB came from Noto Sans SC, which renders Chinese place names, project names and custom notes offline.
- **Clock-in / site-record template series**: Today Clock-in / Today Clock-in 1 / Today Clock-in 2 / Mark Clock-in show a big time with date / weekday / weather and address notes, styled after mainstream clock-in cameras; Mark series adds a title bar with justified label columns; the radial backdrop shadow (width / height / strength / spread / color) has dedicated sliders, the Today series supports multiple note lines on a white-to-transparent fade, and Mark Site keeps a dedicated "contractor" field (placeholder when empty) pinned to the bottom; **Today Clock-in 2** (v0.6.62): no card, no badge — the note gets its own top line and a yellow rule runs down the left of the time / place / coordinates rows, address levels are joined with " · " (city + district merge into one group), with five knobs: rule color, text color, width, note font size and note spacing — width also sets the wrap point; **Patrol**: translucent blue card + yellow block title in a hard dilation-outline shadow (**the text is editable** — since v0.6.51 a non-deletable "subtitle" field that falls back to the default "执勤巡逻" when empty) + editable "工作记录" title + sharp chevron band + big Bahnschrift time with an embedded white-blue → white-red → white-blue gradient guilloche texture + red-square address line; card / title-block / text colors and width are adjustable
- **Position** includes the grid, opacity and watermark scale. The scale slider runs from 50% to 150%, with 100% at the center. Gray mountain backgrounds make light watermarks easier to see in daytime previews.
- **Below photo** adds a footer to still photos. It holds text, logos, images, tiled text and a navigation QR code. The badge and verification code retain their original margins at the bottom right. The photo grows taller. Video watermarks stay inside the frame.
- **Projects** is available next to **Add field** and under the editor title. Reuse recent notes, or tap the counter to enter a number directly.
- **Editor live camera preview (eye toggle)**: tap the "eye" in the editor to swap the background for the live rear camera — liquid glass refracts it live; closed eye = viewfinder freeze-frame background (settings toggle; off = flat dual-mountain artwork, dark/light variants). **The camera is suspended after 5 s of editing** (v0.6.61) to save power — revealing any sliver of the viewfinder brings it straight back, held by a frozen frame so there's no black flash
- **Full-screen watermark** (v0.6.55, top feature card in the settings drawer): tiles translucent diagonal text across the photo (only across the footer in Below photo mode), layered **under** the shot watermark (never covers the title or body) — for screenshot/repurposing protection. Off by default. Adjustable text, font size (percent of the frame's short side), color, density (1–8 columns), row spacing, word spacing, tilt angle and overall opacity; the settings panel previews against the real viewfinder frame, and changes only apply on "OK" (Cancel discards). One global setting, shared by all projects. **Keep a copy without the tiled watermark** (v0.6.62, on by default): each photo also saves an extra copy with the normal watermark, anti-counterfeit code and brand badge intact, minus only the tiled layer
- **Image watermarks** can be added from **Add field** or by choosing **Add image** in a note or custom field. Choose a cell under **Position in viewfinder** to anchor the image to the frame above the main watermark. Drag to fine-tune its position. The image follows the final photo orientation. Existing images keep their position and layer relative to the main watermark until you select a cell. Tap an image to show the resize and rotation handle. Double-tap the handle to reset rotation. Images are saved per project, and switching back to text restores the original label and contents.
- **Field highlights** let you choose presets, text size and glow for notes and custom text in native templates. The preview updates as you drag the sliders. Panels scroll on small screens and when the keyboard is open.
- **Swipe on the home screen** (v0.6.55): swipe **left** from the bottom area to pull out the settings drawer, swipe **right** to pull out the watermark editor — both follow your finger 1:1 and open/close past a fixed 40 dp threshold; the drawer can also be swiped right to close while open. The editor is a **real panel inside the camera page** (v0.6.58), so what you drag in is the actual editor and closing it reveals the live viewfinder — never a black screen
- **Projects** shows two cards per row, each with the project's watermark preview above its name. Tap to switch. Hold and drag across rows or to the edge to scroll. The order is shared by the camera and editor. Tap **Select** or hold and release without moving to select multiple projects for reset or deletion. New projects copy the current settings and can use the project name as the watermark title.
- **Fields** include the project title, time, location, navigation QR code, weather, notes, counter and custom fields. Toggle a field to show or hide it. Press and hold a movable field to reorder it. The navigation code stays below Location in the list and has its own position grid in the frame. Time, location and weather support manual overrides and a one-tap reset. **OK & Save** returns directly to the camera.
- **Time format**: the time field offers 11 display formats (`yyyy-MM-dd HH:mm:ss`, date + weekday + time, date + weekday, date only, dot-separated date, time only, …) with a live sample; picking one applies immediately and reformats the input. Shown only for templates that render the time as a single line (fixed-layout templates such as punch-clock / patrol are unaffected). **Time picker** (v0.6.55): the square button next to the time input opens a **calendar (tap a day to confirm) → hour/minute wheel** two-step picker, much faster than spinning the system clock face; the result is written back in the current format
- **Place search** uses a 5 km radius for categories such as convenience stores, supermarkets and pharmacies, sorted by straight-line distance. Specific names, streets and street numbers use a 50 km radius and rank by relevance and distance. Local searches stay within the chosen radius. Choose **Any area** to look farther away. Without a location fix you can search across regions or use your typed text. Coverage depends on available map data.
- **Results and history** show available place names, full addresses and coordinates, with long lines wrapped. Watermark settings apply only after you pick a place. If you hide every address component, enabling one again restores it from the selected place. Tap an empty search box to see history or remove individual entries.
- **Location and coordinates** have separate controls. Toggle or drag address components. Coordinates appear on a new line and can follow the location or use custom values. Choose decimal degrees, degrees with compass directions, degrees and minutes, or degrees, minutes and seconds. The QR code matches the displayed decimal precision. For minutes, seconds or hidden coordinates, it uses six decimal places in degrees.
- **Auto location + Chinese addresses**: multi-device fallback chain (system Geocoder structured fields → online reverse-geocode), degrades to coordinates offline; address/weather cached across restarts; refresh shows a loading spinner. Automatic navigation codes keep requesting location updates in the foreground. See “Location strategy & battery” below.
- **Auto weather + emoji**: fetched with location (e.g. "☀️ 晴 26℃"), flat emoji per condition (sunny/cloudy/overcast/rain/snow/storm/fog…), toggleable, manual entry & refresh supported
- **Failure reasons surfaced** (v0.6.36): when location or weather fails, a **red error line** is appended under "Auto location: …" / "Auto weather: …" (e.g. `⚠ Last error: TIMEOUT_8000ms`, `DNS_FAIL`, `NULL_FIX`, `REFRESH_TIMEOUT`), with the previous value still shown above — so you can tell "the last value" from "why this refresh didn't update"
- **Counter field**: auto +1 per saved photo (off by default, enable in settings)
- **Anti-forgery code** (on by default, v0.6.44): a 14-character alphanumeric **content fingerprint** (salted with `EngCameraRnzhy`, computed from the image itself, not random) is burned into the bottom-right corner of every photo; the bundled `verify_anticounterfeit.py` script checks whether a photo has been modified and reports a deviation percentage. Use the copy without annotations for verification. The fingerprint covers the original image and includes any part of the navigation code that overlaps the sampled area. Survives JPEG recompression / platform denoising / resizing / global color grading (measured ≤5% deviation), but it is a content fingerprint, not a cryptographic signature: small local edits (~2% of the frame) are not detectable. See [交付说明](交付说明.md) (Chinese) for limits. The editor lets you enter a code manually; the preview shows a placeholder and respects the gravity setting
- **Bottom-right brand badge** (on by default, v0.6.31): a brand mark sits in the bottom-right corner of every photo, sharing the same corner and the same gravity rotation matrix as the anti-forgery code (so with gravity following enabled it stays at the physical bottom-right corner when shooting landscape or upside down). The built-in default reads "工程水印 / 相机 · 真实可验" in two lines — **both lines are equal width and right-aligned**, the first line larger and the second smaller next to a semi-transparent rounded chip; **all three text strings are editable** (editor → "Anti-forgery & brand" → "Edit text" expands a drawer; leave blank to restore defaults); you can also import your own image from the gallery to replace the whole block (scaled to 0.16W, automatically leaving room for the code line); once an image is imported a **"Badge size" slider appears below the switch** (v0.6.40, 40%–200%); the badge size is derived from the frame width alone, so the editor preview, camera preview and final photo all match (v0.6.41). The badge and the anti-forgery code are **two independent switches** (both on by default); turning the switch off also hides the built-in text badge (v0.6.42)
- **Brand logo** (4 engineering templates): Classic Blue / Mark Site / Mark Site White / Today Site can show a logo container at the left of the title bar — default is the app icon, or pick any photo from the gallery (any aspect ratio scaled to fit, transparent PNG supported, white container background); **the "logo size" slider now lives inside the "Project name" field editor, right below the switch** (moved out of the template options in v0.6.40; the container edge is capped at 50% of the watermark width), the title row grows to match and the title text centers in the remaining right half, wrapping first and then ellipsizing; rounded templates clip the container's outer corners automatically. Picking a logo turns the record dot off

### Gallery & batch

- **Watermark existing photos**: pencil icon to enter (start picking via the empty-state + button or the download key), system multi-picker (up to 30), then the same annotation suite as shot-confirm — arrow / rectangle / brush / text tools, six colors + free picking, undo per stroke, pinch to zoom; annotations burn on top of the watermark and photos save one by one with an x/y progress; long-press the watermark block to drag it, and the watermark stays locked to the photo's orientation
- **Watermark existing videos** (v0.6.49): the same picker now accepts both photos and videos. Videos go through offline transcoding that keeps the **original resolution, frame rate and duration** — the bitrate is matched to the source and the audio track is copied as-is, so only the watermark (and annotation) layer is added. The preview shows the first frame plus duration, and compositing shows a progress ring you can cancel. A manually typed time keeps ticking in the video (v0.6.50)
- **Gallery** groups photos and videos by date. Pinch to switch between three and six columns, or drag the right edge to a date. Tap to open, swipe between files, double-tap or pinch to zoom, and swipe down to return. Open file details or use the system viewer from **More**.
- **Batch actions** let you select a day or drag across items. Share, delete, stamp up to 30 photos or videos, or make a collage of up to 50 photos. The app imports them in selection order.
- **Export by project and date** creates subfolders and numbers duplicate filenames. Project names come from saved filenames, so renamed files may be ungrouped. The **Camera** filter includes engCamera filenames and the `DCIM/Camera` folder. Android 14 and later let you grant access to selected items only.

## Tech stack

| Item | Choice |
|---|---|
| Language / UI | Kotlin + Jetpack Compose (Material3; system / light / dark themes) |
| Camera | CameraX 1.6.2 with separate photo and video sessions. Standard photos prefer native 4:3 streams and keep their field of view independent of video and barcode analysis |
| Navigation QR code | ZXing Core 3.5.4 encodes the link locally. The map picker runs at `engcamera.vgcad.com/nav/`. |
| Offline scanning | Compatible CatScan app, using preview luminance data when enabled |
| Video watermark | Media3 Transformer 1.11.1 (post-record transcode burn-in) |
| Liquid glass | [AndroidLiquidGlassView](https://github.com/QmDeve/AndroidLiquidGlassView) (AGSL live refraction, MIT) + same-shader CPU burn-in port |
| Location, place search and weather | FusedLocationProvider, LocationManager, Geocoder, Photon, Open-Meteo |
| Persistence | DataStore Preferences + kotlinx.serialization |
| Gallery | MediaStore + Coil |

minSdk 24 (Android 7.0+), targetSdk 36.

### Location strategy & battery

| Situation | Location behavior |
|---|---|
| Continuous location enabled for the current project | While the camera is active in the foreground, it requests a high-accuracy fix roughly every 2 seconds. This uses more battery. Actual updates depend on permissions, device and signal. Leaving the camera stops these frequent requests. |
| Continuous location off and no automatic navigation fix needed | After the first fix or 8 seconds, the app switches to a request roughly every 30 seconds. |
| Automatic navigation code when continuous shooting updates are inactive | While the camera or editor is in the foreground, the app requests updates about every 5 seconds using the available GPS, network and fused providers. It retries if updates stop. Actual frequency and accuracy depend on permissions, device and signal. The location indicator may stay on and battery use may increase. |
| Both camera and editor closed, or app in the background | Continuous tracking stops. A recent fix can still be used when you return. |

Automatic navigation codes use the latest valid coordinates. If the signal drops out, the app can reuse a fix for **up to 10 minutes from the original measurement**. Reading it again does not extend its lifetime. If you have moved to another site, refresh the location or select the destination manually.

With location services off, permission denied or no valid fix, you can still take photos. The app leaves out the automatic navigation code. Previously saved address or weather text may still appear after the coordinates expire.

## Build

```bash
./gradlew assembleDebug
# APK output: app/build/outputs/apk/debug/app-debug.apk
```

You can also open the project in Android Studio. Photo capture and watermarking work independently of CatScan. Use compatible official builds of both apps to test scanning.

## Save location

Defaults to `DCIM/Camera/` with the `engCamera_` prefix plus the current project name (e.g. `engCamera_SiteA_20261021_102019.jpg`, or `engCamera_20261021_102019.jpg` when the project name is empty; with "save originals" the watermarked copy keeps the base name and the original gets "(1)"); a custom folder (SAF) can be chosen in settings.

## Earlier device checks

- Redmi Note 12 Turbo (Android 15 / MIUI): four-orientation capture, video ratio & watermark, tap-to-focus, batch watermarking, project groups, weather, 7000+ item gallery
- iQOO Neo 10 Pro (no full GMS): multi-level Chinese address fallback
- Android emulator (with GMS): full location / weather / web-template pipeline

## License

[MITNC-1.1](LICENSE)

The bundled Noto Sans SC fonts are distributed under the [SIL Open Font License 1.1](app/src/main/assets/fonts/OFL-NotoSansSC.txt).
