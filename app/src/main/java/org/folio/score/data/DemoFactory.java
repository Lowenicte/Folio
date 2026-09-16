package org.folio.score.data;

import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import java.io.*;
import org.folio.score.reader.PageSource;

/** Original, deliberately short exercises distributed under CC0; no third-party score scans. */
public final class DemoFactory {
  public static void create(android.content.Context context, LibraryStore store) throws Exception {
    Typeface musicFont = Typeface.createFromAsset(context.getAssets(), "Bravura.otf");
    String folder = "demo-folder";
    if (store.categories().stream().noneMatch(f -> f.id().equals(folder)))
      store.addCategory(folder, "开始练习");
    createScore(store, musicFont, folder, "demo-morning", "晨光 · Quiet Morning", false, 3, 80);
    createScore(store, musicFont, folder, "demo-strings", "六弦随想 · String Sketch", true, 2, 96);
  }

  private static void createScore(
      LibraryStore store,
      Typeface musicFont,
      String folder,
      String id,
      String title,
      boolean guitar,
      int pages,
      int bpm)
      throws Exception {
    Score score = new Score(id, title);
    score.categories.add(folder);
    score.composer = "Folio · 原创练习";
    score.pages = pages;
    score.bpm = bpm;
    score.tempoDetected = true;
    score.tempoStatus = "原创谱预设速度";
    score.tempoEvidence = "Tempo = " + bpm;
    File dir = store.directory(id);
    dir.mkdirs();
    PdfDocument doc = new PdfDocument();
    try {
      for (int page = 0; page < pages; page++) {
        PdfDocument.Page p =
            doc.startPage(new PdfDocument.PageInfo.Builder(800, 1130, page + 1).create());
        Canvas c = p.getCanvas();
        c.drawColor(Color.WHITE);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(Color.rgb(29, 34, 31));
        ink.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        ink.setTextSize(32);
        c.drawText(guitar ? "String Sketch" : "Quiet Morning", 65, 82, ink);
        ink.setTextSize(14);
        c.drawText("FOLIO ORIGINAL STUDIES  /  " + (guitar ? "GUITAR" : "PIANO"), 65, 112, ink);
        ink.setTextSize(16);
        c.drawText("Tempo = " + bpm + "     ·     4/4", 65, 160, ink);
        c.drawText("dolce", 65, 190, ink);
        for (int system = 0; system < 5; system++) {
          float top = 235 + system * 157;
          for (int staff = 0; staff < 2; staff++) {
            int lines = guitar && staff == 1 ? 6 : 5;
            float y = top + staff * 67;
            ink.setStrokeWidth(.7f);
            for (int line = 0; line < lines; line++)
              c.drawLine(65, y + line * 9, 735, y + line * 9, ink);
            for (int bar = 0; bar <= 4; bar++)
              c.drawLine(110 + bar * 156, y, 110 + bar * 156, y + (lines - 1) * 9, ink);
            ink.setTypeface(musicFont);
            ink.setTextSize(36);
            c.drawText(
                guitar && staff == 1 ? "\uE06D" : staff == 0 ? "\uE050" : "\uE062",
                72,
                y + (guitar && staff == 1 ? 23 : staff == 0 ? 27 : 9),
                ink);
            ink.setTypeface(Typeface.create("serif", Typeface.NORMAL));
            ink.setTextSize(16);
            if (system == 0) {
              c.drawText("4", 98, y + 16, ink);
              c.drawText("4", 98, y + 33, ink);
            }
            for (int bar = 0; bar < 4; bar++)
              for (int beat = 0; beat < 4; beat++) {
                float x = 128 + bar * 156 + beat * 33;
                int degree = (page + system + bar + beat) % 7;
                float noteY = y + 36 - degree * 4.5f;
                if (guitar && staff == 1) {
                  int[] strings = {3, 3, 2, 2, 1, 1, 1}, frets = {2, 3, 0, 2, 0, 1, 3};
                  float tabY = y + 9 * strings[degree];
                  ink.setColor(Color.WHITE);
                  c.drawRect(x - 3, tabY - 8, x + 11, tabY + 4, ink);
                  ink.setColor(Color.rgb(29, 34, 31));
                  ink.setTextSize(13);
                  c.drawText("" + frets[degree], x, tabY + 4, ink);
                } else {
                  c.save();
                  c.rotate(-18, x, noteY);
                  c.drawOval(x - 5, noteY - 3.5f, x + 5, noteY + 3.5f, ink);
                  c.restore();
                  ink.setStrokeWidth(1.2f);
                  c.drawLine(x + 4, noteY, x + 4, noteY - 27, ink);
                }
              }
          }
          ink.setTextSize(10);
          c.drawText("" + (1 + page * 20 + system * 4), 65, top - 12, ink);
        }
        ink.setTextSize(12);
        c.drawText("Folio · CC0 original exercise", 65, 1090, ink);
        c.drawText((page + 1) + " / " + pages, 680, 1090, ink);
        doc.finishPage(p);
      }
      try (OutputStream out = new FileOutputStream(new File(dir, "source.pdf"))) {
        doc.writeTo(out);
      }
    } finally {
      doc.close();
    }
    try (PageSource source = new PageSource(dir, score)) {
      Bitmap b = source.render(0, 300);
      try (OutputStream out = new FileOutputStream(new File(dir, "cover.jpg"))) {
        b.compress(Bitmap.CompressFormat.JPEG, 85, out);
      }
      b.recycle();
    }
    store.save(score);
  }
}
