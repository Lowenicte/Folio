// SPDX-License-Identifier: AGPL-3.0-or-later
package org.audiveris.omr;

import java.net.URI;
import java.nio.file.*;

/** Android app-owned filesystem/resource boundary; no desktop OS, GTK or toolkit startup. */
public abstract class WellKnowns {
    public static final String COMPANY_NAME=ProgramId.COMPANY_NAME, COMPANY_ID=ProgramId.COMPANY_ID;
    public static final String TOOL_NAME=ProgramId.PROGRAM_NAME, TOOL_ID=ProgramId.PROGRAM_ID;
    public static final String TOOL_REF=ProgramId.PROGRAM_VERSION, TOOL_BUILD=ProgramId.PROGRAM_BUILD;
    public static final String FLATPAK_ID=null, OS_ARCH=System.getProperty("os.arch");
    public static final boolean LINUX=true, FLATPAK=false, MAC_OS_X=false, WINDOWS=false, WINDOWS_64=false;
    public static final String FILE_ENCODING="UTF-8", FILE_SEPARATOR=java.io.File.separator;
    public static final String LINE_SEPARATOR=System.lineSeparator(), STD_OUT_ERR=null;
    private static final Path ROOT=Path.of(java.util.Objects.requireNonNull(System.getProperty("folio.omr.platform.root"),"Configure native OMR root first"));
    public static final Path CONFIG_FOLDER=ROOT.resolve("config"), DATA_FOLDER=ROOT.resolve("data");
    public static final Path DOC_FOLDER=DATA_FOLDER.resolve("www"), EXAMPLES_FOLDER=DATA_FOLDER.resolve("examples");
    public static final Path TRAIN_FOLDER=CONFIG_FOLDER.resolve("train"), DEFAULT_BASE_FOLDER=DATA_FOLDER;
    public static final Path LOG_FOLDER=ROOT.resolve("logs"), TEMP_FOLDER=ROOT.resolve("temp");
    public static final URI CLASS_CONTAINER=ROOT.toUri(), RES_URI=ROOT.resolve("res").toUri();
    public static final boolean RUNNING_FROM_JAR=true;
    static {
        try { for(Path p:new Path[]{CONFIG_FOLDER,DATA_FOLDER,LOG_FOLDER,TEMP_FOLDER}) Files.createDirectories(p); }
        catch(java.io.IOException error){throw new java.io.UncheckedIOException(error);}
    }
    public static void ensureLoaded() {}
}
