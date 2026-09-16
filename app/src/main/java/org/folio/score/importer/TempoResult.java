package org.folio.score.importer;

public final class TempoResult {
  public final int bpm;
  public final String status, evidence;

  public TempoResult(int bpm, String status, String evidence) {
    this.bpm = bpm;
    this.status = status;
    this.evidence = evidence;
  }

  public static TempoResult text(String text, String source) {
    int bpm = TempoParser.parse(text);
    String evidence = TempoParser.evidence(text);
    return new TempoResult(bpm, bpm > 0 ? source : "未找到明确的 BPM 标记", evidence);
  }
}
