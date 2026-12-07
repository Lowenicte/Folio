package org.folio.score.structure;

import java.util.*;
import org.json.*;

/**
 * Original-page normalized geometry. Timing is explicit and intentionally independent of pixels.
 */
public final class ScoreStructure {
  public static class Region {
    public int page, system;
    public float left, top, right, bottom;

    public Region(int page, int system, float l, float t, float r, float b) {
      this.page = page;
      this.system = system;
      left = l;
      top = t;
      right = r;
      bottom = b;
    }
  }

  /** The first region keeps the v1 API; continuations belong to the SAME logical measure. */
  public static final class Measure extends Region {
    public double quarters = -1;
    public int bpm;

    /** Number of bars represented by this printed region; 1 is an ordinary measure. */
    public int restMeasures = 1;

    public final List<Region> continuations = new ArrayList<>();

    public Measure(int p, int s, float l, float t, float r, float b) {
      super(p, s, l, t, r, b);
    }

    public List<Region> regions() {
      List<Region> result = new ArrayList<>();
      result.add(this);
      result.addAll(continuations);
      return result;
    }

    public double width() {
      double w = right - left;
      for (Region r : continuations) w += r.right - r.left;
      return w;
    }

    public Region regionAt(double fraction) {
      double x = Math.max(0, Math.min(.999999999, fraction)) * width();
      Region r = this;
      for (int i = 0; ; i++) {
        if (x < r.right - r.left || i == continuations.size()) return r;
        x -= r.right - r.left;
        r = continuations.get(i);
      }
    }

    public double fractionIn(Region region, double fraction) {
      double x = fraction * width();
      if (region != this) {
        x -= right - left;
        for (Region r : continuations) {
          if (r == region) break;
          x -= r.right - r.left;
        }
      }
      return Math.max(0, Math.min(1, x / (region.right - region.left)));
    }
  }

  public final List<Measure> measures = new ArrayList<>();
  public int numerator = 4, denominator = 4;
  public double tempoUnit = 1;
  public double turnLeadBeats = 1;
  public String method = "manual";
  public boolean reviewed, enabled = true, autoTurn = true, boxes = true;
  public String path = "";

  public double duration(Measure m) {
    return barDuration(m) * m.restMeasures;
  }

  public double barDuration(Measure m) {
    return m.quarters > 0 ? m.quarters : numerator * 4.0 / denominator;
  }

  public int restProgress(Measure m, double fraction) {
    return Math.max(1, Math.min(m.restMeasures, (int) (fraction * m.restMeasures) + 1));
  }

  /** One-based bar numbers for each marker, followed by the first number after the score. */
  public int[] measureStarts() {
    int[] starts = new int[measures.size() + 1];
    starts[0] = 1;
    for (int i = 0; i < measures.size(); i++)
      starts[i + 1] = starts[i] + measures.get(i).restMeasures;
    return starts;
  }

  public void sort() {
    measures.sort(
        Comparator.comparingInt((Measure m) -> m.page)
            .thenComparingDouble(m -> m.top)
            .thenComparingDouble(m -> m.left));
  }

  public void changed() {
    sort();
    path = "";
    reviewed = false;
  }

  /** Joining split geometry does not double its musical duration. The retained bar owns timing. */
  public void merge(int first, boolean retainNextTiming) {
    if (first < 0 || first + 1 >= measures.size()) return;
    Measure a = measures.get(first), b = measures.remove(first + 1);
    if (retainNextTiming) {
      a.quarters = b.quarters;
      a.bpm = b.bpm;
      a.restMeasures = b.restMeasures;
    }
    for (Region r : b.regions()) {
      Region tail = a.continuations.isEmpty() ? a : a.continuations.get(a.continuations.size() - 1);
      if (tail.page == r.page && tail.system == r.system) {
        tail.right = Math.max(tail.right, r.right);
        tail.top = Math.min(tail.top, r.top);
        tail.bottom = Math.max(tail.bottom, r.bottom);
      } else a.continuations.add(new Region(r.page, r.system, r.left, r.top, r.right, r.bottom));
    }
    changed();
  }

  public void delete(int index) {
    if (index + 1 < measures.size()) merge(index, true);
    else {
      measures.remove(index);
      changed();
    }
  }

  public String json() throws JSONException {
    JSONArray a = new JSONArray();
    for (Measure m : measures) {
      JSONArray extra = new JSONArray();
      for (Region r : m.continuations)
        extra.put(
            new JSONArray()
                .put(r.page)
                .put(r.system)
                .put(r.left)
                .put(r.top)
                .put(r.right)
                .put(r.bottom));
      a.put(
          new JSONArray()
              .put(m.page)
              .put(m.system)
              .put(m.left)
              .put(m.top)
              .put(m.right)
              .put(m.bottom)
              .put(m.quarters)
              .put(m.bpm)
              .put(extra)
              .put(m.restMeasures));
    }
    return new JSONObject()
        .put("schema", 3)
        .put("method", method)
        .put("turnLeadBeats", turnLeadBeats)
        .put("coordinateSpace", "original-normalized")
        .put("numerator", numerator)
        .put("denominator", denominator)
        .put("tempoUnit", tempoUnit)
        .put("reviewed", reviewed)
        .put("enabled", enabled)
        .put("autoTurn", autoTurn)
        .put("boxes", boxes)
        .put("path", path)
        .put("measures", a)
        .toString();
  }

