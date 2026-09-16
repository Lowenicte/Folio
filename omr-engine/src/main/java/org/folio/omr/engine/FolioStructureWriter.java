// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

/** Java equivalent of tools/audiveris/export_structure.py. Uses saved OMR geometry, never Slots. */
public final class FolioStructureWriter {
  public static final class NoMeasuresException extends IOException {
    public NoMeasuresException() { super("No usable measure candidates"); }
  }
  public static Map<String, Object> convert(Path omr) throws Exception {
    List<Object> measures = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    try (ZipFile archive = new ZipFile(omr.toFile())) {
      Element book = xml(archive, "book.xml");
      List<Element> sheets = children(book, "sheet");
      if (sheets.isEmpty() || sheets.size() > 1000) throw new IOException("Invalid OMR page count");
      for (int page = 1; page <= sheets.size(); page++) {
        if (integer(sheets.get(page - 1), "number") != page)
          throw new IOException("Incomplete OMR book");
        if (Boolean.parseBoolean(sheets.get(page - 1).getAttribute("invalid"))) {
          warnings.add(
              "Page "
                  + page
                  + ": original engine found no usable music; inspect this page manually");
          continue;
        }
        Element sheet = xml(archive, "sheet#" + page + "/sheet#" + page + ".xml");
        Element picture = child(sheet, "picture");
        double width = number(picture, "width"), height = number(picture, "height");
        if (!(width > 0 && height > 0)) throw new IOException("Invalid raster size");
        int count = 0;
        for (Element pg : children(sheet, "page"))
          for (Element system : children(pg, "system")) {
            double top = Double.POSITIVE_INFINITY, bottom = Double.NEGATIVE_INFINITY;
            for (Element part : children(system, "part"))
              for (Element staff : children(part, "staff"))
                for (Element lines : children(staff, "lines"))
                  for (Element line : children(lines, "line"))
                    for (Element point : children(line, "point")) {
                      double y = number(point, "y") / height;
                      top = Math.min(top, y);
                      bottom = Math.max(bottom, y);
                    }
            if (!Double.isFinite(top)) continue;
            for (Element stack : children(system, "stack")) {
              if (stack.getAttribute("special").equals("CAUTIONARY")) continue;
              double left = number(stack, "left") / width, right = number(stack, "right") / width;
              if (!(0 <= left
                  && left < right
                  && right <= 1
                  && 0 <= top
                  && top < bottom
                  && bottom <= 1))
                throw new IOException("Invalid measure geometry on page " + page);
              double quarters = -1;
              if (stack.hasAttribute("expected")) {
                String[] rational = stack.getAttribute("expected").split("/", -1);
                if (rational.length > 2) throw new IOException("Invalid meter");
                quarters =
                    Double.parseDouble(rational[0])
                        * 4
                        / (rational.length == 1 ? 1 : Double.parseDouble(rational[1]));
                if (!Double.isFinite(quarters) || quarters < .125 || quarters > 128) quarters = -1;
              }
              measures.add(
                  List.of(
                      page - 1,
                      integer(system, "id"),
                      left,
                      top,
                      right,
                      bottom,
                      quarters,
                      0,
                      List.of()));
              count++;
            }
          }
        if (count == 0)
          warnings.add(
              "Page "
                  + page
                  + ": no measure candidates; check title/blank pages or failed recognition");
      }
      if (measures.isEmpty()) throw new NoMeasuresException();
      if (measures.size() > 10000) throw new IOException("Too many measure candidates");
      Map<String, Object> data = new LinkedHashMap<>();
      data.put("schema", 2);
      data.put("method", "audiveris-" + book.getAttribute("software-version"));
      data.put("coordinateSpace", "original-normalized");
      data.put("pageCount", sheets.size());
      data.put("numerator", 4);
      data.put("denominator", 4);
      data.put("tempoUnit", 1);
      data.put("turnLeadBeats", 1);
      data.put("reviewed", false);
      data.put("enabled", false);
      data.put("autoTurn", true);
      data.put("path", "");
      data.put("measures", measures);
      data.put("warnings", warnings);
      outer:
      for (Element sheet : sheets)
        for (Element page : children(sheet, "page"))
          for (Element meter : children(page, "last-time-rational")) {
            int n = integer(meter, "num"), d = integer(meter, "den");
            if (n >= 1 && n <= 32 && Set.of(1, 2, 4, 8, 16).contains(d)) {
              data.put("numerator", n);
              data.put("denominator", d);
            }
            break outer;
          }
      return data;
    }
  }

  public static void write(Path omr, Path destination) throws Exception {
    byte[] json = new ObjectMapper().writeValueAsBytes(convert(omr));
    if (json.length > 2 * 1024 * 1024) throw new IOException("Structure exceeds 2 MiB");
    Path temp = destination.resolveSibling(destination.getFileName() + ".tmp");
    Files.write(temp, json);
    Files.move(
        temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
  }

  private static Element xml(ZipFile zip, String name) throws Exception {
    var entry = zip.getEntry(name);
    if (entry == null || entry.getSize() < 0 || entry.getSize() > 32 * 1024 * 1024)
      throw new IOException("Invalid OMR XML");
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    try (InputStream in = zip.getInputStream(entry)) {
      return factory.newDocumentBuilder().parse(in).getDocumentElement();
    }
  }

  private static List<Element> children(Element parent, String tag) {
    List<Element> result = new ArrayList<>();
    for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling())
      if (node instanceof Element element && element.getTagName().equals(tag)) result.add(element);
    return result;
  }

  private static Element child(Element parent, String tag) throws IOException {
    var elements = children(parent, tag);
    if (elements.isEmpty()) throw new IOException("Missing " + tag);
    return elements.get(0);
  }

  private static int integer(Element element, String name) {
    return Integer.parseInt(element.getAttribute(name));
  }

  private static double number(Element element, String name) throws IOException {
    double value = Double.parseDouble(element.getAttribute(name));
    if (!Double.isFinite(value)) throw new IOException("Non-finite geometry");
    return value;
  }

  public static void main(String[] args) throws Exception {
    write(Path.of(args[0]), Path.of(args[1]));
  }
}
