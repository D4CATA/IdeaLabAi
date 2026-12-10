package ro.detectorist.app;

import java.util.ArrayList;
import java.util.List;

/** Pure-Java geometry model. A ring is a sequence of [latitude, longitude] pairs. */
public final class Feature {
    public String uid = "";
    public String layer = "";
    public String title = "";
    public String code = "";
    public boolean approximate;
    public double lat;
    public double lon;
    public final List<List<double[]>> rings = new ArrayList<>();

    public boolean isPolygon() { return !rings.isEmpty(); }
}
