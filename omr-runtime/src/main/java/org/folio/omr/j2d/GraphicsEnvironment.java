// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d;
/** Recognition has no desktop display. Unsupported graphics must fail at the adapter boundary. */
public final class GraphicsEnvironment {
    private static final GraphicsEnvironment INSTANCE=new GraphicsEnvironment();
    public static boolean isHeadless(){return true;}
    public static GraphicsEnvironment getLocalGraphicsEnvironment(){return INSTANCE;}
    public String[] getAvailableFontFamilyNames(){return new String[0];}
    public boolean registerFont(Font font){throw new UnsupportedOperationException("Native font renderer not connected");}
}
