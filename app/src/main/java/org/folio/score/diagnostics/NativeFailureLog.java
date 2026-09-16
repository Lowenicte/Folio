// SPDX-License-Identifier: Apache-2.0
package org.folio.score.diagnostics;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;

/** Keep only crash signatures/frames, never general OMR output, environment or heap dumps. */
public final class NativeFailureLog {
  private static final Pattern PID = Pattern.compile("^FOLIO_BOOT pid=(\\d+) ");
  private static final Pattern PATH =
      Pattern.compile("(?:[A-Za-z]:[\\\\/]|/)[^\\s\\]\"'<>(),;]+(?:[\\\\/][^\\s\\]\"'<>(),;]+)*");
  private static final Pattern EXCEPTION =
      Pattern.compile("(?:[\\w$]+\\.)+[\\w$]*(?:Exception|Error)\\b");
  private static final int MAX_INPUT = 2 * 1024 * 1024, MAX_OUTPUT = 24 * 1024;

  public static String pid(File log) throws IOException {
    if (!log.isFile()) return "";
    try (BufferedReader reader = reader(log)) {
      for (int i = 0; i < 12; i++) {
        String line = reader.readLine();
        if (line == null) break;
        Matcher match = PID.matcher(line);
        if (match.find()) return match.group(1);
      }
    }
    return "";
  }

  public static String read(File log) throws IOException {
    if (!log.isFile()) return "";
    StringBuilder out = new StringBuilder();
    try (BufferedReader reader = reader(log)) {
      int consumed = 0;
      for (String line; (line = reader.readLine()) != null && consumed < MAX_INPUT; ) {
        consumed += line.length();
        String safe = line(line);
        if (!safe.isEmpty() && out.length() + safe.length() < MAX_OUTPUT)
          out.append(safe).append('\n');
      }
    }
    return out.toString();
  }

  static String line(String raw) {
    String text = raw.trim();
    // logcat -v brief prefixes platform-native messages with a tag and pid.
    if (text.matches("^[VDIWEF]/.*")) {
      int split = text.indexOf("): ");
      if (split >= 0) text = text.substring(split + 3).trim();
    }
    if (text.startsWith("Exception in thread")
        || text.startsWith("Caused by:")
        || EXCEPTION.matcher(text).lookingAt()) {
      Matcher match = EXCEPTION.matcher(text);
      return match.find() ? match.group() : "";
    }
    boolean keep =
        text.startsWith("FOLIO_BOOT ")
            || text.matches(
                "FOLIO_PAGE page=\\d+ stage=[A-Z_]+ valid=(true|false) reason=[A-Z_]+"
                    + " interline=\\d+")
            || text.matches("FOLIO_INPUT page=\\d+ width=\\d+ height=\\d+")
            || text.startsWith("Folio OMR:")
            || text.startsWith("at org.")
            || text.startsWith("at java.")
            || text.startsWith("at javax.")
            || text.startsWith("#  SIG")
            || text.startsWith("# SIG")
            || text.startsWith("signal ")
            || text.startsWith("# A fatal error")
            || text.startsWith("#  Internal Error")
            || text.startsWith("# JRE version:")
            || text.startsWith("# Java VM:")
            || text.startsWith("# Problematic frame:")
            || text.startsWith("# Native memory allocation")
            || text.startsWith("# There is insufficient memory")
            || text.startsWith("# malloc")
            || text.startsWith("Abort message:")
            || text.startsWith("FORTIFY:")
            || text.startsWith("fdsan:")
            || text.startsWith("Scudo ERROR:")
            || text.startsWith("Pointer tag")
            || text.startsWith("Fatal signal")
            || text.startsWith("Error occurred during initialization of VM")
            || text.startsWith("Could not reserve enough space")
            || text.startsWith("Unrecognized VM option")
            || text.startsWith("CANNOT LINK EXECUTABLE")
            || text.startsWith("Error: dl failure")
            || text.matches("#\\s+(?:assert|guarantee|fatal error|Native memory allocation).*")
            || text.matches("#?\\s*[Jjv]\\s+[0-9a-zA-Z_$].*")
            || text.matches("#?\\s*[CVJjv]\\s+\\[.*")
            || text.matches("#\\d+\\s+pc\\s+.*");
    if (!keep) return "";
    // Preserve library basename/offset; redact device/user source and cache directory paths.
    Matcher paths = PATH.matcher(text);
    StringBuffer redacted = new StringBuffer();
    while (paths.find()) {
      String path = paths.group();
      int end = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
      String base = path.substring(end + 1);
      String replacement =
          base.matches("lib[\\w.-]+\\.so(?:\\+0x[0-9a-fA-F]+)?") ? "<lib>/" + base : "<path>";
      paths.appendReplacement(redacted, Matcher.quoteReplacement(replacement));
    }
    paths.appendTail(redacted);
    text = redacted.toString();
    return text.substring(0, Math.min(text.length(), 1600));
  }

  private static BufferedReader reader(File file) throws IOException {
    return new BufferedReader(
        new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
  }
}
