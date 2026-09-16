// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d;
import org.folio.omr.j2d.image.ImageObserver;
public abstract class Image {
    public abstract int getWidth(ImageObserver observer);
    public abstract int getHeight(ImageObserver observer);
    public void flush() {}
}
