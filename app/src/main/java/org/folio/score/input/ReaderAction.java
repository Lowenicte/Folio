package org.folio.score.input;

/** Reader actions shared by controls; page rendering and audio keep their existing owners. */
public enum ReaderAction {
  NEXT("下一页"),
  PREVIOUS("上一页"),
  FIRST("第一页"),
  LAST("最后一页"),
  REWIND("回到开头并暂停"),
  AUDIO("伴奏播放 / 暂停"),
  METRONOME("节拍器开 / 关"),
  SEEK_BACK("伴奏后退 5 秒"),
  SEEK_FORWARD("伴奏前进 5 秒"),
  NEXT_CUE("下一伴奏定位点"),
  TEMPO_DOWN("速度 −5 BPM"),
  TEMPO_UP("速度 +5 BPM");
  public final String label;

  ReaderAction(String label) {
    this.label = label;
  }
}
