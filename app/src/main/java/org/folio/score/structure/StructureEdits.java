package org.folio.score.structure;

import java.util.*;

/** Page-space correction operations; no recognition bounds are treated as editing limits. */
public final class StructureEdits {
  private StructureEdits() {}

  public static final class Gap extends ScoreStructure.Region {
    public final ScoreStructure.Region before, after;

    private Gap(
        int page,
        int system,
        float l,
        float t,
        float r,
        float b,
        ScoreStructure.Region before,
        ScoreStructure.Region after) {
      super(page, system, l, t, r, b);
      this.before = before;
      this.after = after;
    }

    public boolean atRowEdge() {
      return before == null || after == null;
    }
  }

  /** Finds an uncovered part of an existing row, including its first/last missing measure. */
  public static Gap gapAt(ScoreStructure data, int page, float x, float y) {
    if (!Float.isFinite(x + y) || x < 0 || x > 1 || y < 0 || y > 1) return null;
    Map<Integer, List<ScoreStructure.Region>> rows = new LinkedHashMap<>();
    for (var measure : data.measures)
      for (var region : measure.regions()) {
        if (region.page != page) continue;
        if (x >= region.left && x <= region.right && y >= region.top && y <= region.bottom)
          return null;
        rows.computeIfAbsent(region.system, key -> new ArrayList<>()).add(region);
      }
    Gap best = null;
    float distance = Float.POSITIVE_INFINITY;
    for (var row : rows.values()) {
      float top = 1, bottom = 0;
      ScoreStructure.Region before = null, after = null;
      boolean covered = false;
      for (var r : row) {
        top = Math.min(top, r.top);
        bottom = Math.max(bottom, r.bottom);
        if (x >= r.left && x <= r.right) covered = true;
        if (r.right < x && (before == null || r.right > before.right)) before = r;
        if (r.left > x && (after == null || r.left < after.left)) after = r;
      }
      if (covered || y < top || y > bottom) continue;
      float left = before == null ? x : before.right;
      float right = after == null ? x : after.left;
      float d = Math.abs(y - (top + bottom) / 2);
      if (right - left >= .008f && d < distance) {
        best = new Gap(page, row.get(0).system, left, top, right, bottom, before, after);
        distance = d;
      }
    }
    return best;
  }

  public static void insert(ScoreStructure data, Gap gap, int count) {
    validateInsert(data, gap, count);
    for (int i = 0; i < count; i++) {
      data.measures.add(
          new ScoreStructure.Measure(
              gap.page,
              gap.system,
              gap.left + (gap.right - gap.left) * i / count,
              gap.top,
              gap.left + (gap.right - gap.left) * (i + 1) / count,
              gap.bottom));
    }
    data.changed();
  }

  public static void validateInsert(ScoreStructure data, Gap gap, int count) {
    if (gap == null || count < 1 || count > 32 || data.measures.size() + count > 10000)
      throw new IllegalArgumentException("补入数量应为 1–32，总标记数不能超过 10000");
    if ((gap.right - gap.left) / count < .002f)
      throw new IllegalArgumentException("区域太窄，请减少数量或选择更远的边界");
  }

  public static void extend(ScoreStructure data, Gap gap) {
    if (gap == null || !gap.atRowEdge()) throw new IllegalArgumentException("请选择谱行首尾的未覆盖区域");
    if (gap.before == null) gap.after.left = gap.left;
    else gap.before.right = gap.right;
    data.changed();
  }
}
