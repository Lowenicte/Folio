// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.datatransfer;
public class UnsupportedFlavorException extends Exception {
    public UnsupportedFlavorException(DataFlavor flavor){super("Desktop transfer is unavailable");}
}
