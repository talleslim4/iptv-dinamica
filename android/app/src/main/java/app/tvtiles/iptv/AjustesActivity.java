package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Ajustes do app: só a Central de atualizações. O resto o app decide sozinho.
 *
 * A tela avisa a MainActivity pelo sinalizador estático ALTEROU, que ela lê no
 * onResume para reconstruir as seções sem refazer a chamada ao provedor.
 */
public class AjustesActivity extends BaseActivity {

    public static boolean ALTEROU = false;
    /** Pede à lista principal para baixar/mesclar as listas de novo. */
    public static boolean RECARREGAR = false;

    private static final int FUNDO = Tema.MARINHO;
    private static final int DESTAQUE = Tema.CIANO;
    private static final int TEXTO = Tema.TEXTO;
    private static final int SUAVE = Tema.TEXTO_2;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView rolagem = new ScrollView(this);
        rolagem.setBackgroundColor(FUNDO);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        corpo.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), Tema.margemY(this));
        rolagem.addView(corpo, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titulo = new TextView(this);
        titulo.setText("Ajustes");
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        titulo.setTextColor(TEXTO);
        titulo.setTypeface(Tema.display(this));
        corpo.addView(titulo);

        TextView dica = new TextView(this);
        dica.setText(Tela.segurar(this) + " num canal, filme ou série para guardar na Minha lista.");
        dica.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        dica.setTextColor(SUAVE);
        dica.setTypeface(Tema.corpo(this));
        dica.setPadding(0, dp(10), 0, dp(28));
        corpo.addView(dica);

        Button central = botao("Central de atualizações", false);
        central.setOnClickListener(v -> startActivity(new Intent(this, CentralActivity.class)));
        corpo.addView(central, larguraCheia(dp(0)));
        LinearLayout raiz = new LinearLayout(this);
        raiz.addView(SectionAdapter.railParado(this),
                new LinearLayout.LayoutParams(dp(SectionAdapter.LARGURA_DP), -1));
        View linha = new View(this);
        linha.setBackgroundColor(Tema.CONTORNO);
        raiz.addView(linha, new LinearLayout.LayoutParams(dp(1), -1));
        raiz.addView(rolagem, new LinearLayout.LayoutParams(0, -1, 1f));
        setContentView(raiz);
        central.requestFocus();
    }

    /** ◀ volta ao menu, como nas outras telas com rail. */
    @Override
    public boolean onKeyDown(int tecla, KeyEvent evento) {
        if (tecla == KeyEvent.KEYCODE_DPAD_LEFT) {
            finish();
            return true;
        }
        return super.onKeyDown(tecla, evento);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    private Button botao(String texto, boolean perigo) {
        Button botao = new Button(this);
        botao.setText(texto);
        botao.setAllCaps(false);
        botao.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        botao.setTypeface(Tema.forte(this));
        botao.setTextColor(Tema.textoBotao(perigo));
        botao.setBackground(Tema.fundoBotao(this, perigo));
        botao.setFocusable(true);
        botao.setFocusableInTouchMode(false);
        botao.setPadding(dp(18), dp(9), dp(18), dp(9));
        return botao;
    }

    private LinearLayout.LayoutParams larguraCheia(int margemSuperior) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = margemSuperior;
        return lp;
    }

    private int dp(int valor) {
        return (int) (valor * getResources().getDisplayMetrics().density);
    }
}
