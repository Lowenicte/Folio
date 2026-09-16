package org.folio.score;

import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;

public final class FixtureAccess {
  static void grant(Context c, Uri tree) throws Exception {
    c.startActivity(
        new Intent()
            .setComponent(
                new ComponentName("org.folio.score.test", "org.folio.score.FixtureGrantActivity"))
            .putExtra("rootId", DocumentsContract.getTreeDocumentId(tree))
            // Each grant must receive its own rootId even if a prior no-display activity
            // is still finishing; task reuse can otherwise drop the new intent extras.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
    Uri uri =
        DocumentsContract.buildDocumentUriUsingTree(
            tree, DocumentsContract.getTreeDocumentId(tree));
    for (int i = 0; i < 40; i++) {
      try (var cursor = c.getContentResolver().query(uri, null, null, null, null)) {
        if (cursor != null) return;
      } catch (Exception ignored) {
      }
      Thread.sleep(100);
    }
    throw new AssertionError("Fixture tree grant not delivered");
  }
}
