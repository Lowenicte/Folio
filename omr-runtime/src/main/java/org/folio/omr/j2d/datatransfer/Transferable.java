// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.datatransfer;
public interface Transferable {
    Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException,java.io.IOException;
    DataFlavor[] getTransferDataFlavors();
    boolean isDataFlavorSupported(DataFlavor flavor);
}
