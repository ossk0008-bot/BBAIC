# BBAIC — Bibek Bikash AI Camera

Native Android CameraX + Camera2 interop camera application built with Kotlin, Jetpack Compose, Material 3 (OLED black `#000000` + Pro amber-gold `#F5B041`), honest hardware capability inspection, Live Photo capture & playback, device gallery integration, opt-in Groq AI coaching, and a non-destructive photo editor.

---

## Completed Scope (Phases 1–8)

- **Phase 1 — Foundation & Live Preview**: Least-privilege `CAMERA` permission gate, live CameraX + Camera2 interop viewfinder, tap-to-focus/metering, EV bias slider, pinch/slider zoom with honest **`OPT` / `LENS` / `DIG`** taxonomy, dual-axis Horizon Level (`LVL`), separate UI Orientation Lock, `CameraCapabilitiesManager`, and DataStore Settings.
- **Phase 2 — Photo Capture & Library**: `ImageCapture` with hardware-gated `AUTO`/`ON`/`OFF` flash, MediaStore saving (`Pictures/BBAIC`), timer, burst, volume shutter, and Room library.
- **Phase 3 — Pro Manual Controls & Live LUTs**: Camera2 ISO, shutter speed, manual focus, white balance, live Y-plane luminance histogram, Sobel focus peaking, compact monospace **Pro Telemetry Strip** (`ISO`, `S`, `WB`, `ZOOM`, `EV`, `FMT`, `LUT`), live **LUT Filter Strip** (`Original`, `Golden`, `Noir`, `Vivid`, `Matte`, `Cine`) backed by `PhotoEditorEngine`, and honest RAW/HEIF capability verification.
- **Phase 4 — Video Recording**: CameraX `VideoCapture` with verified qualities/FPS, EIS toggle, on-demand `RECORD_AUDIO`, storage estimate, and `Movies/BBAIC` MP4 output.
- **Phase 5 — Motion Photo 1.0 (3s Live Photo) & Horizon Lock**:
  - ~3-second pre/post-shutter `ImageAnalysis` ring buffer (`LivePhotoBuffer`: ~1.5s pre + 1.5s post) with validated H.264 MP4 encoder (`MediaCodec` + `MediaMuxer` + `MediaExtractor` check).
  - **Single-file Motion Photo 1.0 default (`MVIMG_*.jpg`)**: always saves directly to `DCIM/BBAIC` as a universal Google Motion Photo `MVIMG_*.jpg` (APP1 XMP `Container:Directory` + `MicroVideoOffset` + appended H.264 MP4) for maximum cross-device compatibility.
  - **Smooth `LivePhotoPlayer` & Key-Frame Cover Picker**: GPU-composited `TextureView` crossfades (260ms in / 420ms out) with breathing scale bloom, auto-peek once when swiped into focus, loop mode, and an iOS-style **Key-Frame Cover Picker** (`LivePhotoKeyFrameSheet`) to extract and save any crisp frame from the 3s clip as a standalone JPEG in `DCIM/BBAIC`.
  - **Direct Device Save Formats**: Photo → JPEG (`.jpg`), Live Photo → Motion Photo `MVIMG_*.jpg` (3s), Video → MP4 (`.mp4`) directly in `DCIM/BBAIC`.
  - **Samsung-Style `H-LOCK` Stabilization & UI Orientation Lock**: real-time OpenGL ES 2.0 `HorizonLockSurfaceProcessor` (CameraX `CameraEffect` + `UseCaseGroup` + 60 Hz `remapCoordinateSystem` Rotation Vector) keeps video horizon level up to ±35° with aspect-corrected NDC rotation and zero black corners — **without** forcibly rotating the camera UI sideways. The separate Orientation Lock button locks the UI in whichever orientation you're holding (`SCREEN_ORIENTATION_LOCKED`).
