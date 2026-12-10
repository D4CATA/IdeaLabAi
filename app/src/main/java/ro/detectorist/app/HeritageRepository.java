package ro.detectorist.app;

import android.content.Context;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Read-only, fail-closed CIMEC ArcGIS REST client. No credentials or central server. */
public final class HeritageRepository {
    private static final String BASE = "https://eism.geo-spatial.ro/eismgeo/rest/services/Patrimoniu/PatrimoniuWM/MapServer";
    private static final int[] LAYERS = {6, 0, 5, 3};
    private static final long RECHECK_MS = 90_000L;
    private static final double RECHECK_METERS = 650;
    private static final double HALF_BOX_METERS = 4_000;
    private final AtomicFile disk;
    private Result memory;

    public static final class Result {
        public final List<Feature> features;
        public final boolean verifiedLive;
        public final String note;
        public final double centerLat, centerLon;
        public final long timeMillis;
        Result(List<Feature> features, boolean verifiedLive, String note, double centerLat,
               double centerLon, long timeMillis) {
            this.features = features; this.verifiedLive = verifiedLive; this.note = note;
            this.centerLat = centerLat; this.centerLon = centerLon; this.timeMillis = timeMillis;
        }
    }

    public HeritageRepository(Context context) {
        disk = new AtomicFile(new File(context.getFilesDir(), "cimec-nearby-cache.json"));
    }

    public synchronized Result query(double lat, double lon) {
        long now = System.currentTimeMillis();
        if (memory != null && memory.verifiedLive && now - memory.timeMillis < RECHECK_MS &&
                RiskEngine.haversine(lat, lon, memory.centerLat, memory.centerLon) < RECHECK_METERS) {
            return memory;
        }
        List<Feature> collected = new ArrayList<>();
        int succeeded = 0;
        try {
            for (int layer : LAYERS) {
                collected.addAll(loadLayer(layer, lat, lon));
                succeeded++;
            }
        } catch (Exception e) {
            Result cached = loadCacheAround(lat, lon);
            List<Feature> fallback = new ArrayList<>();
            if (cached != null) fallback.addAll(cached.features);
            // Any partial live results can still contribute known warning areas.
            fallback.addAll(collected);
            return new Result(fallback, false, "CIMEC inaccesibil / date incomplete (" + succeeded + "/4 straturi).", lat, lon, now);
        }
        Result live = new Result(collected, true, "CIMEC verificat acum · " + collected.size() + " obiective", lat, lon, now);
        memory = live;
        save(live);
        return live;
    }

