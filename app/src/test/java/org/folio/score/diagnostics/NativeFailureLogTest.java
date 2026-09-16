package org.folio.score.diagnostics;

import static org.junit.Assert.*;

import org.junit.Test;

public class NativeFailureLogTest {
  @Test
  public void preservesStructuredRejectionWithoutDocumentText() {
    String page = "FOLIO_PAGE page=2 stage=SCALE valid=false reason=LOW_RESOLUTION interline=10";
    assertEquals(page, NativeFailureLog.line(page));
    assertEquals("", NativeFailureLog.line(page + " PRIVATE_SCORE"));
    assertEquals(
        "FOLIO_INPUT page=2 width=1600 height=2260",
        NativeFailureLog.line("FOLIO_INPUT page=2 width=1600 height=2260"));
  }

  @Test
  public void retainsFatalSignalsAndLibraryFramesWithoutPaths() {
    assertTrue(NativeFailureLog.line("#  SIGABRT (0x6) at pc=0x123").contains("SIGABRT"));
    String frame =
        NativeFailureLog.line("#00 pc 0000123 /data/user/0/private/lib/libjvm.so (abort+12)");
    assertTrue(frame.contains("libjvm.so"));
    assertFalse(frame.contains("/data/user"));
    assertTrue(NativeFailureLog.line("F/libc ( 123): FORTIFY: invalid mutex").contains("FORTIFY"));
  }

  @Test
  public void excludesOcrEnvironmentHeapAndExceptionMessages() {
    for (String line :
        new String[] {
          "OCR text: PRIVATE_SCORE",
          "HOME=/private/data",
          "Command Line: PRIVATE_SCORE",
          "Environment Variables:",
          "0x1234: PRIVATE_SCORE",
          "Processing PRIVATE_SCORE.pdf"
        }) assertEquals("", NativeFailureLog.line(line));
    assertEquals(
        "java.lang.IllegalArgumentException",
        NativeFailureLog.line("Caused by: java.lang.IllegalArgumentException: PRIVATE_SCORE"));
  }

  @Test
  public void clipsLongNativeMessageAndPreservesBootStage() {
    assertEquals("FOLIO_BOOT stage=jvm_start", NativeFailureLog.line("FOLIO_BOOT stage=jvm_start"));
    assertEquals(1600, NativeFailureLog.line("Abort message: " + "x".repeat(9000)).length());
  }
}
