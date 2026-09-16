package org.folio.score.online;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.function.LongConsumer;

/** Bounded HTTPS only, no credentials or browser cookies. One instance per cancellable request. */
public final class RemoteHttp {
  private volatile boolean cancelled;
  private volatile HttpURLConnection active;

  public void cancel() {
    cancelled = true;
    HttpURLConnection c = active;
    if (c != null) c.disconnect();
  }

  public void check() {
    if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
  }

  public static URI uri(String value) throws IOException {
    try {
      URI u = new URI(value.trim());
      if (!"https".equalsIgnoreCase(u.getScheme())
          || u.getHost() == null
          || u.getUserInfo() != null) throw new IOException("请使用不含账户信息的 HTTPS 链接");
      return u;
    } catch (URISyntaxException e) {
      throw new IOException("链接格式不正确");
    }
  }

  public void get(String address, OutputStream out, long limit, LongConsumer progress)
      throws IOException {
    URI u = uri(address);
    long count = 0;
    try {
      for (int hop = 0; hop <= 5; hop++) {
        check();
        HttpURLConnection c = (HttpURLConnection) u.toURL().openConnection();
        active = c;
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty(
            "User-Agent", "Folio/1.1 (Android; user-requested sheet music import)");
        int status = c.getResponseCode();
        if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
          String location = c.getHeaderField("Location");
          c.disconnect();
          if (location == null) throw new IOException("下载跳转缺少地址");
          u = uri(u.resolve(location).toString());
          continue;
        }
        if (status != 200)
          throw new IOException(
              status == 429 ? "网站请求繁忙，请稍后重试" : "网站返回 HTTP " + status + "，可改用官方网页下载");
        if (c.getContentLengthLong() > limit) throw new IOException("文件超过下载大小上限");
        try (InputStream in = c.getInputStream()) {
          byte[] bytes = new byte[16384];
          int n;
          long report = 0;
          while ((n = in.read(bytes)) != -1) {
            check();
            count += n;
            if (count > limit) throw new IOException("文件超过下载大小上限");
            out.write(bytes, 0, n);
            if (count - report >= 65536) {
              progress.accept(count);
              report = count;
            }
          }
        }
        check();
        progress.accept(count);
        return;
      }
      throw new IOException("下载跳转过多，请打开原网页");
    } finally {
      HttpURLConnection c = active;
      active = null;
      if (c != null) c.disconnect();
    }
  }

  public String text(String url) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    get(url, out, 2 * 1024 * 1024, n -> {});
    return out.toString(StandardCharsets.UTF_8.name());
  }

  public void pdf(String url, File output, LongConsumer progress) throws IOException {
    boolean ok = false;
    try {
      try (OutputStream out = new FileOutputStream(output)) {
        get(url, out, 256L * 1024 * 1024, progress);
      }
      try (InputStream in = new FileInputStream(output)) {
        byte[] h = new byte[5];
        if (in.read(h) != 5 || !new String(h, StandardCharsets.US_ASCII).equals("%PDF-"))
          throw new IOException("这个链接返回的不是 PDF。请打开网页，通过网站的下载按钮获取文件。");
      }
      ok = true;
    } finally {
      if (!ok) output.delete();
    }
  }
}
