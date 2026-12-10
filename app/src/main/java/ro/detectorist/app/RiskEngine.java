package ro.detectorist.app;

import java.util.List;
import java.util.Locale;

/** This is a proximity aid, NOT a legal permission engine. */
public final class RiskEngine {
    public enum Status { PROTECTED, CAUTION, UNKNOWN, NO_KNOWN_SITE }

    public static final class Verdict {
        public final Status status;
        public final String headline;
        public final String detail;
        public final Feature site;
        public final long distanceMeters;
        Verdict(Status status, String headline, String detail, Feature site, long distanceMeters) {
            this.status = status;
            this.headline = headline;
            this.detail = detail;
            this.site = site;
            this.distanceMeters = distanceMeters;
        }
    }

    private RiskEngine() {}

    public static Verdict evaluate(double lat, double lon, float accuracyMeters, int bufferMeters,
                                   boolean completeLiveData, List<Feature> features) {
        Feature closest = null;
        double closestMeters = Double.POSITIVE_INFINITY;
        Feature danger = null;
        double dangerMeters = Double.POSITIVE_INFINITY;
        Feature caution = null;
        double cautionMeters = Double.POSITIVE_INFINITY;

        for (Feature f : features) {
            double distance = distanceToFeature(lat, lon, f);
            if (!Double.isFinite(distance)) continue;
            if (distance < closestMeters) { closestMeters = distance; closest = f; }
            if (!f.approximate && distance <= bufferMeters && distance < dangerMeters) {
                danger = f;
                dangerMeters = distance;
            } else if (distance <= bufferMeters + 300 && distance < cautionMeters) {
                caution = f;
                cautionMeters = distance;
            }
        }

        // With an imprecise fix, display warning rather than claiming an exact boundary crossing.
        if (accuracyMeters > 100f || accuracyMeters < 0f || Float.isNaN(accuracyMeters)) {
            return new Verdict(Status.UNKNOWN, "GPS IMPRECIS", "Precizia GPS nu permite verificarea sigură a poziției.", closest,
                    Double.isFinite(closestMeters) ? Math.round(closestMeters) : -1);
        }
        if (danger != null) {
            return new Verdict(Status.PROTECTED, "STOP · ZONĂ ARHEOLOGICĂ",
                    "Zonă înregistrată sau în raza de avertizare stabilită de tine. Nu presupune că aceasta este limita legală.",
                    danger, Math.round(dangerMeters));
        }
        if (caution != null) {
            return new Verdict(Status.CAUTION, "ATENȚIE · SIT ÎN APROPIERE",
                    caution.approximate ? "Localizare aproximativă a sitului. Limitele reale pot diferi." :
                            "Te apropii de o zonă semnalată. Verifică regimul juridic al terenului.",
                    caution, Math.round(cautionMeters));
        }
        if (!completeLiveData) {
            return new Verdict(Status.UNKNOWN, "DATE NEVERIFICATE",
                    "Conexiune indisponibilă, acoperire incompletă sau doar date salvate. Nu se poate confirma zona.",
                    closest, Double.isFinite(closestMeters) ? Math.round(closestMeters) : -1);
        }
        return new Verdict(Status.NO_KNOWN_SITE, "FĂRĂ SIT CUNOSCUT ÎN APROPIERE",
                "Verificarea CIMEC nu acordă permisiune de detecție. Respectă autorizațiile și proprietatea terenului.",
                closest, Double.isFinite(closestMeters) ? Math.round(closestMeters) : -1);
    }

    static double distanceToFeature(double lat, double lon, Feature f) {
        if (!f.isPolygon()) return haversine(lat, lon, f.lat, f.lon);
        // Even-odd parity correctly excludes nested holes, unlike treating every ring as a filled area.
        boolean inside = false;
        double closest = Double.POSITIVE_INFINITY;
        for (List<double[]> ring : f.rings) {
            if (ring.size() < 3) continue;
            boolean ringInside = false;
            for (int i = 0; i < ring.size(); i++) {
                double[] a = ring.get(i);
                double[] b = ring.get((i + 1) % ring.size());
                double ax = eastMeters(lon, lat, a[1]);
                double ay = northMeters(lat, a[0]);
                double bx = eastMeters(lon, lat, b[1]);
                double by = northMeters(lat, b[0]);
                closest = Math.min(closest, segmentDistance(ax, ay, bx, by));
                if ((ay > 0) != (by > 0)) {
                    double crossX = ax + ((-ay) * (bx - ax)) / (by - ay);
                    if (crossX > 0) ringInside = !ringInside;
                }
            }
            if (ringInside) inside = !inside;
        }
        return inside ? 0 : closest;
    }

    private static double eastMeters(double originLon, double originLat, double lon) {
        return (lon - originLon) * 111320d * Math.cos(Math.toRadians(originLat));
    }
    private static double northMeters(double originLat, double lat) {
        return (lat - originLat) * 111320d;
    }
    private static double segmentDistance(double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double denom = dx * dx + dy * dy;
        if (denom < 0.0000001) return Math.hypot(ax, ay);
        double t = Math.max(0, Math.min(1, -(ax * dx + ay * dy) / denom));
        return Math.hypot(ax + t * dx, ay + t * dy);
    }
    public static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dLat = p2 - p1, dLon = Math.toRadians(lon2 - lon1);
        double h = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(p1) * Math.cos(p2) * Math.pow(Math.sin(dLon / 2), 2);
        return 6371000 * (2 * Math.atan2(Math.sqrt(h), Math.sqrt(Math.max(0, 1 - h))));
    }
}
