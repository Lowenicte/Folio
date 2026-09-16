// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.j2d.datatransfer;
/** Desktop drag metadata has no role in recognition. No clipboard implementation. */
public final class DataFlavor {
    public final Class<?> representation;
    public DataFlavor(Class<?> type,String description){representation=type;}
}
