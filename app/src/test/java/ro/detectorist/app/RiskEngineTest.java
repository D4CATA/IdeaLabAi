package ro.detectorist.app;

import org.junit.Test;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class RiskEngineTest {
    private Feature point(double lat, double lon, boolean approximate) {
        Feature f = new Feature(); f.title = "Test"; f.lat = lat; f.lon = lon; f.approximate = approximate;
        return f;
    }

    @Test public void emptyLiveResultNeverClaimsLegalPermission() {
        RiskEngine.Verdict v = RiskEngine.evaluate(45, 25, 5, 500, true, new ArrayList<>());
        assertEquals(RiskEngine.Status.NO_KNOWN_SITE, v.status);
        assertTrue(v.detail.contains("nu acordă permisiune"));
    }
    @Test public void outageIsUnknown() {
        assertEquals(RiskEngine.Status.UNKNOWN,
                RiskEngine.evaluate(45, 25, 5, 500, false, new ArrayList<>()).status);
    }
    @Test public void precisePointInsideRadiusIsProtected() {
        assertEquals(RiskEngine.Status.PROTECTED,
                RiskEngine.evaluate(45, 25, 5, 500, true, Arrays.asList(point(45.001,25,false))).status);
    }
    @Test public void approximatePointNeverClaimsPreciseLegalLimit() {
        assertEquals(RiskEngine.Status.CAUTION,
                RiskEngine.evaluate(45, 25, 5, 500, true, Arrays.asList(point(45.001,25,true))).status);
    }
    @Test public void poorGpsFixIsUnknown() {
        assertEquals(RiskEngine.Status.UNKNOWN,
                RiskEngine.evaluate(45, 25, 140, 500, true, Arrays.asList(point(45,25,false))).status);
    }
    @Test public void polygonWithHoleDoesNotContainUser() {
        Feature f = new Feature();
        f.rings.add(Arrays.asList(new double[]{-0.01,-0.01},new double[]{-0.01,0.01},new double[]{0.01,0.01},new double[]{0.01,-0.01}));
        f.rings.add(Arrays.asList(new double[]{-0.005,-0.005},new double[]{-0.005,0.005},new double[]{0.005,0.005},new double[]{0.005,-0.005}));
        assertTrue(RiskEngine.distanceToFeature(0, 0, f) > 400);
        assertEquals(0, RiskEngine.distanceToFeature(0.007, 0, f), 0.1);
    }
    @Test public void nearPolygonEdgeDistanceIsNotCenterDistance() {
        Feature f = new Feature();
        f.rings.add(Arrays.asList(new double[]{0,0},new double[]{0,0.01},new double[]{0.01,0.01},new double[]{0.01,0}));
        assertTrue(RiskEngine.distanceToFeature(0.01, 0.0101, f) < 20);
    }
    @Test public void cautionZoneTriggersBeyondBuffer() {
        assertEquals(RiskEngine.Status.CAUTION,
                RiskEngine.evaluate(45,25,5,500,true,Arrays.asList(point(45.006,25,false))).status);
    }
}
