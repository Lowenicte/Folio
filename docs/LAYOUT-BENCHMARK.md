# Real-score layout benchmark

`LayoutBenchmarkTest` is an opt-in instrumentation harness for privately supplied PDF fixtures. It calls the production `LayoutDetector` with two staves, using Android `PdfRenderer` at the analysis width of 1600 pixels and 3.6 megapixel cap. It exports every page as PNG plus normalized candidate regions and detector-only elapsed time in `baseline.json`.

Passing this harness means the analysis completed. It does **not** assert musical accuracy. Compare exported regions against independently annotated systems and measures; counts alone are insufficient because false splits and missed boundaries can cancel out.

## Run on a development emulator

Build/install the app and its instrumentation APK. Use an explicitly selected development emulator, then place authorized fixtures in the app's external files directory:

```powershell
adb -s emulator-5554 shell mkdir -p /sdcard/Android/data/org.folio.score/files/layout-benchmark
adb -s emulator-5554 push 'C:/private-fixtures/sample.pdf' /sdcard/Android/data/org.folio.score/files/layout-benchmark/sample.pdf
adb -s emulator-5554 shell am instrument -w -e class org.folio.score.LayoutBenchmarkTest -e layoutFixtures sample org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5554 pull /sdcard/Android/data/org.folio.score/files/layout-benchmark/sample C:/private-results/sample
```

Use comma-separated ASCII basenames for several fixtures, without extensions. Without `layoutFixtures`, the test skips. Use output directories outside public source/release packages for copyrighted or private scores. Elapsed time excludes PDF rendering and PNG export, and varies by device and warmup.

## 2026-09-15 baseline findings

The 1.3 detector was run on 24 pages from two user-authorized piano scores (17 scanned pages and 7 vector pages). Detailed visual checks on their first two pages exposed ledger lines being grouped as staff lines, aligned stems accepted as barlines, missed staves, and cross-system pairing after a missed staff. First-page candidate counts were 66 versus 34 actual measures and 26 versus 20 actual measures. These are illustrative counts, not corpus precision or recall.

In one vector-score system, real barlines had 100% coverage inside the correct staff bounds but only 51–60% inside the mistakenly detected bounds. In another, aligned stems passed with 100% coverage in both staves. A single coverage-threshold adjustment cannot address both failures.

The current rule-based detector is a comparison baseline, not a validated general-purpose piano layout recognizer.

## Follow-up: pretrained inference comparison

On 2026-09-15, all 24 fixture pages were also processed locally by Audiveris 5.11.0, the released MeasureDetector v1.0 frozen Faster R-CNN graph (2019-05-16), and the homr 0.7.0 segmentation/layout frontend with its segnet_308 ONNX checkpoint. No training or fine-tuning was performed. The homr experiment did not run its Transformer transcription backend; a separately labelled adapter grouped native barline candidates into intervals, so its results must not be described as full homr transcription accuracy.

On one 7-page vector score with 150 independently vector-derived, visually checked measure regions, the horizontal-interval benchmark matched 89 legacy regions, 150 Audiveris regions, 148 MeasureDetector regions, and 137 homr-plus-adapter regions. Matching required horizontal IoU >= 0.8 and coverage of >= 90% of the reference staff-system height, with one-to-one assignment. Audiveris had one additional false region at a courtesy key signature. MeasureDetector located all 150 candidate regions, but two narrow intervals failed the matching threshold; its box edges also require refinement. These figures are fixture-specific, not general OMR or rhythm accuracy.

Printed row-start numbers proved useful as independent checks. The vector PDF yielded all 39 printed numbers; a 72-to-75 interval correctly exposed the extra courtesy region. A separate small OCR probe improved with tight number crops and recognition-only inference, but still confused 35 with 55 and 61 with 01 on the scan. Numbers should flag inconsistent layouts, not silently force corrections.

The local investigation contains private model outputs, overlays, environment locks, weight hashes and scripts under the workspace's `res/omr-comparison-20260915`. It is intentionally excluded from public source/release packages. Production detection remains unchanged. Next integration work should reuse the existing structure and playback interfaces, validate independent held-out scores, and evaluate Android deployment separately. Available rhythm slots do not establish trustworthy timing; the tested Audiveris output still contains many duration-excess flags.
