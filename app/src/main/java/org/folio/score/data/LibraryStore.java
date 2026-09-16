package org.folio.score.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;
import java.util.*;
import org.json.*;

public final class LibraryStore extends SQLiteOpenHelper {
  public static final class Folder {
    private final String id, parent, name;

    public Folder(String id, String parent, String name) {
      this.id = id;
      this.parent = parent;
      this.name = name;
    }

    public String id() {
      return id;
    }

    public String parent() {
      return parent;
    }

    public String name() {
      return name;
    }
  }

  private final File root;

  public LibraryStore(Context context) {
    super(context, "folio.db", null, 3);
    root = new File(context.getFilesDir(), "scores");
    root.mkdirs();
    setWriteAheadLoggingEnabled(true);
  }

  @Override
  public void onConfigure(SQLiteDatabase db) {
    db.setForeignKeyConstraintsEnabled(true);
  }

  @Override
  public void onCreate(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE folders(id TEXT PRIMARY KEY,parent TEXT NOT NULL,name TEXT NOT NULL)");
    db.execSQL("CREATE INDEX folder_parent ON folders(parent)");
    createLinks(db);
    createCategories(db);
    db.execSQL(
        "CREATE TABLE scores(id TEXT PRIMARY KEY,folder TEXT NOT NULL,title TEXT NOT NULL,opened"
            + " INTEGER NOT NULL,metadata TEXT NOT NULL)");
    db.execSQL("CREATE INDEX score_folder ON scores(folder)");
    db.execSQL(
        "CREATE TABLE ink(score TEXT NOT NULL REFERENCES scores(id) ON DELETE CASCADE,page INTEGER"
            + " NOT NULL,data TEXT NOT NULL,PRIMARY KEY(score,page))");
    db.execSQL(
        "CREATE TABLE bookmarks(score TEXT NOT NULL REFERENCES scores(id) ON DELETE CASCADE,page"
            + " INTEGER NOT NULL,PRIMARY KEY(score,page))");
    db.execSQL(
        "CREATE TABLE cues(score TEXT NOT NULL REFERENCES scores(id) ON DELETE CASCADE,time INTEGER"
            + " NOT NULL,position INTEGER NOT NULL,PRIMARY KEY(score,time))");
  }

  @Override
  public void onUpgrade(SQLiteDatabase db, int old, int next) {
    if (old < 2) {
      createLinks(db);
      db.execSQL("UPDATE cues SET position = position - (position % 2)");
    }
    if (old < 3) migrateCategories(db);
  }

  private static void createCategories(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE categories(id TEXT PRIMARY KEY,name TEXT NOT NULL)");
  }

  /** Upgrade ordinary folders to virtual categories; linked folders remain physical locations. */
  private void migrateCategories(SQLiteDatabase db) {
    createCategories(db);
    Set<String> physical = new HashSet<>();
    try (Cursor c = db.rawQuery("SELECT folder FROM directory_links", null)) {
      while (c.moveToNext()) physical.add(c.getString(0));
    }
    Map<String, Folder> all = new LinkedHashMap<>();
    try (Cursor c = db.rawQuery("SELECT id,parent,name FROM folders", null)) {
      while (c.moveToNext()) {
        Folder f = new Folder(c.getString(0), c.getString(1), c.getString(2));
        all.put(f.id(), f);
      }
    }
    Set<String> virtual = new HashSet<>(all.keySet());
    virtual.removeAll(physical);
    for (String id : virtual) {
      List<String> names = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (String at = id; all.containsKey(at) && seen.add(at); at = all.get(at).parent())
        names.add(0, all.get(at).name());
      ContentValues v = new ContentValues();
      v.put("id", id);
      v.put("name", String.join(" / ", names));
      db.insertOrThrow("categories", null, v);
    }
    try (Cursor c = db.rawQuery("SELECT id,metadata FROM scores", null)) {
      while (c.moveToNext()) {
        Score score = decode(c.getString(1));
        if (virtual.contains(score.folder)) {
          score.categories.add(score.folder);
          score.folder = "";
          ContentValues v = new ContentValues();
          v.put("folder", "");
          v.put("metadata", score.json().toString());
          db.update("scores", v, "id=?", new String[] {score.id});
        }
      }
    }
    for (Folder f : all.values())
      if (physical.contains(f.id()) && virtual.contains(f.parent())) {
        ContentValues v = new ContentValues();
        v.put("parent", "");
        db.update("folders", v, "id=?", new String[] {f.id()});
      }
    for (String id : virtual) db.delete("folders", "id=?", new String[] {id});
  }

