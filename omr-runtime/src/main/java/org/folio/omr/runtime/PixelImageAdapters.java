// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.runtime;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import org.audiveris.omr.run.RunTable;
/** Reuses Audiveris's own run-to-pixel conversion instead of desktop drawLine calls. */
public final class PixelImageAdapters {
    public static BufferedImage fromRuns(RunTable table) {
        byte[] pixels=(byte[])table.getBuffer().getPixels();
        BufferedImage image=new BufferedImage(table.getWidth(),table.getHeight(),BufferedImage.TYPE_BYTE_GRAY);
        byte[] output=((DataBufferByte)image.getRaster().getDataBuffer()).getData();
        System.arraycopy(pixels,0,output,0,pixels.length);
        return image;
    }
}
