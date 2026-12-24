package app.tvtiles.iptv;

import android.app.Application;

/** Configuração de processo: roda antes de qualquer tela, inclusive o player aberto direto. */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        Tls12.instalar(this);
        Sono.acompanhar(this);
    }
}
