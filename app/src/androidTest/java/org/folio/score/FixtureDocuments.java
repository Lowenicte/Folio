package org.folio.score;

import android.database.*;
import android.os.*;
import android.provider.*;
import java.io.*;

/** Test APK only; every ID resolves inside the provider's private fixture directory. */
public final class FixtureDocuments extends DocumentsProvider {
  private File root;

  @Override
  public boolean onCreate() {
    root = new File(getContext().getCacheDir(), "saf-fixtures");
    root.mkdirs();
    return true;
  }

  private File file(String id) throws FileNotFoundException {
    try {
      if (!id.equals("root") && !id.startsWith("root/")) throw new IOException();
      File f = id.equals("root") ? root : new File(root, id.substring(5));
      String prefix = root.getCanonicalPath() + File.separator;
      if (!f.getCanonicalPath().equals(root.getCanonicalPath())
          && !f.getCanonicalPath().startsWith(prefix)) throw new IOException();
      return f;
    } catch (Exception e) {
      throw new FileNotFoundException("Invalid fixture ID");
    }
  }

  private String id(File f) {
    return f.equals(root)
        ? "root"
        : "root/"
            + root.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/');
  }

  private static final String[] COLS = {
    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
    DocumentsContract.Document.COLUMN_FLAGS,
    DocumentsContract.Document.COLUMN_SIZE
  };

  private void row(MatrixCursor c, File f) {
    var r = c.newRow();
    for (String col : c.getColumnNames())
      switch (col) {
        case DocumentsContract.Document.COLUMN_DOCUMENT_ID -> r.add(col, id(f));
        case DocumentsContract.Document.COLUMN_DISPLAY_NAME -> r.add(col, f.getName());
        case DocumentsContract.Document.COLUMN_MIME_TYPE ->
            r.add(
                col,
                f.isDirectory()
                    ? DocumentsContract.Document.MIME_TYPE_DIR
                    : f.getName().endsWith(".pdf")
                        ? "application/pdf"
                        : "application/octet-stream");
        case DocumentsContract.Document.COLUMN_FLAGS ->
            r.add(
                col,
                f.isDirectory()
                    ? DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
                    : DocumentsContract.Document.FLAG_SUPPORTS_WRITE
                        | DocumentsContract.Document.FLAG_SUPPORTS_DELETE
                        | DocumentsContract.Document.FLAG_SUPPORTS_MOVE);
        case DocumentsContract.Document.COLUMN_SIZE -> r.add(col, f.length());
        default -> r.add(col, null);
      }
  }

  @Override
  public Cursor queryRoots(String[] projection) {
    return new MatrixCursor(
        new String[] {
          DocumentsContract.Root.COLUMN_ROOT_ID, DocumentsContract.Root.COLUMN_DOCUMENT_ID
        });
  }

  @Override
  public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
    File f = file(documentId);
    if (!f.exists()) throw new FileNotFoundException();
    MatrixCursor c = new MatrixCursor(projection == null ? COLS : projection);
    row(c, f);
    return c;
  }

  @Override
  public Cursor queryChildDocuments(String parent, String[] projection, String order)
      throws FileNotFoundException {
    MatrixCursor c = new MatrixCursor(projection == null ? COLS : projection);
    File[] files = file(parent).listFiles();
    if (files != null) for (File f : files) row(c, f);
    return c;
  }

  @Override
  public ParcelFileDescriptor openDocument(
      String documentId, String mode, CancellationSignal signal) throws FileNotFoundException {
    return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode));
  }

  @Override
  public String createDocument(String parent, String mime, String name)
      throws FileNotFoundException {
    if (name.contains("/") || name.contains("\\") || name.equals(".."))
      throw new FileNotFoundException();
    File f = new File(file(parent), name);
    if (f.exists()) throw new FileNotFoundException("Collision");
    try {
      if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
        if (!f.mkdir()) throw new IOException();
      } else if (!f.createNewFile()) throw new IOException();
      return id(f);
    } catch (IOException e) {
      throw new FileNotFoundException();
    }
  }

  @Override
  public void deleteDocument(String documentId) throws FileNotFoundException {
    File f = file(documentId);
    if (f.equals(root) || !f.delete())
      throw new FileNotFoundException("Nonempty or missing fixture");
  }

  @Override
  public String moveDocument(String source, String parent, String target)
      throws FileNotFoundException {
    File from = file(source), to = new File(file(target), from.getName());
    if (!from.getParentFile().equals(file(parent)) || to.exists() || !from.renameTo(to))
      throw new FileNotFoundException("Move failed");
    return id(to);
  }

  @Override
  public boolean isChildDocument(String parent, String child) {
    try {
      return file(child)
          .getCanonicalPath()
          .startsWith(file(parent).getCanonicalPath() + File.separator);
    } catch (IOException e) {
      return false;
    }
  }
}
