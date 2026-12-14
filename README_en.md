<p align="center">
  <img src="screenshots/icon.png" width="120" alt="engCamera icon" />
</p>

<h1 align="center">engCamera · Engineering Watermark Camera</h1>

<p align="center">
  <a href="https://dl.mlmm.eu.org/latest/engCamera-latest.apk">⬇️ Download Android (Cloudflare mirror, faster in China)</a>
  <br/>
  <a href="https://github.com/zy8270/engCamera/releases/latest">GitHub Releases (fallback)</a>
  ·
  <a href="https://zy8270.github.io/download">Official download page</a>
  ·
  <a href="README.md">🇨🇳 中文说明</a>
</p>

A personal-use Android camera for engineering work: watermarks are previewed live before you shoot and **burned into** the final JPEG / MP4. It can also batch-watermark existing photos and videos from your gallery, multiple **project profiles** switch the whole watermark set in one tap, and bursts of shots can be **stitched into a single red-header record sheet**. No ads, no sign-in, no cloud sync.

**v0.6.67 · 363** · 2026-12-15 · [engCamera-v0.6.67-363.apk](https://github.com/zy8270/engCamera/releases/download/v0.6.67/engCamera-v0.6.67-363.apk) · [User guide in Chinese](https://zy8270.github.io/wiki/start) · [Version history in Chinese](交付说明.md)

## Using v0.6.67

**Move your favorite templates to the first row.** Arrange built-in and imported templates together. All projects share the same order, and the app remembers it across restarts.

**Picked the wrong project before taking a photo?** Switch projects on the review screen. Both the preview and the saved photo use the new project's watermark, and your arrows, brush strokes and text stay in place.

| Task | Where to start |
|---|---|
| Reorder watermark templates | Tap the preview at the top of the watermark editor. Hold a card and drag it across rows. Pause at the top or bottom edge to scroll automatically. Release to save the order. |
| Delete an imported template | Tap the trash icon in the upper-right corner of the card and confirm deletion. |
| Change the project after taking a photo | Turn on **Settings → Review after capture**. After taking a photo, tap the **Projects** icon to the left of the annotation tools. Select a project, check the watermark and tap **Save photo**. |
| Add directions to a photo | Tap the watermark and turn on **Navigation QR code** below **Location**. Tap the field name to adjust position, size and style. |
| Shoot a tall, wide or square frame | Open **Settings → Aspect ratio**. It is the first tile in the second row. Choose 3:4, 9:16 or 1:1 in portrait. In landscape the labels read 4:3, 16:9 and 1:1. |
| Find a nearby convenience store | Tap the watermark → **Location** → magnifier → **Convenience store**. With a location fix, stores within 5 km appear in distance order. |
| Switch projects by preview | Open **Projects** from the camera or editor. Tap a card to switch, or hold and drag it to reorder. Release to save. |
| Pin a logo to the top right | Edit an image field, open **Position & size** and tap the top-right cell in the **Position in viewfinder** grid. You can move the main watermark separately. |
| Read QR codes and barcodes | Open **Settings → Plugins → CatScan · QR scanner**. Scanning requires Android 8.0 or later and is off by default. |

### Share directions to a site

[Open the illustrated guide in Chinese](https://engcamera.vgcad.com/wiki/fields#navigation-qr)

1. In **Location**, use automatic location or search for a destination and select a result. **A selected place takes priority.** If you only type a name, the app has no coordinates for it and leaves the code off the photo.
2. Turn on **Navigation QR code**. This permanent field starts turned off. Tap its name to choose one of nine positions and a size from 17% to 36%. The defaults are the top right and 19%. Expand **Style** to change opacity (30%–100%, default 50%), color and the caption. Edit or clear the default caption “扫码导航” (“Scan for directions”). Captions can contain up to 12 characters. Saving the style leaves the switch unchanged.
3. Check the preview for the code before shooting. If a busy background or image compression makes scanning difficult, move the code to a clearer area, enlarge it or raise opacity to 70% or more.
4. The recipient can scan the code in WeChat or press and hold the photo to recognize it. The engCamera website offers Amap, Baidu Maps, Tencent Maps and Apple Maps. Choose a map, check the destination and start navigation. In Baidu Maps, tap **到这去** (“Directions to here”) on the destination marker. If WeChat cannot launch the map app, use its top-right menu to open the page in a browser.

**Check the destination before sharing.** engCamera creates the code on the phone without CatScan. The code contains a link with the destination coordinates. It excludes the photo, project name and notes. Anyone with the photo can read the coordinates even if you hide the Location text. Opening the link sends the coordinates to the website. Choosing a map sends them to that map service. Turn off **Navigation QR code** before shooting to keep the destination out of the code.

For existing gallery photos, automatic mode uses only the original photo’s readable location data. If the photo lacks coordinates, select a place in **Location**. The app never substitutes your phone’s current location for the original capture location.

### Scan offline with CatScan

The scanner now runs in [CatScan](https://github.com/diulilaomu/CatScan). This version pairs with **CatScan v4.3.6 (53)**. If a compatible copy is already installed, go straight to step 3.

1. Open **Plugins** just above **Storage** in Settings. Tap **Download from GitHub** to get a build for your device. You can see progress, bytes received and transfer speed, or cancel the download. To use a local file, tap **Select APK**.
2. After verification, if **Allow installation** appears, tap it, grant permission in Android and return to the app. Tap **Install CatScan** and confirm in the system prompt.
3. Under **Settings → Plugins**, turn on the switch next to **CatScan · QR scanner**. Aim at a code in Photo mode. Tap the bubble above the camera controls to copy the full result.

Downloads and update checks need internet access. Recognition runs on the device and leaves no entry in CatScan's collection history. Turning scanning off keeps CatScan and its data on your phone. See the [scanner guide in Chinese](https://zy8270.github.io/wiki/qr-scanner).

## Screenshots

| Main screen (live WYSIWYG watermark) | Watermark editor | Confirm · annotate |
|---|---|---|
| ![Main](screenshots/主界面.png) | ![Editor](screenshots/水印编辑器.png) | ![Annotate](screenshots/照片标注.png) |

| Burst collage (live minimap) | Burst review · drag to reorder | Collage template settings |
|---|---|---|
| ![Collage mode](screenshots/连拍拼图.png) | ![Burst review](screenshots/连拍预览.png) | ![Collage template](screenshots/拼图模板设置.png) |

| Collage output (red-header template) | Watermark gallery photos | Settings drawer |
|---|---|---|
| ![Collage output](screenshots/拼图成品.png) | ![Add watermark](screenshots/编辑添加水印.png) | ![Settings](screenshots/设置.png) |

| Project groups | Template picker |
|---|---|
| ![Groups](screenshots/工程组.png) | ![Template picker](screenshots/模板选择器.png) |

*These emulator screenshots illustrate earlier layouts. See the [user guide in Chinese](https://zy8270.github.io/wiki/start) for the updated Settings, Projects and photo confirmation screens.*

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
- **Gravity-following orientation**: landscape (±90°) / upside-down (180°) output orientation aligns with the system camera, text always upright; the watermark 9-grid position follows **gravity** — pick "bottom" and it stays on the physical bottom in any orientation
- **Shutter blackout feedback**: the preview flashes black for an instant on success, like a mechanical shutter; burst-friendly
- **Video watermark: ticking time + rotation sync**: in videos the watermark clock ticks with the recording, and **a time you typed in the editor ticks too** (it starts at the moment you typed and advances with playback; photos still freeze at the typed value); rotating mid-recording keeps position and angle in sync with what the preview showed (ticking time applies to native templates; web templates freeze at record start)
- **Uninterrupted recording + burn-in-proof screen saver** (v0.6.39): the screen stays on while recording so an automatic lock never cuts the clip; after 60 s without touch during a recording the screen goes black except one line — red camcorder icon + "Recording: hh:mm:ss" — with system bars hidden (saves power, avoids burn-in). That line drifts through four positions within the middle quarter of the screen (every 20 s); any touch dismisses the saver
- **Gravity-rotating UI chrome**: zoom badge / focal capsule / REC badge / flash icon rotate with device orientation without overflowing
- **Save originals** (setting, off by default): keep an un-watermarked copy alongside; both galleries order watermarked-newest first, original second
- **Project name in the file name**: saved as `engCamera_<project>_<time>.jpg` (videos: `.mp4`), so shots from different projects stay distinguishable; illegal characters are stripped, whitespace becomes `_`, capped at 24 chars, and an empty project name falls back to `engCamera_<time>`
- **Custom save location** (setting): default `DCIM/Camera`, or any SAF folder you pick
- **Shutter sound / volume-key shutter** (settings): shutter sound off by default (enable where local law requires); volume keys act as shutter, on by default
- **Daily update check**: every launch compares the app version with the latest GitHub Release once a day; when a newer version exists the settings footer shows an update notice with a red dot that links straight to the download page

### Burst collage

- **Entry**: the collage icon at the right of the bottom bar (where the quality picker used to be — quality moved into the settings drawer). Tapping it enters burst-collage mode and the top title switches to "Burst collage"
- **Burst capture + gallery mixing** (v0.6.32): shots go to a cache first, **not** to the gallery, and each one burns the watermark frozen at its own shutter moment (template / style / text / time & location all frozen — editing the watermark mid-burst only affects later shots). The ⊕ button in the middle of the capsule above the shutter opens the **system photo picker for multi-select**, so gallery photos can be mixed in with bursts — shoot, add and stitch in any order. **Gallery photos are never watermarked** (whatever is in the gallery is what lands in the collage); such cells carry a small "Gallery" tag in the corner
- **Minimap**: a live grid of "columns × rows" in the middle of the viewfinder; captured cells turn yellow, pending cells stay transparent, and templates with a header get a red strip on top
- **Templates**: six built in, in two layout families. **Document style** (No template / Client visit / Work report): native-size side-by-side with zero white edges; the latter two are red-header document styles (solid red title band, thick+thin rules, info rows, notes, signature line). **3:4 grid style** (Mark · Work / Today · Client / Today · Work): fixed 3:4 portrait cells with photos fitted inside and the leftover space filled — portrait shots fill the cell, landscape shots fit the width and leave light-grey (`#F0F0F0`) or **blurred clean-original** bands above and below (Mark · Work). Headers are respectively a centered bold title with blue double rules, a centered serif title with date and a thin red rule, and an ornamental document frame with **bezier-curved shoulders** plus tracked serif title. Template and column count (1–4, default 1) are **remembered** for next time
- **Configurable fields**: templates have their own title and field inputs — visit/report date and location (auto-filled from shot time and GPS) on by default; client, visitor, signature, department, reporter and notes off by default, each toggleable
- **Burst review**: the bottom-left button (thumbnail background with an outlined "N photos" label centered on top) opens the review panel — a grid matching the column count, a trash icon per cell, **long-press drag to reorder** (the dragged cell lifts and follows your finger while the others spring out of the way; single column dodges vertically), and Template / Back / Save buttons at the bottom. A "Long-press to reorder" hint sits under the title, and "Apply current watermark" at the top-right overwrites every burst photo's frozen watermark at once (gallery imports are skipped)
- **Saving**: full-resolution composite — every photo keeps its **native size with no scaling and no cropping**; photos sit side by side with equal white gaps. JPEG q98, encoded exactly once. If the total exceeds the memory budget the whole page is scaled down proportionally and the actual output size is reported. A **ring progress + percentage + cancel button** is shown while compositing; cancelling keeps the burst cache so you can retry
- **Confirmation on destructive actions**: exiting collage mode, generating, applying the watermark and deleting a shot all ask first

### Watermark

- **Liquid Glass template**: an iOS-style liquid glass card rendered live by the bundled [AndroidLiquidGlassView](https://github.com/QmDeve/AndroidLiquidGlassView) (MIT) — edge refraction + dispersion sampled from the live camera feed, WYSIWYG in preview and burned with the same shader; **videos get true refraction too** (a custom GPU frame effect samples the video itself frame by frame); **gallery-photo watermarking and the confirm page get true refraction as well** (full-resolution static rendering — it refracts wherever you drag it); corner radius (percent of the short side, 50% = full semicircle) / refraction height & offset / tint / dispersion / blur are adjustable, as are text colors, shadow (size / spread / opacity / offset), watermark width and record point; all four orientations run the GPU path at full frame rate (requires Android 13+; older versions fall back to a translucent glass base)
- **Template system**: 17 built-in — 15 native (classic engineering blue / liquid glass / Today Site / Today Clock-in / Today Clock-in 1 / **Today Clock-in 2** / Mark Site / Mark Site White / Mark Clock-in / **Patrol** / minimal white shadow / bordered card / single-line / gradient bar / note card, drawn directly on Canvas at zero cost) + 2 web (film slate / magazine card, offline HTML/CSS); **default template is classic engineering blue with the watermark at the bottom-left** (v0.6.44); each template exposes its own knobs (title/body/background colors, border, radius, gradient base, width, web scale…), saved per project; web templates export/import as HTML, and any template exports whole (fields/styles/position) to clipboard or file for another device
- **Template order** is independent of the active watermark. Tap a card to apply it. New imports appear at the end of the list and can be moved between built-in templates.
- **Bundled fonts** keep text weight consistent across phones and Android bold text settings in eight Today, Mark and Patrol templates. Adding the fonts in v0.6.66 increased the APK size from 22.50 MiB to 28.55 MiB. Most of the extra 6.05 MiB came from Noto Sans SC, which renders Chinese place names, project names and custom notes offline.
- **Clock-in / site-record template series**: Today Clock-in / Today Clock-in 1 / Today Clock-in 2 / Mark Clock-in show a big time with date / weekday / weather and address notes, styled after mainstream clock-in cameras; Mark series adds a title bar with justified label columns; the radial backdrop shadow (width / height / strength / spread / color) has dedicated sliders, the Today series supports multiple note lines on a white-to-transparent fade, and Mark Site keeps a dedicated "contractor" field (placeholder when empty) pinned to the bottom; **Today Clock-in 2** (v0.6.62): no card, no badge — the note gets its own top line and a yellow rule runs down the left of the time / place / coordinates rows, address levels are joined with " · " (city + district merge into one group), with five knobs: rule color, text color, width, note font size and note spacing — width also sets the wrap point; **Patrol**: translucent blue card + yellow block title in a hard dilation-outline shadow (**the text is editable** — since v0.6.51 a non-deletable "subtitle" field that falls back to the default "执勤巡逻" when empty) + editable "工作记录" title + sharp chevron band + big Bahnschrift time with an embedded white-blue → white-red → white-blue gradient guilloche texture + red-square address line; card / title-block / text colors and width are adjustable
- **Position & opacity**: visually pick any of 9 slots (corners / edges / center), never reset by rotation, or fine-tune by dragging; directions are interpreted in the **physical gravity** frame — in landscape, "bottom" is the table side; the same fold holds an **overall opacity** slider (10%~100%, preview matches the burned output; the anti-forgery and navigation codes have independent settings)
- **Editor live camera preview (eye toggle)**: tap the "eye" in the editor to swap the background for the live rear camera — liquid glass refracts it live; closed eye = viewfinder freeze-frame background (settings toggle; off = flat dual-mountain artwork, dark/light variants). **The camera is suspended after 5 s of editing** (v0.6.61) to save power — revealing any sliver of the viewfinder brings it straight back, held by a frozen frame so there's no black flash
- **Full-screen watermark** (v0.6.55, top feature card in the settings drawer): tiles translucent diagonal text across the whole photo, layered **under** the shot watermark (never covers the title or body) — for screenshot/repurposing protection. Off by default. Adjustable text, font size (percent of the frame's short side), color, density (1–8 columns), row spacing, word spacing, tilt angle and overall opacity; the settings panel previews against the real viewfinder frame, and changes only apply on "OK" (Cancel discards). One global setting, shared by all projects. **Keep a copy without the tiled watermark** (v0.6.62, on by default): each photo also saves an extra copy with the normal watermark, anti-counterfeit code and brand badge intact, minus only the tiled layer
- **Image watermarks** can be added from **Add field** or by choosing **Add image** in a note or custom field. Choose a cell under **Position in viewfinder** to anchor the image to the frame above the main watermark. Drag to fine-tune its position. The image follows the final photo orientation. Existing images keep their position and layer relative to the main watermark until you select a cell. Tap an image to show the resize and rotation handle. Double-tap the handle to reset rotation. Images are saved per project, and switching back to text restores the original label and contents.
- **Field highlights** let you choose presets, text size and glow for notes and custom text in native templates. The preview updates as you drag the sliders. Panels scroll on small screens and when the keyboard is open.
- **Swipe on the home screen** (v0.6.55): swipe **left** from the bottom area to pull out the settings drawer, swipe **right** to pull out the watermark editor — both follow your finger 1:1 and open/close past a fixed 40 dp threshold; the drawer can also be swiped right to close while open. The editor is a **real panel inside the camera page** (v0.6.58), so what you drag in is the actual editor and closing it reveals the live viewfinder — never a black screen
- **Projects** shows two cards per row, each with the project's watermark preview above its name. Tap to switch. Hold and drag across rows or to the edge to scroll. The order is shared by the camera and editor. Tap **Select** or hold and release without moving to select multiple projects for reset or deletion. New projects copy the current settings and can use the project name as the watermark title.
- **Fields** include the project title, time, location, navigation QR code, weather, notes, counter and custom fields. Toggle a field to show or hide it. Press and hold a movable field to reorder it. The navigation code stays below Location in the list and has its own position grid in the frame. Time, location and weather support manual overrides and a one-tap reset. **OK & Save** returns directly to the camera.
- **Time format**: the time field offers 11 display formats (`yyyy-MM-dd HH:mm:ss`, date + weekday + time, date + weekday, date only, dot-separated date, time only, …) with a live sample; picking one applies immediately and reformats the input. Shown only for templates that render the time as a single line (fixed-layout templates such as punch-clock / patrol are unaffected). **Time picker** (v0.6.55): the square button next to the time input opens a **calendar (tap a day to confirm) → hour/minute wheel** two-step picker, much faster than spinning the system clock face; the result is written back in the current format
- **Place search** uses a 5 km radius for categories such as convenience stores, supermarkets and pharmacies, sorted by straight-line distance. Specific names, streets and street numbers use a 50 km radius and rank by relevance and distance. Local searches stay within the chosen radius. Choose **Any area** to look farther away. Without a location fix you can search across regions or use your typed text. Coverage depends on available map data.
- **Results and history** show available place names, full addresses and coordinates, with long lines wrapped. Watermark settings apply only after you pick a place. If you hide every address component, enabling one again restores it from the selected place. Tap an empty search box to see history or remove individual entries.
- **Address options**: a row of always-visible **chips** inside the location field (filled = shown, outlined = hidden; tap to toggle, long-press to drag-reorder) splitting the address into 8 levels (country / province-state / city / district-street / road / place-community / coordinates / postal code), applied live to the preview; country and postal code hidden by default (matching previous output), settings carried across templates. **State is visible without expanding** — you can see at a glance which levels are on. **After picking a search result the level toggles act on that place** (v0.6.61) and no longer snap back to your real GPS address
- **Auto location + Chinese addresses**: multi-device fallback chain (system Geocoder structured fields → online reverse-geocode), degrades to coordinates offline; address/weather cached across restarts; refresh shows a loading spinner. Automatic navigation codes keep requesting location updates in the foreground. See “Location strategy & battery” below.
- **Auto weather + emoji**: fetched with location (e.g. "☀️ 晴 26℃"), flat emoji per condition (sunny/cloudy/overcast/rain/snow/storm/fog…), toggleable, manual entry & refresh supported
- **Failure reasons surfaced** (v0.6.36): when location or weather fails, a **red error line** is appended under "Auto location: …" / "Auto weather: …" (e.g. `⚠ Last error: TIMEOUT_8000ms`, `DNS_FAIL`, `NULL_FIX`, `REFRESH_TIMEOUT`), with the previous value still shown above — so you can tell "the last value" from "why this refresh didn't update"
- **Counter field**: auto +1 per saved photo (off by default, enable in settings)
- **Anti-forgery code** (on by default, v0.6.44): a 14-character alphanumeric **content fingerprint** (salted with `EngCameraRnzhy`, computed from the image itself, not random) is burned into the bottom-right corner of every photo; the bundled `verify_anticounterfeit.py` script checks whether a photo has been modified and reports a deviation percentage. Use the copy without annotations for verification. The fingerprint covers the original image and includes any part of the navigation code that overlaps the sampled area. Survives JPEG recompression / platform denoising / resizing / global color grading (measured ≤5% deviation), but it is a content fingerprint, not a cryptographic signature: small local edits (~2% of the frame) are not detectable. See [交付说明](交付说明.md) (Chinese) for limits. The editor lets you enter a code manually; the preview shows a placeholder and follows gravity to the physical bottom-right corner
- **Bottom-right brand badge** (on by default, v0.6.31): a brand mark sits in the bottom-right corner of every photo, sharing the same corner and the same gravity rotation matrix as the anti-forgery code (so it stays at the physical bottom-right corner when shooting landscape or upside down). The built-in default reads "工程水印 / 相机 · 真实可验" in two lines — **both lines are equal width and right-aligned**, the first line larger and the second smaller next to a semi-transparent rounded chip; **all three text strings are editable** (editor → "Anti-forgery & brand" → "Edit text" expands a drawer; leave blank to restore defaults); you can also import your own image from the gallery to replace the whole block (scaled to 0.16W, automatically leaving room for the code line); once an image is imported a **"Badge size" slider appears below the switch** (v0.6.40, 40%–200%); the badge size is derived from the frame width alone, so the editor preview, camera preview and final photo all match (v0.6.41). The badge and the anti-forgery code are **two independent switches** (both on by default); turning the switch off also hides the built-in text badge (v0.6.42)
- **Brand logo** (4 engineering templates): Classic Blue / Mark Site / Mark Site White / Today Site can show a logo container at the left of the title bar — default is the app icon, or pick any photo from the gallery (any aspect ratio scaled to fit, transparent PNG supported, white container background); **the "logo size" slider now lives inside the "Project name" field editor, right below the switch** (moved out of the template options in v0.6.40; the container edge is capped at 50% of the watermark width), the title row grows to match and the title text centers in the remaining right half, wrapping first and then ellipsizing; rounded templates clip the container's outer corners automatically. Picking a logo turns the record dot off

### Gallery & batch

- **Watermark existing photos**: pencil icon to enter (start picking via the empty-state + button or the download key), system multi-picker (up to 30), then the same annotation suite as shot-confirm — arrow / rectangle / brush / text tools, six colors + free picking, undo per stroke, pinch to zoom; annotations burn on top of the watermark and photos save one by one with an x/y progress; long-press the watermark block to drag it, and the watermark stays locked to the photo's orientation
- **Watermark existing videos** (v0.6.49): the same picker now accepts both photos and videos. Videos go through offline transcoding that keeps the **original resolution, frame rate and duration** — the bitrate is matched to the source and the audio track is copied as-is, so only the watermark (and annotation) layer is added. The preview shows the first frame plus duration, and compositing shows a progress ring you can cancel. A manually typed time keeps ticking in the video (v0.6.50)
- **Gallery** shows accessible photos and videos newest first. Pinch to choose 3–6 columns, starting at four. The grid remembers your last selection. Hold and drag to select multiple items, pausing at the edge to scroll. In selection mode, start on a check circle to select or deselect a range. Tap an item to open the system viewer. The list refreshes when you return.

## Tech stack

| Item | Choice |
|---|---|
| Language / UI | Kotlin + Jetpack Compose (Material3; system / light / dark themes) |
| Camera | CameraX 1.6.2 with separate photo and video sessions. Standard photos prefer native 4:3 streams and keep their field of view independent of video and barcode analysis |
| Navigation QR code | ZXing Core 3.5.4 encodes the link locally. The map picker runs at `engcamera.vgcad.com/nav/`. |
| Offline scanning | Compatible CatScan app, using preview luminance data when enabled |
| Video watermark | Media3 Transformer 1.11.1 (post-record transcode burn-in) |
| Web templates | Off-screen WebView (pool + LRU cache + disk thumbnails) |
| Liquid glass | [AndroidLiquidGlassView](https://github.com/QmDeve/AndroidLiquidGlassView) (AGSL live refraction, MIT) + same-shader CPU burn-in port |
| Location, place search and weather | FusedLocationProvider, LocationManager, Geocoder, Photon, Open-Meteo |
| Persistence | DataStore Preferences + kotlinx.serialization |
| Gallery | MediaStore + Coil |

minSdk 24 (Android 7.0+), targetSdk 36.

### Location strategy & battery

| Situation | Location behavior |
|---|---|
| Normal shooting, code off or a place selected | The app requests a high-accuracy fix at startup. After the first fix or 8 seconds, it switches to a single request roughly every 30 seconds. |
| Navigation code on with automatic location | While the camera or editor is in the foreground, the app requests updates about every 5 seconds using the available GPS, network and fused providers. It retries if updates stop. Actual frequency and accuracy depend on permissions, device and signal. The location indicator may stay on and battery use may increase. |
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

[MIT](LICENSE)

The bundled Noto Sans SC fonts are distributed under the [SIL Open Font License 1.1](app/src/main/assets/fonts/OFL-NotoSansSC.txt).
