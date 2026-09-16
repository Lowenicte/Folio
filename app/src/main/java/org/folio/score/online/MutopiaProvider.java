package org.folio.score.online;

import android.text.Html;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

/** Small adapter for Mutopia's public HTML catalogue. Never executes page scripts. */
public final class MutopiaProvider {
  public static final class Link {
    public final String title, url;

    public Link(String title, String url) {
      this.title = title;
      this.url = url;
    }

    public String title() {
      return title;
    }

    public String url() {
      return url;
    }
  }

  public static final class Work {
    public final String title, detail, page, license, licenseUrl;
    public final List<Link> files;

    public Work(
        String title,
        String detail,
        String page,
        String license,
        String licenseUrl,
        List<Link> files) {
      this.title = title;
      this.detail = detail;
      this.page = page;
      this.license = license;
      this.licenseUrl = licenseUrl;
      this.files = files;
    }

    public String title() {
      return title;
    }

    public String detail() {
      return detail;
    }

    public String page() {
      return page;
    }

    public String license() {
      return license;
    }

    public String licenseUrl() {
      return licenseUrl;
    }

    public List<Link> files() {
      return files;
    }
  }

  public static final class Results {
    public final List<Work> works;
    public final String next;

    public Results(List<Work> works, String next) {
      this.works = works;
      this.next = next;
    }

    public List<Work> works() {
      return works;
    }

    public String next() {
      return next;
    }
  }

  private static final Pattern LINKS =
      Pattern.compile(
          "<a\\s+[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  public static String plain(String html) {
    return Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace('\u00a0', ' ').trim();
  }

  public static List<Link> links(String html, String base) {
    List<Link> out = new ArrayList<>();
    Matcher m = LINKS.matcher(html);
    while (m.find()) {
      try {
        String url = new URI(base).resolve(plain(m.group(1))).toString();
        out.add(new Link(plain(m.group(2)), url));
      } catch (Exception ignored) {
      }
    }
    return out;
  }

  public static String query(String term) {
    return "https://www.mutopiaproject.org/cgibin/make-table.cgi?searchingfor="
        + android.net.Uri.encode(term);
  }

  public static Results parse(String html, String url) {
    List<Work> works = new ArrayList<>();
    Matcher tables =
        Pattern.compile(
                "<table[^>]*class=[\"'][^\"']*result-table[^\"']*[\"'][^>]*>(.*?)</table>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
            .matcher(html);
    while (tables.find()) {
      String table = tables.group(1);
      List<String> cells = new ArrayList<>();
      Matcher td =
          Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE)
              .matcher(table);
      while (td.find()) cells.add(plain(td.group(1)));
      String page = "", license = "", licenseUrl = "";
      List<Link> files = new ArrayList<>();
      for (Link link : links(table, url)) {
        if (link.url.contains("piece-info.cgi?id=")) page = link.url;
        if (link.url.contains("/legal.html#")) {
          license = link.title;
          licenseUrl = link.url;
        }
        if (isPdf(link.url)) files.add(link);
      }
      if (!page.isEmpty() && !cells.isEmpty())
        works.add(
            new Work(
                cells.get(0),
                cells.size() > 4 ? cells.get(1) + " · " + cells.get(4) : "",
                page,
                license,
                licenseUrl,
                files));
    }
    String next = "";
    for (Link l : links(html, url))
      if (l.title.startsWith("Next ") && l.url.contains("make-table.cgi?")) next = l.url;
    return new Results(works, next);
  }

  public static Work detail(String html, String url) {
    String title = tag(html, "h2"), author = tag(html, "h4"), license = "", licenseUrl = "";
    Matcher maintainer =
        Pattern.compile("<b>Maintainer:</b>(.*?)</td>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
            .matcher(html);
    if (maintainer.find()) author += " · 编订：" + plain(maintainer.group(1));
    List<Link> files = new ArrayList<>();
    for (Link link : links(html, url)) {
      if (isPdf(link.url)) files.add(link);
      if (link.url.contains("/legal.html#")) {
        license = link.title;
        licenseUrl = link.url;
      }
    }
    return new Work(
        title.isEmpty() ? "Mutopia 乐谱" : title, author, url, license, licenseUrl, files);
  }

  private static String tag(String html, String tag) {
    Matcher m =
        Pattern.compile(
                "<" + tag + "[^>]*>(.*?)</" + tag + ">", Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
            .matcher(html);
    return m.find() ? plain(m.group(1)) : "";
  }

  public static boolean isPdf(String url) {
    try {
      URI u = URI.create(url);
      return "https".equals(u.getScheme())
          && "www.mutopiaproject.org".equals(u.getHost())
          && u.getPath().toLowerCase(Locale.ROOT).endsWith(".pdf");
    } catch (Exception e) {
      return false;
    }
  }
}
