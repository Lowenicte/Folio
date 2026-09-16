// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
/** Raw gray samples, without implicit sRGB conversion or resampling. */
public class Raster {
    protected final int width,height; protected final byte[] pixels;
    protected Raster(int w,int h,byte[] pixels){width=w;height=h;this.pixels=pixels;}
    public int getWidth(){return width;} public int getHeight(){return height;}
    public int getNumBands(){return 1;}
    public DataBuffer getDataBuffer(){return new DataBufferByte(pixels,pixels.length);}
    public int getSample(int x,int y,int band){if(band!=0)throw new UnsupportedOperationException("Gray channel only");return pixels[y*width+x]&255;}
}
