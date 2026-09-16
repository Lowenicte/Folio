package org.folio.score;

import static org.junit.Assert.*;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import org.folio.score.importer.*;
import org.folio.score.online.*;
import org.folio.score.reader.*;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class OnlineNetworkTest {
  @Test
  public void liveMutopiaSearchDownloadAndNativeImport() throws Exception {
    Assume.assumeTrue(
        "true".equals(InstrumentationRegistry.getArguments().getString("liveNetwork")));
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    FolioApp app = (FolioApp) c.getApplicationContext();
    RemoteHttp r = new RemoteHttp();
    var list =
        MutopiaProvider.parse(
            r.text(MutopiaProvider.query("Chopin")), MutopiaProvider.query("Chopin"));
    assertFalse(list.works().isEmpty());
    assertFalse(list.next().isEmpty());
    String url = "https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=1";
    var work = MutopiaProvider.detail(r.text(url), url);
    assertEquals("Public Domain", work.license());
    assertFalse(work.files().isEmpty());
    File pdf = new File(c.getCacheDir(), "mutopia-live.pdf");
    org.folio.score.data.Score score = null;
    try {
      r.pdf(work.files().get(0).url(), pdf, n -> {});
      assertTrue(pdf.length() > 1000);
      score = new ScoreImporter(c, app.store).importFile(Uri.fromFile(pdf), "");
      assertEquals(2, score.pages);
      try (PageSource source = new PageSource(app.store.directory(score.id), score)) {
        Bitmap page = source.render(0, 600);
        assertTrue(page.getWidth() > 0);
        page.recycle();
      }
    } finally {
      pdf.delete();
      if (score != null) {
        app.store.delete(score.id);
        SafeFiles.deleteTree(app.store.root(), app.store.directory(score.id));
      }
    }
  }
}
