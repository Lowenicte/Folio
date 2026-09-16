// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.image;
public final class DataBufferByte extends DataBuffer {
    private final byte[] data;
    public DataBufferByte(byte[] data,int size){this.data=data;if(size!=data.length)throw new UnsupportedOperationException("Raster sub-buffers");}
    public byte[] getData(){return data;}
}
