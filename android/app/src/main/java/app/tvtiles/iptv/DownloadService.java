package app.tvtiles.iptv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Mantém o processo vivo (com notificação) enquanto a fila de downloads anda,
 * para baixar com o app em segundo plano ou a tela desligada. O motor em si
 * mora em {@link Downloads}; aqui só cuidamos da notificação e de parar
 * quando a fila esvazia.
 */
public class DownloadService extends Service {

    private static final int ID_NOTIFICACAO = 42;
    private static final String CANAL = "downloads";

    private final Handler relogio = new Handler(Looper.getMainLooper());
    private final Runnable vigia = new Runnable() {
        @Override
        public void run() {
            if (!Downloads.temTrabalho(DownloadService.this)) {
                stopForeground(true);
                stopSelf();
                return;
            }
            atualizarNotificacao();
            relogio.postDelayed(this, 1500);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        criarCanal();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID_NOTIFICACAO, notificacao(),
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(ID_NOTIFICACAO, notificacao());
            }
        } catch (Exception e) {
            // Sem foreground o motor continua no processo; só perde a garantia.
            android.util.Log.i("Downloads", "foreground recusado: " + e);
        }
        relogio.removeCallbacks(vigia);
        relogio.post(vigia);
        return START_STICKY;
    }

    /** Android 15 limita o tempo de dataSync: para o serviço e a fila retoma depois. */
    @Override
    public void onTimeout(int startId, int fgsType) {
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        relogio.removeCallbacks(vigia);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void criarCanal() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CANAL) != null) return;
        NotificationChannel canal = new NotificationChannel(
                CANAL, "Downloads", NotificationManager.IMPORTANCE_LOW);
        canal.setDescription("Progresso dos vídeos baixados para assistir offline");
        nm.createNotificationChannel(canal);
    }

    private void atualizarNotificacao() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID_NOTIFICACAO, notificacao());
    }

    private Notification notificacao() {
        Downloads.Item atual = Downloads.baixandoAgora(this);
        int naFila = 0;
        for (Downloads.Item it : Downloads.todos(this)) {
            if (it.estado == Downloads.FILA) naFila++;
        }
        String titulo = atual == null ? "Downloads" : atual.titulo;
        String texto = atual == null
                ? "Preparando…"
                : atual.rotulo + " · " + Downloads.rotuloEstado(atual)
                        + (naFila > 0 ? " · +" + naFila + " na fila" : "");

        Intent abrir = new Intent(this, DownloadsActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent toque = PendingIntent.getActivity(this, 0, abrir, flags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CANAL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setContentIntent(toque)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (atual != null) {
            float p = Downloads.progresso(atual);
            if (p >= 0) b.setProgress(100, Math.round(p * 100), false);
            else b.setProgress(0, 0, true);
        }
        return b.build();
    }
}
