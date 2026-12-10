package ro.detectorist.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Overlay;
import java.util.ArrayList;
import java.util.List;

/** One canvas overlay for efficient display. Even-odd fill supports polygon holes. */
public final class HeritageOverlay extends Overlay {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint myLocation = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Feature> features = new ArrayList<>();
    private Double userLat, userLon;

    public HeritageOverlay() {
        fill.setColor(Color.argb(66, 223, 49, 57)); fill.setStyle(Paint.Style.FILL);
        border.setColor(Color.rgb(189, 32, 47)); border.setStrokeWidth(3); border.setStyle(Paint.Style.STROKE);
        dots.setColor(Color.rgb(210, 42, 51)); dots.setStyle(Paint.Style.FILL);
        dotBorder.setColor(Color.WHITE); dotBorder.setStrokeWidth(2.5f); dotBorder.setStyle(Paint.Style.STROKE);
        myLocation.setColor(Color.rgb(30, 111, 213));
    }

    public void setFeatures(List<Feature> items) {
        features.clear(); features.addAll(items);
    }
    public void setPosition(double lat, double lon) { userLat = lat; userLon = lon; }

    @Override public void draw(Canvas canvas, MapView map, boolean shadow) {
        if (shadow) return;
        Point pt = new Point();
        for (Feature f: features) {
            if (f.isPolygon()) {
                Path path = new Path(); path.setFillType(Path.FillType.EVEN_ODD);
                for (List<double[]> ring: f.rings) {
                    boolean first=true;
                    for (double[] p:ring) {
                        map.getProjection().toPixels(new GeoPoint(p[0],p[1]),pt);
                        if (first) {path.moveTo(pt.x,pt.y);first=false;}
                        else path.lineTo(pt.x,pt.y);
                    }
                    path.close();
                }
                canvas.drawPath(path,fill);canvas.drawPath(path,border);
            } else {
                map.getProjection().toPixels(new GeoPoint(f.lat,f.lon),pt);
                canvas.drawCircle(pt.x,pt.y,7,dots);
                canvas.drawCircle(pt.x,pt.y,7,dotBorder);
            }
        }
        if (userLat!=null && userLon!=null) {
            map.getProjection().toPixels(new GeoPoint(userLat,userLon),pt);
            Paint accuracyRing = new Paint(Paint.ANTI_ALIAS_FLAG);
            accuracyRing.setColor(Color.argb(44,30,111,213));
            canvas.drawCircle(pt.x,pt.y,21,accuracyRing);
            canvas.drawCircle(pt.x,pt.y,10,myLocation);
            canvas.drawCircle(pt.x,pt.y,10,dotBorder);
        }
    }
}
