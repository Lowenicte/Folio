package org.folio.score.diagnostics;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Bounded journal. Call on the diagnostic worker; names never come from user data. */
public final class RotatingJournal {
  private final File directory;
  private final int count;
  private final long limit;

  public RotatingJournal(File directory, int count, long limit) throws IOException {
    this.directory = directory;
    this.count = count;
    this.limit = limit;
    if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("journal_directory");
  }

  public File file(int index) {
    return new File(directory, "events-" + index + ".jsonl");
  }

  public void append(String line) throws IOException {
    byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
    if (bytes.length > limit) throw new IOException("event_too_large");
    if (file(0).length() + bytes.length > limit) {
      Files.deleteIfExists(file(count - 1).toPath());
      for (int i = count - 2; i >= 0; i--)
        if (file(i).exists()) Files.move(file(i).toPath(), file(i + 1).toPath());
    }
    try (var out = new FileOutputStream(file(0), true)) {
      out.write(bytes);
    }
  }

  public void clear() throws IOException {
    for (int i = 0; i < count; i++) Files.deleteIfExists(file(i).toPath());
  }
}
