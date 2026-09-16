# Faithful Audiveris engine baseline

This module compiles **Audiveris 5.11.0's original recognition algorithms**, commit
`9e1e55cd2746037d059345881c53e6a6754bffbd`. It provides a headless library entry
and stage-by-stage differential testing against the original desktop binary.
It requires original Java2D, fonts/models and native OCR. In 1.4.1, production
`:app` runs this source-built JAR through `:omr-mobile`'s embedded Android OpenJDK
child process. It works offline on the device. See [mobile build and limits](../docs/AUDIVERIS-MOBILE.md).

## Architecture

- `src/upstream/java`: original source, byte-for-byte hashes in `UPSTREAM.json`.
  No tuning, recognition steps, graph relationships or small-measure rules removed.
- `src/compat/java/RunTable.java`: one serialization-only override, with its exact
  diff in `serialization-compat.patch`. JAXB must restore an empty sequence array
  when reading a zero-width vertical (or zero-height horizontal) run table. Original
  code leaves it null and fails in `afterUnmarshal`; the Beethoven corpus exposed
  this during book reduction. Normal recognition/math bodies remain unchanged.
- `src/upstream/resources`: original installed resources, including classifier
  and music fonts. `BACKEND-LOCK.json` pins every resource and dependency JAR.
- `HeadlessEngine.analyze(input, output, trace, pages)`: runs the pipeline without
  calling `Main.main`, launching Swing windows or calling `System.exit`. Upstream
  configuration is process-global; use an isolated worker process, one job at a time.
- `StagedRun`: calls the original steps from LOAD to PAGE, then book reduction and
  OMR storage. This same harness runs against the reference binary.
- `SnapshotWriter`: records input raster hashes, scale, staff control points,
  part membership, symbols/relations and measure geometry at each stage. Entity
  IDs and elapsed time are kept outside comparisons; numerical values are retained.
- `:omr-core`: separately contains Android-compatible original numerical and
  Java2D geometry implementations, validated against this baseline. Its old
  `LayoutProbe` is not the recognizer in this module.

## Build

Use the project's Gradle wrapper and JDK 17 to run Gradle. Compilation of this
module requires JDK 21 or newer; the pinned test environment uses Temurin 25.
The original source uses Java 21 language features. Compiled bytecode targets 21.

Obtain the official Audiveris 5.11.0 desktop distribution. Pass its `app` directory
as `audiverisDistribution`; it must contain the versions in `BACKEND-LOCK.json`.
This bootstrap uses the distribution's dependency JARs, **excluding audiveris.jar**.
It does not download executables or OCR data during a build or recognition job.

```sh
./gradlew -PwithAudiverisEngine=true -PengineJdk=/path/to/jdk-25 \
  -PaudiverisDistribution=/path/to/Audiveris/app :omr-engine:jar
```

`verifyBaseline` checks original source, resources and dependency hashes before
compiling. Normal Android builds consume the prepackaged JAR produced by this module. The engine
JAR alone is not a standalone application; use its runtime dependency classpath
and installed English Tesseract data. Run the API adapter with a compatible JDK:

```text
java -Djava.awt.headless=true -cp <engine.jar + pinned dependency jars> org.folio.omr.engine.HeadlessEngine input.tiff output-directory trace-directory
```

The adapter's public arguments do not expose AWT or Swing types. Android retains
OpenJDK raster/font implementations in its child process; these dependencies have
not been approximated or removed. A direct ART/Dex rewrite remains experimental.

## Differential verification

The local private corpus contains 17 scanned Beethoven pages and 7 Railgun pages.
Reference and candidate must receive the **same raster bytes**; native desktop PDF
rasterization and Android PdfRenderer are not assumed to produce the same pixels.

`tools/run_alignment.py` isolates APPDATA, pins English OCR data, snapshots the
engine JAR before running, records hashes/exit status and requires a COMPLETE marker.
This runner currently targets the pinned Windows distribution. Its default paths
refer to this workspace's earlier benchmark. Override `--input`, `--distribution`,
`--ocr-data` and `--engine` when reproducing elsewhere, or invoke `HeadlessEngine`
directly. Every final run uses an immutable JAR copy.

```sh
python omr-engine/tools/run_alignment.py --mode reference --score railgun --out /tmp/comparison
python omr-engine/tools/run_alignment.py --mode candidate --score railgun --out /tmp/comparison
python omr-engine/tools/compare_stages.py /tmp/comparison /tmp/strict.json
python omr-engine/tools/compare_reading_output.py /tmp/comparison/reference /tmp/comparison/candidate /tmp/reading.json
```

The strict report includes the recorded symbol/relationship fields and must not be presented as passed
when only layout matches. Original repeated runs can also differ in late symbol
graphs; that observation does not automatically explain every candidate difference.
The separate reading report checks exact raster/scale/staff/part/measure values at
all stages, and compares the saved OMR through Folio's existing schema-2 exporter.
  It rejects incomplete runs. It does not claim complete note or rhythm transcription
parity; snapshots are not an exhaustive serialization of every internal attribute.
No thresholds, graph sorting or recognition decisions are changed to make
comparisons pass.

For Android numerical verification, `SplineReferenceProbe` uses the original
Audiveris class to generate reference samples from real staff control points;
`FaithfulGeometryDeviceTest` consumes them on the emulator. The test fixtures are
private corpus derivatives and are not included in the source package.

The serialization regression is executable with
`:omr-engine:serializationRegression` (same engineJdk property). It checks 8 empty
and populated tables in both orientations, with identical XML and pixel weights
after a save/reload. Running that probe against the original desktop JAR reproduces
the null-array failure. The compatibility override restores constructor-equivalent
state; it neither discards glyphs nor changes run pixels.

## Licensing

Audiveris-derived code is AGPL-3.0-or-later; retain `LICENSE` and source provenance.
Relocated OpenJDK geometry is GPL-2.0 with Classpath Exception, with original
headers and notices in `omr-core/licenses`. Other dependencies and fonts retain
their upstream terms; the dependency binaries are not bundled in this source
project. Linking into Folio requires handling the combined distribution's licenses
and corresponding source; a module boundary alone does not change those duties.
