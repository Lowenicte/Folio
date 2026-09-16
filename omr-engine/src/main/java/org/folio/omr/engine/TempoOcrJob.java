// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;

import java.nio.file.*;
import org.bytedeco.tesseract.TessBaseAPI;
import static org.bytedeco.leptonica.global.leptonica.*;
import static org.bytedeco.tesseract.global.tesseract.*;

/** Bounded local OCR entry; does not initialize Audiveris or its classifier. */
public final class TempoOcrJob {
  public static void main(String[] args) throws Exception {
    if (args.length != 2) throw new IllegalArgumentException("input.png output.txt");
    var image = pixRead(args[0]);
    if (image == null || image.isNull()) throw new IllegalArgumentException("Invalid input");
    try (var api = new TessBaseAPI()) {
      if ((long) image.w() * image.h() > 10_000_000) throw new IllegalArgumentException("Header too large");
      if (api.Init(System.getenv("TESSDATA_PREFIX"), "eng", OEM_LSTM_ONLY) != 0)
        throw new IllegalStateException("Cannot initialize English OCR");
      try {
        api.SetPageSegMode(PSM_SPARSE_TEXT);
        api.SetImage(image);
        api.SetSourceResolution(300);
        try (var text = api.GetUTF8Text()) {
          if (text == null || text.isNull()) throw new IllegalStateException("No text");
          String result = text.getString();
          if (result.length() > 16000) throw new IllegalStateException("Text limit");
          Files.writeString(Path.of(args[1]), result);
        }
      } finally { api.End(); }
    } finally { pixDestroy(image); }
  }
}
