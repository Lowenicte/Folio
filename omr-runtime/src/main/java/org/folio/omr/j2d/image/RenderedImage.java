// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
/** The raw image methods used by the native engine's in-memory input path. */
public interface RenderedImage {
    int getWidth(); int getHeight(); Raster getData();
}
