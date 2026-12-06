package com.indirimtrendim.app;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.onesignal.OneSignal;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Günde 1 kez arka planda sunucuya anonim "hâlâ yüklüyüm" sinyali gönderir.
 * Kişisel veri toplamaz; yalnızca rastgele kurulum kimliği, uygulama sürümü ve bildirim izni durumunu iletir.
 */
public class InstallHeartbeatWorker extends Worker {

    private static final String PREFS_NAME = "it_install_prefs";
    private static final String KEY_INSTALL_ID = "install_uuid";
    private static final String WORK_NAME = "it_install_heartbeat_24h";

    public InstallHeartbeatWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        boolean ok = sendPingSync(getApplicationContext());
        return ok ? Result.success() : Result.retry();
    }

    public static String getOrCreateInstallId(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String id = sp.getString(KEY_INSTALL_ID, null);
        if (id == null || id.trim().isEmpty()) {
            id = UUID.randomUUID().toString();
            sp.edit().putString(KEY_INSTALL_ID, id).apply();
        }
        return id;
    }

    public static boolean sendPingSync(Context ctx) {
        HttpURLConnection conn = null;
        try {
            String id = getOrCreateInstallId(ctx);
            String ver = "";
            try {
                ver = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            } catch (Exception ignored) {}
            boolean notif = false;
            try {
                notif = OneSignal.getNotifications().getPermission();
            } catch (Exception ignored) {}

            String urlStr = "https://indirimtrendim.com/api/app-ping?id="
                    + URLEncoder.encode(id, "UTF-8")
                    + "&v=" + URLEncoder.encode(ver == null ? "" : ver, "UTF-8")
                    + "&notif=" + (notif ? "1" : "0");

            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "IndirimTrendimApp/" + (ver == null ? "1.1.8" : ver));
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static void sendPingAsync(Context ctx) {
        final Context appCtx = ctx.getApplicationContext();
        new Thread(() -> sendPingSync(appCtx)).start();
    }

    public static void schedule(Context ctx) {
        try {
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build();
            PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(
                    InstallHeartbeatWorker.class, 24, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build();
            WorkManager.getInstance(ctx.getApplicationContext()).enqueueUniquePeriodicWork(
                    WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req);
        } catch (Exception ignored) {}
    }
}