  public static ScoreStructure parse(String text, int pages) throws JSONException {
    JSONObject j = new JSONObject(text);
    if (j.getInt("schema") < 1 || j.getInt("schema") > 3) throw new JSONException("不支持的谱面分析版本");
    if (!j.optString("coordinateSpace", "original-normalized").equals("original-normalized"))
      throw new JSONException("坐标空间不支持");
    ScoreStructure s = new ScoreStructure();
    s.method = j.optString("method", "staff-projection-v1");
    s.turnLeadBeats = j.optDouble("turnLeadBeats", 1);
    if (!Double.isFinite(s.turnLeadBeats) || s.turnLeadBeats < 0 || s.turnLeadBeats > 8)
      throw new JSONException("提前翻页拍数无效");
    if (j.has("pageCount") && j.getInt("pageCount") != pages)
      throw new JSONException("分析文件与当前谱面的页数不一致");
    s.numerator = j.optInt("numerator", 4);
    s.denominator = j.optInt("denominator", 4);
    s.tempoUnit = j.optDouble("tempoUnit", 1);
    if (s.numerator < 1
        || s.numerator > 32
        || !Set.of(1, 2, 4, 8, 16).contains(s.denominator)
        || !Double.isFinite(s.tempoUnit)
        || s.tempoUnit < .25
        || s.tempoUnit > 4) throw new JSONException("无效拍号或速度单位");
    s.reviewed = j.optBoolean("reviewed");
    s.enabled = j.optBoolean("enabled", true);
    s.autoTurn = j.optBoolean("autoTurn", true);
    s.boxes = j.optBoolean("boxes", true);
    s.path = j.optString("path", "");
    JSONArray a = j.getJSONArray("measures");
    if (a.length() > 10000) throw new JSONException("小节过多");
    for (int i = 0; i < a.length(); i++) {
      JSONArray v = a.getJSONArray(i);
      Measure m =
          new Measure(
              v.getInt(0),
              v.getInt(1),
              (float) v.getDouble(2),
              (float) v.getDouble(3),
              (float) v.getDouble(4),
              (float) v.getDouble(5));
      m.quarters = v.optDouble(6, -1);
      m.bpm = v.optInt(7, 0);
      double restMeasures = v.length() > 9 ? v.getDouble(9) : 1;
      if (!Double.isFinite(restMeasures)
          || restMeasures != Math.rint(restMeasures)
          || restMeasures < 1
          || restMeasures > 999) throw new JSONException("休止小节数应为 1–999");
      m.restMeasures = (int) restMeasures;
      if (m.bpm != 0 && (m.bpm < 20 || m.bpm > 300)) throw new JSONException("小节速度无效");
      JSONArray extra = v.optJSONArray(8);
      if (extra != null) {
        if (extra.length() > 64) throw new JSONException("小节片段过多");
        Region previous = m;
        for (int k = 0; k < extra.length(); k++) {
          JSONArray q = extra.getJSONArray(k);
          Region r =
              new Region(
                  q.getInt(0),
                  q.getInt(1),
                  (float) q.getDouble(2),
                  (float) q.getDouble(3),
                  (float) q.getDouble(4),
                  (float) q.getDouble(5));
          validate(r, pages);
          if (r.page < previous.page || (r.page == previous.page && r.top < previous.top))
            throw new JSONException("跨页片段顺序无效");
          m.continuations.add(r);
          previous = r;
        }
      }
      validate(m, pages);
      if (m.page < 0
          || m.page >= pages
          || !Float.isFinite(m.left + m.top + m.right + m.bottom)
          || m.left < 0
          || m.top < 0
          || m.right > 1
          || m.bottom > 1
          || m.left >= m.right
          || m.top >= m.bottom
          || !Double.isFinite(m.quarters)
          || (m.quarters != -1 && (m.quarters < .125 || m.quarters > 128)))
        throw new JSONException("小节坐标或拍长无效");
      s.measures.add(m);
    }
    try {
      s.order();
    } catch (IllegalArgumentException e) {
      throw new JSONException(e.getMessage());
    }
    return s;
  }

  public int[] order() {
    return PlaybackOrder.parse(path, measures.size());
  }

  private static void validate(Region r, int pages) throws JSONException {
    if (r.page < 0
        || r.page >= pages
        || r.system < 0
        || !Float.isFinite(r.left + r.top + r.right + r.bottom)
        || r.left < 0
        || r.top < 0
        || r.right > 1
        || r.bottom > 1
        || r.right <= r.left
        || r.bottom <= r.top) throw new JSONException("小节坐标无效");
  }
}
