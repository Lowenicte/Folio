package org.folio.score.ui;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.folio.score.FolioApp;
import org.folio.score.data.*;
import org.folio.score.diagnostics.*;
import org.folio.score.importer.*;

public final class LibraryActivity extends androidx.activity.ComponentActivity {
  private static final int IMPORT = 10, IMAGES = 11, BACKUP = 12, RESTORE = 13, LINK = 14;
  private FolioApp app;
  private LinearLayout root, content, grid, categoryStrip;
  private TextView categoryButton;
  private List<LibraryStore.Folder> categories = new ArrayList<>();
  private Set<String> importCategories = new LinkedHashSet<>();
  private TextView status,
      sectionTitle,
      summary,
      importButton,
      moreButton,
      viewButton,
      folderButton;
  private int listMode; // 0 single list, 1 adaptive multi-column list, 2 cover grid
  private androidx.recyclerview.widget.RecyclerView recycler;
  private final java.util.concurrent.ExecutorService thumbnails =
      java.util.concurrent.Executors.newFixedThreadPool(2);
  private List<Score> scores = new ArrayList<>();
  private List<LibraryStore.Folder> folders = new ArrayList<>();
  private String folder = "", filter = "all", query = "";
  private boolean busy, wide;
  private String imageTitle = "";
  private final androidx.activity.OnBackPressedCallback back =
      new androidx.activity.OnBackPressedCallback(false) {
        public void handleOnBackPressed() {
          openFolder(parentFolder());
        }
      };
  private final android.util.LruCache<String, Bitmap> covers =
      new android.util.LruCache<>(8 * 1024 * 1024) {
        protected int sizeOf(String k, Bitmap b) {
          return b.getByteCount();
        }
      };

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    app = (FolioApp) getApplication();
    getOnBackPressedDispatcher().addCallback(this, back);
    if (state != null) {
      folder = state.getString("folder", "");
      filter = state.getString("filter", "all");
      query = state.getString("query", "");
      imageTitle = state.getString("imageTitle", "");
    }
    listMode = Math.max(0, Math.min(2, getPreferences(0).getInt("listMode", 1)));
    wide = getResources().getConfiguration().screenWidthDp >= 840;
    build();
    if (state == null) {
      try {
        handleIncoming(getIntent());
      } catch (RuntimeException e) {
        Ui.toast(this, "无法读取分享内容，请重新选择文件");
      }
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    refresh();
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putString("folder", folder);
    b.putString("filter", filter);
    b.putString("query", query);
    b.putString("imageTitle", imageTitle);
  }