  /** Inclusive subtree, computed once per filter; corrupt cycles cannot stall browsing. */
  public static Set<String> descendants(List<Folder> folders, String root) {
    Map<String, List<String>> children = new HashMap<>();
    for (Folder f : folders)
      children.computeIfAbsent(f.parent(), k -> new ArrayList<>()).add(f.id());
    Set<String> result = new HashSet<>();
    ArrayDeque<String> pending = new ArrayDeque<>();
    pending.add(root);
    while (!pending.isEmpty()) {
      String id = pending.removeFirst();
      if (result.add(id)) pending.addAll(children.getOrDefault(id, List.of()));
    }
    return result;
  }

  public List<Folder> categories() {
    List<Folder> result = new ArrayList<>();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery("SELECT id,name FROM categories ORDER BY name COLLATE NOCASE", null)) {
      while (c.moveToNext()) result.add(new Folder(c.getString(0), "", c.getString(1)));
    }
    return result;
  }

  public void addCategory(String id, String name) {
    ContentValues v = new ContentValues();
    v.put("id", id);
    v.put("name", name);
    getWritableDatabase().insertOrThrow("categories", null, v);
  }

  public void renameCategory(String id, String name) {
    ContentValues v = new ContentValues();
    v.put("name", name);
    getWritableDatabase().update("categories", v, "id=?", new String[] {id});
  }

  public void setCategories(String scoreId, Collection<String> ids) {
    Score s = get(scoreId);
    if (s == null) return;
    Set<String> valid = new HashSet<>();
    for (Folder f : categories()) valid.add(f.id());
    s.categories.clear();
    for (String id : ids) if (valid.contains(id)) s.categories.add(id);
    save(s);
  }

  public void deleteCategory(String id) {
    var db = getWritableDatabase();
    db.beginTransaction();
    try {
      for (Score s : scores()) if (s.categories.remove(id)) save(s);
      db.delete("categories", "id=?", new String[] {id});
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  private static void createLinks(SQLiteDatabase db) {
    db.execSQL(
        "CREATE TABLE directory_links(folder TEXT PRIMARY KEY REFERENCES folders(id) ON DELETE"
            + " CASCADE,tree TEXT NOT NULL,document TEXT NOT NULL,root TEXT NOT"
            + " NULL,UNIQUE(tree,document))");
  }

  public File directory(String id) {
    if (!id.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("Invalid score id");
    return new File(root, id);
  }

  public File root() {
    return root;
  }

  public void save(Score s) {
    ContentValues v = new ContentValues();
    v.put("id", s.id);
    v.put("folder", s.folder);
    v.put("title", s.title);
    v.put("opened", s.opened);
    v.put("metadata", s.json().toString());
    // Never REPLACE: its implicit DELETE would cascade and erase annotations.
    if (getWritableDatabase().update("scores", v, "id=?", new String[] {s.id}) == 0)
      getWritableDatabase().insertOrThrow("scores", null, v);
  }

  public Score get(String id) {
    try (Cursor c =
        getReadableDatabase()
            .rawQuery("SELECT metadata FROM scores WHERE id=?", new String[] {id})) {
      return c.moveToFirst() ? decode(c.getString(0)) : null;
    }
  }

  public void saveReading(Score snapshot) {
    Score current = get(snapshot.id);
    if (current == null) return;
    current.position = snapshot.position;
    current.bpm = snapshot.bpm;
    current.tempoDetected = snapshot.tempoDetected;
    current.tempoStatus = snapshot.tempoStatus;
    current.tempoEvidence = snapshot.tempoEvidence;
    current.beats = snapshot.beats;
    current.offsetMs = snapshot.offsetMs;
    current.half = snapshot.half;
    current.spread = snapshot.spread;
    current.spreadSlide = snapshot.spreadSlide;
    current.split = snapshot.split;
    current.loop = snapshot.loop;
    current.loopA = snapshot.loopA;
    current.loopB = snapshot.loopB;
    current.countInBars = snapshot.countInBars;
    current.subdivision = snapshot.subdivision;
    current.practiceSpeed = snapshot.practiceSpeed;
    current.audioVolume = snapshot.audioVolume;
    current.visualBeat = snapshot.visualBeat;
    current.clickAudible = snapshot.clickAudible;
    current.accentBeat = snapshot.accentBeat;
    current.opened = snapshot.opened;
    current.favorite = snapshot.favorite;
    save(current);
  }

  public List<Score> scores() {
    List<Score> out = new ArrayList<>();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery(
                "SELECT metadata FROM scores ORDER BY opened DESC,title COLLATE NOCASE", null)) {
      while (c.moveToNext()) out.add(decode(c.getString(0)));
    }
    return out;
  }

  private Score decode(String value) {
    try {
      return Score.from(new JSONObject(value));
    } catch (JSONException e) {
      throw new IllegalStateException("Damaged score metadata", e);
    }
  }

  public List<Folder> folders() {
    List<Folder> out = new ArrayList<>();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery("SELECT id,parent,name FROM folders ORDER BY name COLLATE NOCASE", null)) {
      while (c.moveToNext()) out.add(new Folder(c.getString(0), c.getString(1), c.getString(2)));
    }
    return out;
  }

  public void addFolder(Folder f) {
    ContentValues v = new ContentValues();
    v.put("id", f.id());
    v.put("parent", f.parent());
    v.put("name", f.name());
    getWritableDatabase().insertOrThrow("folders", null, v);
  }

  public void renameFolder(String id, String name) {
    ContentValues v = new ContentValues();
    v.put("name", name);
    getWritableDatabase().update("folders", v, "id=?", new String[] {id});
  }

  public String path(String id) {
    Map<String, Folder> map = new HashMap<>();
    for (Folder f : folders()) map.put(f.id(), f);
    List<String> parts = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    while (map.containsKey(id) && seen.add(id)) {
      Folder f = map.get(id);
      parts.add(f.name());
      id = f.parent();
    }
    Collections.reverse(parts);
    return parts.isEmpty() ? "本机" : String.join(" / ", parts);
  }

  public String ink(String id, int page) {
    try (Cursor c =
        getReadableDatabase()
            .rawQuery(
                "SELECT data FROM ink WHERE score=? AND page=?", new String[] {id, "" + page})) {
      return c.moveToFirst() ? c.getString(0) : "[]";
    }
  }

  public void saveInk(String id, int page, String json) {
    ContentValues v = new ContentValues();
    v.put("score", id);
    v.put("page", page);
    v.put("data", json);
    getWritableDatabase().insertWithOnConflict("ink", null, v, SQLiteDatabase.CONFLICT_REPLACE);
  }

  public SortedSet<Integer> bookmarks(String id) {
    SortedSet<Integer> set = new TreeSet<>();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery("SELECT page FROM bookmarks WHERE score=?", new String[] {id})) {
      while (c.moveToNext()) set.add(c.getInt(0));
    }
    return set;
  }

  public void toggleBookmark(String id, int page) {
    if (getWritableDatabase()
            .delete("bookmarks", "score=? AND page=?", new String[] {id, "" + page})
        == 0) {
      ContentValues v = new ContentValues();
      v.put("score", id);
      v.put("page", page);
      getWritableDatabase().insertOrThrow("bookmarks", null, v);
    }
  }

  public TreeMap<Long, Integer> cues(String id) {
    TreeMap<Long, Integer> map = new TreeMap<>();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery(
                "SELECT time,position FROM cues WHERE score=? ORDER BY time", new String[] {id})) {
      while (c.moveToNext()) map.put(c.getLong(0), c.getInt(1));
    }
    return map;
  }

  public void cue(String id, long time, int position) {
    ContentValues v = new ContentValues();
    v.put("score", id);
    v.put("time", time);
    v.put("position", position);
    getWritableDatabase().insertWithOnConflict("cues", null, v, SQLiteDatabase.CONFLICT_REPLACE);
  }

  public void clearCues(String id) {
    getWritableDatabase().delete("cues", "score=?", new String[] {id});
  }

  public void delete(String id) {
    getWritableDatabase().delete("scores", "id=?", new String[] {id});
  }

  public JSONObject exportMetadata() throws JSONException {
    JSONObject result = new JSONObject().put("schema", 1);
    JSONArray s = new JSONArray(), f = new JSONArray();
    for (Score score : scores()) {
      JSONObject item = score.json();
      JSONArray ink = new JSONArray(), marks = new JSONArray(), cues = new JSONArray();
      try (Cursor c =
          getReadableDatabase()
              .rawQuery("SELECT page,data FROM ink WHERE score=?", new String[] {score.id})) {
        while (c.moveToNext())
          ink.put(
              new JSONObject()
                  .put("page", c.getInt(0))
                  .put("strokes", new JSONArray(c.getString(1))));
      }
      for (int p : bookmarks(score.id)) marks.put(p);
      for (var e : cues(score.id).entrySet())
        cues.put(new JSONObject().put("time", e.getKey()).put("position", e.getValue()));
      s.put(item.put("ink", ink).put("bookmarks", marks).put("cues", cues));
    }
    for (Folder folder : folders())
      f.put(
          new JSONObject()
              .put("id", folder.id())
              .put("parent", folder.parent())
              .put("name", folder.name()));
    JSONArray cats = new JSONArray();
    for (Folder c : categories())
      cats.put(new JSONObject().put("id", c.id()).put("name", c.name()));
    return result.put("scores", s).put("folders", f).put("categories", cats).put("organization", 2);
  }
}
