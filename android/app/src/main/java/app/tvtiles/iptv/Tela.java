package app.tvtiles.iptv;

import android.content.Context;

/** Medidas em dp: iguais na TV box 720p (densidade 1.0) e proporcionais na TV 4K (UI 1080p, densidade 2.0). */
final class Tela {
    private Tela() {
    }

    static int dp(Context c, int valor) {
        return Math.round(valor * c.getResources().getDisplayMetrics().density);
    }
}