    public synchronized Result loadCacheAround(double lat, double lon) {
        try {
            InputStream in = disk.openRead();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] bytes = new byte[8192]; int read;
            while ((read = in.read(bytes)) != -1) out.write(bytes, 0, read);
            in.close();
            JSONObject root = new JSONObject(out.toString("UTF-8"));
            double clat = root.getDouble("lat"), clon = root.getDouble("lon");
            // The cached 4km query box must still cover the user's position and warning radius.
            if (RiskEngine.haversine(lat, lon, clat, clon) > 1200) return null;
            List<Feature> items = new ArrayList<>();
            JSONArray records = root.getJSONArray("features");
            for (int i=0;i<records.length();i++) items.add(parseSaved(records.getJSONObject(i)));
            long time = root.optLong("time", 0);
            return new Result(items, false, "Date salvate · " + Math.round((System.currentTimeMillis()-time)/60000d) + " minute vechime", clat, clon, time);
        } catch (Exception ignored) { return null; }
    }

    private void save(Result result) {
        FileOutputStream out = null;
        try {
            JSONObject root = new JSONObject();
            root.put("lat", result.centerLat); root.put("lon", result.centerLon);
            root.put("time", result.timeMillis);
            JSONArray features = new JSONArray();
            for (Feature f : result.features) {
                JSONObject o = new JSONObject();
                o.put("uid", f.uid); o.put("layer", f.layer); o.put("title", f.title);
                o.put("code", f.code); o.put("approximate", f.approximate);
                o.put("lat", f.lat); o.put("lon", f.lon);
                JSONArray rings = new JSONArray();
                for (List<double[]> ring : f.rings) {
                    JSONArray points = new JSONArray();
                    for (double[] p : ring) {
                        JSONArray coords = new JSONArray(); coords.put(p[0]); coords.put(p[1]); points.put(coords);
                    }
                    rings.put(points);
                }
                o.put("rings", rings); features.put(o);
            }
            root.put("features", features);
            out = disk.startWrite();
            out.write(root.toString().getBytes(StandardCharsets.UTF_8));
            disk.finishWrite(out);
        } catch (Exception error) {
            if (out != null) disk.failWrite(out);
        }
    }

    private Feature parseSaved(JSONObject o) throws Exception {
        Feature f = new Feature();
        f.uid = o.optString("uid"); f.layer = o.optString("layer");
        f.title = o.optString("title"); f.code = o.optString("code");
        f.approximate = o.optBoolean("approximate");
        f.lat = o.optDouble("lat"); f.lon = o.optDouble("lon");
        JSONArray rings = o.optJSONArray("rings");
        if (rings != null) for (int i=0;i<rings.length();i++) {
            JSONArray points = rings.getJSONArray(i);
            List<double[]> ring = new ArrayList<>();
            for (int j=0;j<points.length();j++) {
                JSONArray pt = points.getJSONArray(j);
                ring.add(new double[]{pt.getDouble(0),pt.getDouble(1)});
            }
            if (ring.size() >= 3) f.rings.add(ring);
        }
        return f;
    }

    private List<Feature> loadLayer(int layer, double lat, double lon) throws Exception {
        List<Feature> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        double dLat = HALF_BOX_METERS / 111320d;
        double dLon = HALF_BOX_METERS / (111320d * Math.max(0.2, Math.cos(Math.toRadians(lat))));
        String envelope = (lon-dLon) + "," + (lat-dLat) + "," + (lon+dLon) + "," + (lat+dLat);
        for (int page=0;page<30;page++) {
            String request = BASE + "/" + layer + "/query?geometry=" + URLEncoder.encode(envelope, "UTF-8")
                    + "&geometryType=esriGeometryEnvelope&inSR=4326&outSR=4326"
                    + "&spatialRel=esriSpatialRelIntersects&outFields=*"
                    + "&returnGeometry=true&f=json&resultOffset=" + (page*200)
                    + "&resultRecordCount=200&orderByFields=OBJECTID%20ASC";
            HttpURLConnection c = (HttpURLConnection) new URL(request).openConnection();
            c.setConnectTimeout(9000); c.setReadTimeout(14000);
            c.setRequestProperty("User-Agent", "DetectoristRO/1.0 (personal Android archaeological map viewer)");
            JSONObject root;
            try {
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                InputStream in = c.getInputStream();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] bytes = new byte[8192]; int n;
                while ((n=in.read(bytes))!=-1) {
                    b.write(bytes,0,n);
                    if (b.size() > 18_000_000) throw new Exception("Răspuns prea mare");
                }
                in.close(); root = new JSONObject(b.toString("UTF-8"));
            } finally { c.disconnect(); }
            if (root.has("error")) throw new Exception(root.optJSONObject("error").optString("message", "API error"));
            JSONArray array = root.optJSONArray("features");
            if (array == null) throw new Exception("Strat indisponibil: " + layer);
            for (int i=0;i<array.length();i++) {
                Feature f = parseArcgis(layer, array.getJSONObject(i));
                if (f != null && seen.add(f.uid)) results.add(f);
            }
            if (array.length() < 200 && !root.optBoolean("exceededTransferLimit", false)) return results;
            if (array.length() == 0) throw new Exception("Paginare incompletă");
        }
        throw new Exception("Limita paginării depășită");
    }

    private Feature parseArcgis(int layer, JSONObject raw) throws Exception {
        JSONObject a = raw.optJSONObject("attributes"), g = raw.optJSONObject("geometry");
        if (a == null || g == null) throw new Exception("Înregistrare CIMEC fără geometrie/atribute");
        Feature f = new Feature();
        String objectId = str(a,"OBJECTID","ObjectID","objectid");
        f.uid = layer + "_" + (objectId.isEmpty()?Integer.toHexString(raw.toString().hashCode()):objectId);
        f.layer = layer==6?"ran_polygon":layer==5?"tumuli":layer==3?"cronica":"ran_point";
        f.title = str(a,"Nume","NUMESIT","Eticheta","PUNCT","Toponim","DENUMIRE");
        if (f.title.isEmpty()) f.title = layer==6?"Perimetru RAN":"Sit arheologic";
        f.code = str(a,"CodRAN","CODSIT","CODRAN");
        f.approximate = layer==0 && !"DA".equalsIgnoreCase(str(a,"COORD"));
        JSONArray rings = g.optJSONArray("rings");
        if (rings != null) {
            for (int i=0;i<rings.length();i++) {
                JSONArray one = rings.getJSONArray(i);
                List<double[]> ring = new ArrayList<>();
                for (int j=0;j<one.length();j++) {
                    JSONArray pt = one.getJSONArray(j);
                    ring.add(new double[]{pt.getDouble(1),pt.getDouble(0)});
                }
                if (ring.size()>=3) f.rings.add(ring);
            }
            if (f.rings.isEmpty()) throw new Exception("Poligon CIMEC invalid");
            double sumLat=0, sumLon=0; int n=0;
            for (double[] p:f.rings.get(0)) {sumLat+=p[0];sumLon+=p[1];n++;}
            f.lat=sumLat/n;f.lon=sumLon/n;
        } else if (g.has("x") && g.has("y")) {
            f.lat=g.getDouble("y");f.lon=g.getDouble("x");
        } else throw new Exception("Tip geometrie CIMEC necunoscut");
        if (!Double.isFinite(f.lat) || !Double.isFinite(f.lon) || Math.abs(f.lat)>90 || Math.abs(f.lon)>180)
            throw new Exception("Coordonate CIMEC invalide");
        return f;
    }

    private String str(JSONObject json, String... keys) {
        for (String k:keys) {
            String s = json.optString(k, "").trim();
            if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) return s;
        }
        return "";
    }
}
