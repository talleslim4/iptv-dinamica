package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Ajustes do app: filtro de conteúdo adulto, favoritos e saída da conta.
 *
 * A tela avisa a MainActivity pelo sinalizador estático ALTEROU, que ela lê no
 * onResume para reconstruir as seções sem refazer a chamada ao provedor.
 */
public class AjustesActivity extends Activity {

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
        corpo.setPadding(dp(56), dp(44), dp(56), dp(44));
        rolagem.addView(corpo, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView titulo = new TextView(this);
        titulo.setText("Ajustes");
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
        titulo.setTextColor(TEXTO);
        titulo.setTypeface(Tema.forte(this));
        corpo.addView(titulo);

        TextView dica = new TextView(this);
        dica.setText("Toque longo no OK marca ou desmarca um canal como favorito.\n"
                + "Os favoritos aparecem na seção ★ Favoritos.");
        dica.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        dica.setTextColor(SUAVE);
        dica.setPadding(0, dp(10), 0, dp(28));
        corpo.addView(dica);

        TextView rede = new TextView(this);
        String endereco = ListaRede.endereco();
        rede.setText(endereco == null
                ? "Enviar lista pelo navegador: a TV está sem rede."
                : "Enviar lista pelo navegador (celular ou PC na mesma rede):\n" + endereco);
        rede.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        rede.setTextColor(DESTAQUE);
        rede.setPadding(0, 0, 0, dp(24));
        corpo.addView(rede);

        Button central = botao("Central de atualizações (apps desta TV)", false);
        central.setOnClickListener(v -> startActivity(new Intent(this, CentralActivity.class)));
        corpo.addView(central, larguraCheia(dp(0)));
        TextView espaco = new TextView(this);
        espaco.setPadding(0, dp(10), 0, 0);
        corpo.addView(espaco);

        CheckBox ocultar = new CheckBox(this);
        ocultar.setText("Ocultar canais adultos");
        ocultar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        ocultar.setTextColor(TEXTO);
        ocultar.setChecked(Preferencias.ocultarAdultos(this));
        tingir(ocultar);
        ocultar.setPadding(0, dp(8), 0, dp(8));
        ocultar.setOnCheckedChangeListener((v, marcado) -> {
            Preferencias.definirOcultarAdultos(this, marcado);
            ALTEROU = true;
        });
        corpo.addView(ocultar);

        CheckBox juntar = new CheckBox(this);
        juntar.setText("Juntar listas da internet (" + CatalogoRemoto.totalFontes() + " fontes)");
        juntar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        juntar.setTextColor(TEXTO);
        juntar.setChecked(Preferencias.listasExtras(this));
        tingir(juntar);
        juntar.setPadding(0, dp(8), 0, dp(8));
        juntar.setOnCheckedChangeListener((v, marcado) -> {
            Preferencias.definirListasExtras(this, marcado);
            RECARREGAR = true;
        });
        corpo.addView(juntar);

        TextView explicacao = new TextView(this);
        explicacao.setText("Com as listas juntas, cada canal guarda todos os espelhos encontrados. "
                + "O player tenta a fonte que funcionou por último e mais rápido e cai para a "
                + "próxima sozinho se ela falhar. No player, ◀ ▶ trocam de fonte na hora.");
        explicacao.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        explicacao.setTextColor(SUAVE);
        explicacao.setPadding(0, dp(4), 0, dp(16));
        corpo.addView(explicacao);

        int boas = RankingFontes.conhecidas(this);
        // Próximo episódio: segundos da contagem (OK alterna 10 → 20 → desligada).
        android.content.SharedPreferences series = getSharedPreferences("series", MODE_PRIVATE);
        Button contagem = botao("", false);
        Runnable rotuloContagem = () -> {
            int seg = series.getInt("contagem", 10);
            contagem.setText("Próximo episódio: " + (seg <= 0 ? "não começar sozinho" : "começa em " + seg + " s"));
        };
        rotuloContagem.run();
        contagem.setOnClickListener(v -> {
            int seg = series.getInt("contagem", 10);
            int novo = seg == 10 ? 20 : (seg == 20 ? 0 : 10);
            series.edit().putInt("contagem", novo).apply();
            rotuloContagem.run();
        });
        corpo.addView(contagem, larguraCheia(dp(6)));

        Button limparFontes = botao("Limpar memória de fontes (" + boas + " boas)", false);
        limparFontes.setOnClickListener(v -> {
            RankingFontes.limpar(this);
            limparFontes.setText("Limpar memória de fontes (0 boas)");
            Toast.makeText(this, "Memória de fontes limpa", Toast.LENGTH_SHORT).show();
        });
        corpo.addView(limparFontes, larguraCheia(dp(6)));

        int favoritos = Preferencias.favoritos(this).size();
        Button limpar = botao("Limpar favoritos (" + favoritos + " marcado(s))", false);
        limpar.setOnClickListener(v -> {
            Preferencias.limparFavoritos(this);
            ALTEROU = true;
            limpar.setText("Limpar favoritos (0 marcado(s))");
            Toast.makeText(this, "Favoritos limpos", Toast.LENGTH_SHORT).show();
        });
        corpo.addView(limpar, larguraCheia(dp(14)));

        Button sair = botao("Sair da conta", true);
        sair.setOnClickListener(v -> {
            getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE).edit().clear().apply();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });
        corpo.addView(sair, larguraCheia(dp(14)));

        setContentView(rolagem);
        ocultar.requestFocus();
    }

    private Button botao(String texto, boolean perigo) {
        Button botao = new Button(this);
        botao.setText(texto);
        botao.setAllCaps(false);
        botao.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        botao.setTypeface(Tema.forte(this));
        botao.setTextColor(Tema.textoBotao(perigo));
        botao.setBackground(Tema.fundoBotao(this, perigo));
        botao.setFocusable(true);
        botao.setFocusableInTouchMode(false);
        botao.setPadding(dp(22), dp(12), dp(22), dp(12));
        return botao;
    }

    /** Tinge o quadradinho do checkbox de ciano (API 21+); abaixo disso fica o padrão. */
    private void tingir(CheckBox caixa) {
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            caixa.setButtonTintList(android.content.res.ColorStateList.valueOf(Tema.CIANO));
        }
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
