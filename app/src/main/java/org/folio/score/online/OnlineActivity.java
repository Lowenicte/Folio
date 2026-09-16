package org.folio.score.online;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.folio.score.*;
import org.folio.score.data.*;
import org.folio.score.diagnostics.Diagnostics;
import org.folio.score.importer.*;
import org.folio.score.ui.*;
import org.json.*;

/** Optional network entry point; native reader stays file based. */
public final class OnlineActivity extends androidx.activity.ComponentActivity {
  private FolioApp app;
  private LinearLayout list;
  private TextView status;
  private EditText search;
  private Spinner source;
  private RemoteHttp request;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private int generation;
  private boolean busy;
  private String folder = "";
  private Dialog transferDialog;

  public void onCreate(Bundle state) {
    super.onCreate(state);
    app = (FolioApp) getApplication();
    folder = "";

    LinearLayout edge = Ui.column(this);
    edge.setBackgroundColor(Ui.BG);
    setContentView(edge);
    Ui.insets(this, edge);
    FrameLayout bound = new FrameLayout(this);
    edge.addView(bound, new LinearLayout.LayoutParams(-1, -1));
    LinearLayout root = Ui.column(this);
    bound.addView(
        root,
        new FrameLayout.LayoutParams(
            Math.min(Ui.dp(this, 960), getResources().getDisplayMetrics().widthPixels),
            -1,
            Gravity.CENTER_HORIZONTAL));
    LinearLayout bar = Ui.row(this);
    Ui.pad(bar, 18, 14, 18, 10);
    bar.addView(Ui.small(this, "‹ 谱库", this::finish));
    Ui.gap(bar, 14);
    bar.addView(Ui.title(this, "在线找谱", 24), Ui.weight());
    root.addView(bar);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 20, 0, 20, 8);
    root.addView(form);
    form.addView(Ui.text(this, "寻找作品，选择版本，收藏到你的谱库", 13, Ui.MUTED));
    Ui.gap(form, 10);
    boolean wide = getResources().getConfiguration().screenWidthDp >= 700;
    LinearLayout fields = wide ? Ui.row(this) : Ui.column(this);
    if (wide) fields.setGravity(Gravity.TOP);
    LinearLayout provider = Ui.column(this), queryField = Ui.column(this);
    provider.addView(Ui.title(this, "曲库来源", 12));
    Ui.gap(provider, 6);
    source = Ui.spinner(this);
    source.setAdapter(
        new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            new String[] {"Mutopia · 开放谱件下载", "IMSLP · 官方网页找谱", "MuseScore · 官方网页"}));
    provider.addView(source);
    queryField.addView(Ui.title(this, "搜索作品", 12));
    Ui.gap(queryField, 6);
    search = Ui.input(this, "曲名 / 作曲家 / 作品号", state == null ? "" : state.getString("query", ""));
    queryField.addView(search);
    fields.addView(
        provider,
        wide ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2));
    Ui.gap(fields, 12);
    fields.addView(
        queryField,
        wide ? new LinearLayout.LayoutParams(0, -2, 1.3f) : new LinearLayout.LayoutParams(-1, -2));
    form.addView(fields);
    Ui.gap(form, 14);
    LinearLayout actions = Ui.row(this);
    actions.addView(Ui.button(this, "搜索", true, this::search), Ui.weight());
    Ui.gap(actions, 8);
    actions.addView(Ui.small(this, "粘贴链接", () -> linkDialog("")), Ui.weight());
    Ui.gap(actions, 8);
    actions.addView(Ui.small(this, "网页收藏", this::bookmarks), Ui.weight());
    form.addView(actions);
    status = Ui.text(this, "按需联网 · 下载后的乐谱可离线阅读", 12, Ui.MUTED);
    form.addView(status);
    list = Ui.column(this);
    Ui.pad(list, 20, 8, 20, 24);
    ScrollView scroll = Ui.scroll(this, list);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    intro();
    String url = getIntent().getStringExtra("url");
    if (url != null) linkDialog(url);
  }

  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putString("query", search.getText().toString());
  }

  private void intro() {
    list.removeAllViews();
    list.addView(Ui.title(this, "从开放曲库开始", 19));
    Ui.gap(list, 8);
    list.addView(
        Ui.text(this, "Mutopia 提供可下载的 PDF。IMSLP 可在官方页面选择总谱、分谱和编订版本，下载后分享至 Folio。", 14, Ui.MUTED));
    Ui.gap(list, 16);
    list.addView(
        Ui.small(
            this,
            "浏览 Mutopia 钢琴谱",
            () -> {
              search.setText("Piano");
              source.setSelection(0);
              search();
            }));
  }

  private void search() {
    if (busy) return;
    String q = search.getText().toString().trim();
    if (q.isEmpty()) {
      Ui.toast(this, "请输入曲名、作曲家或作品号");
      return;
    }
    if (source.getSelectedItemPosition() == 1) {
      String url = "https://imslp.org/index.php?title=Special:Search&search=" + Uri.encode(q);
      pageActions(q + " · IMSLP", url);
      return;
    }
    if (source.getSelectedItemPosition() == 2) {
      pageActions(q + " · MuseScore", "https://musescore.com/sheetmusic?text=" + Uri.encode(q));
      return;
    }
    catalogue(MutopiaProvider.query(q));
  }

  private void catalogue(String url) {
    run(
        "正在查找开放谱件…",
        r -> MutopiaProvider.parse(cached(r, url), url),
        result -> {
          list.removeAllViews();
          status.setText(
              result.works().isEmpty()
                  ? "没有找到结果，可尝试英文曲名或作曲家姓氏"
                  : "本页 " + result.works().size() + " 份作品 · 点击选择版本");
          for (var work : result.works())
            card(work.title(), work.detail() + "\n" + work.license(), () -> details(work));
          if (!result.next().isEmpty())
            list.addView(Ui.small(this, "下一页结果 →", () -> catalogue(result.next())));
          list.addView(Ui.small(this, "在官方网页查看结果", () -> open(url)));
        });
  }

  private String cached(RemoteHttp r, String url) throws Exception {
    File dir = new File(getCacheDir(), "catalogue");
    dir.mkdirs();
    String key =
        hex(
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    File f = new File(dir, key);
    if (f.isFile() && System.currentTimeMillis() - f.lastModified() < 86400000L)
      return new String(
          java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    String value = r.text(url);
    File[] old = dir.listFiles();
    if (old != null && old.length > 30) {
      Arrays.sort(old, Comparator.comparingLong(File::lastModified));
      old[0].delete();
    }
    java.nio.file.Files.write(f.toPath(), value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    return value;
  }

  private void details(MutopiaProvider.Work work) {
    run(
        "正在读取版本和署名…",
        r -> MutopiaProvider.detail(r.text(work.page()), work.page()),
        w -> {
          list.removeAllViews();
          list.addView(Ui.title(this, w.title(), 21));
          list.addView(
              Ui.text(
                  this,
                  w.detail() + "\n" + (w.license().isEmpty() ? "请在原网页核对许可" : w.license()),
                  13,
                  Ui.MUTED));
          Ui.gap(list, 12);
          for (var file : w.files())
            card(file.title(), "PDF 文件  ·  选择目录与分类后下载", () -> destination(w, file.url()));
          if (w.files().isEmpty())
            list.addView(Ui.text(this, "这个条目暂未解析到直接 PDF，可打开原网页选择文件。", 14, Ui.MUTED));
          list.addView(Ui.small(this, "打开原网页", () -> open(w.page())));
          Ui.gap(list, 8);
          list.addView(Ui.small(this, "收藏网页", () -> saveBookmark(w.title(), w.page())));
        });
  }

  private void card(String title, String detail, Runnable action) {
    LinearLayout c = Ui.column(this);
    Ui.pad(c, 16, 14, 16, 14);
    c.setBackground(Ui.fieldBackground(this));
    LinearLayout row = Ui.row(this);
    row.addView(Ui.title(this, title, 16), Ui.weight());
    Ui.gap(row, 10);
    row.addView(Ui.text(this, "›", 22, Ui.GREEN));
    c.addView(row);
    Ui.gap(c, 6);
    c.addView(Ui.text(this, detail, 12, Ui.MUTED));
    c.setOnClickListener(v -> action.run());
    c.setFocusable(true);
    c.setContentDescription(title + "，" + detail);
    list.addView(c, new LinearLayout.LayoutParams(-1, -2));
    Ui.gap(list, 10);
  }

  private void linkDialog(String value) {
    EditText e = Ui.input(this, "https://…", value);
    Ui.pad(e, 22, 12, 22, 12);
    new AlertDialog.Builder(this)
        .setTitle("网页或 PDF 链接")
        .setView(e)
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "继续",
            (d, n) -> {
              try {
                String url = RemoteHttp.uri(e.getText().toString()).toString();
                if (url.startsWith("https://www.mutopiaproject.org/cgibin/piece-info.cgi?")) {
                  details(new MutopiaProvider.Work("", "", url, "", "", List.of()));
                } else pageActions("网页乐谱", url);
              } catch (Exception ex) {
                Ui.toast(this, ex.getMessage());
              }
            })
        .show();
  }

  private void pageActions(String title, String url) {

    new AlertDialog.Builder(this)
        .setTitle(title)
        .setItems(
            new String[] {"打开官方网页", "这是 PDF 文件链接，下载导入", "收藏此网页"},
            (d, n) -> {
              if (n == 0) open(url);
              else if (n == 1)
                destination(
                    new MutopiaProvider.Work(title, "", url, "未提供许可，请以来源网页为准", "", List.of()), url);
              else saveBookmark(title, url);
            })
        .show();
  }

  private void destination(MutopiaProvider.Work work, String url) {
    if (busy) return;
    LibraryPickers.destination(
        this,
        app.store,
        "",
        Set.of(),
        "保存这份 PDF",
        "下载",
        target -> download(work, url, target.folder, target.categories));
  }

  private void download(
      MutopiaProvider.Work work, String url, String target, Set<String> categories) {
    if (busy) return;
    busy = true;
    int token = ++generation;
    RemoteHttp r = new RemoteHttp();
    request = r;
    ProgressDialog progress = new ProgressDialog(this);
    transferDialog = progress;
    progress.setTitle("下载乐谱");
    progress.setMessage("正在连接…");
    progress.setCancelable(false);
    progress.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", (d, n) -> r.cancel());
    progress.show();
    worker.execute(
        () -> {
          File temp = null;
          try {
            File dir = new File(getCacheDir(), "downloads");
            dir.mkdirs();
            temp = File.createTempFile("score-", ".pdf", dir);
            File file = temp;
            r.pdf(
                url,
                file,
                n ->
                    app.main.post(
                        () -> {
                          if (!isDestroyed() && token == generation)
                            progress.setMessage("已下载 " + n / 1024 + " KB");
                        }));
            r.check();
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(file)) {
              byte[] bytes = new byte[16384];
              int n;
              while ((n = in.read(bytes)) != -1) {
                r.check();
                digest.update(bytes, 0, n);
              }
            }
            String hash = hex(digest.digest());
            File captured = temp;
            app.io.execute(
                () -> {
                  try {
                    r.check();
                    app.main.post(
                        () -> {
                          if (!isDestroyed()) {
                            progress.setMessage("正在校验并导入…");
                            progress.getButton(-2).setEnabled(false);
                          }
                        });
                    for (Score old : app.store.scores())
                      if (!old.onlineSource.isEmpty())
                        try {
                          if (new JSONObject(old.onlineSource).optString("sha256").equals(hash)) {
                            throw new IOException("这份 PDF 已在谱库中：" + old.title);
                          }
                        } catch (JSONException ignored) {
                        }
                    Score added =
                        new ScoreImporter(this, app.store).importFile(Uri.fromFile(captured), "");
                    try {
                      added.title = work.title().equals("网页乐谱") ? filename(url) : work.title();
                      added.onlineSource =
                          new JSONObject()
                              .put("page", work.page())
                              .put("download", url)
                              .put("license", work.license())
                              .put("licenseUrl", work.licenseUrl())
                              .put("credit", work.detail())
                              .put("sha256", hash)
                              .put("imported", System.currentTimeMillis())
                              .toString();
                      new LinkedDirectories(this, app.store).move(added, target);
                      app.store.save(added);
                      app.store.setCategories(added.id, categories);
                    } catch (Exception e) {
                      app.store.delete(added.id);
                      SafeFiles.deleteTree(app.store.root(), app.store.directory(added.id));
                      throw e;
                    }
                    Diagnostics.event(
                        "online_import", "bytes", captured.length(), "result", "success");
                    app.main.post(
                        () -> {
                          busy = false;
                          if (isDestroyed()) return;
                          progress.dismiss();
                          status.setText("已导入：" + added.title);
                          new AlertDialog.Builder(this)
                              .setTitle("已加入谱库")
                              .setMessage(added.title)
                              .setNegativeButton("继续找谱", null)
                              .setPositiveButton(
                                  "打开乐谱",
                                  (d, n) ->
                                      startActivity(
                                          new Intent(this, ReaderActivity.class)
                                              .putExtra("score", added.id)))
                              .show();
                        });
                  } catch (Exception e) {
                    failure(progress, e);
                  } finally {
                    captured.delete();
                  }
                });
            temp = null;
          } catch (Exception e) {
            failure(progress, e);
          } finally {
            if (temp != null) temp.delete();
          }
        });
  }

  private static String filename(String url) {
    try {
      String p = URIName(url);
      return p.isBlank() ? "网络乐谱" : p.replaceFirst("(?i)\\.pdf$", "");
    } catch (Exception e) {
      return "网络乐谱";
    }
  }

  private static String URIName(String url) {
    return Uri.decode(Uri.parse(url).getLastPathSegment());
  }

  private static String hex(byte[] a) {
    StringBuilder b = new StringBuilder();
    for (byte v : a) b.append(String.format(Locale.ROOT, "%02x", v & 255));
    return b.toString();
  }

  private void failure(Dialog progress, Exception e) {
    Diagnostics.event(
        "online_import",
        "result",
        e instanceof CancellationException ? "cancelled" : "failed",
        "type",
        e.getClass().getSimpleName());
    app.main.post(
        () -> {
          busy = false;
          if (isDestroyed()) return;
          progress.dismiss();
          status.setText("下载未完成");
          Ui.toast(this, e instanceof CancellationException ? "已取消下载" : e.getMessage());
        });
  }

  private interface Load<T> {
    T get(RemoteHttp r) throws Exception;
  }

  private <T> void run(String message, Load<T> load, java.util.function.Consumer<T> done) {
    if (busy) return;
    if (request != null) request.cancel();
    RemoteHttp r = new RemoteHttp();
    request = r;
    int token = ++generation;
    status.setText(message);
    worker.execute(
        () -> {
          try {
            T result = load.get(r);
            app.main.post(
                () -> {
                  if (!isDestroyed() && token == generation) {
                    status.setText("选择作品版本");
                    done.accept(result);
                  }
                });
          } catch (Exception e) {
            app.main.post(
                () -> {
                  if (!isDestroyed() && token == generation)
                    status.setText(
                        e instanceof CancellationException ? "已取消" : "连接未完成 · " + e.getMessage());
                });
          }
        });
  }

  private void open(String url) {
    try {
      RemoteHttp.uri(url);
      startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    } catch (Exception e) {
      Ui.toast(this, "未找到可打开此链接的浏览器");
    }
  }

  private JSONArray saved() {
    try {
      return new JSONArray(getSharedPreferences("online", 0).getString("bookmarks", "[]"));
    } catch (Exception e) {
      return new JSONArray();
    }
  }

  private void saveBookmark(String title, String url) {
    JSONArray all = saved();
    for (int i = 0; i < all.length(); i++)
      if (all.optJSONObject(i) != null && all.optJSONObject(i).optString("url").equals(url)) {
        Ui.toast(this, "已收藏此网页");
        return;
      }
    try {
      if (all.length() >= 200) {
        Ui.toast(this, "网页收藏已达 200 条，请先整理");
        return;
      }
      all.put(new JSONObject().put("title", title).put("url", url));
      getSharedPreferences("online", 0).edit().putString("bookmarks", all.toString()).apply();
      Ui.toast(this, "网页已收藏");
    } catch (JSONException ignored) {
    }
  }

  private void bookmarks() {
    if (busy) return;
    generation++;
    if (request != null) request.cancel();
    list.removeAllViews();
    JSONArray all = saved();
    status.setText("网页收藏 · " + all.length() + " 项");
    for (int i = 0; i < all.length(); i++) {
      JSONObject item = all.optJSONObject(i);
      if (item == null) continue;
      int index = i;
      card(
          item.optString("title"),
          item.optString("url"),
          () ->
              new AlertDialog.Builder(this)
                  .setTitle(item.optString("title"))
                  .setItems(
                      new String[] {"打开网页", "下载 PDF 链接", "移除收藏"},
                      (d, n) -> {
                        if (n == 0) open(item.optString("url"));
                        else if (n == 1)
                          pageActions(item.optString("title"), item.optString("url"));
                        else {
                          JSONArray fresh = saved();
                          fresh.remove(index);
                          getSharedPreferences("online", 0)
                              .edit()
                              .putString("bookmarks", fresh.toString())
                              .apply();
                          bookmarks();
                        }
                      })
                  .show());
    }
  }

  protected void onDestroy() {
    if (transferDialog != null) transferDialog.dismiss();
    generation++;
    if (request != null) request.cancel();
    worker.shutdownNow();
    super.onDestroy();
  }
}
