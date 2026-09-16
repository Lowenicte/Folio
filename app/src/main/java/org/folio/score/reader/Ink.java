package org.folio.score.reader;

import android.graphics.*;
import java.util.*;
import org.json.*;

public final class Ink {
  public static final class Point {
    private final float x, y, pressure;

    public Point(float x, float y, float pressure) {
      this.x = x;
      this.y = y;
      this.pressure = pressure;
    }

    public float x() {
      return x;
    }

    public float y() {
      return y;
    }

    public float pressure() {
      return pressure;
    }
  }

  public static final class Stroke {
    public int color;
    public float width;
    public final List<Point> points = new ArrayList<>();

    public Stroke(int color, float width) {
      this.color = color;
      this.width = width;
    }
  }

  public static String encode(List<Stroke> strokes) {
    JSONArray out = new JSONArray();
    try {
      for (Stroke s : strokes) {
        JSONArray points = new JSONArray();
        for (Point p : s.points)
          points.put(new JSONArray().put(p.x()).put(p.y()).put(p.pressure()));
        out.put(new JSONObject().put("color", s.color).put("width", s.width).put("points", points));
      }
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    return out.toString();
  }

  public static List<Stroke> decode(String json) {
    List<Stroke> out = new ArrayList<>();
    try {
      JSONArray data = new JSONArray(json);
      for (int i = 0; i < data.length(); i++) {
        JSONObject j = data.getJSONObject(i);
        Stroke s = new Stroke(j.getInt("color"), (float) j.getDouble("width"));
        JSONArray points = j.getJSONArray("points");
        for (int n = 0; n < points.length(); n++) {
          JSONArray p = points.getJSONArray(n);
          s.points.add(
              new Point((float) p.getDouble(0), (float) p.getDouble(1), (float) p.optDouble(2, 1)));
        }
        out.add(s);
      }
    } catch (JSONException e) {
      throw new IllegalArgumentException("批注数据损坏", e);
    }
    return out;
  }

  public static void draw(Canvas canvas, List<Stroke> strokes, RectF rect) {
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    p.setStyle(Paint.Style.STROKE);
    for (Stroke s : strokes) {
      p.setColor(s.color);
      for (int i = 0; i < s.points.size(); i++) {
        Point b = s.points.get(i), a = s.points.get(Math.max(0, i - 1));
        p.setStrokeWidth(Math.max(.8f, s.width * rect.width() * (.55f + .45f * b.pressure())));
        canvas.drawLine(
            rect.left + a.x() * rect.width(),
            rect.top + a.y() * rect.height(),
            rect.left + b.x() * rect.width(),
            rect.top + b.y() * rect.height(),
            p);
      }
    }
  }
}
