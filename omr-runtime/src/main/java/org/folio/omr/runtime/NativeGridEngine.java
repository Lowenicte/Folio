// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.runtime;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import org.audiveris.omr.sheet.*;
import org.audiveris.omr.sheet.grid.GridBuilder;
import org.audiveris.omr.step.*;
import org.folio.omr.engine.SnapshotWriter;

/** Platform-independent raster entry. The bytecode adapter relocates Java2D types.
 * This prototype calls the original stages, never Folio's LayoutDetector/LayoutProbe. */
public final class NativeGridEngine {
    public static synchronized void analyze(byte[] grayscale, int width, int height, Path work, Path trace) throws Exception {
        if (grayscale.length != Math.multiplyExact(width, height)) throw new IllegalArgumentException("Raster size");
        System.setProperty("folio.omr.platform.root", work.toAbsolutePath().toString());
        java.nio.file.Files.createDirectories(work.resolve("res"));
        for(String name:new String[]{"ISO639-3.xml","alias-patterns.xml"}) {
            try(var source=NativeGridEngine.class.getResourceAsStream("/res/"+name)) {
                if(source==null)throw new java.io.IOException("Missing original resource "+name);
                java.nio.file.Files.copy(source,work.resolve("res").resolve(name),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        var cli=new org.audiveris.omr.CLI("Audiveris");
        cli.parseParameters(new String[]{"-batch","-output",work.toAbsolutePath().toString()});
        var cliField=org.audiveris.omr.Main.class.getDeclaredField("cli");cliField.setAccessible(true);cliField.set(null,cli);
        var book = new Book(work.resolve("memory.png"));
        var stub = new MemoryStub(book);
        book.addStub(stub);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        byte[] destination = ((java.awt.image.DataBufferByte)image.getRaster().getDataBuffer()).getData();
        System.arraycopy(grayscale, 0, destination, 0, destination.length);
        Sheet sheet = new Sheet(stub, image, false);
        stub.current = sheet;
        SnapshotWriter.write(sheet, OmrStep.LOAD, trace, 0);
        OmrStep.BINARY.doit(sheet);
        SnapshotWriter.write(sheet, OmrStep.BINARY, trace, 0);
        OmrStep.SCALE.doit(sheet);
        SnapshotWriter.write(sheet, OmrStep.SCALE, trace, 0);
        OmrStep.GRID.doit(sheet);
        if (sheet.getSystems().isEmpty()) throw new IllegalStateException("Original GRID returned no systems; inspect diagnostics");
        SnapshotWriter.write(sheet, OmrStep.GRID, trace, 0);
    }

    private static final class MemoryStub extends SheetStub {
        Sheet current;
        MemoryStub(Book book) { super(book, 1); }
        @Override public Sheet getSheet() { return current; }
    }

    public static void main(String[] args) throws Exception {
        try {
            byte[] pixels = java.nio.file.Files.readAllBytes(Path.of(args[0]));
            analyze(pixels, Integer.parseInt(args[1]), Integer.parseInt(args[2]), Path.of(args[3]), Path.of(args[4]));
            java.nio.file.Files.writeString(Path.of(args[4]).resolve("COMPLETE"), "GRID\n");
            System.out.println("Native GRID complete");
        } catch (Throwable failure) {
            failure.printStackTrace(System.err);
            throw failure;
        } finally {
            org.audiveris.omr.util.OmrExecutors.shutdown();
        }
    }
}
