package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Ajustes do app: Central de atualizações e o addon Stremio opcional (fonte de filme/série).
 * O resto o app decide sozinho.
 *
 * A tela avisa a MainActivity pelos sinalizadores estáticos ALTEROU/RECARREGAR, que ela lê no
 * onResume para reconstruir as seções (e, no caso do addon Stremio, refazer a chamada ao addon).
 */
public class AjustesActivity extends Activity {

    public static boolean ALTEROU = false;
    /** Pede à lista principal para baixar/mesclar as listas de novo. */
    public static boolean RECARREGAR = false;

    private static final int FUNDO = Tema.MARINHO;
    private static final int DESTAQUE = Tema.CIANO;
    private static final int TEXTO = Tema.TEXTO;
    private static final int SUAVE = Tema.TEXTO_2;

    private EditText campoCatalogo;
    private EditText campoFontes;
    private TextView statusStremio;
    private Button salvarStremio;
    private ScrollView rolagem;
    /** Teste em andamento: ignora OK repetido sem desabilitar o botão (desabilitar tirava o foco dele). */
    private boolean salvando;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        rolagem = new ScrollView(this);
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
        dica.setText("Segure OK num canal, filme ou série para guardar na Minha lista.");
        dica.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        dica.setTextColor(SUAVE);
        dica.setTypeface(Tema.corpo(this));
        dica.setPadding(0, dp(10), 0, dp(28));
        corpo.addView(dica);

        Button central = botao("Central de atualizações", false);
        central.setOnClickListener(v -> startActivity(new Intent(this, CentralActivity.class)));
        corpo.addView(central, larguraCheia(dp(0)));

        montarStremio(corpo);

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

    // ------------------------------------------------------------------ addon Stremio

