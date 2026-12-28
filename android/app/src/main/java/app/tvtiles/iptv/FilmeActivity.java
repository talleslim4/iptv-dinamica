package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Página do filme: capa grande à direita com escurecimento, selos, título, dados e
 * sinopse; Assistir/Continuar, Do início, Minha lista; e o idioma de reprodução.
 */
public class FilmeActivity extends Activity {

    /** O filme vem por aqui (mesmo processo); sem ele a tela fecha. */
    static Channel filme;
    /** Já abre tocando ("Assistir agora" do Início); Voltar do player cai nesta página. */
    static final String EXTRA_TOCAR = "tocar";

    private Channel canal;
    private LinearLayout botoes;
    private LinearLayout versoes;
    private TextView extrasStatus;
    /** Versão marcada: "dub", "leg" ou "addon" (fontes extras do addon Stremio). */
    private String versao;
    /** Fontes extras do addon Stremio (FrostStream e afins), buscadas ao abrir a página. */
    private final List<Fonte> extras = new ArrayList<>();
    private String extrasOrigem = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        canal = filme;
        if (canal == null) {
            finish();
            return;
        }
        versao = getSharedPreferences("filmes", MODE_PRIVATE).getString("versao", "dub");
        if (!"dub".equals(versao) && !"leg".equals(versao)) versao = "dub"; // "addon" não fica salvo entre filmes
        if (fontesDe("dub").isEmpty()) versao = "leg";
        if (fontesDe("leg").isEmpty()) versao = "dub";
        montar();
        carregarExtras();
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_TOCAR, false)) tocar(false);
    }

    /**
     * Fontes extras do addon Stremio (se configurado em Ajustes): busca pelo título/ano o ID IMDb
     * e pergunta as fontes ao addon. Se não vier nada, a página segue exatamente como sempre foi.
     * Rede fora da thread da tela; a lista de fontes extras vira uma opção em "Idioma de reprodução".
     */
    private void carregarExtras() {
        if (canal == null || !Stremio.ativo(this)) return;
        final android.content.Context ctx = Stremio.app(this);
        final String nome = canal.name;
        new Thread(() -> {
            final Stremio.Resultado r = Stremio.fontesPara(ctx, "movie", nome, "", 0, 0);
            if (r.fontes.isEmpty()) return;
            runOnUiThread(() -> {
                if (isFinishing() || canal == null || !nome.equals(canal.name)) return;
                extras.clear();
                extras.addAll(r.fontes);
                extrasOrigem = extras.get(0).origem == null ? "Addon" : extras.get(0).origem;
                if (extrasStatus != null) {
                    extrasStatus.setText("Fontes extras de " + extrasOrigem + ": " + extras.size()
                            + "  ·  escolha acima para assistir por elas");
                    extrasStatus.setVisibility(View.VISIBLE);
                }
                montarVersoes();
            });
        }, "stremio-filme").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Voltou do player: o "Continuar de" muda.
        if (botoes != null) {
            montarBotoes();
            botoes.getChildAt(0).requestFocus();
        }
    }

    private List<Fonte> fontesDe(String qual) {
        if ("addon".equals(qual)) return new ArrayList<>(extras);
        List<Fonte> lista = new ArrayList<>();
        boolean temMarca = false;
        for (Fonte f : canal.fontes) {
            boolean dub = CatalogoFilmesSaimo.DUBLADO.equals(f.qualidade);
            boolean leg = CatalogoFilmesSaimo.LEGENDADO.equals(f.qualidade);
            if (dub || leg) temMarca = true;
            if (("dub".equals(qual) && dub) || ("leg".equals(qual) && leg)) lista.add(f);
        }
        // Filme sem marca de versão: todas as fontes valem como "dub".
        if (!temMarca && "dub".equals(qual)) lista.addAll(canal.fontes);
        return lista;
    }

    private void montar() {
        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);
        fundo(raiz, canal.logo, -1);

        LinearLayout coluna = new LinearLayout(this);
        coluna.setOrientation(LinearLayout.VERTICAL);
        coluna.setPadding(Tema.margemX(this), Tema.margemY(this), 0, Tema.margemY(this));
        raiz.addView(coluna, new FrameLayout.LayoutParams(dp(600), -1));

        coluna.addView(Tema.voltar(this, v -> finish()), new LinearLayout.LayoutParams(-2, -2));

        // O bloco do título fica centrado na altura que sobra.
        coluna.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));
        cabecalho(this, coluna, canal, qualidade(canal));

        botoes = new LinearLayout(this);
        LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(-2, -2);
        lpB.topMargin = dp(20);
        coluna.addView(botoes, lpB);
        montarBotoes();

        TextView tituloVersao = Tema.texto(this, "Idioma de reprodução", 14, Tema.TEXTO_2, Tema.forte(this));
        tituloVersao.setPadding(0, dp(24), 0, dp(8));
        coluna.addView(tituloVersao);
        versoes = new LinearLayout(this);
        coluna.addView(versoes);
        montarVersoes();
        extrasStatus = Tema.texto(this, "", 13, Tema.TEXTO_2, Tema.corpo(this));
        extrasStatus.setVisibility(View.GONE);
        extrasStatus.setPadding(0, dp(10), 0, 0);
        coluna.addView(extrasStatus);
        coluna.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));

        coluna.addView(Tema.texto(this, "Se uma transmissão oscilar, o app troca automaticamente "
                + "para a melhor opção disponível.", 13, Tema.TEXTO_2, Tema.corpo(this)));

        setContentView(raiz);
        if (botoes.getChildCount() > 0) botoes.getChildAt(0).requestFocus();
    }

    /** Capa em tamanho grande à direita, escurecida em direção ao texto. Altura em px (-1 = tela toda). */
    static void fundo(FrameLayout tela, String capa, int altura) {
        android.content.Context ctx = tela.getContext();
        FrameLayout raiz = new FrameLayout(ctx);
        tela.addView(raiz, new FrameLayout.LayoutParams(-1, altura));
        ImageView arte = new Inicio.ArteTopo(ctx);
        raiz.addView(arte, new FrameLayout.LayoutParams(Tela.dp(ctx, 480), -1, Gravity.END));
        LogoLoader.get().carregar(LogoLoader.grande(capa), arte);
        View veu = new View(ctx);
        veu.setBackground(Tema.veu(GradientDrawable.Orientation.LEFT_RIGHT, Tema.MARINHO));
        FrameLayout.LayoutParams lv = new FrameLayout.LayoutParams(Tela.dp(ctx, 320), -1, Gravity.END);
        lv.rightMargin = Tela.dp(ctx, 162);
        raiz.addView(veu, lv);
        View veuBaixo = new View(ctx);
        veuBaixo.setBackground(Tema.veu(GradientDrawable.Orientation.BOTTOM_TOP, Tema.MARINHO));
        raiz.addView(veuBaixo, new FrameLayout.LayoutParams(-1, Tela.dp(ctx, 200), Gravity.BOTTOM));
    }

    /** Selos, título, "2026 · Drama, História · ★ 7.4" e sinopse. Vale para filme e série. */
    static void cabecalho(android.content.Context ctx, LinearLayout coluna, Channel c, String qualidade) {
        String[] f = CatalogoRemoto.ficha(c);
        LinearLayout selos = new LinearLayout(ctx);
        LinearLayout.LayoutParams vao = new LinearLayout.LayoutParams(-2, -2);
        vao.rightMargin = Tela.dp(ctx, 7);
        if (!qualidade.isEmpty()) selos.addView(Tema.selo(ctx, qualidade, Tema.TRILHO, Tema.TEXTO), vao);
        if (f != null && !f[2].isEmpty()) {
            boolean claro = !f[2].equals("16") && !f[2].equals("18");
            selos.addView(Tema.selo(ctx, idade(f[2]), corIdade(f[2]), claro ? 0xFF101010 : 0xFFFFFFFF), vao);
        }
        if (selos.getChildCount() > 0) coluna.addView(selos);

        TextView titulo = Tema.texto(ctx, Poster.semAno(c.name), 36, Tema.TEXTO, Tema.display(ctx));
        titulo.setMaxLines(2);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        titulo.setPadding(0, Tela.dp(ctx, 8), 0, Tela.dp(ctx, 5));
        coluna.addView(titulo);

        String dados = Poster.dados(c, 3);
        if (f != null) {
            try {
                double nota = Double.parseDouble(f[1].replace(',', '.'));
                if (nota > 0) dados = String.format(Locale.ROOT, "★ %.1f", nota) + (dados.isEmpty() ? "" : "  ·  " + dados);
            } catch (NumberFormatException ignorada) {
                // sem nota
            }
        }
        if (!dados.isEmpty()) coluna.addView(Tema.umaLinha(Tema.texto(ctx, dados, 15, Tema.TEXTO_2, Tema.forte(ctx))));

        TextView resumo = Tema.texto(ctx, "", 15, Tema.TEXTO, Tema.corpo(ctx));
        resumo.setMaxLines(4);
        resumo.setEllipsize(TextUtils.TruncateAt.END);
        resumo.setLineSpacing(Tela.dp(ctx, 3), 1f);
        resumo.setPadding(0, Tela.dp(ctx, 12), 0, 0);
        coluna.addView(resumo);
        CatalogoRemoto.sinopse(c, resumo);
    }

    static String idade(String c) {
        return c.equals("L") ? "Livre" : c.matches("\\d+") ? c + " anos" : c;
    }

    /** "4K", "Full HD", "HD" ou "" (não medido). */
    static String qualidade(Channel c) {
        for (Fonte f : c.fontes) {
            String u = (f.url + " " + f.qualidade).toLowerCase(Locale.ROOT);
            if (u.contains("4k") || u.contains("2160") || u.contains("uhd")) return "4K";
        }
        return porExtenso(Qualidade.selo(c.fontes, null));
    }

    static String porExtenso(String selo) {
        return "FHD".equals(selo) ? "Full HD" : selo;
    }

    /** Cores oficiais da classificação indicativa. */
    private static int corIdade(String c) {
        switch (c) {
            case "L": return 0xFF3FC75A;
            case "10": return 0xFF17A2E0;
            case "12": return 0xFFF2C200;
            case "14": return 0xFFF08A1C;
            case "16": return 0xFFC62828;
            case "18": return 0xFF000000;
            default: return Tema.TEXTO_2;
        }
    }

    private void montarBotoes() {
        botoes.removeAllViews();
        long parou = getSharedPreferences("posicoes", MODE_PRIVATE).getLong(canal.name, 0);
        if (parou > 0) {
            botao(R.drawable.ic_play, "Continuar de " + tempo(parou), true, v -> tocar(false));
            botao(R.drawable.ic_reiniciar, "Do início", false, v -> tocar(true));
        } else {
            botao(R.drawable.ic_play, "Assistir", true, v -> tocar(false));
        }
        boolean fav = Preferencias.ehFavorito(this, canal.name);
        botao(fav ? R.drawable.ic_certo : R.drawable.ic_mais, fav ? "Na minha lista" : "Minha lista", false, v -> {
            Preferencias.alternar(this, canal.name);
            montarBotoes();
            botoes.getChildAt(botoes.getChildCount() - 1).requestFocus();
        });
    }

    private void botao(int icone, String rotulo, boolean principal, View.OnClickListener acao) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(9);
        botoes.addView(Tema.botao(this, icone, rotulo, principal, acao), lp);
    }

    private void montarVersoes() {
        versoes.removeAllViews();
        addVersao("dub", "Dublado");
        addVersao("leg", "Legendado");
        if (!extras.isEmpty()) {
            // Fontes do addon Stremio entram como mais uma opção, com o nome da origem visível.
            addVersao("addon", extrasOrigem.isEmpty() ? "Addon" : extrasOrigem);
        }
    }

    private void addVersao(String qual, String nome) {
        List<Fonte> lista = fontesDe(qual);
        if (lista.isEmpty()) return;
        String q = porExtenso(Qualidade.selo(lista, null));
        boolean ativa = qual.equals(versao);
        TextView b = Tema.novoChip(this, nome + (q.isEmpty() ? "" : " · " + q), ativa);
        if (ativa) {
            Tema.icone(b, R.drawable.ic_certo, b.getTextColors(), 16);
        }
        b.setOnClickListener(v -> {
            versao = qual;
            // "addon" vale só para este filme (cada título tem o seu conjunto de fontes extras).
            if (!"addon".equals(qual)) getSharedPreferences("filmes", MODE_PRIVATE).edit().putString("versao", qual).apply();
            montarVersoes();
            for (int i = 0; i < versoes.getChildCount(); i++) {
                if (qual.equals(versoes.getChildAt(i).getTag())) versoes.getChildAt(i).requestFocus();
            }
        });
        b.setTag(qual);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        versoes.addView(b, lp);
    }

    private void tocar(boolean doInicio) {
        if (doInicio) getSharedPreferences("posicoes", MODE_PRIVATE).edit().remove(canal.name).apply();
        List<Fonte> lista = fontesDe(versao);
        if (lista.isEmpty()) lista = canal.fontes;
        Intent abrir = PlayerActivity.intentPara(this,
                new Channel(canal.name, canal.logo, canal.group, lista));
        abrir.putExtra(PlayerActivity.EXTRA_CHAVE, canal.name);
        PlayerActivity.zapLista = null;
        startActivity(abrir);
    }

    private static String tempo(long ms) {
        long s = ms / 1000;
        return s >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private int dp(int v) {
        return Tela.dp(this, v);
    }
}
