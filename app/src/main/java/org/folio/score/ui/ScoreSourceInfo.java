package org.folio.score.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import org.folio.score.data.Score;

public final class ScoreSourceInfo {
  private ScoreSourceInfo() {}

  public static void show(android.app.Activity activity, Score score) {
    if (score.onlineSource.isEmpty()) {
      Ui.toast(activity, "这份乐谱来自本地导入，未记录网站来源");
      return;
    }
    try {
      var j = new org.json.JSONObject(score.onlineSource);
      new AlertDialog.Builder(activity)
          .setTitle("乐谱来源")
          .setMessage(
              j.optString("credit") + "\n" + j.optString("license") + "\n" + j.optString("page"))
          .setPositiveButton("完成", null)
          .setNeutralButton(
              "原网页",
              (d, n) -> {
                try {
                  activity.startActivity(
                      new Intent(
                          Intent.ACTION_VIEW,
                          Uri.parse(
                              org.folio.score.online.RemoteHttp.uri(j.optString("page"))
                                  .toString())));
                } catch (Exception e) {
                  Ui.toast(activity, "无法打开浏览器");
                }
              })
          .show();
    } catch (Exception ignored) {
    }
  }
}
