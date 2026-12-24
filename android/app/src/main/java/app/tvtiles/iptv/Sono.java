package app.tvtiles.iptv;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;

/**
 * Timer de sono: fecha o app depois do tempo escolhido, e a TV segue com o descanso de tela dela.
 * Vale mesmo trocando de canal ou de episódio; sair do app cancela. Avisa um minuto antes.
 */
final class Sono {

    static final int[] OPCOES = {30, 60, 90, 120};
    private static final long MINUTO_MS = 60_000L;
    private static final long AVISO_MS = 60_000L;

    private static final Handler RELOGIO = new Handler(Looper.getMainLooper());
    private static Activity atual;
    private static Dialog aviso;
    private static long fimEm;

    private Sono() {
    }

    static void acompanhar(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            private int visiveis;

            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { visiveis++; }
            @Override public void onActivityResumed(Activity a) { atual = a; }
            @Override public void onActivityPaused(Activity a) {
                if (atual == a) atual = null;
                fecharAviso();
            }
            @Override public void onActivityStopped(Activity a) {
                if (--visiveis <= 0) ligar(0); // saiu do app
            }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }

    /** 0 desliga o timer. */
    static void ligar(int minutos) {
        RELOGIO.removeCallbacksAndMessages(null);
        fecharAviso();
        fimEm = 0;
        if (minutos <= 0) return;
        long falta = minutos * MINUTO_MS;
        fimEm = android.os.SystemClock.elapsedRealtime() + falta;
        RELOGIO.postDelayed(Sono::avisar, falta - AVISO_MS);
        RELOGIO.postDelayed(Sono::fechar, falta);
    }

    static boolean ligado() {
        return fimEm > 0;
    }

    static String resumo() {
        if (!ligado()) return "Desligado";
        long min = (fimEm - android.os.SystemClock.elapsedRealtime() + MINUTO_MS - 1) / MINUTO_MS;
        return "Fecha em " + Math.max(1, min) + " min";
    }

    static String rotulo(int minutos) {
        return minutos == 60 ? "1 hora" : minutos == 90 ? "1 hora e meia" : minutos == 120 ? "2 horas"
                : minutos + " minutos";
    }

    private static void avisar() {
        Activity tela = atual;
        if (tela == null || tela.isFinishing()) return;
        Dialog d = new Dialog(tela);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout caixa = new LinearLayout(tela);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setBackground(Tema.painel(tela));
        int p = Tela.dp(tela, 20);
        caixa.setPadding(p, p, p, Tela.dp(tela, 14));
        caixa.addView(Tema.texto(tela, "Ainda está assistindo?", 20, Tema.TEXTO, Tema.subtitulo(tela)));
        android.widget.TextView t = Tema.texto(tela, "O app fecha em 1 minuto.", 15, Tema.TEXTO_2, Tema.corpo(tela));
        t.setPadding(0, Tela.dp(tela, 4), 0, Tela.dp(tela, 14));
        caixa.addView(t);
        android.view.View mais = ControlesPlayer.opcao(tela, "Mais 30 minutos", false, v -> ligar(30));
        caixa.addView(mais);
        caixa.addView(ControlesPlayer.opcao(tela, "Não fechar", false, v -> ligar(0)));
        d.setContentView(caixa, new android.view.ViewGroup.LayoutParams(Tela.dp(tela, 340), -2));
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setGravity(Gravity.CENTER);
        }
        aviso = d;
        d.show();
        mais.requestFocus();
    }

    private static void fecharAviso() {
        if (aviso != null && aviso.isShowing()) aviso.dismiss();
        aviso = null;
    }

    private static void fechar() {
        Activity tela = atual;
        ligar(0);
        if (tela == null) return;
        android.util.Log.i("CanaisTV", "timer de sono: fechando");
        tela.finishAffinity();
    }
}
