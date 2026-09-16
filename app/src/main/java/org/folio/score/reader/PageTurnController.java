package org.folio.score.reader;

/**
 * Shared input port for touch, keyboard and future gesture / Bluetooth adapters. Positions use
 * half-turn units: even = a complete page; odd = next page above, current page below.
 */
public final class PageTurnController {
  public enum Command {
    NEXT,
    PREVIOUS,
    FIRST,
    LAST
  }

  public interface Input {
    void dispatch(Command command);

    default void dispatch(Command command, String source) {
      dispatch(command);
    }
  }

  private final int pages;
  private int position;
  private boolean half;
  private boolean spread, slide;

  public boolean spread() {
    return spread;
  }

  public boolean slide() {
    return slide;
  }

  public void spread(boolean enabled, boolean slideOne) {
    spread = enabled;
    slide = slideOne;
    jump(position);
  }

  public PageTurnController(int pages, int position, boolean half) {
    this.pages = Math.max(1, pages);
    this.half = half;
    jump(position);
  }

  public int position() {
    return position;
  }

  public int page() {
    return position / 2;
  }

  public boolean lower() {
    return mixed();
  }

  public boolean mixed() {
    return !spread && half && position % 2 == 1;
  }

  public int upperPage() {
    return Math.min(pages - 1, page() + (spread || mixed() ? 1 : 0));
  }

  public int lowerPage() {
    return page();
  }

  public boolean half() {
    return half;
  }

  public int last() {
    if (spread) return slide ? Math.max(0, pages - 2) * 2 : ((pages - 1) / 2) * 4;
    return (pages - 1) * 2;
  }

  public void half(boolean enabled) {
    half = enabled;
    jump(position);
  }

  public void jump(int p) {
    position = Math.max(0, Math.min(last(), p));
    if (spread) position -= position % (slide ? 2 : 4);
    else if (!half) position -= position % 2;
  }

  public boolean turn(Command command) {
    int old = position;
    switch (command) {
      case NEXT -> jump(position + (spread ? (slide ? 2 : 4) : (half ? 1 : 2)));
      case PREVIOUS -> jump(position - (spread ? (slide ? 2 : 4) : (half ? 1 : 2)));
      case FIRST -> jump(0);
      case LAST -> jump(last());
    }
    return position != old;
  }
}
