package org.folio.score.reader;

import android.graphics.Bitmap;
import java.util.*;
import java.util.concurrent.*;
import org.folio.score.FolioApp;
import org.folio.score.data.Score;

/** A bounded sliding window. Only one worker touches the renderer; latest demand wins. */
public final class PageWindow implements AutoCloseable {
  public static final class Page {
    private final Bitmap bitmap;
    private final String ink;

    Page(Bitmap bitmap, String ink) {
      this.bitmap = bitmap;
      this.ink = ink;
    }

    public Bitmap bitmap() {
      return bitmap;
    }

    public String ink() {
      return ink;
    }
  }

  public interface Listener {
    void ready(int lower, int upper, Page bottom, Page top);

    void failed(Throwable error);
  }

  private static final class Request {
    final int lower, upper, width;
    final Listener listener;

    Request(int lower, int upper, int width, Listener listener) {
      this.lower = lower;
      this.upper = upper;
      this.width = width;
      this.listener = listener;
    }
  }

  private static final class Key {
    final int page, width;

    Key(int page, int width) {
      this.page = page;
      this.width = width;
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof Key key && key.page == page && key.width == width;
    }

    @Override
    public int hashCode() {
      return 31 * page + width;
    }
  }

  private final FolioApp app;
  private final Score score;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final Map<Key, Page> cache = new HashMap<>();
  private final int pixelBudget;
  private Request latest;
  private boolean running, closed;
  private PageSource source;

  public PageWindow(FolioApp app, Score score) {
    this.app = app;
    this.score = score;
    // Leave room for the visible frame, an in-flight render, GPU copies and image decoding.
    long bytes = Math.min(80L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 6);
    pixelBudget = (int) Math.max(256_000, bytes / (5 * 4));
  }

  public void request(int lower, int upper, int width, Listener listener) {
    Request request = new Request(lower, upper, width, listener);
    Page bottom, top;
    synchronized (this) {
      if (closed) return;
      latest = request;
      bottom = cache.get(new Key(lower, width));
      top = cache.get(new Key(upper, width));
      if (!running) {
        running = true;
        worker.execute(this::drain);
      }
    }
    // A warm turn commits in this UI frame, including both halves and stored annotations.
    if (bottom != null && top != null) listener.ready(lower, upper, bottom, top);
  }

  private synchronized boolean current(Request request) {
    return !closed && latest == request;
  }

  private List<Key> keys(Request r) {
    LinkedHashSet<Key> keys = new LinkedHashSet<>();
    // Two visible sources, two ahead and one behind; a full page also keeps a second behind.
    for (int page :
        new int[] {r.lower, r.upper, r.upper + 1, r.lower - 1, r.upper + 2, r.lower - 2}) {
      if (page >= 0 && page < score.pages && keys.size() < 5) keys.add(new Key(page, r.width));
    }
    return new ArrayList<>(keys);
  }

  private Page load(Key key, Request request) throws Exception {
    synchronized (this) {
      Page hit = cache.get(key);
      if (hit != null) return hit;
    }
    if (source == null) source = new PageSource(app.store.directory(score.id), score);
    Bitmap bitmap = source.render(key.page, key.width, pixelBudget);
    Page page = new Page(bitmap, app.store.ink(score.id, key.page));
    synchronized (this) {
      if (current(request)) cache.put(key, page);
    }
    return page;
  }

  private void drain() {
    while (true) {
      Request request;
      synchronized (this) {
        if (closed) {
          running = false;
          return;
        }
        request = latest;
        cache.keySet().retainAll(keys(request));
      }
      try {
        Page bottom = load(new Key(request.lower, request.width), request);
        if (!current(request)) continue;
        Page top =
            request.upper == request.lower
                ? bottom
                : load(new Key(request.upper, request.width), request);
        if (!current(request)) continue;
        app.main.post(
            () -> {
              if (current(request))
                request.listener.ready(request.lower, request.upper, bottom, top);
            });
        for (Key key : keys(request)) {
          if (!current(request)) break;
          try {
            load(key, request);
          } catch (Exception | OutOfMemoryError ignored) {
            // Speculative failure must not replace a perfectly usable visible page.
            break;
          }
        }
      } catch (Exception | OutOfMemoryError error) {
        app.main.post(
            () -> {
              if (current(request)) request.listener.failed(error);
            });
      }
      synchronized (this) {
        if (latest == request || closed) {
          running = false;
          return;
        }
      }
    }
  }

  @Override
  public synchronized void close() {
    if (closed) return;
    closed = true;
    worker.execute(
        () -> {
          if (source != null) source.close();
          synchronized (this) {
            cache.clear();
          }
        });
    worker.shutdown();
  }
}
