package org.folio.score.data;

import org.json.JSONException;
import org.json.JSONObject;

/** Versioned metadata. Page and ink coordinates never depend on the display resolution. */
public final class Score {
  public final java.util.LinkedHashSet<String> categories = new java.util.LinkedHashSet<>();
  public String id, title, kind = "PDF", folder = "", composer = "", audio = "";
  public String audioTitle = "", onlineSource = "";
  public String sourceUri = "", sourceParent = "", sourceRoot = "", sourceName = "";
  public long loopA, loopB;
  public int countInBars, subdivision = 1;
  public float practiceSpeed = 1f, audioVolume = 1f;
  public boolean visualBeat = true, clickAudible = true, accentBeat = true;
  public String tempoStatus = "未识别", tempoEvidence = "";
  public float split = .5f;
  public int pages = 1, position = 0, bpm = 80, beats = 4, offsetMs = 0;
  public long created = System.currentTimeMillis(), opened = 0;
  public boolean favorite, half, loop, tempoDetected, spread, spreadSlide;

  public Score(String id, String title) {
    this.id = id;
    this.title = title;
  }

  public JSONObject json() {
    try {
      return new JSONObject()
          .put("categories", new org.json.JSONArray(categories))
          .put("loopA", loopA)
          .put("loopB", loopB)
          .put("countInBars", countInBars)
          .put("subdivision", subdivision)
          .put("practiceSpeed", practiceSpeed)
          .put("audioVolume", audioVolume)
          .put("visualBeat", visualBeat)
          .put("clickAudible", clickAudible)
          .put("accentBeat", accentBeat)
          .put("onlineSource", onlineSource)
          .put("split", split)
          .put("turnModel", 2)
          .put("sourceUri", sourceUri)
          .put("sourceParent", sourceParent)
          .put("sourceRoot", sourceRoot)
          .put("sourceName", sourceName)
          .put("tempoStatus", tempoStatus)
          .put("tempoEvidence", tempoEvidence)
          .put("id", id)
          .put("title", title)
          .put("kind", kind)
          .put("folder", folder)
          .put("composer", composer)
          .put("audio", audio)
          .put("audioTitle", audioTitle)
          .put("pages", pages)
          .put("position", position)
          .put("bpm", bpm)
          .put("beats", beats)
          .put("offsetMs", offsetMs)
          .put("created", created)
          .put("opened", opened)
          .put("favorite", favorite)
          .put("half", half)
          .put("spread", spread)
          .put("spreadSlide", spreadSlide)
          .put("loop", loop)
          .put("tempoDetected", tempoDetected);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  public static Score from(JSONObject j) {
    Score s = new Score(j.optString("id"), j.optString("title"));
    org.json.JSONArray tags = j.optJSONArray("categories");
    if (tags != null)
      for (int i = 0; i < Math.min(1000, tags.length()); i++) {
        String id = tags.optString(i);
        if (!id.isEmpty()) s.categories.add(id);
      }
    s.loopA = Math.max(0, j.optLong("loopA"));
    s.loopB = Math.max(0, j.optLong("loopB"));
    s.countInBars = Math.max(0, Math.min(4, j.optInt("countInBars")));
    s.subdivision = Math.max(1, Math.min(4, j.optInt("subdivision", 1)));
    s.practiceSpeed = Math.max(.5f, Math.min(1.5f, (float) j.optDouble("practiceSpeed", 1)));
    s.audioVolume = Math.max(0, Math.min(1, (float) j.optDouble("audioVolume", 1)));
    s.visualBeat = j.optBoolean("visualBeat", true);
    s.clickAudible = j.optBoolean("clickAudible", true);
    s.accentBeat = j.optBoolean("accentBeat", true);
    s.onlineSource = j.optString("onlineSource");
    s.split = Math.max(.3f, Math.min(.7f, (float) j.optDouble("split", .5)));
    s.kind = j.optString("kind", "PDF");
    s.folder = j.optString("folder");
    s.composer = j.optString("composer");
    s.audio = j.optString("audio");
    s.audioTitle = j.optString("audioTitle");
    s.pages = Math.max(1, j.optInt("pages", 1));
    s.position = j.optInt("position");
    if (j.optInt("turnModel", 1) < 2) s.position -= s.position % 2;
    s.sourceUri = j.optString("sourceUri");
    s.sourceParent = j.optString("sourceParent");
    s.sourceRoot = j.optString("sourceRoot");
    s.sourceName = j.optString("sourceName");
    s.tempoStatus =
        j.optString("tempoStatus", j.optBoolean("tempoDetected") ? "谱面建议速度" : "未识别 · 当前使用手动速度");
    s.tempoEvidence = j.optString("tempoEvidence");
    s.bpm = Math.max(20, Math.min(300, j.optInt("bpm", 80)));
    s.beats = Math.max(1, Math.min(12, j.optInt("beats", 4)));
    s.offsetMs = j.optInt("offsetMs");
    s.created = j.optLong("created");
    s.opened = j.optLong("opened");
    s.favorite = j.optBoolean("favorite");
    s.half = j.optBoolean("half");
    s.spread = j.optBoolean("spread");
    s.spreadSlide = j.optBoolean("spreadSlide");
    s.loop = j.optBoolean("loop");
    s.tempoDetected = j.optBoolean("tempoDetected");
    return s;
  }

  public Score copy() {
    return from(json());
  }
}
