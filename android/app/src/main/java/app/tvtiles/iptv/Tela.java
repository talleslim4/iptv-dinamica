package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

/** Medidas em dp: iguais na TV box 720p (densidade 1.0) e proporcionais na TV 4K (UI 1080p, densidade 2.0). */
final class Tela {
    private Tela() {
    }

    static int dp(Context c, int valor) {
        return Math.round(valor * c.getResources().getDisplayMetrics().density);
    }

    /** "Segure OK" na TV, "Toque e segure" no celular. */
    static String segurar(Context c) {
        return televisao(c) ? "Segure OK" : "Toque e segure";
    }

    static String segurarMinusculo(Context c) {
        return televisao(c) ? "segure OK" : "toque e segure";
    }

    /** TV/box usam controle remoto; celular usa toque. */
    static boolean televisao(Context c) {
        try {
            int modo = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
            return modo == Configuration.UI_MODE_TYPE_TELEVISION;
        } catch (Exception e) {
            return false;
        }
    }

    /** Tela cheia imersiva: some a barra de status e a de navegacao (celular) e ocupa a tela toda. */
    static void telaCheia(Activity a) {
        try {
            Window w = a.getWindow();
            if (w == null) return;
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            } else {
                View d = w.getDecorView();
                d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } catch (Throwable ignorado) {
        }
    }
}
