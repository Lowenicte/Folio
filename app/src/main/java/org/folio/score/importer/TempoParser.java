package org.folio.score.importer;

import java.text.Normalizer;
import java.util.regex.*;

/** Accept explicit numeric tempo markings, never guess from titles, opus or page numbers. */
public final class TempoParser {
  private static final Pattern TEMPO =
      Pattern.compile(
          "(?i)(?:[♩♪♬𝅘𝅥qJh]\\s*[.·]?\\s*[=:：]|(?:bpm|tempo|速度)\\s*[=:：]?|[=＝])\\s*([0-9]{2,3})(?![0-9])|(?<![0-9])([0-9]{2,3})\\s*bpm");

  private static Matcher match(String text) {
    return TEMPO.matcher(Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC));
  }

  public static int parse(String text) {
    Matcher m = match(text);
    int result = 0;
    while (m.find()) {
      int n = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
      if (n >= 20 && n <= 300) {
        if (result > 0 && result != n) return 0;
        result = n;
      }
    }
    return result;
  }

  public static String evidence(String text) {
    Matcher m = match(text);
    return m.find() ? m.group().replaceAll("\\s+", " ") : "";
  }

  public static String repairPdfText(String text) {
    // Some Android PDF font mappings report a newline after each positioned glyph.
    // Repair only clearly fragmented streams, preserving actual spaces in the PDF text.
    String[] lines = text.split("[\\r\\n]+");
    int tiny = 0;
    for (String line : lines) if (line.strip().length() <= 2) tiny++;
    return lines.length >= 6 && tiny * 2 >= lines.length
        ? text.replace("\r", "").replace("\n", "")
        : text;
  }
}
