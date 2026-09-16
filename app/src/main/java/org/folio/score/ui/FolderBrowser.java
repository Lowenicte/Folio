package org.folio.score.ui;

import android.graphics.Color;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import java.util.*;
import java.util.function.Consumer;
import org.folio.score.data.LibraryStore.Folder;
import org.folio.score.data.Score;
import org.folio.score.importer.NaturalOrder;

/** Searchable, recycled rows for one hierarchy level; selecting never changes external files. */
public final class FolderBrowser {
  private final View anchor;
  private final PickerPopup window;
  private boolean library;
  private final LinearLayout body;
  private final Map<String, Folder> index = new HashMap<>();
  private final Map<String, List<Folder>> children = new HashMap<>();
  private final Map<String, Integer> counts = new HashMap<>();
  private final TextView path, level, choose, back, home, empty;
  private final EditText search;
  private final RecyclerView list;
  private final Consumer<String> selected;
  private Consumer<Folder> manage;
  private String current;

  public FolderBrowser(
      View anchor,
      List<Folder> folders,
      List<Score> scores,
      String initial,
      Consumer<String> selected) {
    this.anchor = anchor;
    this.selected = selected;
    var context = anchor.getContext();
    for (Folder folder : folders) {
      index.put(folder.id(), folder);
      children.computeIfAbsent(folder.parent(), k -> new ArrayList<>()).add(folder);
    }
    NaturalOrder order = new NaturalOrder();
    children.values().forEach(items -> items.sort((a, b) -> order.compare(a.name(), b.name())));
    for (Score score : scores) {
      Set<String> visited = new HashSet<>();
      for (String at = score.folder; !at.isEmpty() && visited.add(at); ) {
        counts.merge(at, 1, Integer::sum);
        Folder parent = index.get(at);
        if (parent == null) break;
        at = parent.parent();
      }
    }
    counts.put("", scores.size());
    current = index.containsKey(initial) ? initial : "";
    body = Ui.column(context);
    Ui.pad(body, 14, 14, 14, 12);
    LinearLayout navigation = Ui.row(context);
    back = Ui.small(context, "‹", this::up);
    back.setContentDescription("目录返回上层");
    back.setMinWidth(Ui.dp(context, 44));
    navigation.addView(back);
    Ui.gap(navigation, 4);
    home = Ui.small(context, "本机", () -> navigate(""));
    navigation.addView(home);
    Ui.gap(navigation, 8);
    path = Ui.title(context, "", 13);
    path.setSingleLine(true);
    path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
    navigation.addView(path, Ui.weight());
    Ui.gap(navigation, 8);
    choose = Ui.small(context, "选择目录", this::select);
    choose.setContentDescription("选择当前存放目录");
    Ui.active(choose, true);
    navigation.addView(choose);
    body.addView(navigation);
    Ui.gap(body, 10);
    search = Ui.input(context, "搜索本层目录", "");
    search.setContentDescription("搜索本层目录");
    search.setBackground(Ui.bg(Ui.BG, Ui.dp(context, 12)));
    LinearLayout filters = Ui.row(context);
    filters.addView(search, new LinearLayout.LayoutParams(0, Ui.dp(context, 42), 1));
    Ui.gap(filters, 10);
    level = Ui.text(context, "", 11, Ui.MUTED);
    filters.addView(level);
    body.addView(filters);
    Ui.gap(body, 6);
    FrameLayout area = new FrameLayout(context);
    list = new RecyclerView(context);
    list.setLayoutManager(new LinearLayoutManager(context));
    list.addItemDecoration(new DividerItemDecoration(context, DividerItemDecoration.VERTICAL));
    list.setContentDescription("目录列表");
    area.addView(list, new FrameLayout.LayoutParams(-1, -1));
    empty = Ui.text(context, "", 13, Ui.MUTED);
    empty.setGravity(Gravity.CENTER);
    area.addView(empty, new FrameLayout.LayoutParams(-1, -1));
    body.addView(area, new LinearLayout.LayoutParams(-1, 0, 1));

    window = new PickerPopup(anchor, body);
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

          public void onTextChanged(CharSequence s, int st, int before, int count) {
            render();
          }

          public void afterTextChanged(Editable e) {}
        });
    render();
  }

  public FolderBrowser forLibrary() {
    library = true;
    render();
    return this;
  }

  private void select() {
    window.dismiss();
    selected.accept(current);
  }

  public FolderBrowser onManage(Consumer<Folder> action) {
    manage = action;
    return this;
  }

  private void up() {
    navigate(index.containsKey(current) ? index.get(current).parent() : "");
  }

  private void navigate(String id) {
    current = id;
    search.setText("");
    render();
  }

  private void render() {
    path.setText(index.containsKey(current) ? index.get(current).name() : "本机");
    home.setVisibility(current.isEmpty() ? View.GONE : View.VISIBLE);
    back.setEnabled(!current.isEmpty());
    back.setAlpha(current.isEmpty() ? .35f : 1);
    choose.setText(
        library ? (current.isEmpty() ? "显示全部" : "打开目录") : (current.isEmpty() ? "选择本机" : "选择目录"));
    String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
    List<Folder> siblings = children.getOrDefault(current, List.of());
    List<Folder> shown = new ArrayList<>();
    for (Folder f : siblings) if (f.name().toLowerCase(Locale.ROOT).contains(query)) shown.add(f);
    level.setText(
        query.isEmpty() ? siblings.size() + " 个目录" : shown.size() + " / " + siblings.size() + " 个");
    empty.setText(query.isEmpty() ? "暂无子目录" : "没有匹配目录");
    empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    list.setAdapter(
        new RecyclerView.Adapter<Holder>() {
          public int getItemCount() {
            return shown.size();
          }

          public Holder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout row = Ui.row(anchor.getContext());
            Ui.pad(row, 8, 10, 8, 10);
            row.setMinimumHeight(Ui.dp(anchor.getContext(), 66));
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setBackground(
                new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x2237634F),
                    Ui.bg(Color.TRANSPARENT, 10),
                    null));
            return new Holder(row);
          }

          public void onBindViewHolder(Holder holder, int position) {
            Folder f = shown.get(position);
            LinearLayout row = holder.row;
            row.removeAllViews();
            var c = anchor.getContext();
            TextView icon = Ui.text(c, "▱", 24, Ui.GREEN);
            row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 36), -2));
            LinearLayout words = Ui.column(c);
            TextView name = Ui.title(c, f.name(), 14);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(name);
            Ui.gap(words, 4);
            words.addView(
                Ui.text(
                    c,
                    children.getOrDefault(f.id(), List.of()).size()
                        + " 个子目录 · "
                        + counts.getOrDefault(f.id(), 0)
                        + " 份乐谱",
                    11,
                    Ui.MUTED));
            row.addView(words, Ui.weight());
            row.addView(Ui.text(c, "›", 22, Ui.GREEN));
            row.setFocusable(true);
            row.setContentDescription("进入目录 " + f.name());
            row.setOnClickListener(v -> navigate(f.id()));
            row.setOnLongClickListener(
                v -> {
                  if (manage == null) return false;
                  window.dismiss();
                  manage.accept(f);
                  return true;
                });
          }
        });
  }

  public void show() {
    window.show();
  }

  private static final class Holder extends RecyclerView.ViewHolder {
    final LinearLayout row;

    Holder(LinearLayout row) {
      super(row);
      this.row = row;
    }
  }
}
