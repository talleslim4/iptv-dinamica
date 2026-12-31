package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Canais TV — seções à esquerda, canais à direita.
 *
 * Base: a playlist embutida (assets/canais.m3u, curada pelo usuário).
 * Extra: todas as listas da internet baixadas pelo CatalogoRemoto (Saimo,
 *        canais-m3u, Ramys, iptv-org, iptv-com e Free-TV), mescladas num único
 *        catálogo por nome de canal. Cada canal guarda TODAS as fontes
 *        encontradas, e o player escolhe a melhor na hora de abrir.
 *        Ordem: um catalogo.txt em getExternalFilesDir() (teste manual) vence
 *        tudo; depois as listas da internet (cada uma com cache de 6h) e, sem
 *        rede nem cache, o catalogo.txt embutido nos assets.
 */
public class MainActivity extends BaseActivity {

    private static final String CATALOGO_ASSET = "catalogo.txt";

    /**
     * Teto de espelhos por canal. Com todas as listas juntas um canal popular
     * chega a dezenas de fontes; guardar todas deixaria a memória alta sem
     * ganho — 24 já dá muita chance de failover.
     */
    private static final int LIMITE_FONTES = 24;

    /** Qualidade no nome: "1080p", "FHD", "H.265"… some antes de comparar. */
    private static final Pattern QUALIDADE_NO_NOME = Pattern.compile(
            "(?i)\\b(fhd|uhd|4k|8k|hd|sd|h\\.?265|h\\.?264|hevc|avc|1080[pi]?|720[pi]?|576[pi]?|480[pi]?|360[pi]?|240[pi]?)\\b");
    private static final Pattern GRUPO_ENTRE_COLCHETES = Pattern.compile("[\\[(]([^)\\]]*)[\\])]");
    private static final Set<String> ESTADOS = new HashSet<>(Arrays.asList(
            "ac", "al", "ap", "am", "ba", "ce", "df", "es", "go", "ma", "mt", "ms",
            "mg", "pa", "pb", "pr", "pe", "pi", "rj", "rn", "rs", "ro", "rr", "sc",
            "sp", "se", "to"));

    private ListView listaSecoes;
    private ListView listaCanais;
    /** Grade de capas da seção de filmes; fica no lugar da lista de canais. */
    private GridView gradeFilmes;
    /** Tela Início do esboço: fileiras horizontais (Continuar assistindo, Ao vivo, Filmes...). */
    private android.widget.ScrollView telaInicio;
    private List<Section> inicioMontadoPara;
    /** "Ao vivo": abas de categoria e grade Agora / A seguir. */
    private GradeAoVivo gradeAoVivo;
    private Section aoVivoMontado;
    /** Filmes, Séries, Infantil e Minha lista em fileiras. */
    private android.widget.ScrollView telaPrateleira;
    private Section prateleiraMontada;
    /** Ajustes na mesma tela (rail continua disponível). */
    private android.widget.ScrollView telaAjustes;
    private android.widget.Button botaoCentral;
    /** "Todos de A a Z": índice de letras em cima da grade de capas. */
    private LinearLayout painelAZ;
    private LinearLayout letrasAZ;
    private TextView tituloAZ;
    private Section azAberto;
    private TextView status;
    private volatile List<Section> secoes;
    private List<Evento> eventos;
    private final List<Channel> todos = new ArrayList<>();
    /** Cópia da última lista visível, usada pela tela de busca. */
    private static List<Channel> visiveisParaBusca = new ArrayList<>();
    private SharedPreferences prefs;
    private String origemAtual = "";
    private String origemExtras = "";
    private int secaoAtual = 0;
    private Loader carregador;
    private final Handler principal = new Handler(Looper.getMainLooper());
    private Runnable pendenteSecao;

    /** KidsActivity responde true: só infantis, desenhos e animes, sem adultos. */
    protected boolean modoKids() {
        return false;
    }

    /** FilmesActivity responde true: abre direto na grade de filmes e séries. */
    protected boolean modoFilmes() {
        return false;
    }

    private boolean filmesPosicionado;