- **Viewfinder Smoothness**: `PreviewView.ImplementationMode.PERFORMANCE` (zero-copy `SurfaceView`), conflated sensor updates with shortest-angle wrap, and lightweight `PixelCopy` downscaled grabs for live AI.
- **Device Gallery Integration (Play-Policy Compliant)**:
  - Zero broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_*` are never requested).
  - Automatic `MediaStore` sync for `DCIM/BBAIC`, `Pictures/BBAIC`, and `Movies/BBAIC` (recognizing `MVIMG_*.jpg` and `*_LIVE.*`).
  - Multi-select **Android Photo Picker** (`PickMultipleVisualMedia`) supporting both photos and videos.
  - One-tap **Open in Device Gallery** and **Phone Gallery** app launcher.
  - **Swipeable Gallery Viewer (`HorizontalPager`)**: iOS Photos-style swipe navigation between items with `X / N` counter pill and auto-peek playback on each Live Photo as it enters view.
  - **Quick Share with `Real Live` / `MP4 Video` Toggle (`SocialShareManager`)**: dedicated **TikTok**, **Instagram**, **Facebook**, **More** (system Share Sheet), and **Save MP4** buttons inside the Gallery viewer. Defaults to **Real Live** (shares the raw `MVIMG_*.jpg` Motion Photo container directly) with a one-tap switch to **MP4 Video** (extracts the embedded 3s H.264 clip via scoped `FileProvider` cache with 24h cleanup) for apps whose Android builds still flatten XMP Motion Photos into stills. Checks installed apps via Play-safe `<queries>` (no `QUERY_ALL_PACKAGES`).
- **Phases 6–7 — AI Photographer & Live AI Enhance (`feature/ai/`, `LiveEnhanceController`)**:
  - Opt-in **AI LIVE** viewfinder toggle with consent dialog, throttled (8s Pro / 12s Standard) downscaled EXIF-stripped frames sent to the HTTPS proxy (`POST /api/v1/analyze`), and floating HUD card with one-tap **Apply** to Pro controls.
  - Full gallery/picker photo analysis with structured `AiPhotoAnalysis` coaching cards.
- **Phase 8 — Non-Destructive Photo Editor (`feature/editor/`)**:
  - Real-time `ColorMatrix` preview with `Original`, `Golden`, `Noir`, `Vivid`, `Matte`, `Cine` presets.
  - Brightness, Contrast, Saturation, Warmth, Vignette, 90° Rotate, and Horizon Straighten sliders.
  - Press-and-hold Before/After comparison and atomic non-destructive export to `Pictures/BBAIC`.

**Pending (Phases 9–10)**
- 4 GB RAM thermal/memory profiling and real-device camera QA (including hardware `HeifWriter` and OpenGL `H-LOCK` validation).
- True RAW DNG capture streams and Live Photo ambient audio muxing.
- Deployed production HTTPS proxy with live JWT/OIDC + Play Integrity tokens.
- Signed release APK/AAB verification.

---

## Groq AI Model Configuration & Security

- **Active primary model (vision + text)**: `qwen/qwen3.8-27b`
- **Optional text model**: `openai/gpt-oss-120b`
- **Excluded shut-down model**: `qwen/qwen3-32b` (shut down July 17, 2026)
- **Zero secrets in APK**: No `GROQ_API_KEY` and no static client secret exist anywhere in Kotlin, `BuildConfig`, Android resources, or the APK.
- **Production proxy setup**:
  1. Deploy `backend/` behind TLS/HTTPS.
  2. Copy `backend/.env.example` to server environment secrets and fill in `GROQ_API_KEY`, `JWKS_URI`, `JWT_ISSUER`, and `JWT_AUDIENCE`.
  3. Install & run tests in `backend/`:
     ```bash
     npm install
     npm test
     npm start
     ```
  4. Enter your `https://...` proxy URL in BBAIC **Settings → Groq AI Backend Proxy**.

---

## Build & Verification

```bash
./gradlew :app:testDebugUnitTest
```

### Real-Device Hardware Testing Checklist
Test on physical Android hardware (including a 4 GB RAM device):
1. Cold-start `CAMERA` permission grant/decline recovery and viewfinder rotation.
2. Multi-lens switching, zoom taxonomy (`OPT`/`LENS`/`DIG`), tap-to-focus, and EV bias.
3. Capture a Live Photo in `LIVE` mode, open Gallery, tap & hold to play the newly encoded H.264 MP4 clip with zero `"Can't play this video"` dialog.
4. Confirm BBAIC captures appear immediately in the phone's system Photos/Gallery app, and **Import Media** / **Sync** / **Open in Device Gallery** work cleanly.
5. Edit a photo in **Photo Editor**, verify Before/After hold preview, and confirm a new `_EDIT.jpg` copy saves without overwriting the original.
6. With an HTTPS proxy configured, confirm **AI Photographer** strips EXIF metadata, requires consent, and applies settings only when tapped.
