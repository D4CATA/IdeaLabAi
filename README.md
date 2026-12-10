# Detectorist RO — Android (personal)

Romanian-language native Android **archaeological proximity viewer** built with Java, osmdroid, GPS and the CIMEC / ArcGIS REST layers taken from the supplied Python prototype. No login, server, Supabase, paid account or API key.

## What's implemented

- Romania map powered by OpenStreetMap (tiles fetched online; previously visited tiles *may* remain cached).
- Read-only archaeological queries against `https://eism.geo-spatial.ro/eismgeo/rest/services/Patrimoniu/PatrimoniuWM/MapServer`: layers `6` (RAN polygons), `0` (RAN points), `5` (tumuli), `3` (Cronica).
- 4 km bounding-envelope queries; pagination and failure detection; complete responses cached locally near the latest query. Cache is **not evidence of current legal permission**.
- Draws RAN polygon rings (including holes) and point locations on the map.
- Tap to inspect anywhere; choose 100/200/500/800-metre **user-defined warning radii**, not statutory distances.
- Foreground-service GPS tracking while the phone screen is locked; notification, Romanian TTS alerts and vibration for changing risk states.
- 100 m+ location uncertainty triggers `GPS IMPRECIS` instead of a misleading legal verdict.
- If any of the four CIMEC layers fails, the result is unknown unless *existing positive evidence* already shows a nearby archaeological warning. **No `AI VOIE` / no legal green light.**
- Pure-Java `RiskEngine` with 8 JUnit tests covering outages, approximate points, GPS inaccuracy and polygon holes.

## Build a debug APK using GitHub (no Android Studio)

1. Create a **new** GitHub repository (e.g. `DetectoristRO`).
2. Unzip this archive locally, upload its **contents** (including `.github/workflows/android-apk.yml`) into the repository root, and commit to `main`.
3. Visit **GitHub → Actions → Detectorist RO — build APK**. Wait for the run to show a green check. Open it and download the `DetectoristRO-debug-APK` artifact ZIP.
4. Unzip the artifact and install `app-debug.apk` on your Android phone (allow installs from your browser/files app). On first launch grant precise location and notifications (for background tracking).

The workflow uses Android Gradle Plugin 8.7.3, Gradle 8.9, Java 17 and Android SDK 35. It runs JVM tests then `assembleDebug`. The resulting debug APK is self-signed by the Android build tools and is not a Play Store release.

Build locally with Android Studio if preferred: open the project, sync Gradle, run **Build > Build APK(s)**.

## Important limitations / safety

- **Not yet built or installed on a phone in this environment.** Validate CI success and test on a physical device before relying on any warning.
- **CIMEC endpoint was not reachable for live verification from the authoring environment.** API version, field names, paging support, availability and data-use permissions must be confirmed. The app handles failures by displaying `DATE NEVERIFICATE`; it does not silently label areas safe.
- **Not a legal advice or permission app.** Romania's OG 43/2000 includes requirements relating to metal detectors, archaeological protected areas, permits and owner permissions. Registered sites are not an exhaustive catalogue of every restriction. Confirm current law and obtain necessary permits separately.
- **No full offline coverage.** OpenStreetMap tile cache contains only tiles previously viewed. Archaeological cache contains only the last successfully queried vicinity, and cached data is marked unverified if the online query fails. Full downloadable map packs and countrywide heritage synchronization are not included.
- Android may stop battery-intensive background tracking due to vendor battery settings. Confirm notification visibility and GPS operation on the target device.
- Some Android installations have no Romanian speech voice. Check TTS data installed in phone settings.
- User-defined distance buffers are **visual alerts only**, not legal boundaries.
- Continuous GPS uses battery and live network requests; internal query caching reduces API traffic to typically one set of calls per ~90 seconds or >650 m movement while GPS is stable.
- For permission to cache or redistribute CIMEC datasets, check the map service's applicable terms before broader use.

## Technical structure

- `app/src/main/java/ro/detectorist/app/MainActivity.java` — interactive UI, tap search, GPS controls
- `LocationService.java` — Android location foreground service, voice and vibration
- `HeritageRepository.java` — ArcGIS REST client, result pagination and private cache
- `RiskEngine.java` — geodesic distance, polygon holes, unknown/nearby/protected statuses
- `HeritageOverlay.java` — map archaeological features and selected position
- `Feature.java` — model class
- `app/src/test/.../RiskEngineTest.java` — pure Java unit tests

## Privacy

Location coordinates are sent to the CIMEC map server (and map tile requests to OpenStreetMap) to retrieve nearby data. The app does not have its own analytics, log-in, database server or subscriber system. Treat the background notification as a reminder that location is actively used.
