// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
/** Direct 8-bit palette lookup, with no color-space transform. */
public final class IndexColorModel extends ColorModel {
    private final byte[] red,green,blue; private final int transparent;
    public IndexColorModel(int bits,int size,byte[] r,byte[] g,byte[] b){this(bits,size,r,g,b,-1);}
    public IndexColorModel(int bits,int size,byte[] r,byte[] g,byte[] b,int transparent){super(bits);red=java.util.Arrays.copyOf(r,size);green=java.util.Arrays.copyOf(g,size);blue=java.util.Arrays.copyOf(b,size);this.transparent=transparent;}
    public int getMapSize(){return red.length;} public int getTransparentPixel(){return transparent;}
    @Override public int getRed(int p){return red[p]&255;} @Override public int getGreen(int p){return green[p]&255;}
    @Override public int getBlue(int p){return blue[p]&255;} @Override public int getAlpha(int p){return p==transparent?0:255;}
    public void getReds(byte[] out){System.arraycopy(red,0,out,0,red.length);} public void getGreens(byte[] out){System.arraycopy(green,0,out,0,green.length);} public void getBlues(byte[] out){System.arraycopy(blue,0,out,0,blue.length);}
    public void getRGBs(int[] out){for(int i=0;i<red.length;i++)out[i]=getRGB(i);}
}
