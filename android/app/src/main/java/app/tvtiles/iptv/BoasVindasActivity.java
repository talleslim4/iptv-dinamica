package app.tvtiles.iptv;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Boas-vindas do primeiro uso (serve de tutorial): sem tela de login —
 * o app já entra na lista gratuita e a conta Xtream virou opção em Ajustes.
 *
 * Em 3 passos a pessoa escolhe até 3 canais favoritos e até 3 filmes/séries
 * favoritos, pelas sugestões mais comuns ou pela busca. Isso vira a
 * "Minha lista" inicial dela. Dá para pular e refazer depois em Ajustes.
 */
public class BoasVindasActivity extends BaseActivity {

    /** Catálogo já carregado pela MainActivity (mesmo processo). */
    static List<Channel> catalogo;
    static final String EXTRA_REFAZER = "refazer";
    /** Resultado quando a pessoa pulou: a Main aplica os favoritos padrão. */
    static final int RESULTADO_PULOU = 2;

    private static final int MAXIMO = 3;
    private static final String K_FEITO = "boas_vindas_v1";

    /** Canais mais comuns: as sugestões do passo 1, nesta ordem. */
    private static final String[] SUGESTOES_CANAIS = {
            "Globo", "SBT", "Record", "Band", "RedeTV", "CazéTV", "SporTV", "Premiere",
            "ESPN", "Telecine", "HBO", "Warner", "TNT", "CNN Brasil", "GloboNews",
            "Discovery", "Cartoon Network", "Disney", "Nickelodeon", "MTV", "TV Cultura",
            "TV Brasil", "Record News", "Jovem Pan", "Combate", "Megapix", "AXN", "Sony",
    };

    private final Map<String, Channel> canaisEscolhidos = new LinkedHashMap<>();
    private final Map<String, Channel> conteudosEscolhidos = new LinkedHashMap<>();
    private List<Channel> aoVivo = new ArrayList<>();
    private List<Channel> conteudos = new ArrayList<>();
    private boolean refazer;
    private int passo;

    private FrameLayout raiz;

    static boolean jaFez(android.content.Context ctx) {
        return ctx.getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .getBoolean(K_FEITO, false);
    }

