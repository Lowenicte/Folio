package org.folio.score.structure;

import java.util.*;

/** User-confirmed occurrences; repeat symbols are not inferred by the geometry detector. */
public final class PlaybackOrder {
  public static int[] parse(String text, int count) {
    if (text.isBlank()) {
      int[] a = new int[count];
      for (int i = 0; i < count; i++) a[i] = i;
      return a;
    }
    if (text.length() > 20000) throw new IllegalArgumentException("播放顺序过长");
    List<Integer> out = new ArrayList<>();
    try {
      for (String token : text.replace('，', ',').split(",", -1)) {
        String[] ends = token.trim().split("-", -1);
        if (ends.length > 2) throw new NumberFormatException();
        int first = Integer.parseInt(ends[0].trim()),
            last = ends.length == 2 ? Integer.parseInt(ends[1].trim()) : first;
        if (first < 1 || last < first || last > count || out.size() + last - first + 1 > 20000)
          throw new NumberFormatException();
        for (int n = first; n <= last; n++) out.add(n - 1);
      }
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("顺序格式为 1-8,1-6,9-16，小节编号不能超过已标记数量");
    }
    return out.stream().mapToInt(Integer::intValue).toArray();
  }
}
