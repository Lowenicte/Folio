package org.folio.score.input;

/** Immutable, human-readable binding. channel -1 means any channel. */
public final class MidiBinding {
  public final boolean note;
  public final int key, channel;

  public MidiBinding(boolean note, int key, int channel) {
    this.note = note;
    this.key = Math.max(0, Math.min(127, key));
    this.channel = Math.max(-1, Math.min(15, channel));
  }

  public boolean matches(int status, int number) {
    int type = status & 0xF0;
    return key == number
        && (channel < 0 || channel == (status & 15))
        && (note ? type == 0x80 || type == 0x90 : type == 0xB0);
  }

  public String encode() {
    return (note ? "N" : "C") + ":" + key + ":" + channel;
  }

  public static MidiBinding decode(String value, int fallback) {
    try {
      String[] p = value.split(":");
      return new MidiBinding(p[0].equals("N"), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    } catch (RuntimeException e) {
      return new MidiBinding(false, fallback, -1);
    }
  }

  public String label() {
    return (note
            ? "琴键 "
                + new String[] {"C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B"}
                    [key % 12]
                + (key / 12 - 1)
                + " ("
                + key
                + ")"
            : "CC " + key)
        + (channel < 0 ? " · 全通道" : " · 通道 " + (channel + 1));
  }
}
