package org.folio.score.reader;

import android.graphics.*;

/** Display-only paper tint. Original pixels and annotation exports remain unchanged. */
public enum PaperStyle {
  WHITE("清白", "明亮白纸", 0xFFFFFFFF, 0xFFE2E5DF),
  IVORY("象牙", "柔和暖白", 0xFFF7F3E8, 0xFFDDDED5),
  PARCHMENT("米黄", "书页暖色", 0xFFF0E3C5, 0xFFD8D2C2),
  SAGE("灰绿", "低饱和纸色", 0xFFE5EBE1, 0xFFCFD8CF),
  NIGHT("夜读", "深灰底浅色谱线", 0xFF252B29, 0xFF181D1B);
  public final String label, description;
  public final int paper, surround;

  PaperStyle(String label, String description, int paper, int surround) {
    this.label = label;
    this.description = description;
    this.paper = paper;
    this.surround = surround;
  }

  public ColorFilter filter() {
    if (this == NIGHT)
      return new ColorMatrixColorFilter(
          new float[] {
            -.80f, 0, 0, 0, 241, 0, -.78f, 0, 0, 242, 0, 0, -.79f, 0, 243, 0, 0, 0, 1, 0
          });
    return new ColorMatrixColorFilter(
        new float[] {
          Color.red(paper) / 255f,
          0,
          0,
          0,
          0,
          0,
          Color.green(paper) / 255f,
          0,
          0,
          0,
          0,
          0,
          Color.blue(paper) / 255f,
          0,
          0,
          0,
          0,
          0,
          1,
          0
        });
  }

  public static PaperStyle from(String value) {
    try {
      return valueOf(value);
    } catch (Exception ignored) {
      return IVORY;
    }
  }
}
