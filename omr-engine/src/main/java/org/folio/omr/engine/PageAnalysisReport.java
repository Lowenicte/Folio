// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.util.regex.*;
import org.slf4j.LoggerFactory;

/** Extract only fixed upstream rejection reasons; never retain OCR text or file names. */
final class PageAnalysisReport extends AppenderBase<ILoggingEvent> implements AutoCloseable {
  private static final Pattern INTERLINE = Pattern.compile("too (low|high) interline value of (\\d+) pixels");
  private final Logger logger = (Logger) LoggerFactory.getLogger("org.audiveris.omr.sheet.SheetStub");
  private volatile String reason = "UNKNOWN";
  private volatile int interline;

  PageAnalysisReport() { start(); logger.addAppender(this); }
  void begin() { reason = "UNKNOWN"; interline = 0; }
  @Override protected void append(ILoggingEvent event) {
    String message = event.getFormattedMessage();
    Matcher match = INTERLINE.matcher(message);
    if (match.find()) {
      reason = match.group(1).equals("low") ? "LOW_RESOLUTION" : "HIGH_INTERLINE";
      interline = Integer.parseInt(match.group(2));
    } else if (message.contains("Too few black pixels:")) reason = "ALMOST_BLANK";
  }
  void emit(int page, String stage, boolean valid, Throwable failure) {
    if (reason.equals("UNKNOWN") && failure != null) {
      for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
        if ("No regularly spaced lines found".equals(cause.getMessage())) reason = "NO_REGULAR_LINES";
        if ("No significant black lines found".equals(cause.getMessage())) reason = "NO_BLACK_LINES";
      }
    }
    System.err.printf(java.util.Locale.ROOT,
        "FOLIO_PAGE page=%d stage=%s valid=%s reason=%s interline=%d%n",
        page, stage, valid, valid ? "OK" : reason, interline);
  }
  @Override public void close() { logger.detachAppender(this); stop(); }
}
