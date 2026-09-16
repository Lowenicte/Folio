package org.folio.score.importer;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.regex.*;

public final class NaturalOrder implements Comparator<String> {
  private static final Pattern PART = Pattern.compile("[0-9]+|[^0-9]+");

  @Override
  public int compare(String a, String b) {
    Matcher x = PART.matcher(a), y = PART.matcher(b);
    while (x.find()) {
      if (!y.find()) return 1;
      String p = x.group(), q = y.group();
      int c;
      if (Character.isDigit(p.charAt(0)) && Character.isDigit(q.charAt(0)))
        c = new BigInteger(p).compareTo(new BigInteger(q));
      else c = p.compareToIgnoreCase(q);
      if (c != 0) return c;
    }
    return y.find() ? -1 : a.compareToIgnoreCase(b);
  }
}