  private void handleIncoming(Intent intent) {
    if (!Intent.ACTION_SEND.equals(intent.getAction())
        && !Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) return;
    refresh();
    List<Uri> uris = new ArrayList<>();
    if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
      var items = intent.<Uri>getParcelableArrayListExtra(Intent.EXTRA_STREAM);
      if (items != null) uris.addAll(items);
    } else {
      Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
      if (uri != null) uris.add(uri);
    }
    uris.removeIf(
        u ->
            u == null
                || !"content".equals(u.getScheme())
                || (getPackageName() + ".files").equals(u.getAuthority()));
    if (!uris.isEmpty()) {
      if (uris.size() > 100) {
        Ui.toast(this, "一次最多导入 100 个文件");
        return;
      }
      chooseImportTarget(uris);
      return;
    }
    String text = intent.getStringExtra(Intent.EXTRA_TEXT);
    if (text != null) {
      java.util.regex.Matcher m =
          java.util.regex.Pattern.compile(
                  "https://[^\\s<>]+", java.util.regex.Pattern.CASE_INSENSITIVE)
              .matcher(text);
      if (m.find())
        startActivity(
            new Intent(this, org.folio.score.online.OnlineActivity.class)
                .putExtra("url", m.group())
                .putExtra("folder", folder));
      else Ui.toast(this, "分享内容没有 HTTPS 链接或可读取文件");
    }
  }

  private void build() {
    boolean compact = getResources().getConfiguration().screenHeightDp < 600;
    root = Ui.column(this);
    root.setBackgroundColor(Ui.BG);
    setContentView(root);
    Ui.insets(this, root);
    LinearLayout shell = Ui.row(this);
    shell.setGravity(Gravity.TOP);
    root.addView(shell, new LinearLayout.LayoutParams(-1, -1));
    if (wide) {
      LinearLayout rail = Ui.column(this);
      Ui.pad(rail, 24, 30, 22, 24);
      rail.setBackgroundColor(0xFFEEF0E7);
      ScrollView railScroll = new ScrollView(this);
      railScroll.setFillViewport(true);
      railScroll.setBackgroundColor(0xFFEEF0E7);
      railScroll.addView(rail, new ScrollView.LayoutParams(-1, -2));
      shell.addView(railScroll, new LinearLayout.LayoutParams(Ui.dp(this, 218), -1));
      TextView brand = Ui.title(this, "ƒ  folio", 34);
      brand.setLetterSpacing(-.05f);
      rail.addView(brand);
      Ui.gap(rail, 4);
      rail.addView(Ui.text(this, "谱间  /  YOUR MUSIC SPACE", 10, Ui.MUTED));
      Ui.gap(rail, 44);
      rail.addView(Ui.text(this, "分类", 11, Ui.MUTED));
      Ui.gap(rail, 12);
      rail.addView(Ui.small(this, "▱   浏览分类", this::browseCategories));
      Ui.gap(rail, 12);
      rail.addView(Ui.small(this, "＋  新建分类", this::newFolder));
      View spacer = new View(this);
      rail.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));
      rail.addView(Ui.small(this, "备份与设置", this::more));
      Ui.gap(rail, 14);
      rail.addView(Ui.text(this, "离线谱库 · 自由练习\nv" + Diagnostics.version(this), 11, Ui.MUTED));
    }
    content = Ui.column(this);
    Ui.pad(content, wide ? 34 : 20, compact ? 8 : 12, wide ? 34 : 20, 0);
    shell.addView(content, new LinearLayout.LayoutParams(0, -1, 1));
    LinearLayout heading = Ui.row(this);
    TextView title = Ui.title(this, "谱间", wide ? 29 : 25);
    heading.setBaselineAligned(false);
    heading.addView(title);
    Ui.gap(heading, 10);
    summary = Ui.text(this, "本地谱库", wide ? 12 : 10, Ui.MUTED);
    summary.setMaxLines(2);
    summary.setEllipsize(TextUtils.TruncateAt.END);
    heading.addView(summary, Ui.weight());
    Ui.gap(heading, 6);
    moreButton = Ui.small(this, "系统", this::more);
    moreButton.setContentDescription("谱库设置");
    Ui.tapOnly(moreButton);
    heading.addView(moreButton);
    Ui.gap(heading, 10);
    importButton = Ui.button(this, "＋ 导入", true, this::importMenu);
    Ui.tapOnly(importButton);
    heading.addView(importButton);
    content.addView(heading);
    Ui.gap(content, compact ? 8 : 12);
    EditText search = Ui.input(this, "搜索乐谱或作曲者", query);
    search.setBackground(Ui.bg(Color.WHITE, Ui.dp(this, 14)));
    Ui.pad(search, 16, 12, 16, 12);
    search.setCompoundDrawablePadding(Ui.dp(this, 10));
    content.addView(search, new LinearLayout.LayoutParams(-1, Ui.dp(this, 50)));
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

          public void onTextChanged(CharSequence s, int st, int before, int count) {
            query = s.toString();
            renderScores();
          }

          public void afterTextChanged(Editable e) {}
        });
    Ui.gap(content, compact ? 8 : 16);
    LinearLayout section = Ui.row(this);
    sectionTitle = Ui.title(this, "全部乐谱", 16);
    sectionTitle.setSingleLine(true);
    sectionTitle.setEllipsize(TextUtils.TruncateAt.END);
    section.addView(sectionTitle, Ui.weight());
    folderButton = Ui.select(this, "本机", this::browseFolders);
    folderButton.setContentDescription("浏览全部目录");
    folderButton.setSingleLine(true);
    folderButton.setMaxWidth(Ui.dp(this, wide ? 280 : 150));
    folderButton.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    section.addView(folderButton);
    content.addView(section);
    Ui.gap(content, 10);
    LinearLayout categoriesRow = Ui.row(this);
    categoryStrip = Ui.row(this);
    categoriesRow.addView(Ui.horizontal(this, categoryStrip), Ui.weight());
    Ui.gap(categoriesRow, 8);
    categoryButton = Ui.select(this, "分类", this::browseCategories);
    categoryButton.setContentDescription("浏览全部分类");
    categoriesRow.addView(categoryButton);
    Ui.gap(categoriesRow, 4);
    viewButton = Ui.small(this, "", this::viewMenu);
    viewButton.setContentDescription("切换乐谱展示方式");
    Ui.tapOnly(viewButton);
    categoriesRow.addView(viewButton);
    Ui.gap(categoriesRow, 4);
    categoriesRow.addView(Ui.small(this, "分类＋", this::newFolder));
    content.addView(categoriesRow);
    Ui.gap(content, 6);
    status = Ui.text(this, "", 12, Ui.GREEN);
    status.setVisibility(View.GONE);
    content.addView(status);
    FrameLayout listArea = new FrameLayout(this);
    grid = Ui.column(this);
    Ui.pad(grid, 0, 6, 0, 24);
    listArea.addView(grid, new FrameLayout.LayoutParams(-1, -1));
    recycler = new androidx.recyclerview.widget.RecyclerView(this);
    recycler.setClipToPadding(false);
    Ui.pad(recycler, 0, 6, 0, 24);
    listArea.addView(recycler, new FrameLayout.LayoutParams(-1, -1));
    content.addView(listArea, new LinearLayout.LayoutParams(-1, 0, 1));
  }

  private TextView nav(String label, String mode) {
    return Ui.small(
        this,
        label,
        () -> {
          filter = mode;
          refresh();
        });
  }

  private void refresh() {
    app.io.execute(
        () -> {
          List<Score> s = app.store.scores();
          List<LibraryStore.Folder> f = app.store.folders();
          List<LibraryStore.Folder> cats = app.store.categories();
          app.main.post(
              () -> {
                if (isDestroyed()) return;
                scores = s;
                folders = f;
                categories = cats;
                if (!folder.isEmpty() && folders.stream().noneMatch(x -> x.id().equals(folder)))
                  folder = "";
                if (filter.startsWith("cat:")
                    && categories.stream().noneMatch(x -> filter.equals("cat:" + x.id())))
                  filter = "all";
                renderFolders();
                renderScores();
              });
        });
  }

  private String parentFolder() {
    for (var f : folders) if (f.id().equals(folder)) return f.parent();
    return "";
  }

  private void openFolder(String id) {
    folder = id;

    renderFolders();
    renderScores();
  }

  private void browseFolders() {
    new FolderBrowser(folderButton, folders, scores, folder, this::openFolder)
        .forLibrary()
        .onManage(this::renameFolder)
        .show();
  }

  private void viewMenu() {
    new PanelMenu(viewButton, "展示方式", "选择谱库密度")
        .item("☰", "单列列表", "紧凑小封面 · 每行一份乐谱", listMode == 0, () -> layout(0))
        .item("▤", "多列列表", "紧凑小封面 · 列数随屏幕适配", listMode == 1, () -> layout(1))
        .item("▦", "封面网格", "通过较大的谱面缩略图查找", listMode == 2, () -> layout(2))
        .show(viewButton);
  }

  private void layout(int mode) {
    int first =
        recycler.getLayoutManager()
                instanceof androidx.recyclerview.widget.LinearLayoutManager manager
            ? Math.max(0, manager.findFirstVisibleItemPosition())
            : 0;
    listMode = mode;
    getPreferences(0).edit().putInt("listMode", mode).apply();
    renderScores();
    recycler.scrollToPosition(first);
  }

  private void renderFolders() {
    back.setEnabled(!folder.isEmpty());
    folderButton.setText((folder.isEmpty() ? "本机" : folderName(folder)) + "  ▾");
    folderButton.setContentDescription("浏览全部目录 · " + folderPath(folder));
    categoryStrip.removeAllViews();
    categoryChip("全部", "all", null);
    categoryChip("收藏", "favorites", null);
    categoryChip("最近", "recent", null);
    for (var c : categories) categoryChip(c.name(), "cat:" + c.id(), c);
    categoryChip("未分类", "uncategorized", null);
  }

  private void categoryChip(String label, String value, LibraryStore.Folder category) {
    TextView chip =
        Ui.small(
            this,
            label,
            () -> {
              filter = value;
              renderFolders();
              renderScores();
            });
    Ui.active(chip, filter.equals(value));
    if (category != null)
      chip.setOnLongClickListener(
          v -> {
            manageCategory(category);
            return true;
          });
    categoryStrip.addView(chip);
    Ui.gap(categoryStrip, 6);
  }

  private void browseCategories() {
    LibraryPickers.categories(
        categoryButton,
        categories,
        filter.startsWith("cat:") ? Set.of(filter.substring(4)) : Set.of(),
        false,
        ids -> {
          filter = ids.isEmpty() ? "uncategorized" : "cat:" + ids.iterator().next();
          renderFolders();
          renderScores();
        },
        this::manageCategory);
  }

  private void manageCategory(LibraryStore.Folder c) {
    new AlertDialog.Builder(this)
        .setTitle(c.name())
        .setItems(
            new String[] {"重命名分类", "删除分类"},
            (d, n) -> {
              if (n == 0)
                textDialog(
                    "重命名分类",
                    "名称",
                    c.name(),
                    name -> mutate(() -> app.store.renameCategory(c.id(), name)));
              else
                new AlertDialog.Builder(this)
                    .setTitle("删除分类「" + c.name() + "」？")
                    .setMessage("只移除此分类及归属关系，乐谱文件、其他分类和批注保留。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton(
                        "删除分类", (x, y) -> mutate(() -> app.store.deleteCategory(c.id())))
                    .show();
            })
        .show();
  }

  private void renderScores() {
    if (grid == null) return;
    viewButton.setText(new String[] {"单列 ▾", "多列 ▾", "封面 ▾"}[listMode]);
    grid.removeAllViews();
    List<Score> shown = new ArrayList<>();
    Set<String> locations = LibraryStore.descendants(folders, folder);
    for (Score s : scores) {
      boolean match =
          s.title.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))
              || s.composer.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
      boolean scope =
          switch (filter) {
            case "favorites" -> s.favorite;
            case "recent" -> s.opened > 0;
            case "uncategorized" -> s.categories.isEmpty();
            default -> !filter.startsWith("cat:") || s.categories.contains(filter.substring(4));
          };
      if (match && scope && (folder.isEmpty() || locations.contains(s.folder))) shown.add(s);
    }
    String label =
        switch (filter) {
          case "favorites" -> "我的收藏";
          case "recent" -> "最近打开";
          case "uncategorized" -> "未分类";
          default ->
              filter.startsWith("cat:")
                  ? categories.stream()
                      .filter(c -> filter.equals("cat:" + c.id()))
                      .map(LibraryStore.Folder::name)
                      .findFirst()
                      .orElse("全部乐谱")
                  : "全部乐谱";
        };
    sectionTitle.setText(label + "  ·  " + shown.size());
    summary.setText(scores.size() + " 份乐谱  ·  " + categories.size() + " 个分类");
    recycler.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
    grid.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    if (shown.isEmpty()) {
      Ui.gap(grid, 28);
      grid.addView(Ui.title(this, query.isEmpty() ? "下一段音乐，从这里开始。" : "没有找到匹配的乐谱", 21));
      Ui.gap(grid, 10);
      grid.addView(
          Ui.text(this, query.isEmpty() ? "导入文件或合并图片，开始练习。" : "试试乐谱标题或作曲者的其他关键词。", 14, Ui.MUTED));
      Ui.gap(grid, 20);
      if (query.isEmpty()) {
        grid.addView(Ui.button(this, "导入我的乐谱", true, this::importMenu));
        Ui.gap(grid, 12);
      }
      return;
    }
    int available = getResources().getConfiguration().screenWidthDp - (wide ? 286 : 40);
    int columns =
        listMode == 0
            ? 1
            : listMode == 1
                ? Math.max(1, Math.min(4, available / 310))
                : available >= 1100 ? 4 : available >= 790 ? 3 : available >= 320 ? 2 : 1;
    recycler.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(this, columns));
    recycler.setAdapter(new ScoreAdapter(shown));
  }

  private final class ScoreAdapter
      extends androidx.recyclerview.widget.RecyclerView.Adapter<ScoreHolder> {
    private final List<Score> items;

    ScoreAdapter(List<Score> items) {
      this.items = items;
      setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
      return items.get(position).id.hashCode();
    }

    @Override
    public int getItemCount() {
      return items.size();
    }

    @Override
    public ScoreHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
      FrameLayout box = new FrameLayout(LibraryActivity.this);
      box.setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2));
      Ui.pad(box, 0, 0, listMode == 0 ? 0 : 10, listMode == 2 ? 16 : 10);
      return new ScoreHolder(box);
    }

    @Override
    public void onBindViewHolder(ScoreHolder holder, int position) {
      holder.box.removeAllViews();
      holder.box.addView(
          listMode == 2 ? card(items.get(position)) : listCard(items.get(position)),
          new FrameLayout.LayoutParams(-1, -2));
    }

    @Override
    public void onViewRecycled(ScoreHolder holder) {
      holder.box.removeAllViews();
    }
  }

  private static final class ScoreHolder
      extends androidx.recyclerview.widget.RecyclerView.ViewHolder {
    final FrameLayout box;

    ScoreHolder(FrameLayout box) {
      super(box);
      this.box = box;
    }
  }

  @Override
  protected void onDestroy() {
    thumbnails.shutdownNow();
    super.onDestroy();
  }

  private void loadCover(Score score, ImageView image) {
    Bitmap cached = covers.get(score.id);
    if (cached != null) image.setImageBitmap(cached);
    else
      thumbnails.execute(
          () -> {
            Bitmap b =
                BitmapFactory.decodeFile(
                    new File(app.store.directory(score.id), "cover.jpg").getPath());
            if (b != null) {
              covers.put(score.id, b);
              app.main.post(
                  () -> {
                    if (!isDestroyed()) image.setImageBitmap(b);
                  });
            }
          });
  }

  private View listCard(Score score) {
    LinearLayout row = Ui.row(this);
    row.setBackground(Ui.bg(Color.WHITE, Ui.dp(this, 16)));
    Ui.pad(row, 12, 12, 6, 12);
    ImageView cover = new ImageView(this);
    cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
    cover.setBackground(Ui.bg(Ui.PALE, Ui.dp(this, 6)));
    Ui.pad(cover, 3, 4, 3, 4);
    cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    row.addView(cover, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 64)));
    loadCover(score, cover);
    Ui.gap(row, 12);
    LinearLayout words = Ui.column(this);
    TextView name = Ui.title(this, score.title, 15);
    name.setMaxLines(2);
    name.setEllipsize(TextUtils.TruncateAt.END);
    words.addView(name);
    Ui.gap(words, 5);
    TextView detail =
        Ui.text(
            this,
            (score.composer.isBlank() ? folderName(score.folder) : score.composer)
                + " · "
                + score.pages
                + " 页 · "
                + score.kind
                + (score.sourceUri.isEmpty() ? "" : " · ↗ 本地目录"),
            11,
            Ui.MUTED);
    detail.setSingleLine(true);
    detail.setEllipsize(TextUtils.TruncateAt.END);
    words.addView(detail);
    row.addView(words, Ui.weight());
    TextView menu = Ui.text(this, score.favorite ? "★\n⋮" : "⋮", 19, Ui.GREEN);
    menu.setGravity(Gravity.CENTER);
    menu.setContentDescription(score.title + "的管理菜单");
    menu.setOnClickListener(v -> scoreMenu(score));
    row.addView(menu, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 64)));
    row.setFocusable(true);
    row.setOnClickListener(
        v -> startActivity(new Intent(this, ReaderActivity.class).putExtra("score", score.id)));
    row.setOnLongClickListener(
        v -> {
          scoreMenu(score);
          return true;
        });
    return row;
  }

  private View card(Score score) {
    LinearLayout card = Ui.column(this);
    card.setBackground(Ui.bg(Color.WHITE, Ui.dp(this, 18)));
    Ui.pad(card, 12, 12, 12, 14);
    FrameLayout cover = new FrameLayout(this);
    cover.setBackground(
        Ui.bg(score.kind.contains("Guitar") ? 0xFFEAE3D7 : 0xFFEEF0E8, Ui.dp(this, 10)));
    Ui.pad(cover, 15, 12, 15, 0);
    ImageView image = new ImageView(this);
    image.setScaleType(ImageView.ScaleType.FIT_START);
    image.setContentDescription(score.title + "封面");
    cover.addView(image, new FrameLayout.LayoutParams(-1, -1));
    card.addView(cover, new LinearLayout.LayoutParams(-1, Ui.dp(this, wide ? 190 : 174)));
    loadCover(score, image);
    Ui.gap(card, 13);
    TextView title = Ui.title(this, score.title, 15);
    title.setMaxLines(2);
    title.setMinLines(2);
    title.setEllipsize(android.text.TextUtils.TruncateAt.END);
    card.addView(title);
    Ui.gap(card, 5);
    TextView detail =
        Ui.text(
            this,
            score.composer.isBlank() ? folderName(score.folder) : score.composer,
            11,
            Ui.MUTED);
    detail.setSingleLine(true);
    detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
    card.addView(detail);
    Ui.gap(card, 12);
    LinearLayout meta = Ui.row(this);
    meta.addView(
        Ui.text(
            this,
            score.kind + "  ·  " + score.pages + " 页" + (score.sourceUri.isEmpty() ? "" : "  ↗"),
            11,
            Ui.MUTED),
        Ui.weight());
    TextView more = Ui.text(this, score.favorite ? "★  ⋮" : "⋮", 21, Ui.GREEN);
    more.setGravity(Gravity.CENTER);
    more.setMinWidth(Ui.dp(this, 44));
    more.setMinHeight(Ui.dp(this, 44));
    more.setContentDescription(score.title + "的管理菜单");
    more.setOnClickListener(v -> scoreMenu(score));
    meta.addView(more);
    card.addView(meta);
    card.setOnClickListener(
        v -> startActivity(new Intent(this, ReaderActivity.class).putExtra("score", score.id)));
    card.setOnLongClickListener(
        v -> {
          scoreMenu(score);
          return true;
        });
    card.setFocusable(true);
    return card;
  }

  private String folderName(String id) {
    for (var f : folders) if (f.id().equals(id)) return f.name();
    return "本机";
  }

  private void scoreMenu(Score score) {
    List<String> actions =
        new ArrayList<>(
            List.of(score.favorite ? "取消收藏" : "加入收藏", "修改标题与作曲者", "加入 / 管理分类", "移动到目录", "删除乐谱"));
    boolean removable = filter.startsWith("cat:") && score.categories.contains(filter.substring(4));
    actions.add("来源与许可");
    if (removable) actions.add("移出当前分类");
    new AlertDialog.Builder(this)
        .setTitle(score.title)
        .setItems(
            actions.toArray(new String[0]),
            (d, n) -> {
              switch (n) {
                case 0 ->
                    mutate(
                        () -> {
                          Score current = app.store.get(score.id);
                          if (current != null) {
                            current.favorite = !current.favorite;
                            app.store.save(current);
                          }
                        });
                case 1 -> editScore(score);
                case 2 ->
                    LibraryPickers.categories(
                        categoryButton,
                        categories,
                        score.categories,
                        true,
                        ids -> mutate(() -> app.store.setCategories(score.id, ids)));
                case 3 -> move(score);
                case 4 -> deleteScore(score);
                case 5 -> ScoreSourceInfo.show(this, score);
                case 6 -> {
                  String cat = filter.substring(4);
                  mutate(
                      () -> {
                        Score current = app.store.get(score.id);
                        if (current != null) {
                          current.categories.remove(cat);
                          app.store.save(current);
                        }
                      });
                }
              }
            })
        .show();
  }

  private void deleteScore(Score score) {
    LinearLayout body = Ui.column(this);
    Ui.pad(body, 20, 10, 20, 14);
    body.addView(Ui.text(this, "删除谱库记录、批注、伴奏及应用内副本。移出分类请使用管理分类。", 14, Ui.INK));
    Ui.gap(body, 12);
    CheckBox external = new CheckBox(this);
    external.setText("同时删除已管理目录中的原文件");
    boolean managed = new LinkedDirectories(this, app.store).managedSource(score) != null;
    if (managed) body.addView(external);
    else
      body.addView(
          Ui.text(
              this,
              score.sourceUri.isEmpty() ? "本机文件会一并清理；未管理的导入原件不受影响。" : "原文件不在已管理目录中，不会删除它。",
              12,
              Ui.MUTED));
    new AlertDialog.Builder(this)
        .setTitle("删除「" + score.title + "」？")
        .setView(body)
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "删除乐谱",
            (d, n) -> {
              setBusy(true, "正在删除…");
              app.io.execute(
                  () -> {
                    try {
                      new LinkedDirectories(this, app.store)
                          .deleteScore(score, managed && external.isChecked());
                      covers.remove(score.id);
                      done("乐谱已删除");
                    } catch (Exception e) {
                      error(e);
                    }
                  });
            })
        .show();
  }

  private void editScore(Score s) {
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 20, 8, 20, 8);
    EditText title = Ui.input(this, "标题", s.title), artist = Ui.input(this, "作曲者 / 备注", s.composer);
    form.addView(title);
    form.addView(artist);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("乐谱信息")
            .setView(form)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
    dialog.setOnShowListener(
        v ->
            dialog
                .getButton(-1)
                .setOnClickListener(
                    w -> {
                      if (title.getText().toString().trim().isEmpty()) {
                        title.setError("请填写标题");
                        return;
                      }
                      s.title = title.getText().toString().trim();
                      s.composer = artist.getText().toString().trim();
                      mutate(() -> app.store.save(s));
                      dialog.dismiss();
                    }));
    dialog.show();
  }

  private void move(Score score) {
    new FolderBrowser(
            folderButton,
            folders,
            scores,
            score.folder,
            target -> {
              if (target.equals(score.folder)) return;
              new AlertDialog.Builder(this)
                  .setTitle("移动到「" + app.store.path(target) + "」？")
                  .setMessage("改变文件存放位置，分类与批注保持不变。已管理的原目录文件会移走；目标同名文件不覆盖。")
                  .setNegativeButton("取消", null)
                  .setPositiveButton(
                      "移动",
                      (d, n) -> {
                        setBusy(true, "正在移动文件…");
                        app.io.execute(
                            () -> {
                              try {
                                new LinkedDirectories(this, app.store)
                                    .move(app.store.get(score.id), target);
                                done("已移动到所选目录");
                              } catch (Exception e) {
                                error(e);
                              }
                            });
                      })
                  .show();
            })
        .show();
  }

  private String folderPath(String id) {
    List<String> parts = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    while (!id.isEmpty() && seen.add(id)) {
      LibraryStore.Folder found = null;
      for (var f : folders) if (f.id().equals(id)) found = f;
      if (found == null) break;
      parts.add(found.name());
      id = found.parent();
    }
    Collections.reverse(parts);
    return String.join(" / ", parts);
  }

  private void newFolder() {
    textDialog(
        "新建虚拟分类",
        "分类名称",
        "",
        name -> mutate(() -> app.store.addCategory(UUID.randomUUID().toString(), name)));
  }

  private void renameFolder(LibraryStore.Folder f) {
    new AlertDialog.Builder(this)
        .setTitle(f.name())
        .setItems(
            new String[] {"新建子目录", "重新扫描此目录"},
            (d, n) -> {
              if (n == 1) {
                var link = new LinkedDirectories(this, app.store).link(f.id());
                if (link != null) scanDirectory(link);
                return;
              }
              textDialog(
                  "新建子目录",
                  "目录名称",
                  "",
                  name -> {
                    setBusy(true, "正在创建目录…");
                    app.io.execute(
                        () -> {
                          try {
                            new LinkedDirectories(this, app.store).createFolder(f.id(), name);
                            done("目录已创建");
                          } catch (Exception e) {
                            error(e);
                          }
                        });
                  });
            })
        .show();
  }

  private void textDialog(
      String title, String hint, String value, java.util.function.Consumer<String> action) {
    EditText field = Ui.input(this, hint, value);
    LinearLayout form = Ui.column(this);
    Ui.pad(form, 18, 6, 18, 6);
    form.addView(field);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setView(form)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create();
    dialog.setOnShowListener(
        v ->
            dialog
                .getButton(-1)
                .setOnClickListener(
                    w -> {
                      String text = field.getText().toString().trim();
                      if (text.isEmpty()) {
                        field.setError("请输入名称");
                        return;
                      }
                      action.accept(text);
                      dialog.dismiss();
                    }));
    dialog.show();
  }

  private void mutate(Runnable action) {
    app.io.execute(
        () -> {
          try {
            action.run();
            app.main.post(this::refresh);
          } catch (Exception e) {
            app.main.post(() -> Ui.toast(this, "保存失败：" + e.getMessage()));
          }
        });
  }

  private void importMenu() {
    if (busy) {
      Ui.toast(this, "正在处理文件，请稍候");
      return;
    }
    new PanelMenu(importButton, "导入乐谱", "文件、目录与在线曲库")
        .item(
            "◎",
            "在线找谱",
            "IMSLP、Mutopia · 网页与 PDF 导入",
            false,
            () ->
                startActivity(
                    new Intent(this, org.folio.score.online.OnlineActivity.class)
                        .putExtra("folder", folder)))
        .item("⇩", "选择文件", "批量 PDF、Guitar Pro / MusicXML", false, () -> pick(IMPORT, "*/*", true))
        .item(
            "↗",
            "关联本地目录",
            "递归查找 PDF / CBZ / 结构化谱，维护真实文件",
            false,
            () ->
                startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
                    LINK))
        .item(
            "▧",
            "图片合并成谱",
            "多张图片或 ZIP / CBZ，按文件名顺序成谱",
            false,
            () -> {
              textDialog(
                  "创建图片乐谱",
                  "乐谱名称",
                  "",
                  name -> {
                    imageTitle = name;
                    new AlertDialog.Builder(this)
                        .setTitle("图片来源")
                        .setItems(
                            new String[] {"选择多张图片", "选择 ZIP / CBZ 图片包"},
                            (dialog, n) ->
                                pick(n == 0 ? IMAGES : 15, n == 0 ? "image/*" : "*/*", n == 0))
                        .show();
                  });
            })
        .divider()
        .item("↻", "重新扫描目录", "发现新增乐谱，保留批注", false, this::scanDirectories)
        .show(importButton);
  }

  private void scanDirectories() {
    if (busy) return;
    LinkedDirectories directories = new LinkedDirectories(this, app.store);
    List<LinkedDirectories.Link> roots = new ArrayList<>();
    for (var link : directories.links()) if (link.folder.equals(link.root)) roots.add(link);
    if (roots.isEmpty()) {
      Ui.toast(this, "请先从「导入」关联一个本地目录");
      return;
    }
    List<String> names = new ArrayList<>();
    for (var l : roots) names.add(folderPath(l.folder));
    new AlertDialog.Builder(this)
        .setTitle("重新扫描哪个目录？")
        .setItems(names.toArray(new String[0]), (d, n) -> scanDirectory(roots.get(n)))
        .show();
  }

  private void scanDirectory(LinkedDirectories.Link link) {
    try {
      GpConverter.initialize(this);
    } catch (Throwable e) {
      Ui.toast(this, "排谱引擎初始化失败");
      return;
    }
    setBusy(true, "正在递归扫描乐谱…");
    app.io.execute(
        () -> {
          try {
            var result =
                new LinkedDirectories(this, app.store)
                    .scan(link, message -> app.main.post(() -> status.setText(message)));
            app.main.post(
                () -> {
                  folder = link.folder;
                  filter = "all";
                  setBusy(false, result.summary());
                  refresh();
                  if (!result.failures.isEmpty())
                    new AlertDialog.Builder(this)
                        .setTitle("扫描结果")
                        .setMessage(result.summary() + "\n\n" + String.join("\n", result.failures))
                        .setPositiveButton("完成", null)
                        .show();
                });
          } catch (Exception e) {
            error(e);
          }
        });
  }

  private void chooseImportTarget(List<Uri> uris) {
    chooseImportTarget(uris, IMPORT);
  }

  private void chooseImportTarget(List<Uri> uris, int request) {
    LibraryPickers.destination(
        this,
        app.store,
        folder,
        filter.startsWith("cat:") ? Set.of(filter.substring(4)) : Set.of(),
        "导入 " + uris.size() + " 个文件",
        "导入",
        target -> {
          importCategories = new LinkedHashSet<>(target.categories);
          processDocuments(request, uris, target.folder);
        });
  }

  private void pick(int request, String mime, boolean multiple) {
    Intent i =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType(mime)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
    startActivityForResult(i, request);
  }

  private void more() {
    if (busy) {
      Ui.toast(this, "请等待当前文件操作完成");
      return;
    }
    new PanelMenu(moreButton, "谱库设置", "你的音乐，由你掌握")
        .item(
            "◉",
            "诊断记录",
            "问题反馈 · 记录与导出 ZIP",
            false,
            () -> startActivity(new Intent(this, DiagnosticsActivity.class)))
        .item(
            "⇧",
            "导出完整备份",
            "谱面、批注、分类和伴奏",
            false,
            () ->
                startActivityForResult(
                    new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .setType("application/zip")
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_TITLE, "Folio-backup.zip"),
                    BACKUP))
        .item("⇩", "从备份恢复", "合并到新的分类，保留现有谱库", false, () -> pick(RESTORE, "*/*", false))
        .item("↻", "扫描关联目录", "查找新加入的乐谱", false, this::scanDirectories)
        .divider()
        .item("ⓘ", "关于谱间", "使用指南 · 开源许可", false, this::about)
        .show(moreButton);
  }

  private void about() {
    new AlertDialog.Builder(this)
        .setTitle("谱间 · Folio " + Diagnostics.version(this))
        .setMessage(
            "轻点左右翻页，轻点中央隐藏工具栏。半页翻页先显示下一页上半部，再翻下半部。双指缩放、拖动；触控笔可直接写，手指书写在批注菜单启用。\n\n"
                + "每份乐谱保存速度、阅读位置、收藏、书签、批注和伴奏。伴奏面板可以录制翻页时间点，再按时间点自动翻页。\n\n"
                + "Guitar Pro 3–8 与 MusicXML 导入后生成全部音轨的固定版面，保留原文件；首版不提供音符编辑、RSE 音源或逐音符跟随。\n\n"
                + "PDF / 图片速度识别仅作建议，请核对拍号与速度单位。\n\n"
                + "读谱设置 → 翻页配置：蓝牙 / USB MIDI、可编辑动作映射、个体睁闭眼标定与空中滑动。伴奏支持保调变速、A–B"
                + " 循环和预备拍；导入菜单提供在线找谱。\n\n"
                + "Folio 自有应用整体发行：AGPL-3.0-or-later\n"
                + "本机 Audiveris 5.11.0 引擎：AGPL-3.0-or-later\n"
                + "Android OpenJDK：GPL-2.0 with Classpath Exception\n"
                + "alphaTab 1.6.1：MPL-2.0\n"
                + "alphaSkia：BSD-3-Clause\n"
                + "Bravura：SIL OFL-1.1\n"
                + "AndroidX：Apache-2.0\n"
                + "MediaPipe 本地视觉模型：见随附模型来源与许可\n"
                + "本机文字识别：Tesseract / Leptonica\n"
                + "原创体验谱：CC0\n\n"
                + "无账户、无广告。在线找谱按需连接所选网站；谱面、音频与相机检测在本地处理，不上传相机画面。相机翻页所用 MediaPipe Tasks 会向 Google"
                + " 发送性能与使用指标，首次启用前单独说明并由你选择，可在翻页配置中撤回授权。详情见许可全文中的"
                + " SDK-PRIVACY.txt。访问主动导入的文件与授权目录；设备功能按需申请蓝牙或相机权限。完整第三方许可见项目"
                + " THIRD_PARTY_NOTICES.md。")
        .setPositiveButton("开始练习", null)
        .setNeutralButton("许可全文", (dialog, which) -> licenses())
        .show();
  }

  private void demo() {
    if (busy) return;
    if (scores.stream().anyMatch(s -> s.id.startsWith("demo-"))) {
      Ui.toast(this, "体验谱已在「开始练习」分类中");
      return;
    }
    setBusy(true, "正在准备原创练习谱…");
    app.io.execute(
        () -> {
          try {
            if (app.store.categories().stream().anyMatch(f -> f.id().equals("demo-folder"))) {
              app.main.post(() -> Ui.toast(this, "请导入自己的乐谱继续体验"));
            } else DemoFactory.create(this, app.store);
            app.main.post(
                () -> {
                  setBusy(false, "体验谱已加入，可以开始读谱");
                  refresh();
                });
          } catch (Exception e) {
            error(e);
          }
        });
  }

  private void licenses() {
    try {
      String[] names = getAssets().list("licenses");
      new AlertDialog.Builder(this)
          .setTitle("开源许可")
          .setItems(
              names,
              (dialog, index) -> {
                try (InputStream in = getAssets().open("licenses/" + names[index]);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                  SafeFiles.copy(in, bytes, 128 * 1024);
                  TextView text = Ui.text(this, bytes.toString("UTF-8"), 12, Ui.INK);
                  text.setTextIsSelectable(true);
                  Ui.pad(text, 20, 10, 20, 10);
                  ScrollView scroll = new ScrollView(this);
                  scroll.addView(text);
                  new AlertDialog.Builder(this)
                      .setTitle(names[index])
                      .setView(scroll)
                      .setPositiveButton("关闭", null)
                      .show();
                } catch (IOException e) {
                  Ui.toast(this, "许可文件无法读取");
                }
              })
          .show();
    } catch (IOException e) {
      Ui.toast(this, "许可文件无法读取");
    }
  }

  @android.annotation.SuppressLint(
      "WrongConstant") // SAF grants are explicitly masked to read/write bits.
  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (result != RESULT_OK || data == null) return;
    List<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null)
      for (int n = 0; n < data.getClipData().getItemCount(); n++)
        uris.add(data.getClipData().getItemAt(n).getUri());
    else if (data.getData() != null) uris.add(data.getData());
    if (uris.isEmpty()) return;
    if (request == LINK) {
      Uri tree = uris.get(0);
      try {
        getContentResolver()
            .takePersistableUriPermission(
                tree,
                data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
      } catch (Exception e) {
        Ui.toast(this, "无法保存目录授权，请重新选择本地文件夹");
        return;
      }
      String parent = "";
      setBusy(true, "正在关联目录…");
      app.io.execute(
          () -> {
            try {
              var link = new LinkedDirectories(this, app.store).attach(tree, parent);
              app.main.post(() -> scanDirectory(link));
            } catch (Exception e) {
              error(e);
            }
          });
      return;
    }
    for (Uri uri : uris)
      try {
        getContentResolver()
            .takePersistableUriPermission(
                uri,
                data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
      } catch (Exception ignored) {
      }
    if (request == IMPORT || request == IMAGES || request == 15) {
      if (uris.size() > (request == IMAGES ? 500 : 100)) {
        Ui.toast(this, "一次最多导入 100 个文件");
        return;
      }
      chooseImportTarget(uris, request == 15 ? IMPORT : request);
      return;
    }
    processDocuments(request, uris, folder);
  }

  private void processDocuments(int request, List<Uri> uris, String targetFolder) {
    if (request == IMPORT || request == IMAGES) {
      if (uris.size() > (request == IMPORT ? 100 : 500)) {
        Ui.toast(this, "一次最多导入 100 个文件或合并 500 张图片");
        return;
      }
      try {
        GpConverter.initialize(this);
      } catch (Throwable e) {
        Ui.toast(this, "排谱引擎初始化失败：" + e.getMessage());
        return;
      }
    }
    String title = imageTitle;
    Set<String> selectedCategories = new LinkedHashSet<>(importCategories);
    setBusy(true, "正在处理文件，请保持应用打开…");
    app.io.execute(
        () -> {
          try {
            if (request == IMPORT) {
              ScoreImporter importer = new ScoreImporter(this, app.store);
              List<String> failures = new ArrayList<>();
              int success = 0, index = 0;
              for (Uri uri : uris) {
                int n = ++index;
                app.main.post(() -> status.setText("正在导入 " + n + " / " + uris.size()));
                try {
                  Score added =
                      new LinkedDirectories(this, app.store).importInto(uri, targetFolder);
                  Set<String> merged = new LinkedHashSet<>(added.categories);
                  merged.addAll(selectedCategories);
                  app.store.setCategories(added.id, merged);
                  success++;
                } catch (Exception e) {
                  failures.add(importer.name(uri) + "：" + e.getMessage());
                }
              }
              int count = success;
              app.main.post(
                  () -> {
                    setBusy(false, "已导入 " + count + " 份乐谱");
                    refresh();
                    if (!failures.isEmpty() && !isDestroyed())
                      new AlertDialog.Builder(this)
                          .setTitle("部分文件未导入")
                          .setMessage(String.join("\n\n", failures))
                          .setPositiveButton("知道了", null)
                          .show();
                  });
            } else if (request == IMAGES) {
              Score added = new ScoreImporter(this, app.store).importImages(uris, title, "");
              try {
                new LinkedDirectories(this, app.store).move(added, targetFolder);
                app.store.setCategories(added.id, selectedCategories);
              } catch (Exception e) {
                app.store.delete(added.id);
                SafeFiles.deleteTree(app.store.root(), app.store.directory(added.id));
                throw e;
              }
              done("图片已合并为一份乐谱");
            } else if (request == BACKUP) {
              try (OutputStream out = getContentResolver().openOutputStream(uris.get(0), "wt")) {
                if (out == null) throw new IOException("无法写入目标文件");
                LibraryArchive.backup(app.store, out);
              }
              done("完整备份已导出");
            } else if (request == RESTORE) {
              int count;
              try (InputStream in = getContentResolver().openInputStream(uris.get(0))) {
                count = LibraryArchive.restore(this, app.store, in);
              }
              done("已恢复 " + count + " 份乐谱，保存在「恢复的谱库」");
            }
          } catch (Exception e) {
            error(e);
          }
        });
  }

  private void setBusy(boolean value, String message) {
    busy = value;
    if (!isDestroyed()) {
      status.setText(message);
      status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }
  }

  private void done(String message) {
    app.main.post(
        () -> {
          setBusy(false, message);
          refresh();
        });
  }

  private void error(Exception e) {
    app.main.post(
        () -> {
          setBusy(false, "操作未完成");
          if (!isDestroyed())
            new AlertDialog.Builder(this)
                .setTitle("文件处理失败")
                .setMessage(e.getMessage())
                .setPositiveButton("知道了", null)
                .show();
          refresh();
        });
  }
}