    /** Onde o foco começa: nas seções; no Kids, direto nos canais. */
    private void focarInicio() {
        if (modoKids()) {
            gradeFilmes.requestFocus();
        } else {
            listaSecoes.requestFocus();
            listaSecoes.setSelection(secaoAtual);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Capacidade.iniciar(this);

        prefs = getSharedPreferences(LoginActivity.PREFS, MODE_PRIVATE);
        if (!prefs.contains(LoginActivity.K_MODO)) {
            // Primeiro uso entra direto na lista gratuita, sem tela de login.
            // A conta Xtream continua disponível em Ajustes (e na tecla MENU).
            prefs.edit().putString(LoginActivity.K_MODO, LoginActivity.MODO_GRATIS).apply();
        }
        Downloads.retomarPendentes(this);

        procurarAtualizacao();
        Sections.mostrar4k = Atualizacoes.tela4k(this);
        canalPendente = getIntent().getStringExtra(EXTRA_ABRIR_CANAL);

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.HORIZONTAL);

        listaSecoes = new ListView(this) {
            @Override
            protected void onFocusChanged(boolean ganhou, int direcao, android.graphics.Rect anterior) {
                // Sem o retângulo de origem, ◀ volta ao item ativo; com ele o ListView pularia
                // para o item na mesma altura do botão (do banner, caía em "Ajustes").
                super.onFocusChanged(ganhou, direcao, null);
            }
        };
        listaSecoes.setDivider(null);
        listaSecoes.setDividerHeight(0);
        listaSecoes.setVerticalScrollBarEnabled(false);
        listaSecoes.setPadding(Tela.dp(this, 12), 0, Tela.dp(this, 12), 0);
        listaSecoes.setSelector(new android.graphics.drawable.ColorDrawable(0));
        listaSecoes.setOnFocusChangeListener((v, foco) -> {
            if (listaSecoes.getAdapter() != null) ((SectionAdapter) listaSecoes.getAdapter()).focar(foco);
        });
        listaSecoes.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) principal.post(() -> {
                if (listaSecoes.getAdapter() != null) {
                    ((SectionAdapter) listaSecoes.getAdapter()).altura(listaSecoes.getHeight());
                }
            });
        });
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(Tema.RAIL);
        menu.addView(SectionAdapter.marca(this));
        LinearLayout.LayoutParams lpMenu = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lpMenu.bottomMargin = Tema.margemY(this);
        menu.addView(listaSecoes, lpMenu);
        corpo.addView(menu, new LinearLayout.LayoutParams(
                Tela.dp(this, SectionAdapter.LARGURA_DP), ViewGroup.LayoutParams.MATCH_PARENT));

        View divisoria = new View(this);
        divisoria.setBackgroundColor(Tema.CONTORNO);
        corpo.addView(divisoria, new LinearLayout.LayoutParams(
                Tela.dp(this, 1),
                ViewGroup.LayoutParams.MATCH_PARENT));

        listaCanais = new ListView(this);
        listaCanais.setBackgroundColor(Tema.MARINHO);
        listaCanais.setDivider(null);
        listaCanais.setDividerHeight(0);
        listaCanais.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), Tema.margemY(this));
        listaCanais.setClipToPadding(false);
        listaCanais.setSelector(R.drawable.row_selector);

        gradeFilmes = new GridView(this);
        gradeFilmes.setBackgroundColor(Tema.MARINHO);
        gradeFilmes.setColumnWidth(Tela.dp(this, Poster.LARGURA_DP));
        gradeFilmes.setNumColumns(GridView.AUTO_FIT);
        gradeFilmes.setStretchMode(GridView.STRETCH_SPACING);
        gradeFilmes.setVerticalSpacing(Tela.dp(this, 15));
        gradeFilmes.setGravity(Gravity.CENTER_HORIZONTAL);
        gradeFilmes.setPadding(Tema.margemX(this), Tela.dp(this, 9), Tema.margemX(this), Tema.margemY(this));
        gradeFilmes.setClipToPadding(false);
        gradeFilmes.setSelector(R.drawable.row_selector);
        gradeFilmes.setDrawSelectorOnTop(true);
        FrameLayout direita = new FrameLayout(this);
        direita.addView(listaCanais, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        telaInicio = new android.widget.ScrollView(this);
        telaInicio.setBackgroundColor(Tema.MARINHO);
        telaInicio.setVisibility(View.GONE);
        telaInicio.setVerticalScrollBarEnabled(false);
        telaInicio.setFillViewport(true);
        direita.addView(telaInicio, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        painelAZ = new LinearLayout(this);
        painelAZ.setOrientation(LinearLayout.VERTICAL);
        painelAZ.setBackgroundColor(Tema.MARINHO);
        android.widget.HorizontalScrollView rolaLetras = new android.widget.HorizontalScrollView(this);
        rolaLetras.setHorizontalScrollBarEnabled(false);
        letrasAZ = new LinearLayout(this);
        letrasAZ.setPadding(Tema.margemX(this), 0, Tema.margemX(this), 0);
        rolaLetras.addView(letrasAZ);
        tituloAZ = Tema.umaLinha(Tema.texto(this, "", 26, Tema.TEXTO, Tema.display(this)));
        tituloAZ.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), Tela.dp(this, 9));
        painelAZ.addView(tituloAZ);
        painelAZ.addView(rolaLetras);
        gradeFilmes.setVisibility(View.VISIBLE);
        painelAZ.addView(gradeFilmes, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        painelAZ.setVisibility(View.GONE);
        direita.addView(painelAZ, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        gradeAoVivo = new GradeAoVivo(this, new GradeAoVivo.Ouvinte() {
            @Override
            public void abrir(Channel canal) {
                abrirCanal(canal);
            }

            @Override
            public void alternarFavorito(Channel canal) {
                MainActivity.this.alternarFavorito(canal);
            }
        });
        gradeAoVivo.setVisibility(View.GONE);
        direita.addView(gradeAoVivo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        telaPrateleira = new android.widget.ScrollView(this);
        telaPrateleira.setBackgroundColor(Tema.MARINHO);
        telaPrateleira.setVerticalScrollBarEnabled(false);
        telaPrateleira.setVisibility(View.GONE);
        telaPrateleira.setFillViewport(true);
        direita.addView(telaPrateleira, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        montarTelaAjustes();
        direita.addView(telaAjustes, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        corpo.addView(direita, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        raiz.addView(corpo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        status.setTypeface(Tema.forte(this));
        status.setTextColor(Tema.TEXTO);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Tela.dp(this, 32), Tela.dp(this, 24), Tela.dp(this, 32), Tela.dp(this, 24));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        raiz.addView(status, lp);

        setContentView(raiz);
        carregador = new Loader(this, "Carregando canais, filmes e séries...");
        raiz.addView(carregador, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        listaSecoes.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> pai, View view, int posicao, long id) {
                // Só mostra o conteúdo: abrir telas no simples deslocar do foco
                // seria armadilha para quem navega no controle.
                if (Loader.aparelhoFraco()) {
                    // Stick fraco: monta só quando o foco parar, não a cada
                    // item que o controle atravessa.
                    principal.removeCallbacks(pendenteSecao);
                    pendenteSecao = () -> mostrarSecao(posicao, false);
                    principal.postDelayed(pendenteSecao, 220);
                } else {
                    mostrarSecao(posicao, false);
                }
                if (listaSecoes.getAdapter() instanceof SectionAdapter) {
                    ((SectionAdapter) listaSecoes.getAdapter()).selecionar(posicao);
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> pai) {
                // mantém a seção atual
            }
        });

        listaSecoes.setOnItemClickListener((pai, view, posicao, id) -> {
            // No toque o ListView nao dispara onItemSelected: atualiza o item ativo do rail aqui.
            if (listaSecoes.getAdapter() instanceof SectionAdapter) {
                ((SectionAdapter) listaSecoes.getAdapter()).selecionar(posicao);
            }
            mostrarSecao(posicao, true);
            Section secao = secoes.get(posicao);
            if (secao.esInicio) {
                telaInicio.requestFocus(View.FOCUS_RIGHT);
            } else if (secao.esAoVivo) {
                gradeAoVivo.focarLista();
            } else if (secao.esPrateleira) {
                telaPrateleira.requestFocus(View.FOCUS_RIGHT);
            } else if (secao.esGrade) {
                gradeFilmes.requestFocus();
            } else if (secao.esAjustes) {
                if (botaoCentral != null) botaoCentral.requestFocus();
            } else if (!secao.esBusca && !secao.esNovelinhas && !secao.esDownloads) {
                listaCanais.requestFocus();
            }
        });

        gradeFilmes.setOnItemClickListener((pai, view, posicao, id) ->
                abrirCanal((Channel) gradeFilmes.getAdapter().getItem(posicao)));
        gradeFilmes.setOnItemLongClickListener((pai, view, posicao, id) -> {
            alternarFavorito((Channel) gradeFilmes.getAdapter().getItem(posicao));
            return true;
        });

        listaCanais.setOnItemClickListener((pai, view, posicao, id) -> {
            Object item = listaCanais.getAdapter().getItem(posicao);
            if (item instanceof Channel) {
                abrirCanal((Channel) item);
            } else if (item instanceof Evento) {
                // A agenda mostra jogos, não canais: OK só detalha o jogo.
                Evento jogo = (Evento) item;
                android.widget.Toast.makeText(this, jogo.liga + " · " + jogo.dia() + " "
                        + jogo.hora() + "\n" + jogo.confronto()
                        + "\nProcure o canal em Esportes ou na busca.",
                        android.widget.Toast.LENGTH_LONG).show();
            }
        });

        // Toque longo no OK marca/desmarca favorito.
        listaCanais.setOnItemLongClickListener((pai, view, posicao, id) -> {
            Object item = listaCanais.getAdapter().getItem(posicao);
            if (!(item instanceof Channel)) {
                return false; // jogo da agenda: não vira favorito
            }
            alternarFavorito((Channel) item);
            return true;
        });

        carregar();
        atualizarGuia();

        // Página para mandar lista pelo navegador (celular/PC na mesma rede).
        ListaRede.iniciar(this, () -> principal.post(() -> {
            if (!isFinishing()) {
                android.widget.Toast.makeText(this, "Lista nova recebida pela rede",
                        android.widget.Toast.LENGTH_LONG).show();
                carregar();
            }
        }));
    }

    @Override
    protected void onDestroy() {
        // O servidor continua de pé enquanto o app estiver na memória (a tela de
        // canais pode ser fechada pelo Android ao sair); só para de avisar esta tela.
        ListaRede.soltarOuvinte();
        super.onDestroy();
    }

    /**
     * Filme com as duas versões: pergunta, com a preferida (padrão: dublado em português) em
     * primeiro e já focada. A legenda dos "legendados" vem gravada no vídeo; sem legenda = dublado.
     * A escolha vira a nova preferência.
     */
    private void abrirCanal(Channel canal) {
        if (!canal.fontes.isEmpty() && canal.url().startsWith(CatalogoRemoto.PREFIXO_SERIE)) {
            Intent serie = new Intent(this, SerieActivity.class);
            serie.putExtra(SerieActivity.EXTRA_MARCA, canal.url());
            serie.putExtra(SerieActivity.EXTRA_CAPA, canal.logo);
            serie.putExtra(SerieActivity.EXTRA_NOME, canal.name);
            startActivity(serie);
            return;
        }
        if (CatalogoRemoto.GRUPO_FILMES.equals(canal.group)) {
            FilmeActivity.filme = canal;
            startActivity(new Intent(this, FilmeActivity.class));
            return;
        }
        java.util.List<Fonte> dub = new java.util.ArrayList<>();
        java.util.List<Fonte> leg = new java.util.ArrayList<>();
        for (Fonte f : canal.fontes) {
            if (CatalogoFilmesSaimo.DUBLADO.equals(f.qualidade)) dub.add(f);
            else if (CatalogoFilmesSaimo.LEGENDADO.equals(f.qualidade)) leg.add(f);
        }
        if (dub.isEmpty() || leg.isEmpty()) {
            tocarCanal(canal);
            return;
        }
        android.content.SharedPreferences prefs = getSharedPreferences("filmes", MODE_PRIVATE);
        boolean legPrimeiro = "leg".equals(prefs.getString("versao", "dub"));
        String[] opcoes = legPrimeiro
                ? new String[]{"Legendado (português)", "Dublado em português"}
                : new String[]{"Dublado em português", "Legendado (português)"};
        new android.app.AlertDialog.Builder(this)
                .setTitle(canal.name)
                .setItems(opcoes, (dialogo, qual) -> {
                    boolean querDub = opcoes[qual].startsWith("Dublado");
                    prefs.edit().putString("versao", querDub ? "dub" : "leg").apply();
                    java.util.List<Fonte> ordem = new java.util.ArrayList<>(querDub ? dub : leg);
                    tocarCanal(new Channel(canal.name, canal.logo, canal.group, ordem));
                })
                .show();
    }

    private void tocarCanal(Channel canal) {
        Intent abrir = PlayerActivity.intentPara(this, canal);
        prepararZapping(canal);
        if (CatalogoRemoto.GRUPO_FILMES.equals(canal.group)) {
            abrir.putExtra(PlayerActivity.EXTRA_CHAVE, canal.name);
        } else if (!CatalogoRemoto.GRUPO_SERIES.equals(canal.group)) {
            // Canal ao vivo: registra como "último canal" para o card do launcher.
            Inicio.lembrarAoVivo(this, canal.name, canal.logo);
        }
        startActivity(abrir);
    }

    /** Deep-link do launcher: abre e toca o canal ao vivo com este nome (card "Canal ao vivo"). */
    public static final String EXTRA_ABRIR_CANAL = "abrir_canal";
    private String canalPendente;

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        canalPendente = intent.getStringExtra(EXTRA_ABRIR_CANAL);
        abrirCanalPendente();
    }

    /** Se há um canal pendente (deep-link) e o catálogo já carregou, toca-o. */
    private void abrirCanalPendente() {
        abrirCanalPendente(true);
    }

    private void abrirCanalPendente(boolean listaCompleta) {
        android.util.Log.i("CanaisTV", "abrirCanalPendente: pend=" + canalPendente + " todos=" + todos.size());
        if (canalPendente == null || canalPendente.isEmpty() || todos.isEmpty()) return;
        Channel achado = null;
        for (Channel c : todos) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group)) continue;
            if (canalPendente.equals(c.name)) {
                achado = c;
                break;
            }
            // Os atalhos pedem "CNN Brasil"; na lista pode estar "CNN Brasil (1080p)".
            if (achado == null && canalPendente.equalsIgnoreCase(GradeAoVivo.nomeLimpo(c.name))) achado = c;
        }
        if (achado != null) {
            canalPendente = null;
            tocarCanal(achado);
        } else if (listaCompleta) {
            canalPendente = null; // saiu da lista: desiste, fica na grade.
        }
    }

    /**
     * ▲ ▼ no player andam pela lista de onde o canal saiu (a seção aberta; no Início,
     * os favoritos). Filmes e séries não entram.
     */
    private void prepararZapping(Channel canal) {
        PlayerActivity.zapLista = null;
        PlayerActivity.zapPos = -1;
        if (CatalogoRemoto.GRUPO_FILMES.equals(canal.group) || secoes == null) return;
        List<Channel> origem = null;
        if (secaoAtual >= 0 && secaoAtual < secoes.size() && secoes.get(secaoAtual).esAoVivo
                && gradeAoVivo.listaAtual().contains(canal)) {
            origem = gradeAoVivo.listaAtual();
        } else if (secaoAtual >= 0 && secaoAtual < secoes.size() && secoes.get(secaoAtual).canais.contains(canal)) {
            origem = secoes.get(secaoAtual).canais;
        } else {
            for (Section s : secoes) {
                if (s.titulo.startsWith("★") && s.canais.contains(canal)) origem = s.canais;
            }
        }
        if (origem == null) return;
        List<Channel> aoVivo = new ArrayList<>();
        for (Channel c : origem) {
            if (!CatalogoRemoto.GRUPO_FILMES.equals(c.group) && !CatalogoRemoto.GRUPO_SERIES.equals(c.group)) {
                aoVivo.add(c);
            }
        }
        int pos = aoVivo.indexOf(canal);
        if (pos < 0 || aoVivo.size() < 2) return;
        PlayerActivity.zapLista = aoVivo;
        PlayerActivity.zapPos = pos;
    }

    private void carregar() {
        if (Loader.aparelhoFraco()) {
            status.setText("Carregando...");
            status.setVisibility(View.VISIBLE);
        } else {
            status.setVisibility(View.GONE);
        }
        if (carregador != null) {
            carregador.mensagem("Carregando canais, filmes e séries...");
            carregador.mostrar();
        }

        final String servidor = prefs.getString(LoginActivity.K_SERVIDOR, "");
        final String usuario = prefs.getString(LoginActivity.K_USUARIO, "");
        final String senha = prefs.getString(LoginActivity.K_SENHA, "");
        final boolean usarConta = LoginActivity.MODO_CONTA.equals(
                prefs.getString(LoginActivity.K_MODO, "")) && !servidor.isEmpty() && !usuario.isEmpty();

        new Thread(() -> {
            // Mostra já a lista montada da última vez (~1 s) e remonta a
            // completa aqui atrás, com prioridade baixa (~20 s no processador da TV).
            boolean mostrouCopia = false;
            if (!usarConta) {
                ListaPronta.Conteudo copia = ListaPronta.carregar(MainActivity.this);
                if (copia != null && !copia.canais.isEmpty()) {
                    Compatibilidade.filtrar(copia.canais, Compatibilidade.incompativeis(MainActivity.this));
                    mostrouCopia = true;
                    final int quandoCopia = montagens;
                    final Montagem prontaCopia = calcular(copia.canais);
                    principal.post(() -> {
                        todos.clear();
                        todos.addAll(copia.canais);
                        origemAtual = copia.origem;
                        secaoAtual = 0;
                        aplicarSeAtual(prontaCopia, quandoCopia);
                        focarInicio();
                        abrirCanalPendente(false); // sem esperar a lista completa
                    });
                    Thread.currentThread().setPriority(Thread.MIN_PRIORITY);
                }
            }
            if (!mostrouCopia && !usarConta) {
                // Primeira abertura (stick novo/sem cópia): entra já com a
                // lista embutida; catálogos da internet atualizam atrás.
                try {
                    List<Channel> embutida = mesclar(
                            M3uParser.parse(lerDeAsset("canais.m3u")),
                            CatalogoSaimo.parse(lerDeAsset(CATALOGO_ASSET)));
                    if (!embutida.isEmpty()) {
                        mostrouCopia = true;
                        final int quandoEmbutida = montagens;
                        final Montagem prontaEmbutida = calcular(embutida);
                        principal.post(() -> {
                            todos.clear();
                            todos.addAll(embutida);
                            origemAtual = "lista embutida";
                            secaoAtual = 0;
                            aplicarSeAtual(prontaEmbutida, quandoEmbutida);
                            focarInicio();
                        });
                        Thread.currentThread().setPriority(Thread.MIN_PRIORITY);
                    }
                } catch (Exception ignorada) {
                }
            }
            final boolean atualizacao = mostrouCopia;

            // Filmes e séries em paralelo com os canais: as seções não
            // ficam esperando a lista de canais terminar.
            final List<Channel>[] caixaFilmes = new List[1];
            final List<Channel>[] caixaSeries = new List[1];
            Thread fioFilmes = new Thread(() -> {
                try {
                    caixaFilmes[0] = CatalogoRemoto.carregarFilmes(MainActivity.this);
                } catch (Throwable e) {
                    caixaFilmes[0] = new ArrayList<>();
                }
            }, "filmes");
            Thread fioSeries = new Thread(() -> {
                try {
                    caixaSeries[0] = CatalogoRemoto.carregarSeries(MainActivity.this);
                } catch (Throwable e) {
                    caixaSeries[0] = new ArrayList<>();
                }
            }, "series");
            boolean aparelhoFraco = Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024;
            if (!aparelhoFraco) {
                fioFilmes.start();
                fioSeries.start();
            }

            List<Channel> juntos = new ArrayList<>();
            String origem = "";

            // 1º caminho: a conta Xtream, que já traz canais, logos e categorias.
            try {
                if (usarConta) {
                    juntos = Xtream.canais(servidor, usuario, senha);
                    origem = "conta";
                }
            } catch (Exception e) {
                juntos = new ArrayList<>();
                origem = "conta indisponível";
            }

            // 2º caminho: a lista embutida (offline / provedor fora do ar).
            if (juntos.isEmpty()) {
                List<Channel> base;
                String daBase = "lista embutida";
                try {
                    File local = new File(getExternalFilesDir(null), "canais.m3u");
                    if (local.exists()) {
                        base = M3uParser.parse(ler(new FileInputStream(local)));
                        daBase = "canais.m3u local";
                    } else {
                        base = M3uParser.parse(lerDeAsset("canais.m3u"));
                    }
                } catch (Exception e) {
                    base = new ArrayList<>();
                }

                List<Channel> extras;
                String dasExtras = "catálogo embutido";
                try {
                    extras = catalogosExtras();
                    dasExtras = origemExtras;
                } catch (Exception e) {
                    extras = new ArrayList<>();
                }

                // Lista enviada pelo navegador vem antes de tudo.
                List<Channel> enviada = new ArrayList<>(ListaRede.canais(MainActivity.this));
                if (!enviada.isEmpty()) {
                    enviada.addAll(base);
                    base = enviada;
                    daBase = "lista enviada + " + daBase;
                }

                juntos = mesclar(base, extras);
                int totalFontes = 0;
                for (Channel canal : juntos) {
                    totalFontes += canal.fontes.size();
                }
                origem = daBase + " + " + dasExtras + " · " + totalFontes + " fontes";
                if (usarConta) {
                    origem = "conta fora · " + origem;
                }
            }

            // Fontes extras das listas públicas (reserva + canais Descobertos), sem tocar na lista.
            try {
                List<Channel> descobertos = Extras.aplicar(MainActivity.this, juntos);
                if (!descobertos.isEmpty()) {
                    juntos.addAll(descobertos);
                    origem += " + descobertos(" + descobertos.size() + ")";
                }
            } catch (Exception e) {
                android.util.Log.w("CanaisTV", "falha ao aplicar extras: " + e);
            }

            // Anexa filmes e séries (carregados em paralelo, acima)
            try {
                if (aparelhoFraco) fioFilmes.start();
                fioFilmes.join(60000);
                List<Channel> filmes = caixaFilmes[0];
                if (filmes != null && !filmes.isEmpty()) {
                    juntos.addAll(filmes);
                    origem += " + filmes(" + filmes.size() + ")";
                }
            } catch (Exception e) {
                android.util.Log.w("CanaisTV", "falha ao carregar filmes: " + e);
            }
            try {
                if (aparelhoFraco) fioSeries.start();
                fioSeries.join(60000);
                List<Channel> series = caixaSeries[0];
                if (series != null && !series.isEmpty()) {
                    juntos.addAll(series);
                    origem += " + séries(" + series.size() + ")";
                }
            } catch (Exception e) {
                android.util.Log.w("CanaisTV", "falha ao carregar séries: " + e);
            }
            int fora = Compatibilidade.filtrar(juntos, Compatibilidade.incompativeis(MainActivity.this));
            if (fora > 0) {
                origem += " | " + fora + " removidos(60fps/H.265)";
            }
            final List<Channel> canais = juntos;
            final String fonte = origem;
            android.util.Log.i("CanaisTV", "catalogo: " + canais.size() + " itens | " + origem);
            if (!usarConta && !canais.isEmpty()) {
                ListaPronta.salvar(MainActivity.this, canais, origem);
            }

            final int quando = montagens;
            final Montagem pronta = calcular(canais);
            principal.post(() -> {
                if (atualizacao) {
                    // Já há lista na tela: troca o conteúdo sem mexer no foco.
                    todos.clear();
                    todos.addAll(canais);
                    origemAtual = fonte;
                    if (quando == montagens) aplicar(pronta);
                    else reconstruirEmFundo();
                    conferirFontes();
                    abrirCanalPendente();
                    return;
                }
                todos.clear();
                todos.addAll(canais);
                origemAtual = fonte;
                secaoAtual = 0;
                aplicarSeAtual(pronta, quando);
                focarInicio();
                conferirFontes();
                abrirCanalPendente();
            });
        }).start();
    }

    /**
     * Confere em segundo plano as fontes ainda não vistas; se achar canais que
     * só existem em 60 fps/H.265, tira da lista que está na tela.
     */
    private void conferirFontes() {
        Compatibilidade.verificarEmSegundoPlano(this, new ArrayList<>(todos), () -> principal.post(() -> {
            if (isFinishing()) {
                return;
            }
            int fora = Compatibilidade.filtrar(todos, Compatibilidade.incompativeis(this));
            if (fora > 0) {
                android.util.Log.i("CanaisTV", fora + " canal(is) 60fps/H.265 retirados da lista");
                reconstruir();
            }
        }));
    }

    /**
     * Junta todas as listas por nome de canal: canais novos entram e os que já
     * existem ganham os espelhos das outras listas, até o teto de 24 fontes.
     * O nome é comparado sem caixa, acento e sem sufixo de qualidade — "Band
     * (720p)", "Band FHD" e "Band" são o mesmo canal, com três fontes.
     */
    private List<Channel> mesclar(List<Channel> base, List<Channel> extras) {
        Map<String, Channel> porNome = new LinkedHashMap<>();
        juntar(base, porNome);
        juntar(extras, porNome);
        return new ArrayList<>(porNome.values());
    }

    private static void juntar(List<Channel> canais, Map<String, Channel> porNome) {
        for (Channel canal : canais) {
            // Formatos que este player nunca abre (DASH .mpd, HTML de erro,
            // .txt) não entram no catálogo: cada um deles custaria um timeout
            // de 12 s em toda abertura do canal.
            for (int i = canal.fontes.size() - 1; i >= 0; i--) {
                if (!Fonte.utilizavel(canal.fontes.get(i).url)) {
                    canal.fontes.remove(i);
                }
            }
            if (canal.fontes.isEmpty()) {
                continue;
            }
            String chave = chaveNome(canal.name);
            Channel existente = porNome.get(chave);
            if (existente == null) {
                porNome.put(chave, canal);
                continue;
            }
            for (Fonte fonte : canal.fontes) {
                if (existente.fontes.size() >= LIMITE_FONTES) {
                    break;
                }
                boolean jaTem = false;
                for (Fonte atual : existente.fontes) {
                    if (atual.url.equals(fonte.url)) {
                        jaTem = true;
                        break;
                    }
                }
                if (!jaTem) {
                    existente.fontes.add(fonte);
                }
            }
        }
    }

    // Pré-compiladas: String.replaceAll recompila a regex a cada canal (lento no S805).
    private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");
    private static final Pattern SOBRESCRITOS = Pattern.compile("[\\u00b9\\u00b2\\u00b3\\u2070-\\u2079]");
    private static final Pattern NAO_ALFANUM = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** Nome comparável: sem caixa, sem acento e sem indicadores de qualidade. */
    private static String chaveNome(String nome) {
        if (nome == null) {
            return "";
        }
        String limpo = ACENTOS.matcher(Normalizer.normalize(nome.trim().toLowerCase(Locale.ROOT),
                Normalizer.Form.NFD)).replaceAll("");
        // marcadores de duplicata usados por algumas listas: "CANAL ²"
        limpo = SOBRESCRITOS.matcher(limpo).replaceAll(" ");
        limpo = removerGrupos(limpo);
        limpo = QUALIDADE_NO_NOME.matcher(limpo).replaceAll(" ");
        return NAO_ALFANUM.matcher(limpo).replaceAll(" ").trim();
    }

    /**
     * Remove "(Brasil)", "(480p)" e "(Opção 1)" do nome, mas preserva "(RJ)",
     * "(SP)" etc., que distinguem os canais regionais uns dos outros.
     */
    private static String removerGrupos(String texto) {
        Matcher m = GRUPO_ENTRE_COLCHETES.matcher(texto);
        StringBuffer saida = new StringBuffer();
        while (m.find()) {
            String dentro = m.group(1).trim();
            String semQualidade = QUALIDADE_NO_NOME.matcher(dentro).replaceAll(" ").trim();
            boolean regiao = ESTADOS.contains(semQualidade);
            m.appendReplacement(saida, regiao ? " " + Matcher.quoteReplacement(semQualidade) + " " : " ");
        }
        m.appendTail(saida);
        return saida.toString();
    }

    /**
     * Catálogos e listas extras. Um catalogo.txt gravado pelo usuário em
     * getExternalFilesDir() vence tudo — dá para experimentar listas novas por
     * adb push sem recompilar. Sem ele, baixa todas as listas da internet em
     * paralelo (cada uma com cache de 6h). Se nada vier, usa o asset embutido.
     */
    private List<Channel> catalogosExtras() throws Exception {
        origemExtras = "catálogo embutido";

        File externo = new File(getExternalFilesDir(null), "catalogo.txt");
        if (externo.exists() && externo.length() > 1000) {
            origemExtras = "catálogo local";
            return CatalogoSaimo.parse(ler(new FileInputStream(externo)));
        }

        List<Channel> remotas = new ArrayList<>();
        if (Preferencias.listasExtras(this)) {
            remotas = CatalogoRemoto.carregarTudo(this);
            if (!remotas.isEmpty()) {
                origemExtras = CatalogoRemoto.totalFontes() + " listas da internet";
                return remotas;
            }
            origemExtras = "listas fora do ar";
        }

        try {
            return CatalogoSaimo.parse(lerDeAsset(CATALOGO_ASSET));
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /**
     * Reconstrói as seções a partir da lista já carregada — aplica o filtro de
     * adultos e os favoritos, sem chamar o provedor de novo.
     */
    private void reconstruir() {
        aplicar(calcular(todos));
    }

    /** Filtro e seções já calculados, prontos para a tela. */
    private static final class Montagem {
        List<Channel> visiveis = new ArrayList<>();
        List<Section> secoes;
    }

    /** Muda a cada montagem: um cálculo feito em segundo plano pode ter ficado velho. */
    private volatile int montagens;

    /** A parte cara (dezenas de milhares de títulos). Pode rodar fora da thread principal. */
    private Montagem calcular(List<Channel> base) {
        Montagem m = new Montagem();
        if (base.isEmpty()) return m;
        // Antes das boas-vindas a lista fica vazia para o assistente montar a dela;
        // quem pular recebe os favoritos padrão na volta.
        if (BoasVindasActivity.jaFez(this) || modoKids()) {
            Preferencias.favoritosIniciais(this, base);
        }
        boolean ocultar = modoKids() || Preferencias.ocultarAdultos(this);
        for (Channel canal : base) {
            if (!ocultar || !Preferencias.adulto(canal)) {
                m.visiveis.add(canal);
            }
        }
        if (!m.visiveis.isEmpty()) {
            m.secoes = modoKids()
                    ? Sections.construirKids(m.visiveis)
                    : Sections.construir(m.visiveis, Preferencias.conjuntoFavoritos(this), Preferencias.temLista(this), Preferencias.novelinhasLiberadas(this));
            List<Section> antes = secoes;
            for (Section s : m.secoes) {
                if (!Prateleiras.pesada(s)) continue;
                // Só os favoritos mudaram: o catálogo é o mesmo, aproveita o que já foi calculado.
                if (antes != null) {
                    for (Section a : antes) {
                        if (a.titulo.equals(s.titulo) && a.canais.equals(s.canais)) {
                            s.recentes = a.recentes;
                            s.resumo = a.resumo;
                        }
                    }
                }
                Inicio.recentes(s);
            }
        }
        return m;
    }

    /** Aplica o que foi calculado fora; se a lista mudou nesse meio-tempo, refaz. */
    private void aplicarSeAtual(Montagem m, int quando) {
        if (quando == montagens) aplicar(m);
        else reconstruir();
    }

    private boolean guiaAntesDaLista;

    private void reconstruirEmFundo() {
        reconstruirEmFundo(null);
    }

    /** Refaz as seções sem segurar a tela; depois roda na thread principal, com tudo no lugar. */
    private void reconstruirEmFundo(Runnable depois) {
        final List<Channel> base = new ArrayList<>(todos);
        final int quando = montagens;
        new Thread(() -> {
            Montagem pronta = calcular(base);
            principal.post(() -> {
                if (isFinishing()) return;
                if (quando != montagens) {
                    reconstruirEmFundo(depois);
                    return;
                }
                aoVivoMontado = null;
                aplicar(pronta);
                if (depois != null) principal.post(depois);
            });
        }, "refaz-secoes").start();
    }

    private boolean boasVindasAberta;
    private static final int PEDIDO_BOAS_VINDAS = 11;

    /** Primeiro uso com o catálogo na mão: tutorial de favoritos (até 3 + 3). */
    private void talvezBoasVindas() {
        if (boasVindasAberta || modoKids() || modoFilmes()) return;
        if (BoasVindasActivity.jaFez(this) || todos.isEmpty()) return;
        // Quem já usa o app (já tem lista) não recebe o tutorial na atualização.
        if (Preferencias.temLista(this) || !Preferencias.favoritos(this).isEmpty()) return;
        boasVindasAberta = true;
        BoasVindasActivity.catalogo = new ArrayList<>(visiveisParaBusca);
        startActivityForResult(new Intent(this, BoasVindasActivity.class), PEDIDO_BOAS_VINDAS);
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        super.onActivityResult(pedido, resultado, dados);
        if (pedido == PEDIDO_BOAS_VINDAS) {
            // Salvou ou pulou: refaz as seções já com a lista da pessoa
            // (ou com os favoritos padrão, para quem pulou).
            inicioMontadoPara = null;
            reconstruirEmFundo();
        }
    }

    private void aplicar(Montagem m) {
        montagens++;
        if (todos.isEmpty()) {
            if (carregador != null) carregador.esconder();
            status.setText("Não foi possível carregar a lista.\nMENU abre a tela de conta.");
            status.setVisibility(View.VISIBLE);
            return;
        }

        List<Channel> visiveis = m.visiveis;
        if (visiveis.isEmpty()) {
            if (carregador != null) carregador.esconder();
            status.setText("Nada para mostrar com os filtros atuais.");
            status.setVisibility(View.VISIBLE);
            return;
        }

        int canalAntes = listaCanais.getSelectedItemPosition();
        boolean focoNaLista = listaCanais.hasFocus();
        Runnable reporFoco = telaInicio.hasFocus() ? Inicio.guardarFoco(telaInicio)
                : telaPrateleira.hasFocus() ? Inicio.guardarFoco(telaPrateleira) : null;
        int filmeAntes = gradeFilmes.getSelectedItemPosition();
        boolean focoNaGrade = gradeFilmes.hasFocus();
        gradeFilmes.setAdapter(null);

        // Guarda a seção pelo nome: na remontagem as categorias podem mudar de
        // posição (ordem alfabética, categoria nova ou que sumiu).
        String tituloAntes = null;
        if (secoes != null && secaoAtual >= 0 && secaoAtual < secoes.size()) {
            tituloAntes = secoes.get(secaoAtual).titulo;
        }

        secoes = m.secoes;
        visiveisParaBusca = new ArrayList<>(visiveis);
        talvezBoasVindas();
        final List<Section> paraPreparar = secoes;
        Thread preparo = new Thread(() -> {
            for (Section s : paraPreparar) if (Prateleiras.pesada(s)) Prateleiras.preparar(s);
        }, "prepara-secoes");
        preparo.setPriority(Thread.MIN_PRIORITY);
        preparo.start();
        status.setVisibility(View.GONE);
        if (carregador != null) carregador.sumir();
        SectionAdapter menu = new SectionAdapter(this, secoes);
        menu.altura(listaSecoes.getHeight());
        menu.focar(listaSecoes.hasFocus());
        listaSecoes.setAdapter(menu);

        if (tituloAntes != null) {
            for (int i = 0; i < secoes.size(); i++) {
                if (tituloAntes.equals(secoes.get(i).titulo)) {
                    secaoAtual = i;
                    break;
                }
            }
        }
        boolean abrirFilmes = false;
        if (modoFilmes() && !filmesPosicionado) {
            for (int i = 0; i < secoes.size(); i++) {
                if (secoes.get(i).titulo.contains("Filmes")) {
                    secaoAtual = i;
                    abrirFilmes = true;
                    filmesPosicionado = true;
                    break;
                }
            }
        }
        secaoAtual = Math.max(0, Math.min(secaoAtual, secoes.size() - 1));
        listaSecoes.setSelection(secaoAtual);
        ((SectionAdapter) listaSecoes.getAdapter()).selecionar(secaoAtual);
        mostrarSecao(secaoAtual, false);
        if (abrirFilmes && gradeFilmes.getAdapter() != null) {
            telaPrateleira.post(() -> telaPrateleira.requestFocus(View.FOCUS_RIGHT));
        }

        if (reporFoco != null) reporFoco.run();
        if (focoNaGrade && gradeFilmes.getAdapter() != null) {
            int limite = gradeFilmes.getAdapter().getCount() - 1;
            gradeFilmes.setSelection(Math.max(0, Math.min(filmeAntes, limite)));
            gradeFilmes.requestFocus();
        }
        if (focoNaLista && listaCanais.getAdapter() != null) {
            int limite = listaCanais.getAdapter().getCount() - 1;
            listaCanais.setSelection(Math.max(0, Math.min(canalAntes, limite)));
            listaCanais.requestFocus();
        }

        if (guiaAntesDaLista) {
            guiaAntesDaLista = false;
            reconstruirEmFundo();
        }

        setTitle("Canais TV · " + visiveis.size() + " canais · " + origemAtual);
    }

    /** "Minha lista" do banner: a tela é refeita, então o foco volta para o mesmo botão. */
    private void favoritarDoBanner(Channel canal) {
        alternarFavorito(canal, () -> {
            View botao = telaInicio.findViewWithTag(Inicio.BOTAO_LISTA);
            if (botao != null) botao.requestFocus();
        });
    }

    private void alternarFavorito(Channel canal) {
        alternarFavorito(canal, null);
    }

    private void alternarFavorito(Channel canal, Runnable depois) {
        boolean virou = Preferencias.alternar(this, canal.name);
        android.widget.Toast.makeText(this,
                virou ? canal.name + " está na Minha lista"
                        : canal.name + " saiu da Minha lista",
                android.widget.Toast.LENGTH_SHORT).show();
        reconstruirEmFundo(depois);
    }

    /**
     * Ao abrir: se a central tiver versão nova de algum app deste aparelho, pergunta uma vez
     * (por versão) se quer atualizar agora. O resto fica em Ajustes > Central de atualizações.
     */
    private void procurarAtualizacao() {
        new Thread(() -> {
            Atualizacoes.Manifesto m = Atualizacoes.carregar(this);
            if (m == null) return;
            Atualizacoes.Aparelho aparelho = m.aparelho(Atualizacoes.idDoAparelho(this, m));
            for (Atualizacoes.App app : m.appsDe(aparelho)) {
                int instalada = app.instalada(this);
                if (instalada >= 0 && instalada < app.versao && !Atualizacoes.jaAvisou(this, app)) {
                    runOnUiThread(() -> {
                        if (isFinishing()) return;
                        Atualizacoes.marcarAvisado(this, app);
                        new android.app.AlertDialog.Builder(this)
                                .setTitle("Atualização disponível")
                                .setMessage(app.nome + " " + app.rotulo
                                        + (app.notas.isEmpty() ? "" : "\n\n" + app.notas))
                                .setPositiveButton("Atualizar agora", (d, w) ->
                                        startActivity(new Intent(this, CentralActivity.class)))
                                .setNegativeButton("Depois", null)
                                .show();
                    });
                    return;
                }
            }
        }, "procura-atualizacao").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AjustesActivity.RECARREGAR) {
            AjustesActivity.RECARREGAR = false;
            carregar();
            return;
        }
        if (AjustesActivity.ALTEROU) {
            AjustesActivity.ALTEROU = false;
            reconstruir();
            return;
        }
        atualizarGuia();
        // Voltou de um filme: a fileira "Continuar assistindo" muda.
        if (secoes != null && secaoAtual < secoes.size() && secoes.get(secaoAtual).esInicio) {
            inicioMontadoPara = null;
            mostrarSecao(secaoAtual, false);
        }
    }

    private void mostrarSecao(int posicao, boolean abrirAcoes) {
        if (secoes == null || posicao < 0 || posicao >= secoes.size()) {
            return;
        }
        Section secao = secoes.get(posicao);
        if (secao.esCabecalho) return;
        secaoAtual = posicao;

        esconderTelas(secao.esAoVivo ? gradeAoVivo : secao.esPrateleira ? telaPrateleira
                : secao.esInicio ? telaInicio
                : secao.esAjustes ? telaAjustes : null);
        if (secao.esAoVivo) {
            status.setVisibility(View.GONE);
            gradeAoVivo.setVisibility(View.VISIBLE);
            if (aoVivoMontado != secao) {
                aoVivoMontado = secao;
                gradeAoVivo.mostrar(secao, Preferencias.conjuntoFavoritos(this));
            }
            return;
        }
        if (secao.esPrateleira) {
            status.setVisibility(View.GONE);
            telaPrateleira.setVisibility(View.VISIBLE);
            if (prateleiraMontada != secao) {
                prateleiraMontada = secao;
                if (Prateleiras.pesada(secao) && secao.resumo == null) {
                    // Abriu antes de o preparo terminar: monta assim que ficar pronto.
                    telaPrateleira.removeAllViews();
                    new Thread(() -> {
                        Prateleiras.preparar(secao);
                        principal.post(() -> {
                            if (isFinishing() || prateleiraMontada != secao) return;
                            Prateleiras.montar(this, telaPrateleira, secao, acoesPrateleira);
                            telaPrateleira.scrollTo(0, 0);
                        });
                    }, "prepara-secao").start();
                    return;
                }
                Prateleiras.montar(this, telaPrateleira, secao, acoesPrateleira);
                telaPrateleira.scrollTo(0, 0);
            }
            return;
        }
        if (secao.esInicio) {
            status.setVisibility(View.GONE);
            telaInicio.setVisibility(View.VISIBLE);
            if (inicioMontadoPara != secoes) {
                inicioMontadoPara = secoes;
                Inicio.montar(this, telaInicio, secoes, todos, acoesPrateleira, this::favoritarDoBanner);
            }
            return;
        }
        if (secao.esAjustes) {
            status.setVisibility(View.GONE);
            telaAjustes.setVisibility(View.VISIBLE);
            return;
        }
        if (secao.esGrade) {
            status.setVisibility(View.GONE);
            painelAZ.setVisibility(View.VISIBLE);
            letrasAZ.setVisibility(View.GONE);
            tituloAZ.setText(SectionAdapter.limpo(secao.titulo));
            if (!(gradeFilmes.getAdapter() instanceof FilmeAdapter)
                    || gradeFilmes.getAdapter().getCount() != secao.canais.size()) {
                gradeFilmes.setAdapter(new FilmeAdapter(this, secao.canais, Preferencias.conjuntoFavoritos(this)));
                gradeFilmes.setSelection(0);
            }
            return;
        }
        listaCanais.setVisibility(View.VISIBLE);

        if (secao.esNovelinhas) {
            if (abrirAcoes) {
                startActivity(new Intent(this, NovelinhasActivity.class));
                overridePendingTransition(0, 0);
            } else {
                status.setVisibility(View.VISIBLE);
                status.setText("Pressione OK para abrir Novelinhas");
                listaCanais.setAdapter(new ChannelAdapter(this, new ArrayList<>()));
            }
            return;
        }

        if (secao.esDownloads) {
            if (abrirAcoes) {
                startActivity(new Intent(this, DownloadsActivity.class));
                overridePendingTransition(0, 0);
            } else {
                status.setVisibility(View.VISIBLE);
                status.setText("Pressione OK para abrir Meus downloads (assistir offline)");
                listaCanais.setAdapter(new ChannelAdapter(this, new ArrayList<>()));
            }
            return;
        }

        if (secao.esBusca) {
            if (abrirAcoes) {
                startActivity(new Intent(this, BuscaActivity.class));
            } else {
                status.setVisibility(View.VISIBLE);
                status.setText(Preferencias.novelinhasLiberadas(this) ? "Pressione OK para buscar canais, filmes, séries e novelinhas" : "Pressione OK para buscar canais, filmes e séries");
                listaCanais.setAdapter(new ChannelAdapter(this, new ArrayList<>()));
            }
            return;
        }

        if (secao.esEventos) {
            mostrarAgenda();
            return;
        }

        status.setVisibility(View.GONE);
        listaCanais.setAdapter(new ChannelAdapter(
                this, secao.canais, Preferencias.conjuntoFavoritos(this), this::alternarFavorito));
        listaCanais.setSelection(0);
    }

    /**
     * Guia de programação da grade ao vivo (GitHub, cópia de 1 h). Quando chega, refaz as
     * seções: os canais com guia sobem para o topo das abas.
     */
    private void atualizarGuia() {
        new Thread(() -> {
            if (Guia.carregar(this)) {
                principal.post(() -> {
                    if (isFinishing()) return;
                    if (secoes == null) {
                        guiaAntesDaLista = true; // refaz depois que a lista aparecer
                        return;
                    }
                    reconstruirEmFundo();
                });
            }
        }, "guia").start();
    }

    /** ``manter`` fica como está: escondê-la, mesmo por um instante, derrubaria o foco dela. */
    private void montarTelaAjustes() {
        telaAjustes = new android.widget.ScrollView(this);
        telaAjustes.setBackgroundColor(Tema.MARINHO);
        telaAjustes.setVerticalScrollBarEnabled(false);
        telaAjustes.setFillViewport(true);
        telaAjustes.setVisibility(View.GONE);
        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        corpo.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), Tema.margemY(this));
        corpo.addView(Tema.texto(this, "Ajustes", 26, Tema.TEXTO, Tema.display(this)));
        TextView dica = Tema.texto(this,
                "Segure OK num canal, filme ou série para guardar na Minha lista.",
                16, Tema.TEXTO_2, Tema.corpo(this));
        dica.setPadding(0, Tela.dp(this, 10), 0, Tela.dp(this, 26));
        corpo.addView(dica);
        botaoCentral = new android.widget.Button(this);
        botaoCentral.setText("Central de atualizações");
        botaoCentral.setAllCaps(false);
        botaoCentral.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        botaoCentral.setTypeface(Tema.forte(this));
        botaoCentral.setTextColor(Tema.textoBotao(false));
        botaoCentral.setBackground(Tema.fundoBotao(this, false));
        botaoCentral.setFocusable(true);
        botaoCentral.setFocusableInTouchMode(false);
        botaoCentral.setPadding(Tela.dp(this, 18), Tela.dp(this, 9), Tela.dp(this, 18), Tela.dp(this, 9));
        botaoCentral.setOnClickListener(v -> startActivity(new Intent(this, CentralActivity.class)));
        corpo.addView(botaoCentral, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        corpo.addView(botaoAjustes("Assistente de favoritos (até 3 canais + 3 filmes/séries)",
                v -> {
                    BoasVindasActivity.catalogo = new ArrayList<>(visiveisParaBusca);
                    Intent i = new Intent(this, BoasVindasActivity.class);
                    i.putExtra(BoasVindasActivity.EXTRA_REFAZER, true);
                    startActivityForResult(i, PEDIDO_BOAS_VINDAS);
                }));
        corpo.addView(botaoAjustes("Meus downloads (assistir offline)",
                v -> startActivity(new Intent(this, DownloadsActivity.class))));
        corpo.addView(botaoAjustes("Conta Xtream (opcional)",
                v -> startActivity(new Intent(this, LoginActivity.class))));
        corpo.addView(botaoAjustes("Código de acesso", v -> pedirCodigo()));
        telaAjustes.addView(corpo, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Código que libera conteúdo oculto; com ele liberado, oferece bloquear de novo. */
    private void pedirCodigo() {
        if (Preferencias.novelinhasLiberadas(this)) {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Código de acesso")
                    .setMessage("O conteúdo liberado pelo código está visível. Ocultar de novo?")
                    .setPositiveButton("Ocultar", (d, q) -> {
                        Preferencias.bloquearNovelinhas(this);
                        reconstruir();
                        android.widget.Toast.makeText(this, "Ocultado de novo",
                                android.widget.Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Manter visível", null)
                    .show();
            return;
        }
        android.widget.EditText campo = new android.widget.EditText(this);
        campo.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        campo.setHint("Código");
        campo.setSingleLine(true);
        int pad = Tela.dp(this, 20);
        campo.setPadding(pad, Tela.dp(this, 14), pad, Tela.dp(this, 14));
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Código de acesso")
                .setMessage("Digite o código para liberar o conteúdo oculto.")
                .setView(campo)
                .setPositiveButton("Liberar", (d, q) -> {
                    if (Preferencias.liberarNovelinhas(this, campo.getText().toString())) {
                        reconstruir();
                        android.widget.Toast.makeText(this, "Liberado! Já aparece no menu.",
                                android.widget.Toast.LENGTH_LONG).show();
                    } else {
                        android.widget.Toast.makeText(this, "Código incorreto.",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private android.widget.Button botaoAjustes(String rotulo, View.OnClickListener acao) {
        android.widget.Button b = new android.widget.Button(this);
        b.setText(rotulo);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Tema.forte(this));
        b.setTextColor(Tema.textoBotao(false));
        b.setBackground(Tema.fundoBotao(this, false));
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        b.setPadding(Tela.dp(this, 18), Tela.dp(this, 9), Tela.dp(this, 18), Tela.dp(this, 9));
        b.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Tela.dp(this, 12);
        b.setLayoutParams(lp);
        return b;
    }

    private void esconderTelas(View manter) {
        if (manter != telaInicio) telaInicio.setVisibility(View.GONE);
        listaCanais.setVisibility(View.GONE);
        painelAZ.setVisibility(View.GONE);
        if (manter != gradeAoVivo) gradeAoVivo.setVisibility(View.GONE);
        if (manter != telaPrateleira) telaPrateleira.setVisibility(View.GONE);
        if (telaAjustes != null && manter != telaAjustes) telaAjustes.setVisibility(View.GONE);
        azAberto = null;
    }

    /** Segurar OK num cartão: guardar ou remover da Minha lista e do Continuar assistindo. */
    private void menuDoCartao(Channel canal, View cartao, boolean continuar) {
        if (modoKids()) return;
        final android.widget.ScrollView tela = telaInicio.getVisibility() == View.VISIBLE ? telaInicio : telaPrateleira;
        final ViewGroup fila = (ViewGroup) cartao.getParent();
        final View bloco = (View) fila.getParent().getParent();
        final int posicao = fila.indexOfChild(cartao);
        final int linha = ((ViewGroup) tela.getChildAt(0)).indexOfChild(bloco);

        final android.app.Dialog menu = new android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        LinearLayout caixa = new LinearLayout(this);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setBackground(Tema.painel(this));
        int p = Tela.dp(this, 24);
        caixa.setPadding(p, p, p, p);
        TextView titulo = Tema.texto(this, Poster.semAno(canal.name), 20, Tema.TEXTO, Tema.subtitulo(this));
        titulo.setMaxLines(2);
        titulo.setPadding(0, 0, 0, Tela.dp(this, 12));
        caixa.addView(titulo);
        if (continuar) {
            opcaoDoCartao(caixa, menu, "Remover de Continuar assistindo", () -> {
                Inicio.esquecer(this, canal.name);
                inicioMontadoPara = null;
                mostrarSecao(secaoAtual, false);
                tela.post(() -> Inicio.focarNoLugar(tela, bloco.getTag(), linha, posicao));
            });
        }
        opcaoDoCartao(caixa, menu, Preferencias.ehFavorito(this, canal.name)
                ? "Remover da Minha lista" : "Guardar na Minha lista", () -> {
            alternarFavorito(canal, () -> Inicio.focarNoLugar(tela, bloco.getTag(), linha, posicao));
        });
        opcaoDoCartao(caixa, menu, "Cancelar", () -> { });

        FrameLayout fundo = new FrameLayout(this);
        fundo.setBackgroundColor(0xB3000000);
        fundo.addView(caixa, new FrameLayout.LayoutParams(Tela.dp(this, 380), -2, android.view.Gravity.CENTER));
        menu.setContentView(fundo);
        menu.show();
        caixa.getChildAt(1).requestFocus();
    }

    private void opcaoDoCartao(LinearLayout caixa, android.app.Dialog menu, String rotulo, Runnable acao) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Tela.dp(this, 9);
        caixa.addView(Tema.botao(this, 0, rotulo, false, v -> {
            menu.dismiss();
            acao.run();
        }), lp);
    }

    private final Prateleiras.Acoes acoesPrateleira = new Prateleiras.Acoes() {
        @Override
        public void segurar(Channel canal, View cartao, boolean continuar) {
            menuDoCartao(canal, cartao, continuar);
        }

        @Override
        public void abrir(Channel canal) {
            abrirCanal(canal);
        }

        @Override
        public void buscar() {
            startActivity(new Intent(MainActivity.this, BuscaActivity.class));
        }

        @Override
        public void verTodos(Section secao) {
            abrirAZ(secao);
        }

        @Override
        public void verTodosRelevancia(Section secao) {
            abrirTodos(secao);
        }
    };

    /** Catálogo inteiro da seção na ordem de relevância (em alta/popularidade), sem índice A a Z. */
    private void abrirTodos(Section secao) {
        final List<Channel> ordem = new ArrayList<>();
        java.util.Set<String> vistos = new java.util.HashSet<>();
        boolean fraco = Loader.aparelhoFraco();
        for (Channel c : secao.canais) { // secao.canais já vem ordenado por relevância
            if (fraco) {
                ordem.add(c); // sem dedupe com regex em dezenas de milhares
                continue;
            }
            String chave = c.name.replaceAll("\\s*[\\[(][^)\\]]*[)\\]]", "").trim()
                    .toLowerCase(java.util.Locale.ROOT);
            if (vistos.add(chave)) ordem.add(c);
        }
        telaPrateleira.setVisibility(View.GONE);
        painelAZ.setVisibility(View.VISIBLE);
        letrasAZ.setVisibility(View.GONE);
        letrasAZ.removeAllViews();
        gradeFilmes.setAdapter(new FilmeAdapter(this, ordem, Preferencias.conjuntoFavoritos(this)));
        gradeFilmes.setSelection(0);
        Section aberta = secoes.get(secaoAtual);
        tituloAZ.setText(SectionAdapter.limpo(aberta.titulo)
                + (aberta == secao ? "" : " · " + secao.titulo));
        azAberto = aberta; // Voltar refaz a página da seção, não a do gênero escolhido
        gradeFilmes.post(() -> gradeFilmes.requestFocus());
    }

    /** Catálogo inteiro da seção em ordem alfabética, com as letras em cima para pular. */
    private void abrirAZ(Section secao) {
        final List<Channel> ordem = new ArrayList<>(secao.canais);
        final java.text.Collator alfabeto = java.text.Collator.getInstance(new java.util.Locale("pt", "BR"));
        alfabeto.setStrength(java.text.Collator.PRIMARY);
        Collections.sort(ordem, (a, b) -> alfabeto.compare(a.name, b.name));
        telaPrateleira.setVisibility(View.GONE);
        painelAZ.setVisibility(View.VISIBLE);
        letrasAZ.setVisibility(View.VISIBLE);
        tituloAZ.setText(SectionAdapter.limpo(secao.titulo));
        letrasAZ.removeAllViews();
        String[] letras = {"#", "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O",
                "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y", "Z"};
        for (String l : letras) {
            TextView t = new TextView(this);
            t.setText(l);
            t.setTextSize(15);
            t.setTypeface(Tema.forte(this));
            t.setTextColor(Tema.TEXTO);
            t.setGravity(Gravity.CENTER);
            t.setFocusable(true);
            t.setClickable(true);
            t.setBackground(Tema.fundoCartao(this));
            t.setOnClickListener(v -> gradeFilmes.requestFocus());
            t.setOnFocusChangeListener((v, foco) -> {
                if (!foco) return;
                for (int i = 0; i < ordem.size(); i++) {
                    String n = java.text.Normalizer.normalize(ordem.get(i).name, java.text.Normalizer.Form.NFD);
                    char c = n.isEmpty() ? ' ' : Character.toUpperCase(n.charAt(0));
                    boolean bate = l.equals("#") ? !Character.isLetter(c) : String.valueOf(c).equals(l);
                    if (bate) {
                        gradeFilmes.setSelection(i);
                        return;
                    }
                }
            });
            LinearLayout.LayoutParams lpLetra = new LinearLayout.LayoutParams(Tela.dp(this, 33), Tela.dp(this, 33));
            lpLetra.rightMargin = Tela.dp(this, 4);
            letrasAZ.addView(t, lpLetra);
        }
        gradeFilmes.setAdapter(new FilmeAdapter(this, ordem, Preferencias.conjuntoFavoritos(this)));
        gradeFilmes.setSelection(0);
        azAberto = secao;
        gradeFilmes.post(() -> gradeFilmes.requestFocus());
    }

    /** Agenda de jogos do ESPN, carregada uma vez e mantida em memória. */
    private void mostrarAgenda() {
        if (eventos != null) {
            status.setVisibility(View.GONE);
            listaCanais.setAdapter(new EventoListAdapter(this, eventos));
            listaCanais.setSelection(0);
            return;
        }
        status.setVisibility(View.VISIBLE);
        status.setText("Buscando a agenda de jogos no ESPN…");
        listaCanais.setAdapter(new ChannelAdapter(this, new ArrayList<>()));

        new Thread(() -> {
            List<Evento> achados;
            try {
                achados = EspnEventos.buscar();
            } catch (Exception e) {
                achados = new ArrayList<>();
            }
            final List<Evento> resultado = achados;
            principal.post(() -> {
                if (resultado.isEmpty()) {
                    status.setText("Agenda indisponível agora. Voltar e tentar de novo.");
                    return;
                }
                eventos = resultado;
                status.setVisibility(View.GONE);
                listaCanais.setAdapter(new EventoListAdapter(this, resultado));
                listaCanais.setSelection(0);
                setTitle("Canais TV · agenda com " + resultado.size() + " jogos");
            });
        }).start();
    }

    /** Lista atual (já sem canais ocultos) para a tela de busca. */
    static List<Channel> canaisParaBusca() {
        return visiveisParaBusca;
    }

    /** MENU abre a tela de conta, para trocar provedor ou corrigir a senha. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            startActivity(new Intent(this, LoginActivity.class));
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && azAberto != null) {
            Section voltar = azAberto;
            esconderTelas(null);
            telaPrateleira.setVisibility(View.VISIBLE);
            prateleiraMontada = voltar;
            listaSecoes.requestFocus();
            listaSecoes.setSelection(secaoAtual);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_SEARCH) {
            startActivity(new Intent(this, BuscaActivity.class));
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private String lerDeAsset(String nome) throws Exception {
        try (InputStream entrada = getAssets().open(nome)) {
            return ler(entrada);
        }
    }

    private String ler(InputStream entrada) throws Exception {
        StringBuilder texto = new StringBuilder();
        try (BufferedReader leitor = new BufferedReader(
                new InputStreamReader(entrada, StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = leitor.readLine()) != null) {
                texto.append(linha).append('\n');
            }
        }
        return texto.toString();
    }
}
