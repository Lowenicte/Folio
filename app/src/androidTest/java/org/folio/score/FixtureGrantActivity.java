package org.folio.score;

/** Test APK only: grants the target APK access to the isolated fixture tree, like a SAF picker. */
public final class FixtureGrantActivity extends android.app.Activity {
  @Override
  public void onCreate(android.os.Bundle state) {
    super.onCreate(state);
    android.net.Uri tree =
        android.provider.DocumentsContract.buildTreeDocumentUri(
            "org.folio.score.test.documents",
            getIntent().getStringExtra("rootId") == null
                ? "root"
                : getIntent().getStringExtra("rootId"));
    grantUriPermission(
        "org.folio.score",
        tree,
        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
    finish();
  }
}
