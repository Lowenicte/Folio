# Audiveris Android port and alignment laboratory

## Faithful alignment extension (2026-09-15)

`j2d/` now contains relocated OpenJDK 25 Java2D geometry, including double-precision paths, integer rectangles, curved Area boolean operations and winding rules. Only JavaBeans annotations and Dimension's native toolkit initialization were removed. This is separate from the earlier approximate `geom/` experiment. `GeoPath` and `NaturalSpline` retain Audiveris's original numerical code; the latter's debug-only Graphics2D rendering method was removed. Original hashes, transformed hashes and the reproducible transformation are in `JAVA2D-UPSTREAM.json` and `tools/port_java2d.py`.

Across 1,410 staff curves extracted from the two complete reference scores, 46,530 coordinate/derivative pairs match the original Audiveris numerics bit for bit on the JVM. The Android emulator test also passes, with zero maximum ordinate error. Random curved Area boolean operations are separately checked against desktop Java2D. This verifies these dependencies; it does **not** establish full Android recognition parity.

The unchanged complete recognition pipeline is compiled and traced in the optional desktop `:omr-engine` module. See [its README](../omr-engine/README.md). `LayoutProbe` remains the old experimental algorithm and is not promoted to the aligned recognizer.

This is a **partial source port and dependency experiment**, not an Android build of the complete Audiveris recognizer. `:omr-core` runs on JVM and Android; `:omr-lab` is a separate, offline Android application (`org.folio.omrlab`). Folio's production `:app` does not depend on either module.

## Ported and adapted code

- Audiveris 5.11.0 `IntegerFunction`, `HiLoPeakFinder`, `Range`, `Line`, `BasicLine`: retained numerical bodies; removed plotting, JAXB annotations and path export; relocated namespaces and geometry types.
- `AdaptiveBinarizer`: Audiveris adaptive threshold formula and 37×37 clipped window, implemented with sliding row/column sums. The additional accumulation arrays use O(width) memory. Input and output rasters still each use O(width×height).
- `ScaleProbe`: adapted vertical run histograms and peak extraction from `ScaleBuilder`; only the primary interline/line scale. It omits secondary scale, beam decisions, Sheet state and dialogs.
- `VerticalCore`: adapted `AreaUtil.verticalCore` for a linear pixel ribbon, preserving the original internal-gap behavior. It does not implement curved `GeoPath` ribbons.
- `geom/`: 21 Apache Harmony-derived files with Apache-2.0 source headers, obtained from iText 5.5.13.2 sources. No iText PDF code or iText AGPL `PolylineShape` classes are included. This is the earlier relocated subset; `Rectangle` differs from integer AWT rectangles and `GeneralPath` uses float coordinates. Faithful migration now uses the separate OpenJDK `j2d/` implementation described above.
- `GeometryProbe`: explicit JTS polygon operations, tested on Android. Curves, winding rules and arbitrary Java2D `Area` semantics are not transparently substituted.
- JGraphT: original 1.5.2 graph library reused. No port/rewrite was needed for the tested connectivity operations.

`LayoutProbe` is explicitly **Folio experimental glue**: strip-based staff tracing, two-staff piano pairing and cross-staff bar candidates. It exercises migrated algorithms and dependencies but does not contain Audiveris `LinesRetriever`, `BarsRetriever`, `SIGraph` or `MeasuresBuilder`. Its low real-score precision is recorded; do not present it as full Audiveris or use it as a production recognition backend.

## Build

JDK 17, Android SDK 36, Gradle wrapper 9.4.1. Configure `ANDROID_HOME` or `local.properties` with your SDK path. No private score files are required to build the app or run JVM unit tests.

```sh
./gradlew :omr-core:test :omr-lab:assembleDebug :omr-lab:lintDebug
```

Install `omr-lab/build/outputs/apk/debug/omr-lab-debug.apk`. Select a PDF, PNG or JPEG. Each page is processed in a cancellable background worker, with a bounded render resolution. Export produces **diagnostic JSON**, not a Folio structure import. Source PDFs are opened read-only. No internet or storage permissions are requested; file access uses the system document picker.

## Reproduce differential testing

`src/test/java/org/folio/omr/DesktopProbe.java` is compiled by `:omr-core:testClasses`. It loads the **unmodified desktop Audiveris JAR through reflection**, not a duplicated reference implementation. Use the desktop Audiveris distribution's runtime (the desktop JAR targets a newer JVM), with these classpath entries:

1. `omr-core/build/classes/java/test`
2. The classpath printed by `:omr-core:runtimeClasspath`
3. The unmodified Audiveris distribution's `app/*`

```text
java -Djava.awt.headless=true -cp <classpath> org.folio.omr.DesktopProbe true desktop.json <page-01.png> ...
```

This checks 1000 line fits, 100 peak histograms, and adaptive binarization on every supplied page. Input grayscale conversion is shared explicitly (integer BT.601 coefficients), so this isolates binarization from differing PDF renderers/color conversion. The Windows native PDF rendering pipeline is not claimed to match Android's PDF renderer.

`tools/evaluate_port.py` uses the prior independent Railgun vector reference. It expects 17 Beethoven page records followed by 7 Railgun records, matching this experiment's manifest. It uses the original matching policy: horizontal IoU ≥ 0.8, vertical coverage ≥ 0.9 and one-to-one matching. Candidate count alone is not an accuracy measure.

The device suite needs private fixtures and is opt-in. Build with `:omr-lab:assembleDebugAndroidTest`, install both APKs, and push 17 + 7 `page-NN.png` files into `/data/local/tmp/folio-omr-port/{beethoven,railgun}/`, plus `beethoven.pdf` and `railgun.pdf` in that root. Then run:

```sh
adb -s <your-test-emulator> shell am instrument -w org.folio.omrlab.test/androidx.test.runner.AndroidJUnitRunner
adb -s <your-test-emulator> exec-out run-as org.folio.omrlab cat files/android.json
```

The test harness uses shell streams for fixtures to avoid granting storage permissions to the application. Only the test APK has this harness. Tests cover actual Android raster/geometry/graph execution, PDF rendering and activity recreation. Private scores are not included in the source distribution.

## Licensing and provenance

The experimental combination is distributed under **AGPL-3.0-or-later**, retaining third-party licenses. `LICENSE`, `NOTICE`, `licenses/`, `UPSTREAM.json` and the in-app legal notices are part of the distribution. `UPSTREAM.json` records original and modified source hashes. The downloadable source archive contains both modules and a minimal independent Gradle project. This module boundary does not remove copyleft obligations if later linked into Folio.

## Next migration boundary

Keep the validated raster/numerical/geometry foundation. Next migrate Audiveris's run/section/filament and staff-line retrieval pipeline, then bar retrieval with the relevant symbol relationships. Test each stage against desktop artifacts before replacing `LayoutProbe`. Font display may use Android `Typeface`/`Canvas`; glyph rasterization used for recognition templates requires separate equivalence tests. Do not assume swapping the display font preserves recognition.
