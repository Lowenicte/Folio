// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
public final class WritableRaster extends Raster {
    public WritableRaster(int w,int h,byte[] pixels){super(w,h,pixels);}
    public void setSample(int x,int y,int band,int value){if(band!=0)throw new UnsupportedOperationException("Gray channel only");pixels[y*width+x]=(byte)value;}
    public void setPixel(int x,int y,int[] values){if(values.length!=1)throw new UnsupportedOperationException("Gray channel only");setSample(x,y,0,values[0]);}
}
