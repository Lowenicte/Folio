// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d;
/** Font metadata used by ImageJ buffers. Rendering is intentionally not approximated. */
public class Font {
    public static final int PLAIN=0,BOLD=1,ITALIC=2,TRUETYPE_FONT=0,TYPE1_FONT=1;
    protected String name; protected int style,size; protected float pointSize;
    public Font(String name,int style,int size){this.name=name;this.style=style;this.size=size;pointSize=size;}
    protected Font(Font other){this(other.name,other.style,other.size);pointSize=other.pointSize;}
    public String getName(){return name;} public String getFamily(){return name;}
    public int getStyle(){return style;} public int getSize(){return size;}
    public float getSize2D(){return pointSize;}
    public Font deriveFont(int newStyle){Font value=new Font(this);value.style=newStyle;return value;}
    public Font deriveFont(float newSize){Font value=new Font(this);value.pointSize=newSize;value.size=(int)(newSize+.5f);return value;}
    public static Font createFont(int type,java.io.InputStream source){throw new UnsupportedOperationException("Original font rasterization is not connected yet");}
}