    private void marcarFeito() {
        getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE)
                .edit().putBoolean(K_FEITO, true).apply();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (catalogo == null || catalogo.isEmpty()) {
            finish();
            return;
        }
        refazer = getIntent().getBooleanExtra(EXTRA_REFAZER, false);
        for (Channel c : catalogo) {
            if (Preferencias.adulto(c)) continue;
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group)
                    || CatalogoRemoto.GRUPO_SERIES.equals(c.group)) {
                conteudos.add(c);
            } else {
                aoVivo.add(c);
            }
        }
        if (refazer) preselecionar();
        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);
        setContentView(raiz);
        mostrarBoasVindas();
    }

    /** Refazendo em Ajustes: já vem marcado o que está na Minha lista (até 3 de cada). */
    private void preselecionar() {
        java.util.Set<String> favoritos = Preferencias.conjuntoFavoritos(this);
        for (Channel c : aoVivo) {
            if (canaisEscolhidos.size() >= MAXIMO) break;
            if (favoritos.contains(Preferencias.chave(c.name))) {
                canaisEscolhidos.put(Preferencias.chave(c.name), c);
            }
        }
        for (Channel c : conteudos) {
            if (conteudosEscolhidos.size() >= MAXIMO) break;
            if (favoritos.contains(Preferencias.chave(c.name))) {
                conteudosEscolhidos.put(Preferencias.chave(c.name), c);
            }
        }
    }

    // ------------------------------------------------------------------ passos

    private LinearLayout tela(String passoTexto, String titulo, String subtitulo) {
        raiz.removeAllViews();
        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        corpo.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), dp(18));
        TextView selo = Tema.selo(this, passoTexto, Tema.ATIVO, Tema.SOBRE_ATIVO);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-2, -2);
        corpo.addView(selo, ls);
        TextView tit = Tema.texto(this, titulo, 28, Tema.TEXTO, Tema.display(this));
        tit.setPadding(0, dp(12), 0, 0);
        corpo.addView(tit);
        if (subtitulo != null && !subtitulo.isEmpty()) {
            TextView sub = Tema.texto(this, subtitulo, 15, Tema.TEXTO_2, Tema.corpo(this));
            sub.setPadding(0, dp(6), 0, 0);
            corpo.addView(sub);
        }
        raiz.addView(corpo, new FrameLayout.LayoutParams(-1, -1));
        return corpo;
    }

    private void mostrarBoasVindas() {
        passo = 0;
        raiz.removeAllViews();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean paisagem = dm.widthPixels > dm.heightPixels;

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(paisagem ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        corpo.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), dp(18));

        LinearLayout esquerda = new LinearLayout(this);
        esquerda.setOrientation(LinearLayout.VERTICAL);
        TextView selo = Tema.selo(this, "BOAS-VINDAS", Tema.ATIVO, Tema.SOBRE_ATIVO);
        esquerda.addView(selo, new LinearLayout.LayoutParams(-2, -2));
        TextView tit = Tema.texto(this, "Oi! Vamos deixar a TV do seu jeito", 30,
                Tema.TEXTO, Tema.display(this));
        tit.setPadding(0, dp(12), 0, 0);
        esquerda.addView(tit);
        TextView sub = Tema.texto(this,
                "Você já entra direto, sem conta e sem digitar nada: a lista gratuita "
                        + "vem pronta. Se um dia tiver uma conta Xtream, ela fica em "
                        + "Ajustes, como opção.\n\n"
                        + "Neste tutorial rapidinho você escolhe até 3 canais favoritos "
                        + "e até 3 filmes ou séries favoritos. Eles viram a sua "
                        + "“Minha lista” e aparecem primeiro no Início e no Ao vivo.",
                15, Tema.TEXTO_2, Tema.corpo(this));
        sub.setPadding(0, dp(8), 0, 0);
        esquerda.addView(sub);
        esquerda.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout botoes = new LinearLayout(this);
        botoes.setPadding(0, dp(18), 0, 0);
        TextView comecar = Tema.botao(this, R.drawable.ic_play, "Começar", true,
                v -> mostrarEscolha(true));
        botoes.addView(comecar);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(10);
        botoes.addView(Tema.botao(this, 0, "Pular por agora", false, v -> pular()), lp);
        esquerda.addView(botoes);

        if (paisagem) {
            corpo.addView(esquerda, new LinearLayout.LayoutParams(0, -1, 1.15f));
            LinearLayout.LayoutParams lPainel = new LinearLayout.LayoutParams(0, -1, 0.85f);
            lPainel.leftMargin = dp(28);
            corpo.addView(painelCatalogo(), lPainel);
        } else {
            corpo.addView(esquerda, new LinearLayout.LayoutParams(-1, 0, 1f));
            LinearLayout.LayoutParams lPainel = new LinearLayout.LayoutParams(-1, dp(210));
            lPainel.topMargin = dp(16);
            corpo.addView(painelCatalogo(), lPainel);
        }
        raiz.addView(corpo, new FrameLayout.LayoutParams(-1, -1));
        comecar.requestFocus();
    }

    /**
     * Lado direito das boas-vindas: um "print" do catálogo disponível — grade
     * com as capas reais dos filmes/séries em alta, com blur leve e véu azul —
     * e o ícone 3D da MINHA TV por cima, em destaque.
     */
    private FrameLayout painelCatalogo() {
        FrameLayout painel = new FrameLayout(this);
        painel.setBackground(Tema.forma(Tema.TRILHO, dp(18)));
        Tema.arredondar(painel, dp(18));

        // Grade de capas (4 x 3) com o que já veio no catálogo.
        List<Channel> capas = new ArrayList<>();
        for (Channel c : conteudos) {
            if (capas.size() >= 12) break;
            if (c.logo != null && c.logo.startsWith("http")) capas.add(c);
        }
        if (capas.size() < 12) {
            for (Channel c : aoVivo) {
                if (capas.size() >= 12) break;
                if (c.logo != null && c.logo.startsWith("http")) capas.add(c);
            }
        }
        LinearLayout grade = new LinearLayout(this);
        grade.setOrientation(LinearLayout.VERTICAL);
        for (int linha = 0; linha < 3; linha++) {
            LinearLayout fileira = new LinearLayout(this);
            for (int coluna = 0; coluna < 4; coluna++) {
                ImageView capa = new ImageView(this);
                capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
                capa.setBackgroundColor(Tema.CARTAO_ALTO);
                int indice = linha * 4 + coluna;
                if (indice < capas.size()) {
                    LogoLoader.get().carregar(capas.get(indice).logo, capa);
                }
                LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(0, -1, 1f);
                if (coluna > 0) lc.leftMargin = dp(3);
                fileira.addView(capa, lc);
            }
            LinearLayout.LayoutParams lf = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (linha > 0) lf.topMargin = dp(3);
            grade.addView(fileira, lf);
        }
        // Leve zoom para o blur não mostrar a borda da grade.
        grade.setScaleX(1.12f);
        grade.setScaleY(1.12f);
        if (Build.VERSION.SDK_INT >= 31) {
            grade.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                    dp(7), dp(7), android.graphics.Shader.TileMode.CLAMP));
        }
        painel.addView(grade, new FrameLayout.LayoutParams(-1, -1));

        // Véu azul por cima do print (também disfarça a falta de blur no Android antigo).
        View veu = new View(this);
        veu.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x2E051037, 0x59051037, 0x8C051037}));
        painel.addView(veu, new FrameLayout.LayoutParams(-1, -1));

        // Ícone 3D da MINHA TV em destaque, com o nome embaixo.
        LinearLayout marca = new LinearLayout(this);
        marca.setOrientation(LinearLayout.VERTICAL);
        marca.setGravity(Gravity.CENTER);
        ImageView icone = new ImageView(this);
        icone.setImageResource(R.drawable.icone_tv);
        icone.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icone.setRotation(-3f);
        if (Build.VERSION.SDK_INT >= 21) icone.setElevation(dp(14));
        marca.addView(icone, new LinearLayout.LayoutParams(dp(148), dp(148)));
        TextView nome = Tema.texto(this, "MINHA TV", 22, Tema.TEXTO, Tema.display(this));
        nome.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 21) nome.setLetterSpacing(0.16f);
        LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(-2, -2);
        ln.topMargin = dp(6);
        marca.addView(nome, ln);
        painel.addView(marca, new FrameLayout.LayoutParams(-1, -1));

        // Contorno do painel.
        View contorno = new View(this);
        contorno.setBackground(Tema.forma(this, 0, dp(18), Tema.CONTORNO, 1));
        painel.addView(contorno, new FrameLayout.LayoutParams(-1, -1));
        return painel;
    }

    private void mostrarEscolha(boolean deCanais) {
        passo = deCanais ? 1 : 2;
        final Map<String, Channel> escolhidos = deCanais ? canaisEscolhidos : conteudosEscolhidos;
        LinearLayout corpo = tela(
                deCanais ? "PASSO 1 DE 2" : "PASSO 2 DE 2",
                deCanais ? "Seus canais favoritos" : "Filmes e séries favoritos",
                deCanais
                        ? "Escolha até 3 canais que você mais assiste. Toque nas sugestões "
                                + "ou busque pelo nome."
                        : "Agora até 3 filmes ou séries que você ama. Eles ficam guardados "
                                + "na sua lista para assistir quando quiser.");

        final TextView contador = Tema.texto(this, "", 15, Tema.CIANO, Tema.forte(this));
        contador.setPadding(0, dp(10), 0, 0);
        corpo.addView(contador);

        final LinearLayout chips = new LinearLayout(this);
        chips.setPadding(0, dp(8), 0, 0);
        HorizontalScrollView rolagemChips = new HorizontalScrollView(this);
        rolagemChips.setHorizontalScrollBarEnabled(false);
        rolagemChips.addView(chips);
        corpo.addView(rolagemChips);

        EditText busca = new EditText(this);
        busca.setHint(deCanais ? "Buscar canal… (ex.: Globo, SporTV)" : "Buscar filme ou série…");
        busca.setHintTextColor(Tema.DICA);
        busca.setTextColor(Tema.TEXTO);
        busca.setTextSize(15);
        busca.setTypeface(Tema.forte(this));
        busca.setSingleLine(true);
        busca.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        busca.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        busca.setBackground(Tema.forma(this, Tema.CARTAO, Tema.raioBotao(this), Tema.CONTORNO, 1));
        busca.setPadding(dp(14), dp(10), dp(14), dp(10));
        Tema.icone(busca, R.drawable.ic_buscar,
                android.content.res.ColorStateList.valueOf(Tema.CIANO), 18);
        busca.setCompoundDrawablePadding(dp(8));
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, -2);
        lb.topMargin = dp(10);
        corpo.addView(busca, lb);

        ListView lista = new ListView(this);
        lista.setDivider(null);
        lista.setDividerHeight(dp(7));
        lista.setVerticalScrollBarEnabled(false);
        lista.setSelector(R.drawable.row_selector);
        lista.setDrawSelectorOnTop(true);
        lista.setItemsCanFocus(false);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, 0, 1f);
        ll.topMargin = dp(10);
        corpo.addView(lista, ll);

        final AdaptadorEscolha adaptador = new AdaptadorEscolha(deCanais, escolhidos);
        lista.setAdapter(adaptador);
        adaptador.mostrar(deCanais ? sugestoesCanais() : sugestoesConteudos());

        final Runnable pintar = () -> {
            contador.setText(escolhidos.size() + " de " + MAXIMO + " escolhidos"
                    + (escolhidos.size() == MAXIMO ? " — perfeito!" : ""));
            chips.removeAllViews();
            for (Channel c : escolhidos.values()) {
                TextView chip = Tema.novoChip(this, "✓ " + nomeCurto(c) + "  ✕", true);
                chip.setOnClickListener(v -> {
                    escolhidos.remove(Preferencias.chave(c.name));
                    adaptador.notifyDataSetChanged();
                    // repinta contador e chips
                    contador.post(() -> pintarChips(contador, chips, escolhidos, adaptador));
                });
                LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(-2, -2);
                lc.rightMargin = dp(8);
                chips.addView(chip, lc);
            }
        };
        pintar.run();

        lista.setOnItemClickListener((pai, v, pos, id) -> {
            Channel c = adaptador.item(pos);
            if (c == null) return;
            String chave = Preferencias.chave(c.name);
            if (escolhidos.containsKey(chave)) {
                escolhidos.remove(chave);
            } else if (escolhidos.size() >= MAXIMO) {
                Toast.makeText(this, "Até " + MAXIMO + " — desmarque um para trocar",
                        Toast.LENGTH_SHORT).show();
                return;
            } else {
                escolhidos.put(chave, c);
            }
            adaptador.notifyDataSetChanged();
            pintar.run();
        });

        busca.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int i, int a, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int i, int a, int d) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String consulta = s == null ? "" : s.toString().trim();
                if (consulta.isEmpty()) {
                    adaptador.mostrar(deCanais ? sugestoesCanais() : sugestoesConteudos());
                } else {
                    adaptador.mostrar(buscar(deCanais ? aoVivo : conteudos, consulta));
                }
            }
        });

        LinearLayout botoes = new LinearLayout(this);
        botoes.setPadding(0, dp(12), 0, 0);
        botoes.addView(Tema.botao(this, R.drawable.ic_voltar, "Voltar", false,
                v -> {
                    if (deCanais) mostrarBoasVindas();
                    else mostrarEscolha(true);
                }));
        LinearLayout.LayoutParams lpPular = new LinearLayout.LayoutParams(-2, -2);
        lpPular.leftMargin = dp(10);
        botoes.addView(Tema.botao(this, 0, "Pular esta etapa", false, v -> {
            escolhidos.clear();
            if (deCanais) mostrarEscolha(false);
            else mostrarPronto();
        }), lpPular);
        botoes.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView continuar = Tema.botao(this, 0,
                deCanais ? "Continuar" : "Ver o resumo", true,
                v -> {
                    if (deCanais) mostrarEscolha(false);
                    else mostrarPronto();
                });
        botoes.addView(continuar);
        corpo.addView(botoes);
        lista.requestFocus();
    }

    private void pintarChips(TextView contador, LinearLayout chips,
                             Map<String, Channel> escolhidos, AdaptadorEscolha adaptador) {
        contador.setText(escolhidos.size() + " de " + MAXIMO + " escolhidos");
        chips.removeAllViews();
        for (Channel c : escolhidos.values()) {
            TextView chip = Tema.novoChip(this, "✓ " + nomeCurto(c) + "  ✕", true);
            chip.setOnClickListener(v -> {
                escolhidos.remove(Preferencias.chave(c.name));
                adaptador.notifyDataSetChanged();
                pintarChips(contador, chips, escolhidos, adaptador);
            });
            LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(-2, -2);
            lc.rightMargin = dp(8);
            chips.addView(chip, lc);
        }
    }

    private void mostrarPronto() {
        passo = 3;
        StringBuilder resumo = new StringBuilder();
        if (!canaisEscolhidos.isEmpty()) {
            resumo.append("Canais: ");
            resumo.append(juntar(canaisEscolhidos));
            resumo.append("\n");
        }
        if (!conteudosEscolhidos.isEmpty()) {
            resumo.append("Filmes e séries: ");
            resumo.append(juntar(conteudosEscolhidos));
            resumo.append("\n");
        }
        if (resumo.length() == 0) {
            resumo.append("Você não escolheu nada agora — sem problema. "
                    + "Segure OK em qualquer canal, filme ou série para guardar na sua lista.\n");
        }
        resumo.append("\nDicas rápidas:\n"
                + "• Segure OK num título para guardar ou tirar da Minha lista.\n"
                + "• Filme, temporada de série e novelinha dá para baixar e assistir offline.\n"
                + "• A busca acha canais, filmes, séries e novelinhas.\n"
                + "• Conta Xtream (opcional) e este assistente ficam em Ajustes.");

        LinearLayout corpo = tela("PRONTO!", "Sua lista está montada", resumo.toString());
        corpo.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout botoes = new LinearLayout(this);
        botoes.setPadding(0, dp(18), 0, 0);
        TextView salvar = Tema.botao(this, R.drawable.ic_certo, "Salvar e entrar", true,
                v -> salvar());
        botoes.addView(salvar);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(10);
        botoes.addView(Tema.botao(this, R.drawable.ic_voltar, "Ajustar escolhas", false,
                v -> mostrarEscolha(true)), lp);
        corpo.addView(botoes);
        salvar.requestFocus();
    }

    private String juntar(Map<String, Channel> escolhidos) {
        StringBuilder sb = new StringBuilder();
        for (Channel c : escolhidos.values()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(nomeCurto(c));
        }
        return sb.toString();
    }

    private void salvar() {
        List<String> favoritos = new ArrayList<>();
        for (Channel c : canaisEscolhidos.values()) favoritos.add(Preferencias.chave(c.name));
        for (Channel c : conteudosEscolhidos.values()) favoritos.add(Preferencias.chave(c.name));
        if (refazer && favoritos.isEmpty()) {
            // Refazer e salvar vazio não apaga a lista que a pessoa já tinha.
            marcarFeito();
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        Preferencias.definirFavoritos(this, favoritos);
        Preferencias.marcarFavoritosIniciaisFeitos(this);
        marcarFeito();
        setResult(RESULT_OK);
        finish();
    }

    private void pular() {
        marcarFeito();
        setResult(RESULTADO_PULOU);
        finish();
    }

    @Override
    public void onBackPressed() {
        if (passo == 1) mostrarBoasVindas();
        else if (passo == 2) mostrarEscolha(true);
        else if (passo == 3) mostrarEscolha(false);
        else pular();
    }

    // --------------------------------------------------------------- sugestões

    /** Os canais comuns que existem nesta lista, um por nome (a melhor fonte). */
    private List<Channel> sugestoesCanais() {
        List<Channel> saida = new ArrayList<>();
        java.util.Set<String> usados = new java.util.HashSet<>();
        for (String sugestao : SUGESTOES_CANAIS) {
            Channel melhor = null;
            String alvo = Novelinhas.normalizar(sugestao);
            for (Channel c : aoVivo) {
                String nome = Novelinhas.normalizar(nomeCurto(c));
                if (!nome.equals(alvo) && !nome.startsWith(alvo + " ")) continue;
                if (usados.contains(Preferencias.chave(c.name))) continue;
                if (melhor == null || pontos(c) > pontos(melhor)) melhor = c;
            }
            if (melhor != null) {
                saida.add(melhor);
                usados.add(Preferencias.chave(melhor.name));
            }
        }
        return saida;
    }

    private int pontos(Channel c) {
        int p = c.fontes.size();
        String nome = c.name.toLowerCase(Locale.ROOT);
        if (nome.contains("1080")) p += 4;
        else if (nome.contains("720")) p += 2;
        if (Guia.temGuia(c)) p += 3;
        return p;
    }

    /** Em alta: os primeiros do catálogo (já vem por popularidade), filme e série misturados. */
    private List<Channel> sugestoesConteudos() {
        List<Channel> filmes = new ArrayList<>();
        List<Channel> series = new ArrayList<>();
        for (Channel c : conteudos) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group) && filmes.size() < 8) filmes.add(c);
            if (CatalogoRemoto.GRUPO_SERIES.equals(c.group) && series.size() < 8) series.add(c);
            if (filmes.size() >= 8 && series.size() >= 8) break;
        }
        List<Channel> saida = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            if (i < filmes.size()) saida.add(filmes.get(i));
            if (i < series.size()) saida.add(series.get(i));
        }
        return saida;
    }

    private List<Channel> buscar(List<Channel> base, String consulta) {
        String[] termos = Novelinhas.normalizar(consulta).split(" ");
        List<Channel> saida = new ArrayList<>();
        java.util.Set<String> vistos = new java.util.HashSet<>();
        for (Channel c : base) {
            String nome = Novelinhas.normalizar(c.name);
            boolean ok = true;
            for (String termo : termos) {
                if (!termo.isEmpty() && !nome.contains(termo)) {
                    ok = false;
                    break;
                }
            }
            if (!ok) continue;
            if (!vistos.add(Preferencias.chave(c.name))) continue;
            saida.add(c);
            if (saida.size() >= 40) break;
        }
        return saida;
    }

    private static String nomeCurto(Channel c) {
        return c.name.replaceAll("\\s*\\([^)]*\\)\\s*$", "").trim();
    }

    private int dp(int valor) {
        return Tela.dp(this, valor);
    }

    private final class AdaptadorEscolha extends BaseAdapter {
        private final boolean deCanais;
        private final Map<String, Channel> escolhidos;
        private List<Channel> itens = new ArrayList<>();

        AdaptadorEscolha(boolean deCanais, Map<String, Channel> escolhidos) {
            this.deCanais = deCanais;
            this.escolhidos = escolhidos;
        }

        void mostrar(List<Channel> novos) {
            itens = novos;
            notifyDataSetChanged();
        }

        Channel item(int pos) {
            return pos >= 0 && pos < itens.size() ? itens.get(pos) : null;
        }

        @Override
        public int getCount() {
            return itens.size();
        }

        @Override
        public Object getItem(int pos) {
            return item(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            LinearLayout linha;
            if (reuso instanceof LinearLayout) {
                linha = (LinearLayout) reuso;
            } else {
                linha = new LinearLayout(BoasVindasActivity.this);
                linha.setOrientation(LinearLayout.HORIZONTAL);
                linha.setGravity(Gravity.CENTER_VERTICAL);
                linha.setPadding(dp(10), dp(7), dp(16), dp(7));
                linha.setBackground(Tema.cartao(BoasVindasActivity.this));
                ImageView capa = new ImageView(BoasVindasActivity.this);
                capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
                capa.setBackground(Tema.forma(Tema.TRILHO, dp(8)));
                Tema.arredondar(capa, dp(8));
                linha.addView(capa, new LinearLayout.LayoutParams(
                        deCanais ? dp(64) : dp(46), deCanais ? dp(40) : dp(64)));
                LinearLayout meio = new LinearLayout(BoasVindasActivity.this);
                meio.setOrientation(LinearLayout.VERTICAL);
                meio.setPadding(dp(14), 0, dp(12), 0);
                TextView tit = Tema.texto(BoasVindasActivity.this, "", 16, Tema.TEXTO,
                        Tema.forte(BoasVindasActivity.this));
                tit.setMaxLines(1);
                tit.setEllipsize(TextUtils.TruncateAt.END);
                meio.addView(tit);
                TextView sub = Tema.texto(BoasVindasActivity.this, "", 13, Tema.TEXTO_2,
                        Tema.corpo(BoasVindasActivity.this));
                sub.setMaxLines(1);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                meio.addView(sub);
                linha.addView(meio, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView marca = Tema.texto(BoasVindasActivity.this, "", 20, Tema.CIANO,
                        Tema.forte(BoasVindasActivity.this));
                marca.setGravity(Gravity.CENTER);
                linha.addView(marca, new LinearLayout.LayoutParams(dp(42), -2));
            }
            Channel c = item(pos);
            if (c == null) return linha;
            ImageView capa = (ImageView) linha.getChildAt(0);
            LinearLayout meio = (LinearLayout) linha.getChildAt(1);
            TextView tit = (TextView) meio.getChildAt(0);
            TextView sub = (TextView) meio.getChildAt(1);
            TextView marca = (TextView) linha.getChildAt(2);
            boolean escolhido = escolhidos.containsKey(Preferencias.chave(c.name));
            tit.setText(deCanais ? nomeCurto(c) : Poster.semAno(c.name));
            if (deCanais) {
                sub.setText(Sections.categoria(c));
            } else {
                String tipo = CatalogoRemoto.GRUPO_SERIES.equals(c.group) ? "Série" : "Filme";
                String dados = Poster.dados(c, 2);
                sub.setText(tipo + (dados.isEmpty() ? "" : "  ·  " + dados));
            }
            marca.setText(escolhido ? "✓" : "＋");
            marca.setTextColor(escolhido ? Tema.CIANO : Tema.TEXTO_2);
            if (c.logo != null && c.logo.startsWith("http")) {
                LogoLoader.get().carregar(c.logo, capa);
            } else {
                capa.setImageDrawable(null);
            }
            return linha;
        }
    }
}
