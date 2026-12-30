package app.tvtiles.iptv;

import android.app.Activity;
import android.os.Bundle;

/** Base das telas: paisagem (definida no manifesto) e tela cheia imersiva em qualquer aparelho. */
public class BaseActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Tela.telaCheia(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Tela.telaCheia(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Tela.telaCheia(this);
    }
}
