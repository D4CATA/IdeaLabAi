package ro.detectorist.app;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.osmdroid.config.Configuration;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;

/** Standalone phone UI: no account, key, billing, or central backend. */
public final class MainActivity extends Activity {
    private static final int GREEN=Color.rgb(24,117,82);
    private static final int ORANGE=Color.rgb(190,113,21);
    private static final int RED=Color.rgb(186,43,51);
    private static final int SLATE=Color.rgb(23,49,43);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private MapView map;
    private HeritageOverlay heritageOverlay;
    private HeritageRepository repository;
    private TextView status,detail,secondary,source,coordinates,trackingLabel;
    private Button liveButton;
    private Spinner bufferSpinner;
    private boolean live;
    private boolean registered;
    private double currentLat=45.94,currentLon=24.96;
    private float currentAccuracy=5;

    private final BroadcastReceiver gpsReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            double lat=intent.getDoubleExtra("lat",0),lon=intent.getDoubleExtra("lon",0);
            float accuracy=intent.getFloatExtra("accuracy",9999);
            String headline=intent.getStringExtra("headline");
            String note=intent.getStringExtra("note");
            String site=intent.getStringExtra("site");
            String state=intent.getStringExtra("status");
            if (lat!=0 || lon!=0) {
                currentLat=lat;currentLon=lon;currentAccuracy=accuracy;
                map.getController().setCenter(new GeoPoint(lat,lon));
                heritageOverlay.setPosition(lat,lon);
                coordinates.setText(String.format(java.util.Locale.US,"%.5f, %.5f · GPS ±%.0f m",lat,lon,accuracy));
                worker.execute(() -> {
                    HeritageRepository.Result cached=repository.loadCacheAround(lat,lon);
                    if (cached!=null) runOnUiThread(() -> {
                        heritageOverlay.setFeatures(cached.features); map.invalidate();
                    });
                });
            }
            present(state,headline,site,note);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Configuration.getInstance().setUserAgentValue(getPackageName()+"/1.0 (OSM personal map viewer)");
        java.io.File osmDir = new java.io.File(getCacheDir(), "osmdroid");
        java.io.File tilesDir = new java.io.File(osmDir, "tiles");
        tilesDir.mkdirs();
        Configuration.getInstance().setOsmdroidBasePath(osmDir);
        Configuration.getInstance().setOsmdroidTileCache(tilesDir);
        repository=new HeritageRepository(this);
        createUi();
        // Load only cached nearby map features on startup. Never label cache legally safe.
        checkAt(currentLat,currentLon);
        if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},14);
    }

    private void createUi() {
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(236,243,239));
        map=new MapView(this);
        map.setMultiTouchControls(true);
        map.setTilesScaledToDpi(true);
        map.getController().setZoom(7.0);
        map.getController().setCenter(new GeoPoint(currentLat,currentLon));
        root.addView(map,new FrameLayout.LayoutParams(-1,-1));
        heritageOverlay=new HeritageOverlay();
        map.getOverlays().add(heritageOverlay);
        map.getOverlays().add(0,new MapEventsOverlay(new MapEventsReceiver() {
            @Override public boolean singleTapConfirmedHelper(GeoPoint point) {
                currentLat=point.getLatitude();currentLon=point.getLongitude();
                currentAccuracy=5; // Map tap is an exact selected coordinate, not a GPS claim.
                heritageOverlay.setPosition(currentLat,currentLon);
                checkAt(currentLat,currentLon);
                return true;
            }
            @Override public boolean longPressHelper(GeoPoint point) {return false;}
        }));

        LinearLayout top=new LinearLayout(this);top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(16),dp(14),dp(16),dp(14));
        top.setBackground(round(SLATE,18));top.setElevation(dp(8));
        TextView branding=label("◉  DETECTORIST RO",19,Color.WHITE,true);
        top.addView(branding);
        TextView subtitle=label("PATRIMONIU ARHEOLOGIC · ROMÂNIA",10,Color.rgb(180,223,202),true);
        subtitle.setPadding(0,dp(2),0,dp(9));top.addView(subtitle);
        status=label("SE VERIFICĂ DATELE...",16,Color.WHITE,true);top.addView(status);
        secondary=label("Nu oferă permisiune legală de detecție",12,Color.rgb(225,239,232),false);
        secondary.setPadding(0,dp(3),0,0);top.addView(secondary);
        FrameLayout.LayoutParams topParams=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        topParams.setMargins(dp(12),dp(12),dp(12),0);root.addView(top,topParams);

        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18),dp(16),dp(18),dp(16));
        card.setBackground(round(Color.WHITE,20));card.setElevation(dp(12));
        trackingLabel=label("● MOD EXPLORARE",11,GREEN,true);card.addView(trackingLabel);
        detail=label("Apasă pe hartă pentru a verifica un punct.",14,SLATE,false);
        detail.setPadding(0,dp(8),0,dp(7));card.addView(detail);
        coordinates=label("45.94000, 24.96000 · punct ales",12,Color.DKGRAY,false);
        card.addView(coordinates);
        source=label("Sursă: CIMEC · date neverificate",11,Color.GRAY,false);
        source.setPadding(0,dp(3),0,dp(12));card.addView(source);

        LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);
        bufferSpinner=new Spinner(this);
        String[] options={"100 m", "200 m", "500 m", "800 m"};
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options);
        bufferSpinner.setAdapter(adapter);bufferSpinner.setSelection(2);
        LinearLayout.LayoutParams spinParams=new LinearLayout.LayoutParams(0,dp(48),1.0f);
        actions.addView(bufferSpinner,spinParams);
        liveButton=button("▶ GPS LIVE",GREEN);
        LinearLayout.LayoutParams liveParams=new LinearLayout.LayoutParams(0,dp(48),1.3f);
        liveParams.setMargins(dp(8),0,0,0);actions.addView(liveButton,liveParams);
        card.addView(actions);
        LinearLayout second=new LinearLayout(this);second.setOrientation(LinearLayout.HORIZONTAL);
        second.setPadding(0,dp(9),0,0);
        Button center=button("VERIFICĂ PUNCTUL",SLATE);
        Button locate=button("◎ LOCAȚIA MEA",SLATE);
        LinearLayout.LayoutParams x=new LinearLayout.LayoutParams(0,dp(44),1);
        LinearLayout.LayoutParams y=new LinearLayout.LayoutParams(0,dp(44),1);
        y.setMargins(dp(8),0,0,0);
        second.addView(center,x);second.addView(locate,y);card.addView(second);
        TextView disclaimer=label("Distanțele sunt avertizări personale, NU limite legale. Harta și baza CIMEC pot fi incomplete.",10,Color.GRAY,false);
        disclaimer.setPadding(0,dp(12),0,0);card.addView(disclaimer);
        FrameLayout.LayoutParams bottom=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
        bottom.setMargins(dp(12),0,dp(12),dp(18));root.addView(card,bottom);
        setContentView(root);

        liveButton.setOnClickListener(v -> {if(live) stopTracking();else startTracking();});
        center.setOnClickListener(v -> checkAt(map.getMapCenter().getLatitude(),map.getMapCenter().getLongitude()));
        locate.setOnClickListener(v -> findMyPosition());
    }

    private int buffer() {return new int[]{100,200,500,800}[bufferSpinner.getSelectedItemPosition()];}

    private void checkAt(double lat,double lon) { checkAt(lat, lon, 5f); }

    private void checkAt(double lat,double lon,float accuracy) {
        currentLat=lat;currentLon=lon;
        coordinates.setText(String.format(java.util.Locale.US,"%.5f, %.5f · punct ales",lat,lon));
        present("UNKNOWN","VERIFICARE ÎN CURS...","","Se consultă baza CIMEC.");
        final int selectedBuffer=buffer();
        worker.execute(() -> {
            HeritageRepository.Result result=repository.query(lat,lon);
            RiskEngine.Verdict verdict=RiskEngine.evaluate(lat,lon,accuracy,selectedBuffer,result.verifiedLive,result.features);
            runOnUiThread(() -> {
                heritageOverlay.setFeatures(result.features);
                heritageOverlay.setPosition(lat,lon);map.invalidate();
                present(verdict.status.name(),verdict.headline,verdict.site==null?"":verdict.site.title,
                        result.note + " · " + verdict.detail);
            });
        });
    }

    private void present(String state,String headline,String site,String note) {
        int color="PROTECTED".equals(state)?RED:"CAUTION".equals(state)?ORANGE:
                "NO_KNOWN_SITE".equals(state)?GREEN:SLATE;
        status.setText(headline==null?"DATE NEVERIFICATE":headline);
        status.setTextColor(Color.WHITE);
        LinearLayout top=(LinearLayout)status.getParent();
        top.setBackground(round(color,18));
        secondary.setText(site!=null&&!site.isEmpty()?site:"Verificare informativă, nu autorizație legală");
        detail.setText(note==null?"Nu există un rezultat disponibil.":note);
        source.setText("CIMEC / ArcGIS REST · 4 straturi");
    }

    private void findMyPosition() {
        if (!hasLocation()) {requestLocation();return;}
        try {
            LocationManager lm=(LocationManager)getSystemService(LOCATION_SERVICE);
            Location gps=lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location network=lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            Location chosen=gps!=null?gps:network;
            if (chosen!=null && System.currentTimeMillis()-chosen.getTime()<120000) {
                map.getController().setZoom(15);
                map.getController().setCenter(new GeoPoint(chosen.getLatitude(),chosen.getLongitude()));
                currentAccuracy=chosen.hasAccuracy()?chosen.getAccuracy():9999;
                checkAt(chosen.getLatitude(),chosen.getLongitude(),currentAccuracy);
            } else Toast.makeText(this,"Nu există încă o poziție GPS. Pornește GPS LIVE.",Toast.LENGTH_LONG).show();
        } catch (SecurityException error) {requestLocation();}
    }
    private boolean hasLocation() {return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private void requestLocation() {requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},12);}

    private void startTracking() {
        if (!hasLocation()) {requestLocation();return;}
        try {
            Intent intent=new Intent(this,LocationService.class);
            intent.setAction(LocationService.ACTION_START);
            intent.putExtra(LocationService.EXTRA_BUFFER,buffer());
            if (Build.VERSION.SDK_INT>=26) startForegroundService(intent);else startService(intent);
            live=true;liveButton.setText("■ OPREȘTE GPS");
            liveButton.setBackground(round(RED,12));
            trackingLabel.setText("● URMĂRIRE LIVE ACTIVĂ");
        } catch (Exception e) {Toast.makeText(this,"GPS nu a putut porni: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void stopTracking() {
        stopService(new Intent(this,LocationService.class));live=false;
        liveButton.setText("▶ GPS LIVE");liveButton.setBackground(round(GREEN,12));
        trackingLabel.setText("● MOD EXPLORARE");
    }

    private TextView label(String value,int sp,int color,boolean bold) {
        TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    private Button button(String value,int color) {
        Button button=new Button(this);button.setText(value);button.setTextSize(11);
        button.setTextColor(Color.WHITE);button.setAllCaps(false);
        button.setBackground(round(color,12));return button;
    }
    private GradientDrawable round(int color,int radius) {
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter=new IntentFilter(LocationService.ACTION_LOCATION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(gpsReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(gpsReceiver,filter);
        registered=true;
    }
    @Override protected void onStop() {
        if(registered){unregisterReceiver(gpsReceiver);registered=false;}
        super.onStop();
    }
    @Override protected void onResume(){super.onResume();map.onResume();}
    @Override protected void onPause(){map.onPause();super.onPause();}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
