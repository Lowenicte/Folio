// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
import org.folio.omr.j2d.Image;
/** The byte-gray image surface used by the original run/grid pipeline.
 * Unsupported formats fail rather than converting with different pixel semantics. */
public class BufferedImage extends Image implements RenderedImage {
    public static final int TYPE_BYTE_GRAY=10,TYPE_INT_RGB=1,TYPE_INT_ARGB=2,TYPE_BYTE_BINARY=12;
    private final int width,height;private final WritableRaster raster;
    public BufferedImage(int w,int h,int type){
        if(type!=TYPE_BYTE_GRAY)throw new UnsupportedOperationException("Native OMR image format "+type);
        if(w<=0||h<=0)throw new IllegalArgumentException("Image dimensions");
        width=w;height=h;raster=new WritableRaster(w,h,new byte[Math.multiplyExact(w,h)]);
    }
    public int getWidth(){return width;} public int getHeight(){return height;}
    @Override public int getWidth(ImageObserver o){return width;} @Override public int getHeight(ImageObserver o){return height;}
    public int getType(){return TYPE_BYTE_GRAY;}
    public WritableRaster getRaster(){return raster;}
    public Raster getData(){return new WritableRaster(width,height,((DataBufferByte)raster.getDataBuffer()).getData().clone());}
}
