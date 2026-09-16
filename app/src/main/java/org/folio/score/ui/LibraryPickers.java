package org.folio.score.ui;

import android.app.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import org.folio.score.data.*;

/** Shared organization selectors: location changes files; categories only change memberships. */
public final class LibraryPickers {
  public static final class Target {
    public String folder;
    public final Set<String> categories = new LinkedHashSet<>();

    Target(String folder, Collection<String> categories) {
      this.folder = folder;
      this.categories.addAll(categories);
    }
  }

  public static String categoryLabel(LibraryStore store, Collection<String> ids) {
    List<String> names = new ArrayList<>();
    for (var c : store.categories()) if (ids.contains(c.id())) names.add(c.name());
    return names.isEmpty() ? "未分类" : String.join("、", names);
  }

  public static void categories(
      View anchor,
      List<LibraryStore.Folder> all,
      Collection<String> initial,
      boolean multi,
      Consumer<Set<String>> selected) {
    categories(anchor, all, initial, multi, selected, null);
  }

  public static void categories(
      View anchor,
      List<LibraryStore.Folder> all,
      Collection<String> initial,
      boolean multi,
      Consumer<Set<String>> selected,
      Consumer<LibraryStore.Folder> manage) {
    var a = anchor.getContext();
    Set<String> picked = new LinkedHashSet<>(initial);
    LinearLayout body = Ui.column(a);
    Ui.pad(body, 14, 14, 14, 12);
    PickerPopup dialog = new PickerPopup(anchor, body);
    LinearLayout heading = Ui.row(a);
    heading.addView(Ui.title(a, multi ? "乐谱分类 · 可多选" : "选择分类", 14), Ui.weight());
    if (multi) {
      TextView save =
          Ui.small(
              a,
              "保存",
              () -> {
                dialog.dismiss();
                selected.accept(new LinkedHashSet<>(picked));
              });
      Ui.active(save, true);
      heading.addView(save);
    } else heading.addView(Ui.small(a, "关闭", dialog::dismiss));
    body.addView(heading);
    Ui.gap(body, 10);
    EditText search = Ui.input(a, "搜索分类", "");
    body.addView(search);
    Ui.gap(body, 10);
    LinearLayout list = Ui.column(a);
    ScrollView scroll = Ui.scroll(a, list);
    body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    Runnable render =
        () -> {
          list.removeAllViews();
          TextView none =
              Ui.small(
                  a,
                  multi ? "清空分类 → 未分类" : "未分类",
                  () -> {
                    picked.clear();
                    if (!multi) {
                      dialog.dismiss();
                      selected.accept(picked);
                    } else {
                      for (int i = 0; i < list.getChildCount(); i++)
                        if (list.getChildAt(i) instanceof CheckBox c) c.setChecked(false);
                    }
                  });
          list.addView(none);
          Ui.gap(list, 8);
          for (var c : all)
            if (c.name()
                .toLowerCase(Locale.ROOT)
                .contains(search.getText().toString().toLowerCase(Locale.ROOT))) {
              if (multi) {
                CheckBox check = new CheckBox(a);
                check.setText(c.name());
                check.setTextSize(15);
                check.setTextColor(Ui.INK);
                check.setMinHeight(Ui.dp(a, 50));
                check.setChecked(picked.contains(c.id()));
                check.setOnCheckedChangeListener(
                    (v, on) -> {
                      if (on) picked.add(c.id());
                      else picked.remove(c.id());
                    });
                list.addView(check);
              } else {
                TextView item =
                    Ui.small(
                        a,
                        c.name(),
                        () -> {
                          dialog.dismiss();
                          selected.accept(Set.of(c.id()));
                        });
                if (manage != null)
                  item.setOnLongClickListener(
                      v -> {
                        dialog.dismiss();
                        manage.accept(c);
                        return true;
                      });
                list.addView(item);
              }
              Ui.divider(list);
            }
        };
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int aft) {}

          public void onTextChanged(CharSequence s, int st, int before, int count) {
            render.run();
          }

          public void afterTextChanged(Editable e) {}
        });
    render.run();
    dialog.show();
  }

  public static void destination(
      Activity a,
      LibraryStore store,
      String initial,
      Collection<String> categories,
      String title,
      String confirm,
      Consumer<Target> chosen) {
    Target value = new Target(initial, categories);
    LinearLayout body = Ui.column(a);
    Ui.pad(body, 20, 8, 20, 18);
    body.addView(Ui.text(a, "一个存放位置，可以加入多个分类", 13, Ui.MUTED));
    Ui.gap(body, 18);
    body.addView(Ui.title(a, "目录", 13));
    Ui.gap(body, 6);
    TextView place = Ui.select(a, store.path(value.folder), () -> {});
    place.setOnClickListener(
        v ->
            new FolderBrowser(
                    place,
                    store.folders(),
                    store.scores(),
                    value.folder,
                    id -> {
                      value.folder = id;
                      place.setText(store.path(id) + "  ▾");
                    })
                .show());
    body.addView(place, new LinearLayout.LayoutParams(-1, -2));
    Ui.gap(body, 16);
    body.addView(Ui.title(a, "分类", 13));
    Ui.gap(body, 6);
    TextView tags = Ui.select(a, categoryLabel(store, value.categories), () -> {});
    tags.setOnClickListener(
        v ->
            categories(
                tags,
                store.categories(),
                value.categories,
                true,
                ids -> {
                  value.categories.clear();
                  value.categories.addAll(ids);
                  tags.setText(categoryLabel(store, ids) + "  ▾");
                }));
    body.addView(tags, new LinearLayout.LayoutParams(-1, -2));
    Ui.gap(body, 14);
    body.addView(Ui.text(a, "本机保存在应用数据中。已管理目录会写入真实文件；未管理的导入原件保留。", 12, Ui.MUTED));
    new AlertDialog.Builder(a)
        .setTitle(title)
        .setView(body)
        .setNegativeButton("取消", null)
        .setPositiveButton(confirm, (d, n) -> chosen.accept(value))
        .show();
  }
}
