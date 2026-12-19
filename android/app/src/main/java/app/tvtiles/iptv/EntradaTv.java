package app.tvtiles.iptv;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Som do player na TV Haier (Realtek).
 *
 * Com a entrada da TV em HDMI1/antena "sem sinal", o sistema da TV mantém um
 * mudo de "System" no alto-falante que cala também os apps. Trocar a entrada
 * por setSource NÃO tira esse mudo. O que tira é o próprio serviço da TV: ao
 * sair do app de TV (com.tsb.tv) para outro app, ele passa a entrada para o
 * modo Android (24) e libera o som — o mesmo que fazer à mão "Ar" e voltar.
 *
 * Então: se a TV já está no modo Android, só libera o som do app; se não,
 * abre o app de TV por ~2 s e volta. Em outro aparelho não faz nada.
 */
final class EntradaTv {

    private static final String TAG = "EntradaTv";
    /** Entrada "Android" da TV: com ela o som dos apps sai. */
    private static final long MODO_ANDROID = 24;
    private static final long TEMPO_NO_APP_TV_MS = 2200;
    private static final ComponentName APP_TV = new ComponentName("com.tsb.tv", "com.tsb.tv.Tv_strategy");

    private EntradaTv() {
    }

    /** Chamado ao abrir o player. A consulta ao serviço é feita fora da tela. */
    static void liberarSom(final Activity tela) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                final Object tv = servico();
                if (tv == null) {
                    return; // não é a TV Realtek
                }
                long entrada = entradaAtual(tv);
                desmutarApp(tv);
                if (entrada == MODO_ANDROID || entrada < 0) {
                    return;
                }
                Log.i(TAG, "entrada " + entrada + " (fora do modo Android): passando pelo app de TV para liberar o som");
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        idaEVolta(tela);
                    }
                });
            }
        }, "EntradaTv");
        t.setDaemon(true);
        t.start();
    }

    private static void idaEVolta(final Activity tela) {
        if (tela.isFinishing()) {
            return;
        }
        try {
            Intent tv = new Intent().setComponent(APP_TV)
                    .putExtra("source", "source1")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            tela.startActivity(tv);
        } catch (Exception e) {
            Log.w(TAG, "app de TV indisponível", e);
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                // Volta para o mesmo player (sem criar outro): ao sair do app de
                // TV o serviço troca para o modo Android e libera o som.
                Intent volta = new Intent(tela, tela.getClass())
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                | Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                try {
                    tela.startActivity(volta);
                } catch (Exception e) {
                    Log.w(TAG, "não consegui voltar ao player", e);
                }
            }
        }, TEMPO_NO_APP_TV_MS);
    }

    /** ITvManager direto pelo ServiceManager (o TvManager público não tem tudo). */
    private static Object servico() {
        try {
            Object binder = Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "tv");
            if (binder == null) {
                return null;
            }
            return Class.forName("android.app.ITvManager$Stub")
                    .getMethod("asInterface", Class.forName("android.os.IBinder"))
                    .invoke(null, binder);
        } catch (Throwable t) {
            return null;
        }
    }

    private static long entradaAtual(Object tv) {
        try {
            Object r = tv.getClass().getMethod("getCurSourceType").invoke(tv);
            return r instanceof Number ? ((Number) r).longValue() : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void desmutarApp(Object tv) {
        try {
            tv.getClass().getMethod("setApMute", boolean.class).invoke(tv, false);
        } catch (Throwable ignored) {
            // nem todo modelo tem
        }
    }
}
