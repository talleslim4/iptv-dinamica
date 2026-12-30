package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.widget.Toast;

/** Gesto de deslizar para cima/baixo no player ao vivo (celular): troca de canal. */
final class GestoZap {
    private float x0, y0;
    private long t0;
    private boolean ativo;
    private boolean usado;

    /** 0 = nada; 1 = proximo canal (deslizou para cima); -1 = anterior (para baixo). */
    int analisar(MotionEvent ev, float limiarPx) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (ev.getPointerCount() > 1) {
                    ativo = false;
                    return 0;
                }
                x0 = ev.getRawX();
                y0 = ev.getRawY();
                t0 = ev.getEventTime();
                ativo = true;
                usado = false;
                return 0;
            case MotionEvent.ACTION_MOVE: {
                if (!ativo || usado) return 0;
                if (ev.getPointerCount() > 1) {
                    ativo = false;
                    return 0;
                }
                float dx = ev.getRawX() - x0;
                float dy = ev.getRawY() - y0;
                long dt = ev.getEventTime() - t0;
                if (Math.abs(dy) >= limiarPx && Math.abs(dy) > Math.abs(dx) * 1.4f && dt <= 1200) {
                    usado = true;
                    return dy < 0 ? 1 : -1;
                }
                if (Math.abs(dx) > limiarPx * 1.6f || dt > 1600) ativo = false;
                return 0;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                ativo = false;
                return 0;
            default:
                return 0;
        }
    }

    /** Mostra a dica uma vez no celular (a TV usa o controle remoto). */
    static void dicaUmaVez(Activity a) {
        try {
            SharedPreferences p = a.getSharedPreferences("player_gestos", Context.MODE_PRIVATE);
            if (!p.getBoolean("dica_swipe_canal", false)) {
                p.edit().putBoolean("dica_swipe_canal", true).apply();
                Toast.makeText(a, "Deslize para cima ou para baixo para trocar de canal",
                        Toast.LENGTH_LONG).show();
            }
        } catch (Exception ignorado) {
        }
    }
}
