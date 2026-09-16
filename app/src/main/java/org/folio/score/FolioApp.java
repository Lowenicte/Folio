package org.folio.score;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.folio.score.data.LibraryStore;

public final class FolioApp extends Application {
  public final ExecutorService io = Executors.newSingleThreadExecutor();
  public final Handler main = new Handler(Looper.getMainLooper());
  public LibraryStore store;

  @Override
  public void onCreate() {
    super.onCreate();
    new org.folio.score.diagnostics.Diagnostics(this);
    store = new LibraryStore(this);
  }
}
