// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
/** Palette metadata; ICC/color conversion is not silently substituted. */
public abstract class ColorModel {
    protected final int bits;
    protected ColorModel(int bits){this.bits=bits;}
    public int getPixelSize(){return bits;}
    public abstract int getRed(int pixel); public abstract int getGreen(int pixel); public abstract int getBlue(int pixel); public abstract int getAlpha(int pixel);
    public int getRGB(int pixel){return getAlpha(pixel)<<24|getRed(pixel)<<16|getGreen(pixel)<<8|getBlue(pixel);}
}
