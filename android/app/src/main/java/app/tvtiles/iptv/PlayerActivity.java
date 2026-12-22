package app.tvtiles.iptv;

import android.app.Activity;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Player de tela cheia com failover inteligente.
 *
 * A lista do canal pode ter dezenas de fontes. Elas entram na ordem aprendida
 * pelo RankingFontes (boas e rápidas primeiro, falhas recentes por último) e o
 * player desce para a próxima quando:
 *   - a fonte não prepara dentro de 18 s;
 *   - o MediaPlayer devolve erro;
 *   - a imagem trava (posição parada por 15 s).
 *
 * ◀ ▶ trocam de fonte na hora, sem sair do canal. OK toca/pausa · Voltar sai.
 */
public class PlayerActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_NOME = "nome";
    public static final String EXTRA_URLS = "urls";
    public static final String EXTRA_REFERERS = "referers";
    public static final String EXTRA_AGENTES = "agentes";
    public static final String EXTRA_QUALIDADES = "qualidades";
    public static final String EXTRA_URL = "url";
    /** Nome do filme/série na lista, para a fileira "Continuar assistindo" do Início. */
    public static final String EXTRA_CHAVE = "chave";
    public static final String EXTRA_ROTULO = "rotulo";
    /** Capa (pôster) do filme/série, para a arte do card "Continuar assistindo" no launcher. */
    public static final String EXTRA_CAPA = "capa";
    /** true = filme/episódio (VOD, pode acabar); ausente/false = canal ao vivo (nunca "acaba"). */
    public static final String EXTRA_VOD = "vod";

    /** Canais vizinhos para ▲ ▼ no ao vivo (a lista de onde o canal foi aberto). */
    static List<Channel> zapLista;
    static int zapPos = -1;

    /** Intent que abre um canal (todas as fontes, na ordem). */
    static android.content.Intent intentPara(android.content.Context ctx, Channel canal) {
        int total = canal.fontes.size();
        String[] urls = new String[total], referers = new String[total], agentes = new String[total],
                qualidades = new String[total];
        for (int i = 0; i < total; i++) {
            Fonte f = canal.fontes.get(i);
            urls[i] = f.url;
            referers[i] = f.referer;
            agentes[i] = f.userAgent;
            qualidades[i] = f.qualidade;
        }
        android.content.Intent abrir = new android.content.Intent(ctx, PlayerActivity.class);
        abrir.putExtra(EXTRA_NOME, canal.name);
        abrir.putExtra(EXTRA_CAPA, canal.logo);
        abrir.putExtra(EXTRA_URLS, urls);
        abrir.putExtra(EXTRA_REFERERS, referers);
        abrir.putExtra(EXTRA_AGENTES, agentes);
        abrir.putExtra(EXTRA_QUALIDADES, qualidades);
        // Só filme/série "acaba" e pode voltar sozinho pra lista. Canal ao vivo (qualquer
        // grupo que não seja Filmes/Séries) nunca termina, mesmo que o stream reporte
        // duração finita (janela de DVR) — sem isso, um engasgo na borda ao vivo caía no
        // "fim do vídeo" e fechava o player de volta pra home.
        boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(canal.group)
                || CatalogoRemoto.GRUPO_SERIES.equals(canal.group);
        abrir.putExtra(EXTRA_VOD, vod);
        return abrir;
    }

    private boolean podeZapear() {
        return zapLista != null && zapLista.size() > 1 && zapPos >= 0 && zapPos < zapLista.size()
                && zapLista.get(zapPos).name.equals(nome);
    }

    /** ▲ ▼: abre o canal anterior/seguinte da mesma lista, sem passar pela lista. */
    private void zapear(int passo) {
        int n = zapLista.size();
        zapPos = (zapPos + passo + n) % n;
        liberar();
        startActivity(intentPara(this, zapLista.get(zapPos)));
        finish();
        overridePendingTransition(0, 0);
    }

    private String rotuloCanal(int pos) {
        int n = zapLista.size();
        int i = (pos + n) % n;
        return String.format(java.util.Locale.ROOT, "%03d", i + 1) + " · " + zapLista.get(i).name;
    }

    /** Faixa 8 bit no canto: canal anterior, atual (grande) e seguinte; some em 4 s. */
    private void mostrarFaixaCanal(FrameLayout raiz) {
        if (!podeZapear()) return;
        TextView faixa = new TextView(this);
        faixa.setTypeface(Tema.forte(this));
        faixa.setTextColor(Tema.TEXTO);
        faixa.setLineSpacing(0, 1.15f);
        String txt = "<font color='#A9C4F5'>▲ " + android.text.TextUtils.htmlEncode(rotuloCanal(zapPos - 1))
                + "</font><br><big><big>" + android.text.TextUtils.htmlEncode(rotuloCanal(zapPos))
                + "</big></big><br><font color='#A9C4F5'>▼ "
                + android.text.TextUtils.htmlEncode(rotuloCanal(zapPos + 1)) + "</font>";
        faixa.setText(android.text.Html.fromHtml(txt));
        faixa.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        android.graphics.drawable.GradientDrawable fundo = new android.graphics.drawable.GradientDrawable();
        fundo.setColor(0xF2010D3C);
        fundo.setStroke(Tela.dp(this, 3), Tema.CIANO);
        faixa.setBackground(fundo);
        int p = Tela.dp(this, 16);
        faixa.setPadding(p, Tela.dp(this, 12), p, Tela.dp(this, 12));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Tela.dp(this, 28);
        lp.topMargin = Tela.dp(this, 24);
        raiz.addView(faixa, lp);
        relogio.postDelayed(() -> faixa.setVisibility(View.GONE), 4000);
    }

    private static final int TIMEOUT_PREPARO_MS = 20000; // Wi-Fi da TV é lento e o 1º HTTPS demora
    private static final int TIMEOUT_IMAGEM_MS = 10000;
    private static final int INTERVALO_VIGIA_MS = 3000;
    private static final int PARADAS_PARA_TROCAR = 3;
    private static final long LIMITE_BUFFER_MS = 15000;
    private static final int AVISO_MS = 2600;

    // Barra de reprodução (filmes e séries): progresso, tempo, avançar e voltar.
    private FrameLayout barra;
    private TextView barraTitulo;
    private ProgressBar barraProgresso;
    private TextView barraTempo;
    private TextView barraDica;
    private TextView barraSub;
    /** Legenda desenhada pelo app (faixa de texto da fonte). */
    private TextView legenda;
    /** Painel ▼ de legendas e áudio. */
    private android.widget.LinearLayout painel;
    /** Destino da busca enquanto o usuário ainda aperta ◀ ▶ (-1 = nenhuma). */
    private long alvoBusca = -1;
    private int toquesBusca;
    private long ultimoToqueBusca;
    private static final int BARRA_MS = 4500;

    private MediaPlayer player;
    private SurfaceView surface;
    private TextView status;
    /** Tela preta por cima do vídeo até o 1º quadro: sem ela, o buraco do
     *  SurfaceView mostra o plano de vídeo da TV (a última entrada, ex. HDMI1). */
    private FrameLayout cortina;
    private boolean preparando;
    private final Handler relogio = new Handler(Looper.getMainLooper());
    private Runnable timeoutImagem;
    private boolean renderizou;
    /** Última posição e duração vistas tocando (o aparelho pode zerar ao terminar). */
    private long ultimaPos = -1, ultimaDur = -1;
    private boolean terminouJa;

    /** Anota posição/duração a cada segundo e percebe o fim quando o vídeo para nos últimos segundos. */
    private final Runnable vigiaFim = new Runnable() {
        private long parado;

        @Override
        public void run() {
            if (player == null || !ehVod() || terminouJa) return;
            try {
                long pos = player.getCurrentPosition(), dur = player.getDuration();
                if (dur > 0 && pos > 0) {
                    boolean andou = pos != ultimaPos;
                    ultimaPos = pos;
                    ultimaDur = dur;
                    // Travou a menos de 4 s do fim, sem pausa do usuário: acabou.
                    if (!andou && !pausadoPeloUsuario && dur - pos < 4000) {
                        if (++parado >= 3) {
                            fimDoVideo("parou no fim");
                            return;
                        }
                    } else {
                        parado = 0;
                    }
                }
            } catch (IllegalStateException ignorada) {
            }
            relogio.postDelayed(this, 1000);
        }
    };

    /** Estava a menos de 60 s (ou nos últimos 3%) do fim. */
    private boolean pertoDoFim() {
        return ultimaDur > 0 && ultimaPos > 0
                && (ultimaDur - ultimaPos < 60000 || ultimaPos > ultimaDur * 0.97);
    }

    /** Fim do filme/episódio: devolve "terminou" para a tela da série chamar o próximo. */
    private void fimDoVideo(String motivo) {
        if (terminouJa) return;
        terminouJa = true;
        android.util.Log.i("CanaisTV", "fim: " + nome + " (" + motivo + ")");
        relogio.removeCallbacks(vigiaFim);
        posicoes().edit().remove(nome).remove(nome + "#d").apply();
        Inicio.lembrar(this, getIntent().getStringExtra(EXTRA_CHAVE), 0, 1, null, null);
        setResult(RESULT_OK, new android.content.Intent().putExtra("terminou", true));
        finish();
    }
    private boolean pausadoPeloUsuario;
    private boolean emBuffer;
    private long desdeBuffer;

    private String nome = "Canal";
    private final List<Fonte> fontes = new ArrayList<>();
    private int indice;
    private int geracao;
    private long inicioPreparo;
    private int ultimaPosicao = -1;
    private int paradas;
    /** Já sondou as fontes nesta abertura (só a primeira vez). */
    private boolean sondaFeita;
    /** Sonda em andamento: a tela mostra o teste e nada mais começa por cima. */
    private boolean emSonda;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Capacidade.iniciar(this);

        lerIntent();
        montarTela();
        EntradaTv.liberarSom(this);

        if (fontes.isEmpty()) {
            status.setText("Canal sem fonte.\nVoltar retorna à lista.");
        }
    }

    private void lerIntent() {
        String extraNome = getIntent().getStringExtra(EXTRA_NOME);
        if (extraNome != null) {
            nome = extraNome;
        }

        String[] urls = getIntent().getStringArrayExtra(EXTRA_URLS);
        String[] referers = getIntent().getStringArrayExtra(EXTRA_REFERERS);
        String[] agentes = getIntent().getStringArrayExtra(EXTRA_AGENTES);
        String[] qualidades = getIntent().getStringArrayExtra(EXTRA_QUALIDADES);

        if (urls == null || urls.length == 0) {
            String unica = getIntent().getStringExtra(EXTRA_URL);
            urls = unica == null ? new String[0] : new String[]{unica};
        }

        for (int i = 0; i < urls.length; i++) {
            if (!Fonte.utilizavel(urls[i])) {
                continue;
            }
            fontes.add(new Fonte(
                    urls[i],
                    referers != null && i < referers.length ? referers[i] : null,
                    agentes != null && i < agentes.length ? agentes[i] : null,
                    qualidades != null && i < qualidades.length ? qualidades[i] : null));
        }

        if (fontes.size() > 1) {
            List<Fonte> ordenadas = RankingFontes.ordenar(this, fontes);
            fontes.clear();
            fontes.addAll(ordenadas);
        }
    }

    private void montarTela() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout raiz = new FrameLayout(this);

        surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        raiz.addView(surface, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        cortina = new FrameLayout(this);
        cortina.setBackgroundColor(0xFF000000);
        ProgressBar roda = new ProgressBar(this);
        FrameLayout.LayoutParams lpRoda = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lpRoda.gravity = Gravity.CENTER;
        cortina.addView(roda, lpRoda);
        raiz.addView(cortina, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        status.setTextColor(0xFFFFFFFF);
        status.setBackgroundColor(0xB3000000);
        status.setPadding(Tela.dp(this, 28), Tela.dp(this, 14), Tela.dp(this, 28), Tela.dp(this, 14));
        status.setText(mensagemSintonizando());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = 48;
        raiz.addView(status, lp);

        legenda = new TextView(this);
        legenda.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        legenda.setTextColor(0xFFFFFFFF);
        legenda.setGravity(Gravity.CENTER);
        legenda.setShadowLayer(6f, 0f, 0f, 0xFF000000);
        legenda.setBackgroundColor(0x99000000);
        legenda.setPadding(Tela.dp(this, 14), Tela.dp(this, 4), Tela.dp(this, 14), Tela.dp(this, 4));
        legenda.setVisibility(View.GONE);
        FrameLayout.LayoutParams lpLeg = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lpLeg.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lpLeg.bottomMargin = Tela.dp(this, 40);
        raiz.addView(legenda, lpLeg);
        montarBarra(raiz);
        montarPainel(raiz);
        mostrarFaixaCanal(raiz);
        setContentView(raiz);
    }

    private void montarBarra(FrameLayout raiz) {
        barra = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable painelBarra = new android.graphics.drawable.GradientDrawable();
        painelBarra.setColor(0xF2010D3C);
        barra.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new android.graphics.drawable.ColorDrawable(0xFF000000), painelBarra}));
        ((android.graphics.drawable.LayerDrawable) barra.getBackground()).setLayerInset(1, 0, Tela.dp(this, 4), 0, 0);
        android.widget.LinearLayout coluna = new android.widget.LinearLayout(this);
        coluna.setOrientation(android.widget.LinearLayout.VERTICAL);
        int m = Tela.dp(this, 40);
        coluna.setPadding(m, Tela.dp(this, 20), m, Tela.dp(this, 22));

        barraTitulo = new TextView(this);
        barraTitulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        barraTitulo.setTextColor(0xFFFFFFFF);
        barraTitulo.setTypeface(Tema.forte(this));
        barraTitulo.setSingleLine(true);
        barraTitulo.setEllipsize(android.text.TextUtils.TruncateAt.END);
        coluna.addView(barraTitulo);
        barraSub = new TextView(this);
        barraSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        barraSub.setTextColor(Tema.TEXTO_2);
        barraSub.setSingleLine(true);
        coluna.addView(barraSub);

        barraProgresso = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barraProgresso.setMax(1000);
        barraProgresso.setProgressDrawable(desenhoBarra());
        android.widget.LinearLayout.LayoutParams lpBarra = new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, Tela.dp(this, 12));
        lpBarra.topMargin = Tela.dp(this, 14);
        coluna.addView(barraProgresso, lpBarra);

        android.widget.LinearLayout linha = new android.widget.LinearLayout(this);
        linha.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        linha.setPadding(0, Tela.dp(this, 10), 0, 0);
        barraTempo = new TextView(this);
        barraTempo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        barraTempo.setTextColor(0xFFFFFFFF);
        barraTempo.setTypeface(Tema.forte(this));
        linha.addView(barraTempo, new android.widget.LinearLayout.LayoutParams(
                0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        barraDica = new TextView(this);
        barraDica.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        barraDica.setTextColor(Tema.TEXTO_2);
        linha.addView(barraDica);
        coluna.addView(linha);

        barra.addView(coluna, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));
        barra.setVisibility(View.GONE);
        raiz.addView(barra, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));
    }

    private android.graphics.drawable.Drawable desenhoBarra() {
        android.graphics.drawable.GradientDrawable fundo = new android.graphics.drawable.GradientDrawable();
        fundo.setColor(0xFF12306E);
        fundo.setStroke(Tela.dp(this, 2), 0xFF000000);
        android.graphics.drawable.GradientDrawable cheio = new android.graphics.drawable.GradientDrawable();
        cheio.setColor(Tema.CORAL);
        android.graphics.drawable.LayerDrawable camadas = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{fundo,
                        new android.graphics.drawable.ClipDrawable(cheio, Gravity.START,
                                android.graphics.drawable.ClipDrawable.HORIZONTAL)});
        camadas.setId(0, android.R.id.background);
        camadas.setId(1, android.R.id.progress);
        return camadas;
    }

    /** Filme ou episódio (tem duração); canal ao vivo não tem. */
    private boolean ehVod() {
        if (!getIntent().getBooleanExtra(EXTRA_VOD, false)) return false;
        try {
            return player != null && !preparando && player.getDuration() > 0;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private static String tempo(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s / 60) % 60, seg = s % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, seg)
                : String.format(java.util.Locale.ROOT, "%d:%02d", m, seg);
    }

    private final Runnable esconderBarra = () -> {
        if (player != null && !pausadoPeloUsuario && alvoBusca < 0) {
            barra.setVisibility(View.GONE);
        }
    };

    private final Runnable atualizaBarra = new Runnable() {
        @Override
        public void run() {
            if (barra.getVisibility() != View.VISIBLE) return;
            desenharBarra();
            relogio.postDelayed(this, 500);
        }
    };

    private void desenharBarra() {
        if (!ehVod()) return;
        try {
            long total = player.getDuration();
            long agora = alvoBusca >= 0 ? alvoBusca : player.getCurrentPosition();
            barraProgresso.setProgress((int) (agora * 1000 / total));
            String texto = tempo(agora) + " / " + tempo(total);
            if (alvoBusca >= 0) {
                long dif = alvoBusca - player.getCurrentPosition();
                texto += "    " + (dif >= 0 ? "+" : "−") + tempo(Math.abs(dif));
            } else if (pausadoPeloUsuario) {
                texto += "    ❚❚ Pausado";
            }
            barraTempo.setText(texto);
        } catch (IllegalStateException ignored) {
        }
    }

    // ------------------------------------------------------------ legendas e áudio

    private SharedPreferences prefsLegenda() {
        return getSharedPreferences("legendas", MODE_PRIVATE);
    }

    private MediaPlayer.TrackInfo[] faixas() {
        try {
            return player == null ? new MediaPlayer.TrackInfo[0] : player.getTrackInfo();
        } catch (RuntimeException e) {
            return new MediaPlayer.TrackInfo[0];
        }
    }

    private static String idioma(MediaPlayer.TrackInfo t, int n) {
        String l = t.getLanguage();
        if (l == null || l.isEmpty() || "und".equals(l)) return "Faixa " + n;
        java.util.Locale loc = new java.util.Locale(l);
        String nome = loc.getDisplayLanguage(new java.util.Locale("pt", "BR"));
        if (nome == null || nome.isEmpty() || nome.equals(l)) return l;
        return Character.toUpperCase(nome.charAt(0)) + nome.substring(1);
    }

    private int faixaLegendaAtiva = -1;

    private String legendaAtual() {
        if (faixaLegendaAtiva < 0) {
            String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
            return CatalogoFilmesSaimo.LEGENDADO.equals(q) ? "na imagem" : "desligadas";
        }
        MediaPlayer.TrackInfo[] f = faixas();
        return faixaLegendaAtiva < f.length ? idioma(f[faixaLegendaAtiva], 1) : "ligadas";
    }

    /** Liga a legenda escolhida da última vez (idioma), se a fonte tiver. */
    private void aplicarLegendaSalva(MediaPlayer mp) {
        String quer = prefsLegenda().getString("idioma", "");
        faixaLegendaAtiva = -1;
        if (quer.isEmpty()) return;
        MediaPlayer.TrackInfo[] f = faixas();
        for (int i = 0; i < f.length; i++) {
            if (f[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT
                    && (quer.equals(f[i].getLanguage()) || "*".equals(quer))) {
                try {
                    mp.selectTrack(i);
                    faixaLegendaAtiva = i;
                } catch (RuntimeException ignorada) {
                }
                return;
            }
        }
    }

    private void montarPainel(FrameLayout raiz) {
        painel = new android.widget.LinearLayout(this);
        painel.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable fundo = new android.graphics.drawable.GradientDrawable();
        fundo.setColor(0xF202195C);
        fundo.setStroke(Tela.dp(this, 4), 0xFF000000);
        painel.setBackground(fundo);
        int p = Tela.dp(this, 22);
        painel.setPadding(p, p, p, p);
        painel.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Tela.dp(this, 380),
                FrameLayout.LayoutParams.MATCH_PARENT);
        lp.gravity = Gravity.END;
        raiz.addView(painel, lp);
    }

    private TextView tituloPainel(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        v.setTextColor(Tema.TEXTO_2);
        v.setTypeface(Tema.forte(this));
        v.setPadding(0, Tela.dp(this, 14), 0, Tela.dp(this, 8));
        return v;
    }

    private TextView opcao(String texto, boolean marcada, View.OnClickListener acao) {
        TextView v = new TextView(this);
        v.setText((marcada ? "✓ " : "   ") + texto);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        v.setTypeface(Tema.forte(this));
        v.setTextColor(marcada ? Tema.CIANO : Tema.TEXTO);
        v.setFocusable(true);
        v.setClickable(true);
        v.setPadding(Tela.dp(this, 14), Tela.dp(this, 10), Tela.dp(this, 14), Tela.dp(this, 10));
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable foco = new android.graphics.drawable.GradientDrawable();
        foco.setColor(Tema.CIANO);
        foco.setStroke(Tela.dp(this, 3), 0xFF000000);
        android.graphics.drawable.GradientDrawable normal = new android.graphics.drawable.GradientDrawable();
        normal.setColor(Tema.CARTAO);
        normal.setStroke(Tela.dp(this, 3), 0xFF000000);
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{}, normal);
        v.setBackground(s);
        v.setOnFocusChangeListener((x, tem) -> v.setTextColor(tem ? Tema.MARINHO : (marcada ? Tema.CIANO : Tema.TEXTO)));
        v.setOnClickListener(acao);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Tela.dp(this, 6);
        v.setLayoutParams(lp);
        return v;
    }

    /** ▼ com a barra aberta: legendas (faixas de texto da fonte) e áudio (faixas de som). */
    private void abrirPainel() {
        painel.removeAllViews();
        MediaPlayer.TrackInfo[] f = faixas();
        View primeira = null;

        painel.addView(tituloPainel("LEGENDAS"));
        View desl = opcao("Desligadas", faixaLegendaAtiva < 0, v -> {
            if (faixaLegendaAtiva >= 0) {
                try {
                    player.deselectTrack(faixaLegendaAtiva);
                } catch (RuntimeException ignorada) {
                }
            }
            faixaLegendaAtiva = -1;
            legenda.setVisibility(View.GONE);
            prefsLegenda().edit().putString("idioma", "").apply();
            fecharPainel();
        });
        painel.addView(desl);
        primeira = desl;
        int nLeg = 0;
        for (int i = 0; i < f.length; i++) {
            if (f[i].getTrackType() != MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) continue;
            final int faixa = i;
            nLeg++;
            View o = opcao(idioma(f[i], nLeg), i == faixaLegendaAtiva, v -> {
                try {
                    player.selectTrack(faixa);
                    faixaLegendaAtiva = faixa;
                    String l = f[faixa].getLanguage();
                    prefsLegenda().edit().putString("idioma", l == null || l.isEmpty() ? "*" : l).apply();
                } catch (RuntimeException e) {
                    status.setVisibility(View.VISIBLE);
                    status.setText("Essa legenda não abriu nesta fonte");
                }
                fecharPainel();
            });
            painel.addView(o);
            if (i == faixaLegendaAtiva) primeira = o;
        }
        if (nLeg == 0) {
            TextView aviso = new TextView(this);
            String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
            aviso.setText(CatalogoFilmesSaimo.LEGENDADO.equals(q)
                    ? "Nesta versão a legenda já vem gravada na imagem."
                    : "Esta fonte não traz legendas separadas. Para legenda, escolha a versão Legendado na página.");
            aviso.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            aviso.setTextColor(Tema.TEXTO_2);
            painel.addView(aviso);
        }

        painel.addView(tituloPainel("ÁUDIO"));
        int nAudio = 0;
        int audioAtivo = -1;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                audioAtivo = player.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
            }
        } catch (RuntimeException ignorada) {
        }
        for (int i = 0; i < f.length; i++) {
            if (f[i].getTrackType() != MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) continue;
            final int faixa = i;
            nAudio++;
            boolean ativo = audioAtivo < 0 ? nAudio == 1 : i == audioAtivo;
            String nomeAudio = idioma(f[i], nAudio);
            if (nomeAudio.startsWith("Faixa ") && nAudio == 1) {
                String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
                if (CatalogoFilmesSaimo.DUBLADO.equals(q)) nomeAudio = "Português (dublado)";
                else if (CatalogoFilmesSaimo.LEGENDADO.equals(q)) nomeAudio = "Original";
            }
            painel.addView(opcao(nomeAudio, ativo, v -> {
                try {
                    player.selectTrack(faixa);
                } catch (RuntimeException e) {
                    status.setVisibility(View.VISIBLE);
                    status.setText("Esse áudio não abriu nesta fonte");
                }
                fecharPainel();
            }));
        }
        if (nAudio == 0) {
            String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
            painel.addView(opcao(CatalogoFilmesSaimo.DUBLADO.equals(q) ? "Português (dublado)" : "Original",
                    true, v -> fecharPainel()));
        }
        TextView nota = new TextView(this);
        nota.setText("A escolha de legenda fica guardada. Voltar fecha.");
        nota.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        nota.setTextColor(Tema.TEXTO_2);
        nota.setPadding(0, Tela.dp(this, 14), 0, 0);
        painel.addView(nota);

        relogio.removeCallbacks(esconderBarra);
        painel.setVisibility(View.VISIBLE);
        primeira.requestFocus();
    }

    private void fecharPainel() {
        painel.setVisibility(View.GONE);
        painel.removeAllViews();
        if (barra.getVisibility() == View.VISIBLE) mostrarBarra();
    }

    private void mostrarBarra() {
        if (!ehVod()) return;
        String chave = getIntent().getStringExtra(EXTRA_CHAVE);
        String rotulo = getIntent().getStringExtra(EXTRA_ROTULO);
        barraTitulo.setText(chave != null && rotulo != null
                ? chave.replaceAll(" \\(\\d{4}\\)$", "") : nome.replaceAll(" \\(\\d{4}\\)$", ""));
        StringBuilder sub = new StringBuilder();
        if (rotulo != null && chave != null) sub.append(rotulo).append("  ·  ");
        String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
        if (q != null && !q.isEmpty()) sub.append(q).append("  ·  ");
        sub.append("fonte ").append(indice + 1).append(" de ").append(fontes.size());
        sub.append("  ·  Legendas: ").append(legendaAtual());
        barraSub.setText(sub.toString());
        String dica = "◀ ▶ voltar e avançar";
        if (fontes.size() > 1) dica += " · ▲ trocar fonte";
        dica += " · ▼ áudio e legendas · OK pausa";
        barraDica.setText(dica);
        status.setVisibility(View.GONE);
        barra.setVisibility(View.VISIBLE);
        desenharBarra();
        relogio.removeCallbacks(atualizaBarra);
        relogio.postDelayed(atualizaBarra, 500);
        relogio.removeCallbacks(esconderBarra);
        if (!pausadoPeloUsuario) relogio.postDelayed(esconderBarra, BARRA_MS);
    }

    /** ◀ ▶ estilo YouTube: 10 s por toque, e acelera se o usuário continuar apertando. */
    private void buscar(int direcao) {
        try {
            long agora = System.currentTimeMillis();
            toquesBusca = agora - ultimoToqueBusca < 900 ? toquesBusca + 1 : 0;
            ultimoToqueBusca = agora;
            long passo = toquesBusca < 4 ? 10000 : toquesBusca < 10 ? 30000 : 60000;
            long base = alvoBusca >= 0 ? alvoBusca : player.getCurrentPosition();
            long total = player.getDuration();
            alvoBusca = Math.max(0, Math.min(total - 2000, base + direcao * passo));
            mostrarBarra();
            relogio.removeCallbacks(aplicarBusca);
            relogio.postDelayed(aplicarBusca, 700);
        } catch (IllegalStateException ignored) {
        }
    }

    private final Runnable aplicarBusca = () -> {
        if (player == null || alvoBusca < 0) return;
        try {
            paradas = 0;
            ultimaPosicao = -1;
            emBuffer = false;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                player.seekTo(alvoBusca, MediaPlayer.SEEK_CLOSEST_SYNC);
            } else {
                player.seekTo((int) alvoBusca);
            }
        } catch (IllegalStateException ignored) {
        }
        alvoBusca = -1;
        mostrarBarra();
    };

    private SharedPreferences posicoes() {
        return getSharedPreferences("posicoes", MODE_PRIVATE);
    }

    /** Guarda onde parou (filmes/episódios), para continuar depois. */
    private void guardarPosicao() {
        if (!ehVod()) return;
        try {
            long pos = player.getCurrentPosition(), total = player.getDuration();
            SharedPreferences.Editor e = posicoes().edit();
            if (pos < 60000 || total - pos < 120000) {
                e.remove(nome).remove(nome + "#d");
            } else {
                e.putLong(nome, pos).putLong(nome + "#d", total);
            }
            e.apply();
            String chave = getIntent().getStringExtra(EXTRA_CHAVE);
            String rotulo = getIntent().getStringExtra(EXTRA_ROTULO);
            if (rotulo == null) rotulo = "Parou em " + tempo(pos);
            Inicio.lembrar(this, chave, pos, total, rotulo, getIntent().getStringExtra(EXTRA_CAPA));
        } catch (IllegalStateException ignored) {
        }
    }

    private void retomarPosicao(MediaPlayer mp) {
        long salva = posicoes().getLong(nome, 0);
        try {
            if (salva > 0 && mp.getDuration() > salva + 60000) {
                mp.seekTo((int) salva);
                status.setVisibility(View.VISIBLE);
                status.setText("Continuando de " + tempo(salva) + " · ◀ volta");
                relogio.removeCallbacks(esconderAviso);
                relogio.postDelayed(esconderAviso, AVISO_MS);
            }
        } catch (IllegalStateException ignored) {
        }
    }

    private String mensagemSintonizando() {
        if (fontes.isEmpty()) {
            return "Sem fonte para " + nome + ".";
        }
        StringBuilder texto = new StringBuilder("Sintonizando ").append(nome).append('…');
        StringBuilder detalhe = new StringBuilder();
        if (fontes.size() > 1) {
            detalhe.append("fonte ").append(indice + 1).append('/').append(fontes.size());
        }
        String qualidade = fontes.get(indice).qualidade;
        if (qualidade != null && !qualidade.isEmpty()) {
            if (detalhe.length() > 0) {
                detalhe.append(" · ");
            }
            detalhe.append(qualidade);
        }
        if (detalhe.length() > 0) {
            texto.append(" (").append(detalhe).append(')');
        }
        return texto.toString();
    }

    private String mensagemTocando() {
        StringBuilder texto = new StringBuilder("Tocando · fonte ")
                .append(indice + 1).append('/').append(fontes.size());
        String qualidade = fontes.get(indice).qualidade;
        if (qualidade != null && !qualidade.isEmpty()) {
            texto.append(" · ").append(qualidade);
        }
        if (fontes.size() > 1) {
            texto.append("  ◀ ▶ troca");
        }
        return texto.toString();
    }

    private final Runnable esconderAviso = () -> {
        if (!preparando && player != null && player.isPlaying()) {
            status.setVisibility(View.GONE);
        }
    };

    private final Runnable timeoutPreparo = () -> {
        if (preparando) {
            falhou("demorou para abrir");
        }
    };

    private final Runnable vigia = new Runnable() {
        @Override
        public void run() {
            if (player == null || preparando || pausadoPeloUsuario) {
                return;
            }
            try {
                if (emBuffer) {
                    // Stream aberto mas sem entregar dados: não espera para sempre.
                    if (System.currentTimeMillis() - desdeBuffer > LIMITE_BUFFER_MS) {
                        falhou("carregando");
                        return;
                    }
                } else if (!player.isPlaying()) {
                    // Parou sozinho e ninguém pausou: dá uma segunda chance curta.
                    paradas++;
                    if (paradas >= 2) {
                        falhou("parou");
                        return;
                    }
                } else {
                    int posicao = player.getCurrentPosition();
                    // posição 0 constante é comum em alguns streams ao vivo:
                    // sem sinal confiável, não conta como travamento.
                    if (posicao > 0) {
                        if (posicao == ultimaPosicao) {
                            paradas++;
                            if (paradas >= PARADAS_PARA_TROCAR) {
                                falhou("travou");
                                return;
                            }
                        } else {
                            paradas = 0;
                            ultimaPosicao = posicao;
                            if (posicao / INTERVALO_VIGIA_MS % 5 == 0) guardarPosicao();
                        }
                    } else {
                        paradas = 0;
                    }
                }
            } catch (IllegalStateException ignored) {
                return;
            }
            relogio.postDelayed(this, INTERVALO_VIGIA_MS);
        }
    };

    private void agendarVigia() {
        relogio.removeCallbacks(vigia);
        relogio.postDelayed(vigia, INTERVALO_VIGIA_MS);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (player == null && !fontes.isEmpty()) {
            iniciar();
        } else if (player != null) {
            player.setDisplay(holder);
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (player != null) {
            player.setDisplay(null);
        }
    }

    private void iniciar() {
        if (indice < 0 || indice >= fontes.size()) {
            mostrarSemSinal();
            return;
        }
        if (emSonda) {
            // Sonda em andamento: quem escolhe a primeira fonte é o retorno dela.
            return;
        }
        // Primeira abertura e nenhuma fonte conhecida por já ter funcionado:
        // testa as candidatas em paralelo antes de escolher — evita gastar até
        // 12 s de timeout em URL morta (DNS sumido, 403, manifesto sem segmento).
        if (!sondaFeita && fontes.size() > 1 && !RankingFontes.algumaBoa(this, fontes)) {
            sondaFeita = true;
            emSonda = true;
            preparando = true;
            android.util.Log.i("CanaisTV", "sonda iniciada: "
                    + Math.min(fontes.size(), Sonda.MAX_TESTADAS) + " de "
                    + fontes.size() + " fontes de " + nome);
            status.setVisibility(View.VISIBLE);
            status.setText("Testando as fontes de " + nome + "… ("
                    + Math.min(fontes.size(), Sonda.MAX_TESTADAS) + ")");
            Sonda.testar(this, fontes, resultados -> {
                emSonda = false;
                if (isFinishing() || isDestroyed() || player != null) {
                    return;
                }
                aplicarSonda(resultados);
                if (!superficieValida()) {
                    // Sem superfície ainda: surfaceCreated chama iniciar() de novo
                    // e, como a sonda já foi, ele segue direto para tocar.
                    return;
                }
                iniciarMidia();
            });
            return;
        }
        if (!sondaFeita && fontes.size() > 1) {
            android.util.Log.i("CanaisTV",
                    "sonda dispensada: " + nome + " já tem fonte boa");
        }
        sondaFeita = true;
        iniciarMidia();
    }

    /**
     * Reordena com o resultado do sonde: quem respondeu com conteúdo real vem
     * primeiro, quem não foi testado mantém a ordem do catálogo e quem não
     * respondeu vai para o fim — sem sair da lista, caso todas falhem.
     */
    private void aplicarSonda(List<Boolean> resultados) {
        List<Fonte> ok = new ArrayList<>();
        List<Fonte> incertas = new ArrayList<>();
        List<Fonte> ruins = new ArrayList<>();
        for (int i = 0; i < fontes.size(); i++) {
            Boolean resposta = resultados != null && i < resultados.size()
                    ? resultados.get(i) : null;
            Fonte fonte = fontes.get(i);
            if (Boolean.TRUE.equals(resposta)) {
                ok.add(fonte);
            } else if (Boolean.FALSE.equals(resposta)) {
                ruins.add(fonte);
            } else {
                incertas.add(fonte);
            }
        }
        fontes.clear();
        fontes.addAll(ok);
        fontes.addAll(incertas);
        fontes.addAll(ruins);
        if (indice >= fontes.size()) {
            indice = 0;
        }
    }

    /**
     * getHolder().getSurface() nunca é null — depois que a tela some ele devolve
     * uma superfície já liberada, e setDisplay nela derruba o app. Só isValid() diz.
     */
    private boolean superficieValida() {
        if (surface == null) {
            return false;
        }
        android.view.Surface s = surface.getHolder().getSurface();
        return s != null && s.isValid();
    }

    private void iniciarMidia() {
        if (indice < 0 || indice >= fontes.size()) {
            mostrarSemSinal();
            return;
        }
        if (!superficieValida() || isFinishing()) {
            // Saiu da tela no meio de uma troca de fonte: surfaceCreated retoma ao voltar.
            liberar();
            return;
        }

        liberar();
        cortina.setVisibility(View.VISIBLE);
        preparando = true;
        renderizou = false;
        pausadoPeloUsuario = false;
        emBuffer = false;
        desdeBuffer = 0;
        inicioPreparo = System.currentTimeMillis();
        ultimaPosicao = -1;
        paradas = 0;

        status.setVisibility(View.VISIBLE);
        status.setText(mensagemSintonizando());

        Fonte fonte = fontes.get(indice);
        final int minha = geracao;

        MediaPlayer novo = new MediaPlayer();
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            novo.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
        } else {
            // Android 4.4: AudioAttributes não existe; usa o fluxo de música clássico.
            novo.setAudioStreamType(android.media.AudioManager.STREAM_MUSIC);
        }
        try {
            novo.setDisplay(surface.getHolder());
        } catch (IllegalArgumentException superficieLiberada) {
            // A tela sumiu entre a checagem e aqui: desiste em silêncio.
            novo.release();
            return;
        }
        novo.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);

        novo.setOnTimedTextListener((mp, texto) -> {
            if (minha != geracao) return;
            String t = texto == null ? null : texto.getText();
            if (t == null || t.trim().isEmpty()) {
                legenda.setVisibility(View.GONE);
            } else {
                legenda.setText(t.trim());
                legenda.setVisibility(View.VISIBLE);
            }
        });
        novo.setOnPreparedListener(mp -> {
            if (minha != geracao) {
                return;
            }
            relogio.removeCallbacks(timeoutPreparo);
            // Preparado não quer dizer imagem na tela: vários espelhos abrem o
            // stream e ficam em preto. Só confirma no primeiro quadro.
            try {
                mp.start();
                retomarPosicao(mp);
                aplicarLegendaSalva(mp);
            } catch (IllegalStateException e) {
                falhou("não iniciou");
                return;
            }
            timeoutImagem = () -> {
                if (minha != geracao || renderizou) {
                    return;
                }
                if (posicaoAvancou(mp)) {
                    confirmarImagem(fonte, mp);
                    return;
                }
                falhou("sem imagem");
            };
            relogio.postDelayed(timeoutImagem, TIMEOUT_IMAGEM_MS);
        });

        novo.setOnInfoListener((mp, what, extra) -> {
            if (minha != geracao) {
                return false;
            }
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                confirmarImagem(fonte, mp);
            } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                emBuffer = true;
                desdeBuffer = System.currentTimeMillis();
            } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                emBuffer = false;
            }
            return false;
        });

        novo.setOnCompletionListener(mp -> {
            if (minha != geracao || !renderizou || !ehVod()) return;
            try {
                long dur = mp.getDuration(), pos = mp.getCurrentPosition();
                if (dur > 0 && pos > 0) {
                    ultimaDur = dur;
                    ultimaPos = Math.max(ultimaPos, pos);
                }
            } catch (IllegalStateException ignored) {
            }
            // Fim do filme/episódio: não é falha de fonte. Alguns aparelhos zeram a
            // posição ao terminar, por isso vale a última anotada.
            if (pertoDoFim()) fimDoVideo("completou");
        });

        novo.setOnErrorListener((mp, what, extra) -> {
            if (minha != geracao) {
                return true;
            }
            // Várias fontes encerram o episódio com "erro" em vez de fim normal.
            if (ehVod() && renderizou && pertoDoFim()) {
                fimDoVideo("erro no fim " + what + "/" + extra);
                return true;
            }
            falhou("erro " + what + "/" + extra);
            return true;
        });

        try {
            Map<String, String> cabecalhos = new HashMap<>();
            if (fonte.referer != null && !fonte.referer.isEmpty()) {
                cabecalhos.put("Referer", fonte.referer);
            }
            if (fonte.userAgent != null && !fonte.userAgent.isEmpty()) {
                cabecalhos.put("User-Agent", fonte.userAgent);
            }

            // https passa pela ponte local (o HTTPS do player do 4.4 não fala com
            // servidores de hoje); ela já repassa Referer/User-Agent em todo pedido.
            String endereco = ProxyHls.envolver(fonte.url, fonte.referer, fonte.userAgent);
            if (cabecalhos.isEmpty() || !endereco.equals(fonte.url)) {
                novo.setDataSource(endereco);
            } else {
                // Vários CDNs respondem 403 sem o Referer/User-Agent do site de origem.
                novo.setDataSource(getApplicationContext(), Uri.parse(endereco), cabecalhos);
            }
            novo.prepareAsync();
            player = novo;
            relogio.postDelayed(timeoutPreparo, TIMEOUT_PREPARO_MS);
        } catch (IOException | IllegalArgumentException e) {
            novo.release();
            falhou("endereço inválido");
        }
    }

    /**
     * Primeiro quadro na tela: agora sim a fonte é boa. Antes disso, um espelho
     * pode "abrir" e ficar preto para sempre.
     */
    private void confirmarImagem(Fonte fonte, MediaPlayer mp) {
        relogio.removeCallbacks(vigiaFim);
        relogio.postDelayed(vigiaFim, 1000);
        if (renderizou) {
            return;
        }
        renderizou = true;
        preparando = false;
        cortina.setVisibility(View.GONE);
        relogio.removeCallbacks(timeoutPreparo);
        android.util.Log.i("CanaisTV", "tocando: " + nome + " fonte " + (indice + 1));
        if (timeoutImagem != null) {
            relogio.removeCallbacks(timeoutImagem);
        }
        emBuffer = false;

        long levou = System.currentTimeMillis() - inicioPreparo;
        int altura = 0;
        try {
            altura = mp.getVideoHeight();
        } catch (IllegalStateException ignored) {
        }
        RankingFontes.marcarSucesso(this, fonte.url, levou, altura);

        status.setVisibility(View.VISIBLE);
        status.setText(mensagemTocando());
        relogio.removeCallbacks(esconderAviso);
        relogio.postDelayed(esconderAviso, AVISO_MS);
        ultimaPosicao = -1;
        paradas = 0;
        agendarVigia();

        // 60 fps / H.265 esta TV não mostra direito: marca a fonte (sai da
        // lista nas próximas vezes) e passa para a próxima. A ponte mede os
        // quadros nos primeiros segmentos; confere agora e daqui a pouco.
        final int minha = geracao;
        verificarCompatibilidade(fonte, minha);
        relogio.postDelayed(() -> verificarCompatibilidade(fonte, minha), 6000);
    }

    private void verificarCompatibilidade(Fonte fonte, int minha) {
        if (minha != geracao || isFinishing()) {
            return;
        }
        String motivo = ProxyHls.incompatibilidadeAtual();
        if (motivo == null) {
            return;
        }
        Compatibilidade.marcar(this, fonte.url, motivo);
        android.util.Log.i("CanaisTV", nome + " fonte " + (indice + 1) + " não serve nesta TV: " + motivo);
        falhou(motivo + ", a TV não acompanha");
    }

    /** Fallback para aparelhos que não avisam do primeiro quadro. */
    private boolean posicaoAvancou(MediaPlayer mp) {
        try {
            return mp.getCurrentPosition() > 800;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** Uma fonte falhou: registra e desce para a próxima. */
    private void falhou(String motivo) {
        preparando = false;
        renderizou = false;
        emBuffer = false;
        android.util.Log.i("CanaisTV", "falhou: " + nome + " fonte " + (indice + 1) + " (" + motivo + ")");
        Fonte fonte = indice >= 0 && indice < fontes.size() ? fontes.get(indice) : null;
        if (fonte != null) {
            // Falhou mas a ponte já viu 60 fps/H.265: nem adianta tentar de novo.
            String incompativel = ProxyHls.incompatibilidadeAtual();
            if (incompativel != null && !motivo.contains("TV não acompanha")) {
                Compatibilidade.marcar(this, fonte.url, incompativel);
            }
            RankingFontes.marcarFalha(this, fonte.url);
        }
        liberar();
        indice++;
        if (indice < fontes.size()) {
            if (superficieValida()) {
                iniciar();
            }
        } else {
            mostrarSemSinal();
        }
    }

    private void mostrarSemSinal() {
        preparando = false;
        status.setVisibility(View.VISIBLE);
        status.setText("Sem sinal deste canal (" + fontes.size() + " fonte(s) tentada(s)).\n"
                + "OK tenta de novo · ◀ ▶ escolhe a fonte · Voltar retorna à lista.");
    }

    /** Troca de fonte na mão, sem marcar falha. */
    private void trocar(int passo) {
        if (fontes.size() < 2) {
            return;
        }
        indice = (indice + passo + fontes.size()) % fontes.size();
        if (superficieValida()) {
            iniciar();
        } else {
            status.setVisibility(View.VISIBLE);
            status.setText(mensagemSintonizando());
        }
    }

    private void liberar() {
        geracao++;
        relogio.removeCallbacks(timeoutPreparo);
        if (timeoutImagem != null) {
            relogio.removeCallbacks(timeoutImagem);
            timeoutImagem = null;
        }
        relogio.removeCallbacks(vigia);
        relogio.removeCallbacks(esconderAviso);
        relogio.removeCallbacks(aplicarBusca);
        relogio.removeCallbacks(atualizaBarra);
        alvoBusca = -1;
        if (barra != null) barra.setVisibility(View.GONE);
        preparando = false;
        emBuffer = false;
        if (player != null) {
            try {
                player.reset();
            } catch (Exception ignored) {
            }
            player.release();
            player = null;
        }
    }

    private void alternar() {
        if (player == null) {
            indice = 0;
            if (superficieValida()) {
                iniciar();
            }
            return;
        }
        if (preparando) {
            return;
        }
        try {
            if (player.isPlaying()) {
                pausadoPeloUsuario = true;
                relogio.removeCallbacks(vigia);
                player.pause();
                guardarPosicao();
                if (ehVod()) {
                    mostrarBarra();
                } else {
                    status.setVisibility(View.VISIBLE);
                    status.setText("Pausado · OK continua · Voltar retorna à lista");
                }
            } else {
                pausadoPeloUsuario = false;
                emBuffer = false;
                player.start();
                status.setVisibility(View.GONE);
                agendarVigia();
                if (ehVod()) mostrarBarra();
            }
        } catch (IllegalStateException ignored) {
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (painel != null && painel.getVisibility() == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                fecharPainel();
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }
        if (ehVod()) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    buscar(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    buscar(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (barra.getVisibility() == View.VISIBLE) abrirPainel();
                    else mostrarBarra();
                    return true;
                case KeyEvent.KEYCODE_INFO:
                case KeyEvent.KEYCODE_CAPTIONS:
                    abrirPainel();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (barra.getVisibility() == View.VISIBLE && fontes.size() > 1) {
                        guardarPosicao();
                        barra.setVisibility(View.GONE);
                        trocar(1);
                    } else {
                        mostrarBarra();
                    }
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (barra.getVisibility() == View.VISIBLE && !pausadoPeloUsuario) {
                        barra.setVisibility(View.GONE);
                        return true;
                    }
                    guardarPosicao();
                    break;
                default:
                    break;
            }
        }
        // Ao vivo: ▲ ▼ (e CH+ CH−) trocam de canal; ◀ ▶ trocam a fonte.
        if (!ehVod() && podeZapear()) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
                zapear(-1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                zapear(1);
                return true;
            }
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                if (fontes.size() > 1) {
                    trocar(-1);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (fontes.size() > 1) {
                    trocar(1);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                alternar();
                return true;
            default:
                break;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Sair da tela pausa o canal: o vigia não pode confundir isso com travamento.
        guardarPosicao();
        pausadoPeloUsuario = true;
        relogio.removeCallbacks(vigia);
        try {
            if (player != null && player.isPlaying()) {
                player.pause();
            }
        } catch (IllegalStateException ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (player != null && renderizou && pausadoPeloUsuario) {
            try {
                pausadoPeloUsuario = false;
                emBuffer = false;
                player.start();
                agendarVigia();
            } catch (IllegalStateException ignored) {
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Fora da tela (HOME, outro app): solta o stream e a memória. A TV tem ~450 MB;
        // um player pausado segurando conexão e buffer pesa nos outros apps.
        // Ao voltar, surfaceCreated() vê player == null e reabre a mesma fonte.
        liberar();
    }

    @Override
    protected void onDestroy() {
        relogio.removeCallbacks(vigiaFim);
        liberar();
        super.onDestroy();
    }
}