    private void montarStremio(LinearLayout corpo) {
        TextView titulo = new TextView(this);
        titulo.setText("Fontes extras: addon Stremio (opcional)");
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        titulo.setTextColor(TEXTO);
        titulo.setTypeface(Tema.display(this));
        titulo.setPadding(0, dp(30), 0, dp(6));
        corpo.addView(titulo);

        TextView ajuda = new TextView(this);
        ajuda.setText("O addon entra só como FONTE EXTRA: nada é substituído e nenhuma seção nova é criada. "
                + "Nos filmes e séries que você já tem, as fontes do addon aparecem como mais uma opção "
                + "ao assistir; nos canais, ele soma espelhos e canais novos ao Ao vivo.\n"
                + "O addon de catálogo (padrão: Cinemeta) serve apenas para descobrir o ID IMDb pelo título "
                + "e ano. No FrostStream, use o seu link pessoal do painel (o link público só responde "
                + "\"não autenticado\").\n"
                + "O app consulta o addon sob demanda, só quando você abre um filme, escolhe um episódio ou "
                + "abre um canal — nada é copiado nem redistribuído. Use apenas addons que você tem direito de usar.\n"
                + "Se o seu addon entregar filmes mas recusar séries (HTTP 403), deixe \"Usar o addon em séries\" em não.");
        ajuda.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        ajuda.setTextColor(SUAVE);
        ajuda.setTypeface(Tema.corpo(this));
        ajuda.setLineSpacing(dp(2), 1f);
        ajuda.setPadding(0, 0, 0, dp(4));
        corpo.addView(ajuda);

        campoCatalogo = campoStremio(corpo, "Addon de catálogo (só para achar o ID IMDb pelo título/ano)",
                "https://v3-cinemeta.strem.io/manifest.json", Stremio.addonCatalogo(this));
        campoFontes = campoStremio(corpo, "Addon de fontes (streams) — ex.: seu link pessoal do FrostStream",
                "https://…/manifest.json", Stremio.addonFontes(this));

        // Botões um embaixo do outro (e não lado a lado): no controle remoto, ▼ depois do campo
        // cai sempre em "Salvar e testar"; antes, o foco pulava direto para "Desligar addon Stremio".
        LinearLayout acoes = new LinearLayout(this);
        acoes.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpAcoes = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpAcoes.topMargin = dp(18);
        corpo.addView(acoes, lpAcoes);

        salvarStremio = botao("Salvar e testar", false);
        salvarStremio.setOnClickListener(v -> salvarETestar());
        salvarStremio.setId(View.generateViewId());
        acoes.addView(salvarStremio, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Alguns addons entregam streams de filmes (e canais) mas recusam séries (HTTP 403). Este
        // botão desliga o addon só nas séries, sem mexer nos filmes/canais.
        final Button btnSeries = botao("", false);
        btnSeries.setId(View.generateViewId());
        final Runnable pintarSeries = () -> btnSeries.setText("Usar o addon em séries: "
                + (Stremio.usarEmSeries(this) ? "sim" : "não"));
        pintarSeries.run();
        btnSeries.setOnClickListener(v -> {
            Stremio.definirUsarEmSeries(this, !Stremio.usarEmSeries(this));
            pintarSeries.run();
        });
        LinearLayout.LayoutParams lpSeries = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSeries.topMargin = dp(10);
        acoes.addView(btnSeries, lpSeries);

        Button limpar = botao("Desligar addon Stremio", true);
        limpar.setOnClickListener(v -> limparStremio());
        limpar.setId(View.generateViewId());
        LinearLayout.LayoutParams lpLimpar = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpLimpar.topMargin = dp(10);
        acoes.addView(limpar, lpLimpar);

        // Ordem de foco explícita no controle: catálogo ▼ fontes ▼ Salvar e testar ▼ séries ▼ Desligar.
        campoCatalogo.setId(View.generateViewId());
        campoFontes.setId(View.generateViewId());
        campoCatalogo.setNextFocusDownId(campoFontes.getId());
        campoFontes.setNextFocusDownId(salvarStremio.getId());
        salvarStremio.setNextFocusDownId(btnSeries.getId());
        btnSeries.setNextFocusDownId(limpar.getId());
        limpar.setNextFocusDownId(limpar.getId());
        salvarStremio.setNextFocusUpId(campoFontes.getId());
        btnSeries.setNextFocusUpId(salvarStremio.getId());
        limpar.setNextFocusUpId(btnSeries.getId());
        // Teclado na tela (ou teclado USB): a ação "Concluído" no campo de fontes já salva e testa.
        campoFontes.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        campoFontes.setOnEditorActionListener((v, acao, evento) -> {
            if (acao == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                salvarETestar();
                return true;
            }
            return false;
        });

        statusStremio = new TextView(this);
        statusStremio.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusStremio.setTextColor(SUAVE);
        statusStremio.setTypeface(Tema.corpo(this));
        statusStremio.setLineSpacing(dp(2), 1f);
        statusStremio.setPadding(0, dp(14), 0, 0);
        corpo.addView(statusStremio, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String situacao = Stremio.situacao();
        if (Stremio.addonFontes(this).isEmpty()) {
            statusStremio.setText("Desligado. Filmes, séries e canais seguem só com as fontes normais do app.");
        } else if (!situacao.isEmpty()) {
            statusStremio.setText("Último carregamento: " + situacao);
        } else {
            statusStremio.setText("Ativo. As fontes do addon entram como extras nos filmes, séries e canais, sob demanda.");
        }
    }

    /**
     * Mostra o texto do status e rola a tela até ele. Sem isso o resultado do "Salvar e testar"
     * ficava logo abaixo dos botões, fora da área visível da TV, e parecia que nada acontecia.
     */
    private void mostrarStatus(int cor, String texto) {
        statusStremio.setTextColor(cor);
        statusStremio.setText(texto);
        if (rolagem != null && statusStremio != null) {
            rolagem.post(() -> rolagem.smoothScrollTo(0, Math.max(0, statusStremio.getTop() - dp(16))));
        }
    }

    private EditText campoStremio(LinearLayout pai, String rotulo, String dica, String valor) {
        TextView etiqueta = new TextView(this);
        etiqueta.setText(rotulo);
        etiqueta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        etiqueta.setTextColor(SUAVE);
        etiqueta.setTypeface(Tema.forte(this));
        etiqueta.setPadding(0, dp(14), 0, dp(5));
        pai.addView(etiqueta);

        EditText campo = new EditText(this);
        campo.setHint(dica);
        campo.setHintTextColor(Tema.DICA);
        campo.setText(valor == null ? "" : valor);
        campo.setTextColor(TEXTO);
        campo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        campo.setSingleLine(true);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        campo.setSelectAllOnFocus(false);
        StateListDrawable fundo = new StateListDrawable();
        fundo.addState(new int[]{android.R.attr.state_focused},
                Tema.forma(this, Tema.CARTAO_ALTO, Tema.raioBotao(this), Tema.CIANO, 2));
        fundo.addState(new int[]{}, Tema.forma(this, Tema.CARTAO, Tema.raioBotao(this), Tema.CONTORNO, 1));
        campo.setBackground(fundo);
        campo.setPadding(dp(16), dp(11), dp(16), dp(11));
        campo.setFocusable(true);
        campo.setFocusableInTouchMode(false);
        pai.addView(campo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return campo;
    }

    private void salvarETestar() {
        if (salvando) return;
        final String catTxt = campoCatalogo.getText().toString().trim();
        final String fonTxt = campoFontes.getText().toString().trim();
        String cat = catTxt.isEmpty() ? "" : Stremio.normalizarManifest(catTxt);
        String fon = fonTxt.isEmpty() ? "" : Stremio.normalizarManifest(fonTxt);
        if (!catTxt.isEmpty() && cat.isEmpty()) {
            mostrarStatus(Tema.SOBRE_ERRO, "Endereço do addon de catálogo inválido. Use algo como https://…/manifest.json");
            return;
        }
        if (!fonTxt.isEmpty() && fon.isEmpty()) {
            mostrarStatus(Tema.SOBRE_ERRO, "Endereço do addon de fontes inválido. Use o link do manifest.json (ex.: https://…/manifest.json).");
            return;
        }
        final String catFinal = cat, fonFinal = fon;
        salvando = true;
        mostrarStatus(SUAVE, "Testando addons…");
        new Thread(() -> {
            final Stremio.Teste teste = Stremio.testar(catTxt, fonTxt);
            Stremio.salvar(this, catFinal, fonFinal);
            final String resumo = resumir(teste, catFinal, fonFinal);
            runOnUiThread(() -> {
                salvando = false;
                campoCatalogo.setText(catFinal);
                campoFontes.setText(fonFinal);
                mostrarStatus(teste.fontes != null && teste.erroFontes.isEmpty() ? Tema.CIANO : SUAVE, resumo);
                ALTEROU = true;
                RECARREGAR = true; // a MainActivity refaz a lista e as fontes extras do addon ao voltar
                if (campoCatalogo.hasFocus() || campoFontes.hasFocus()) salvarStremio.requestFocus();
            });
        }, "stremio-teste").start();
    }

    private String resumir(Stremio.Teste t, String cat, String fon) {
        StringBuilder s = new StringBuilder();
        if (t.fontes != null) {
            String nome = t.fontes.nome + (t.fontes.versao.isEmpty() ? "" : " " + t.fontes.versao);
            s.append("Fontes extras: ").append(nome)
                    .append(t.fontes.pode("stream") ? " — ok, oferece streams" : " — atenção: não oferece streams");
            if (t.canaisAoVivo > 0) s.append(" · ").append(t.canaisAoVivo).append(" canal(is) ao vivo no catálogo");
        } else if (!t.erroFontes.isEmpty()) {
            s.append("Fontes extras: falhou — ").append(t.erroFontes);
        } else {
            s.append("Fontes extras: nenhum (módulo desligado)");
        }
        s.append('\n');
        if (t.catalogo != null) {
            String nome = t.catalogo.nome + (t.catalogo.versao.isEmpty() ? "" : " " + t.catalogo.versao);
            s.append("Catálogo (IDs): ").append(nome).append(t.catalogo.pode("catalog") ? " — ok" : " — sem catálogo");
        } else if (!t.erroCatalogo.isEmpty()) {
            s.append("Catálogo (IDs): falhou — ").append(t.erroCatalogo);
        } else {
            s.append("Catálogo (IDs): nenhum");
        }
        if (!t.aviso.isEmpty()) s.append("\nAtenção: ").append(Stremio.umaLinha(t.aviso, 220));
        if (fon.isEmpty()) s.append("\nSem addon de fontes, nenhuma fonte extra é usada.");
        return s.toString();
    }

    private void limparStremio() {
        Stremio.salvar(this, Stremio.URL_CATALOGO_PADRAO, "");
        campoCatalogo.setText(Stremio.URL_CATALOGO_PADRAO);
        campoFontes.setText("");
        mostrarStatus(SUAVE, "Addon Stremio desligado. Filmes, séries e canais voltam a usar só as fontes normais do app.");
        ALTEROU = true;
        RECARREGAR = true;
    }

    // ------------------------------------------------------------------ fim do addon Stremio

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
