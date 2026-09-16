// SPDX-License-Identifier: AGPL-3.0-or-later
package org.audiveris.omr.log;
import org.audiveris.omr.sheet.Book;
import org.audiveris.omr.sheet.SheetStub;
/** Keep log context through SLF4J; desktop log windows/appenders are not part of Android. */
public final class LogUtil {
    public static final String BOOK="BOOK", SHEET="SHEET";
    public static void start(Book book){org.slf4j.MDC.put(BOOK,book.getRadix());}
    public static void start(SheetStub stub){start(stub.getBook());org.slf4j.MDC.put(SHEET,Integer.toString(stub.getNumber()));}
    public static void stopBook(){org.slf4j.MDC.remove(BOOK);org.slf4j.MDC.remove(SHEET);}
    public static void stopStub(){org.slf4j.MDC.remove(SHEET);}
}
