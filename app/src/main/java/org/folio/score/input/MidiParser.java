package org.folio.score.input;

/** Stateful MIDI 1.0 framing. Android removes BLE timestamps before delivering these bytes. */
public final class MidiParser {
  public interface Listener {
    void message(int status, int key, int value);
  }

  private final Listener listener;
  private int status, count, first;

  public MidiParser(Listener listener) {
    this.listener = listener;
  }

  public void reset() {
    status = count = 0;
  }

  public void accept(byte[] data, int offset, int length) {
    for (int i = offset; i < offset + length; i++) {
      int b = data[i] & 255;
      if (b >= 0xF8) continue; // Real-time messages may occur inside any message.
      if (b >= 0x80) {
        status = b < 0xF0 ? b : 0;
        count = 0;
        continue;
      }
      if (status == 0) continue;
      int type = status & 0xF0;
      if (type == 0xC0 || type == 0xD0) {
        listener.message(status, b, 0);
        continue;
      }
      if (count++ == 0) first = b;
      else {
        listener.message(status, first, b);
        count = 0;
      }
    }
  }
}
