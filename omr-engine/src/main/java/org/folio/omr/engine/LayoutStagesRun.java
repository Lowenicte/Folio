// SPDX-License-Identifier: AGPL-3.0-or-later
package org.folio.omr.engine;
import java.nio.file.*;
import java.util.*;
import org.audiveris.omr.sheet.*;
import org.audiveris.omr.sheet.rhythm.MeasuresBuilder;
import org.audiveris.omr.step.*;
/** Tests which original stages affect reading geometry, without substituting a detector. */
public final class LayoutStagesRun extends RunClass {
    public LayoutStagesRun(Book book,SortedSet<Integer> ids){super(book,ids);}
    public void process(){
        try {
            Path trace=Path.of(System.getProperty("folio.omr.trace"));
            for(SheetStub stub:Book.getValidStubs(book.getStubs(sheetIds))) {
                stub.reachStep(OmrStep.GRID,false);
                if(!stub.isDone(OmrStep.GRID))throw new IllegalStateException("GRID failed");
                Sheet sheet=stub.getSheet();
                SnapshotWriter.write(sheet,OmrStep.GRID,trace,0);
                if(Boolean.getBoolean("folio.omr.layout.headers"))OmrStep.HEADERS.doit(sheet);
                for(SystemInfo system:sheet.getSystems())new MeasuresBuilder(system).buildMeasures();
                SnapshotWriter.write(sheet,OmrStep.MEASURES,trace,0);
                stub.swapSheet();
            }
            Files.writeString(trace.resolve("COMPLETE"),"layout-stage-ablation");
        }catch(Exception error){throw new IllegalStateException(error);}
    }
}
