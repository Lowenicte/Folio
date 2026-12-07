package org.folio.score.structure;

import java.util.*;
import java.util.function.IntUnaryOperator;

/** User-confirmed occurrences; repeat symbols are not inferred by the geometry detector. */
public final class PlaybackOrder {
  public static int[] parse(String text, int count) {
    if (text.length() > 20000) throw new IllegalArgumentException("播放顺序过长");
    return parse(text, count, number -> number - 1);
  }

  /** The dialog uses bar numbers, but saved routes still use marker indices. */
  public static String fromMeasureNumbers(String text, int[] starts) {
    if (text.isBlank()) return "";
    if (text.length() > 200000) throw new IllegalArgumentException("播放顺序过长");
    int count = starts.length - 1;
    int[] order = parse(text, count, number -> Arrays.binarySearch(starts, number));
    String path = format(order, index -> index + 1);
    if (path.length() > 20000) throw new IllegalArgumentException("播放顺序过长");
    return path;
  }

  public static String toMeasureNumbers(String path, int[] starts) {
    return path.isBlank() ? "" : format(parse(path, starts.length - 1), index -> starts[index]);
  }

  private static String format(int[] order, IntUnaryOperator numberAt) {
    StringJoiner result = new StringJoiner(",");
    for (int first = 0; first < order.length; ) {
      int last = first;
      while (last + 1 < order.length && order[last + 1] == order[last] + 1) last++;
      int start = numberAt.applyAsInt(order[first]);
      result.add(
          first == last ? String.valueOf(start) : start + "-" + numberAt.applyAsInt(order[last]));
      first = last + 1;
    }
    return result.toString();
  }

  private static int[] parse(String text, int count, IntUnaryOperator indexOf) {
    if (text.isBlank()) {
      int[] a = new int[count];
      for (int i = 0; i < count; i++) a[i] = i;
      return a;
    }
    List<Integer> out = new ArrayList<>();
    try {
      for (String token : text.replace('，', ',').split(",", -1)) {
        String[] ends = token.trim().split("-", -1);
        if (ends.length > 2) throw new NumberFormatException();
        int first = indexOf.applyAsInt(Integer.parseInt(ends[0].trim())),
            last = ends.length == 2 ? indexOf.applyAsInt(Integer.parseInt(ends[1].trim())) : first;
        if (first < 0 || last < first || last >= count || out.size() + last - first + 1 > 20000)
          throw new NumberFormatException();
        for (int i = first; i <= last; i++) out.add(i);
      }
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("请使用框上标出的起始小节编号，格式如 1-8,1-6,9-16");
    }
    return out.stream().mapToInt(Integer::intValue).toArray();
  }
}
