package ro.detectorist.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Foreground GPS service: voice/vibration alerts continue while screen is locked. */
public final class LocationService extends Service implements LocationListener {
    public static final String ACTION_START = "ro.detectorist.app.START";
    public static final String ACTION_STOP = "ro.detectorist.app.STOP";
    public static final String ACTION_LOCATION = "ro.detectorist.app.LOCATION";
    public static final String EXTRA_BUFFER = "buffer";
    private static final String CHANNEL = "detectorist_location";
    private static final int NOTIFICATION_ID = 42;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private LocationManager manager;
    private HeritageRepository repository;
    private TextToSpeech tts;
    private volatile boolean ttsReady;
    private volatile boolean tracking;
    private int bufferMeters = 500;
    private RiskEngine.Status lastAnnounced;
    private long lastAnnouncedTime;

    @Override public void onCreate() {
        super.onCreate();
        manager = (LocationManager)getSystemService(LOCATION_SERVICE);
        repository = new HeritageRepository(this);
        tts = new TextToSpeech(this, status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (ttsReady) tts.setLanguage(new Locale("ro", "RO"));
        });
        NotificationManager n = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        n.createNotificationChannel(new NotificationChannel(CHANNEL,"Urmărire GPS",NotificationManager.IMPORTANCE_LOW));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return tracking ? START_STICKY : START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) { stopSelf(); return START_NOT_STICKY; }
        bufferMeters = Math.max(50, Math.min(1000,intent.getIntExtra(EXTRA_BUFFER,500)));
        if (ACTION_START.equals(action)) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
                stopSelf(); return START_NOT_STICKY;
            }
            Notification notification = notification("GPS activ · se verifică zonele");
            if (Build.VERSION.SDK_INT>=29) startForeground(NOTIFICATION_ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(NOTIFICATION_ID,notification);
            tracking = true;
            try {
                if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER))
                    manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,7000,10,this);
                if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                    manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,12000,25,this);
            } catch (SecurityException | IllegalArgumentException error) {
                broadcast(0,0,-1,"UNKNOWN","GPS indisponibil", "", "Nu se poate urmări locația.", false);
            }
            return START_STICKY;
        }
        return START_NOT_STICKY;
    }

    @Override public void onLocationChanged(Location location) {
        if (!tracking || !busy.compareAndSet(false,true)) return;
        final double lat=location.getLatitude(),lon=location.getLongitude();
        final float accuracy=location.hasAccuracy()?location.getAccuracy():9999;
        final int buffer=bufferMeters;
        worker.execute(() -> {
            try {
                HeritageRepository.Result result = repository.query(lat,lon);
                RiskEngine.Verdict verdict = RiskEngine.evaluate(lat,lon,accuracy,buffer,result.verifiedLive,result.features);
                broadcast(lat,lon,accuracy,verdict.status.name(),verdict.headline,
                        verdict.site==null?"":verdict.site.title, result.note + " · " + verdict.detail, result.verifiedLive);
                updateNotification(verdict.headline);
                announceIfNeeded(verdict);
            } catch (Exception e) {
                broadcast(lat,lon,accuracy,"UNKNOWN","VERIFICARE INDISPONIBILĂ","","Datele nu au putut fi evaluate.",false);
            } finally {busy.set(false);}
        });
    }

    private void broadcast(double lat,double lon,float accuracy,String status,String headline,String site,String note,boolean verified) {
        Intent event=new Intent(ACTION_LOCATION);
        event.setPackage(getPackageName());
        event.putExtra("lat",lat);event.putExtra("lon",lon);
        event.putExtra("accuracy",accuracy);event.putExtra("status",status);
        event.putExtra("headline",headline);event.putExtra("site",site);
        event.putExtra("note",note);event.putExtra("verified",verified);
        sendBroadcast(event);
    }

    private Notification notification(String message) {
        Intent open = new Intent(this,MainActivity.class);
        PendingIntent click = PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop = new Intent(this,LocationService.class);stop.setAction(ACTION_STOP);
        PendingIntent end = PendingIntent.getService(this,1,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Detectorist RO · GPS activ")
                .setContentText(message)
                .setContentIntent(click)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause,"Oprește",end)
                .build();
    }
    private void updateNotification(String text) {
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(NOTIFICATION_ID,notification(text));
    }
    private void announceIfNeeded(RiskEngine.Verdict v) {
        long now=System.currentTimeMillis();
        if (v.status==RiskEngine.Status.NO_KNOWN_SITE) {lastAnnounced=null;return;}
        if (v.status==lastAnnounced && now-lastAnnouncedTime<120_000L) return;
        lastAnnounced=v.status;lastAnnouncedTime=now;
        if (ttsReady && tts!=null) tts.speak(v.headline + ". " + v.detail,TextToSpeech.QUEUE_FLUSH,null,"alert");
        if (v.status==RiskEngine.Status.PROTECTED || v.status==RiskEngine.Status.CAUTION) {
            Vibrator vib=(Vibrator)getSystemService(VIBRATOR_SERVICE);
            if (vib!=null && vib.hasVibrator())
                vib.vibrate(VibrationEffect.createWaveform(new long[]{0,300,180,350},-1));
        }
    }

    @Override public void onProviderDisabled(String provider) {
        broadcast(0,0,-1,"UNKNOWN","GPS DEZACTIVAT","","Activează serviciile de localizare.",false);
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() {
        tracking=false;
        try {manager.removeUpdates(this);}catch(SecurityException ignored){}
        if (tts!=null) {tts.stop();tts.shutdown();}
        worker.shutdownNow();
        super.onDestroy();
    }
}
