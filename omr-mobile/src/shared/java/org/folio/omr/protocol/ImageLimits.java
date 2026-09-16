// SPDX-License-Identifier: Apache-2.0
package org.folio.omr.protocol;

/** Shared file-protocol limits compiled into both the Android host and the recognition JVM. */
public final class ImageLimits {
  public static final int NORMAL_WIDTH = 1600;
  public static final int NORMAL_PIXELS = 3_600_000;
  public static final int HIGH_WIDTH = 2400;
  public static final int MAX_PIXELS = 10_000_000;

  private ImageLimits() {}
}
