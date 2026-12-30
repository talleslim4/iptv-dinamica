package app.tvtiles.iptv;

import android.app.Activity;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Player de tela cheia com ExoPlayer/Media3 — caminho POTENTE (API 23+).
 *
 * Espelha a PlayerActivity (MediaPlayer, aparelhos fracos): mesmas teclas, mesma
 * UI (barra de VOD, painel de áudio/legendas, faixa de zap), mesmo ranking/
 * fallback de fontes (RankingFontes + Sonda) e a mesma distinção ao vivo/VOD por
 * EXTRA_VOD. Diferenças: HTTPS nativo (sem ProxyHls), HLS/DASH robusto, HEVC/AV1,
 * recuperação de erro do próprio ExoPlayer — então não há as travas de 60fps/H.265
 * (isso é limite do aparelho fraco). Queda ou imagem congelada no meio reabre a MESMA
 * fonte antes de trocar (ver retomarOuFalhar); filme volta no ponto em que estava.
 *
 * ◀ ▶ buscam no VOD (ou trocam de fonte no ao vivo). ▲ troca fonte (VOD) / zap (ao
 * vivo). ▼ abre barra e painel. OK toca/pausa. Voltar sai.
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerExoActivity extends BaseActivity {

    private static final String PADRAO_UA =
            "Mozilla/5.0 (Linux; Android 9; Android TV) AppleWebKit/537.36 Chrome/120 Safari/537.36";

    private static final int TIMEOUT_PREPARO_MS = 20000;
    private static final int AVISO_MS = 2600;
    /** Ao vivo: tempo sem dados até reabrir (igual ao LIMITE_BUFFER_MS da PlayerActivity). */
    private static final int LIMITE_BUFFER_MS = 15000;
    /** Filme: mais folga, porque um avanço longo em servidor lento demora sem ter caído. */
    private static final int LIMITE_BUFFER_VOD_MS = 30000;
    /** O player diz que toca, mas a imagem ou o tempo não anda por este tanto: congelou. */
    private static final int CONGELADO_MS = 12000;
    private static final int INTERVALO_VIGIA_MS = 3000;
    /** Reaberturas seguidas da mesma fonte, sem tocar ESTAVEL_MS entre elas, até ir para a próxima. */
    private static final int MAX_RETOMADAS = 3;
    private static final long ESTAVEL_MS = 20000;
    /** Servidor que encerra antes disso só manda um pedaço: não adianta insistir nele. */
    private static final long CURTA_MS = 10000;
    /** Tocou isto sem cair: o servidor está firme. */
    private static final long FIRME_MS = 60000;
    private static final int BARRA_MS = 4500;

    // --- superfície e overlays
    private SurfaceView surface;
    private FrameLayout cortina;            // preto até o 1º quadro
    private TextView status;
    private TextView legenda;               // legendas embutidas (via onCues)
    private ControlesPlayer barra;
    private TextView barraTitulo, barraSub, barraTempo, barraDica;
    private BarraTempo barraProgresso;
    private android.widget.LinearLayout painel;

    // --- player
    private ExoPlayer player;
    private final Handler relogio = new Handler(Looper.getMainLooper());
    private boolean renderizou;
    private boolean pausadoPeloUsuario;
    private long inicioPreparo;
    private int retomadas;
    private long tocandoDesde;              // quando abriu ou voltou; 0 = ainda não voltou
    private long caiuEm;
    private long quadrosVistos, posVista, andouEm; // vigia de imagem congelada
    private long pontoVod;                  // onde o filme caiu, para reabrir ou trocar de fonte

    // --- fontes / fallback
    private String nome = "Canal";
    private final List<Fonte> fontes = new ArrayList<>();
    private int indice;
    private boolean sondaFeita;
    private boolean emSonda;
    private String resolvendoRedeFlix;
    private final GestoZap gestoZap = new GestoZap();

    // --- busca (seek) VOD
    private long alvoBusca = -1;
    private int toquesBusca;
    private long ultimoToqueBusca;

    // --- fim de VOD
    private boolean terminouJa;
    private long ultimaPos = -1, ultimaDur = -1;
    private boolean arquivo;                // a conexão já insiste sozinha (RetomaDataSource)
    private long maiorDur;                  // duração do filme nesta fonte (a lista pode encolher numa queda)

    private int faixaLegendaAtiva = -1; // só para o rótulo "Legendas:" da barra

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Capacidade.iniciar(this);
        lerIntent();
        montarTela();
        EntradaTv.liberarSom(this);
        if (fontes.isEmpty()) {
            status.setText("Sem transmissão agora.\nVoltar retorna à lista.");
        } else {
            iniciar();
        }
    }

    private void lerIntent() {
        String extraNome = getIntent().getStringExtra(PlayerActivity.EXTRA_NOME);
        if (extraNome != null) nome = extraNome;

        String[] urls = getIntent().getStringArrayExtra(PlayerActivity.EXTRA_URLS);
        String[] referers = getIntent().getStringArrayExtra(PlayerActivity.EXTRA_REFERERS);
        String[] agentes = getIntent().getStringArrayExtra(PlayerActivity.EXTRA_AGENTES);
        String[] qualidades = getIntent().getStringArrayExtra(PlayerActivity.EXTRA_QUALIDADES);
        if (urls == null || urls.length == 0) {
            String unica = getIntent().getStringExtra(PlayerActivity.EXTRA_URL);
            urls = unica == null ? new String[0] : new String[]{unica};
        }
        for (int i = 0; i < urls.length; i++) {
            if (!Fonte.utilizavel(urls[i])) continue;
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

    /** Filme/episódio (pode acabar); canal ao vivo nunca "acaba" (EXTRA_VOD é a verdade). */
    private boolean ehVod() {
        return getIntent().getBooleanExtra(PlayerActivity.EXTRA_VOD, false);
    }

    private boolean temDuracao() {
        return player != null && player.getDuration() > 0
                && player.getDuration() != C.TIME_UNSET;
    }

    // ------------------------------------------------------------------ tela

    private void montarTela() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout raiz = new FrameLayout(this);

        surface = new SurfaceView(this);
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

        status = ControlesPlayer.aviso(raiz);
        status.setText(mensagemSintonizando());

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
        if (!Tela.televisao(this) && podeZapear()) GestoZap.dicaUmaVez(this);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (!ehVod() && podeZapear() && (painel == null || painel.getVisibility() != View.VISIBLE)) {
            int passo = gestoZap.analisar(ev, Tela.dp(this, 64));
            if (passo != 0) {
                zapear(passo);
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void montarBarra(FrameLayout raiz) {
        barra = new ControlesPlayer(this);
        barraTitulo = barra.titulo;
        barraSub = barra.sub;
        barraTempo = barra.tempo;
        barraDica = barra.dica;
        barraProgresso = barra.progresso;
        barra.setVisibility(View.GONE);
        raiz.addView(barra, new FrameLayout.LayoutParams(-1, -1));
    }

    private void montarPainel(FrameLayout raiz) {
        painel = ControlesPlayer.painelLateral(raiz);
    }

    // ------------------------------------------------------------------ zap (ao vivo)

    private boolean podeZapear() {
        return PlayerActivity.zapLista != null && PlayerActivity.zapLista.size() > 1
                && PlayerActivity.zapPos >= 0 && PlayerActivity.zapPos < PlayerActivity.zapLista.size()
                && PlayerActivity.zapLista.get(PlayerActivity.zapPos).name.equals(nome);
    }

    private void zapear(int passo) {
        int n = PlayerActivity.zapLista.size();
        PlayerActivity.zapPos = (PlayerActivity.zapPos + passo + n) % n;
        liberar();
        startActivity(PlayerActivity.intentPara(this, PlayerActivity.zapLista.get(PlayerActivity.zapPos)));
        finish();
        overridePendingTransition(0, 0);
    }

    private String rotuloCanal(int pos) {
        int n = PlayerActivity.zapLista.size();
        int i = (pos + n) % n;
        return String.format(java.util.Locale.ROOT, "%03d", i + 1) + " · " + GradeAoVivo.nomeLimpo(PlayerActivity.zapLista.get(i).name);
    }

    private void mostrarFaixaCanal(FrameLayout raiz) {
        if (!podeZapear()) return;
        View faixa = ControlesPlayer.faixaCanal(raiz, rotuloCanal(PlayerActivity.zapPos - 1),
                rotuloCanal(PlayerActivity.zapPos), rotuloCanal(PlayerActivity.zapPos + 1));
        relogio.postDelayed(() -> faixa.setVisibility(View.GONE), 4000);
    }

    // ------------------------------------------------------------------ início / fontes

    private void iniciar() {
        if (indice < 0 || indice >= fontes.size()) {
            mostrarSemSinal();
            return;
        }
        if (emSonda) return;
        // Primeira abertura sem fonte conhecida boa: testa candidatas em paralelo.
        if (!sondaFeita && fontes.size() > 1 && !RankingFontes.algumaBoa(this, fontes)) {
            sondaFeita = true;
            emSonda = true;
            status.setVisibility(View.VISIBLE);
            status.setText("Procurando a melhor transmissão de " + nome + "…");
            Sonda.testar(this, fontes, resultados -> {
                emSonda = false;
                if (isFinishing() || isDestroyed() || player != null) return;
                aplicarSonda(resultados);
                iniciarMidia();
            });
            return;
        }
        sondaFeita = true;
        iniciarMidia();
    }

    private void aplicarSonda(List<Boolean> resultados) {
        List<Fonte> ok = new ArrayList<>(), incertas = new ArrayList<>(), ruins = new ArrayList<>();
        for (int i = 0; i < fontes.size(); i++) {
            Boolean r = resultados != null && i < resultados.size() ? resultados.get(i) : null;
            Fonte f = fontes.get(i);
            if (Boolean.TRUE.equals(r)) ok.add(f);
            else if (Boolean.FALSE.equals(r)) ruins.add(f);
            else incertas.add(f);
        }
        fontes.clear();
        fontes.addAll(ok);
        fontes.addAll(incertas);
        fontes.addAll(ruins);
        if (indice >= fontes.size()) indice = 0;
    }

    private void iniciarMidia() {
        if (indice < 0 || indice >= fontes.size()) {
            mostrarSemSinal();
            return;
        }
        if (isFinishing()) return;
        final Fonte fonteRede = fontes.get(indice);
        if (RedeFlix.ehUrl(fonteRede.url)) {
            final String original = fonteRede.url;
            final int pedido = indice;
            if (original.equals(resolvendoRedeFlix)) return;
            liberar();
            resolvendoRedeFlix = original;
            cortina.setVisibility(View.VISIBLE);
            status.setVisibility(View.VISIBLE);
            status.setText("Conectando...");
            new Thread(() -> {
                final String real = RedeFlix.resolver(original);
                relogio.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (indice != pedido) return;
                    resolvendoRedeFlix = null;
                    if (real == null) {
                        falhou("RedeFlix indisponivel");
                        return;
                    }
                    Fonte atual = fontes.get(pedido);
                    fontes.set(pedido, new Fonte(real, atual.referer, atual.userAgent, atual.qualidade));
                    iniciarMidia();
                });
            }, "redeflix").start();
            return;
        }
        liberar();
        cortina.setVisibility(View.VISIBLE);
        renderizou = false;
        pausadoPeloUsuario = false;
        terminouJa = false;
        maiorDur = 0;
        retomadas = 0;
        tocandoDesde = 0;
        inicioPreparo = System.currentTimeMillis();
        status.setVisibility(View.VISIBLE);
        status.setText(mensagemSintonizando());

        Fonte fonte = fontes.get(indice);
        Map<String, String> props = new HashMap<>();
        if (fonte.referer != null && !fonte.referer.isEmpty()) props.put("Referer", fonte.referer);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(fonte.userAgent != null && !fonte.userAgent.isEmpty() ? fonte.userAgent : PADRAO_UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8000)
                .setReadTimeoutMs(20000)
                .setKeepPostFor302Redirects(true);
        if (!props.isEmpty()) http.setDefaultRequestProperties(props);

        // Arquivo (não .m3u8): corte de conexão é refeito por baixo, sem parar a imagem.
        boolean local = fonte.url.startsWith("file://");
        arquivo = ehVod() && !local && !fonte.url.toLowerCase(java.util.Locale.ROOT).contains(".m3u8");
        ExoPlayer novo = new ExoPlayer.Builder(this, VolumeIgual.fabrica(this, nome))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(arquivo
                        ? RetomaDataSource.fabrica(http)
                        : new DefaultDataSource.Factory(this, http)))
                .build();
        novo.setVideoSurfaceView(surface);
        novo.addListener(ouvinte);

        // Legenda embutida: por padrão desligada; liga a salva (idioma) quando as faixas chegarem.
        String quer = prefsLegenda().getString("idioma", "");
        novo.setTrackSelectionParameters(novo.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, quer.isEmpty())
                .build());

        novo.setMediaItem(MediaItem.fromUri(Uri.parse(fonte.url)));
        novo.setPlayWhenReady(true);
        novo.prepare();
        player = novo;
        relogio.postDelayed(timeoutPreparo, TIMEOUT_PREPARO_MS);
    }

    private final Runnable timeoutPreparo = () -> {
        if (!renderizou) falhou("demorou para abrir");
    };

    private final Player.Listener ouvinte = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            relogio.removeCallbacks(semDados);
            if (state == Player.STATE_READY) {
                medirDuracao();
                if (tocandoDesde == 0) {
                    tocandoDesde = android.os.SystemClock.elapsedRealtime();
                    if (retomadas > 0) {
                        status.setVisibility(View.GONE);
                        android.util.Log.i("CanaisTV", "voltou (exo): " + nome + " fonte " + (indice + 1)
                                + " em " + (tocandoDesde - caiuEm) + " ms");
                    }
                }
                aplicarLegendaSalva();
            } else if (state == Player.STATE_BUFFERING) {
                if (renderizou) relogio.postDelayed(semDados, limiteBuffer());
            } else if (state == Player.STATE_ENDED) {
                if (ehVod() && maiorDur > 0 && !pertoDoFim()) retomarOuFalhar("acabou antes da hora");
                else if (ehVod()) fimDoVideo("fim");
                else if (renderizou) encerrou(); // ao vivo não acaba
            }
        }

        @Override
        public void onRenderedFirstFrame() {
            confirmarImagem();
        }

        @Override
        public void onVideoSizeChanged(VideoSize size) {
            // nada: só para registrar altura no confirmarImagem
        }

        @Override
        public void onPlayerError(PlaybackException e) {
            // Caiu atrás da janela ao vivo (DVR): re-sintoniza a MESMA fonte, não falha.
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && player != null) {
                player.seekToDefaultPosition();
                player.prepare();
                return;
            }
            retomarOuFalhar("erro " + e.getErrorCodeName());
        }

        @Override
        public void onTracksChanged(Tracks tracks) {
            if (painel.getVisibility() == View.VISIBLE) abrirPainel();
        }

        @Override
        public void onCues(CueGroup cueGroup) {
            StringBuilder sb = new StringBuilder();
            for (Cue c : cueGroup.cues) {
                if (c.text != null && c.text.length() > 0) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(c.text);
                }
            }
            if (sb.length() == 0) {
                legenda.setVisibility(View.GONE);
            } else {
                legenda.setText(sb.toString());
                legenda.setVisibility(View.VISIBLE);
            }
        }
    };

    private final Runnable semDados = new Runnable() {
        @Override
        public void run() {
            if (player == null) return;
            if (!player.getPlayWhenReady()) relogio.postDelayed(this, limiteBuffer()); // pausado
            else retomarOuFalhar("sem dados");
        }
    };

    private int limiteBuffer() {
        return ehVod() ? LIMITE_BUFFER_VOD_MS : LIMITE_BUFFER_MS;
    }

    /** O ExoPlayer não avisa quando a imagem para e o som (ou o relógio) segue: confere os quadros. */
    private final Runnable vigia = new Runnable() {
        @Override
        public void run() {
            if (player == null) return;
            relogio.postDelayed(this, INTERVALO_VIGIA_MS);
            long agora = android.os.SystemClock.elapsedRealtime();
            long pos = player.getCurrentPosition(), quadros = -1;
            androidx.media3.exoplayer.DecoderCounters c = player.getVideoDecoderCounters();
            if (c != null) {
                c.ensureUpdated();
                quadros = c.renderedOutputBufferCount;
            }
            medirDuracao();
            // Nos créditos a imagem pode acabar antes do som: basta o relógio andar.
            boolean andou = pos != posVista && (quadros < 0 || quadros != quadrosVistos || ehVod() && pertoDoFim());
            posVista = pos;
            quadrosVistos = quadros;
            if (andou || !player.isPlaying() || !surface.getHolder().getSurface().isValid()) {
                andouEm = agora;
            } else if (agora - andouEm >= CONGELADO_MS) {
                andouEm = agora;
                player.stop(); // solta o decodificador, que pode ser quem travou
                retomarOuFalhar("imagem congelada");
            }
        }
    };

    private void medirDuracao() {
        if (ehVod() && player != null && player.getDuration() > maiorDur) maiorDur = player.getDuration();
    }

    /** Falta menos de 60 s (ou 3%) para o fim: mesma conta da PlayerActivity. */
    private boolean pertoDoFim() {
        long pos = player == null ? 0 : player.getCurrentPosition();
        if (pos <= 0) pos = pontoVod;
        return maiorDur > 0 && pos > 0 && (maiorDur - pos < 60000 || pos > maiorDur * 0.97);
    }

    private void marcarPonto() {
        if (ehVod() && renderizou && player != null && player.getCurrentPosition() > 0) {
            pontoVod = player.getCurrentPosition();
        }
    }

    private final Runnable firme = new Runnable() {
        @Override
        public void run() {
            if (player == null || ehVod()) return;
            if (player.isPlaying() && tocandoDesde > 0
                    && android.os.SystemClock.elapsedRealtime() - tocandoDesde >= FIRME_MS - 1000) {
                RankingFontes.servidorFirme(PlayerExoActivity.this, fontes.get(indice).url);
            }
            relogio.postDelayed(this, FIRME_MS);
        }
    };

    /** Servidor que cai em vários canais perde a vez, inclusive no resto desta fila. */
    private void contarQueda() {
        if (ehVod() || indice < 0 || indice >= fontes.size()) return;
        if (!RankingFontes.servidorCaiu(this, fontes.get(indice).url)) return;
        List<Fonte> resto = fontes.subList(indice + 1, fontes.size());
        List<Fonte> ordem = new ArrayList<>(RankingFontes.ordenar(this, new ArrayList<>(resto)));
        for (int i = 0; i < ordem.size(); i++) resto.set(i, ordem.get(i));
    }

    private void encerrou() {
        long tocou = android.os.SystemClock.elapsedRealtime() - tocandoDesde;
        if (tocou < CURTA_MS && fontes.size() > 1) falhou("encerrou com " + tocou + " ms");
        else {
            contarQueda();
            retomarOuFalhar("o servidor encerrou com " + tocou + " ms");
        }
    }

    private int maxRetomadas() {
        return arquivo && indice + 1 < fontes.size() ? 1 : MAX_RETOMADAS;
    }

    /**
     * O que já estava tocando caiu: reabre a mesma fonte pelo endereço ORIGINAL. Muitos
     * servidores redirecionam para um endereço de sessão que vence (404 em ~40 s), e o ExoPlayer
     * só recarrega o já redirecionado. Só é falha de verdade se não voltar a tocar.
     */
    private void retomarOuFalhar(String motivo) {
        long agora = android.os.SystemClock.elapsedRealtime();
        if (tocandoDesde > 0 && agora - tocandoDesde >= ESTAVEL_MS) retomadas = 0;
        marcarPonto();
        if (tocandoDesde > 0) guardarPosicao();
        if (renderizou && ehVod() && retomadas >= maxRetomadas() && pertoDoFim()) {
            fimDoVideo("caiu no fim: " + motivo); // só faltavam os créditos: segue para o próximo
            return;
        }
        if (!renderizou || player == null || retomadas >= maxRetomadas()) {
            falhou(motivo);
            return;
        }
        retomadas++;
        if (tocandoDesde > 0) caiuEm = agora;
        tocandoDesde = 0;
        android.util.Log.i("CanaisTV", "retomando (exo): " + nome + " fonte " + (indice + 1)
                + " tentativa " + retomadas + " (" + motivo + ")");
        relogio.removeCallbacks(semDados);
        relogio.removeCallbacks(reabrir);
        if (retomadas > 1) {
            status.setVisibility(View.VISIBLE);
            status.setText("Reconectando…");
        }
        relogio.postDelayed(reabrir, (retomadas - 1) * 2000L);
    }

    /** Sem cortina: o último quadro fica na tela enquanto a transmissão volta. */
    private final Runnable reabrir = () -> {
        if (player == null) return;
        MediaItem midia = MediaItem.fromUri(Uri.parse(fontes.get(indice).url));
        if (ehVod()) player.setMediaItem(midia, pontoVod);
        else player.setMediaItem(midia);
        player.prepare();
        relogio.removeCallbacks(semDados);
        relogio.postDelayed(semDados, limiteBuffer());
    };

    /** Primeiro quadro na tela: a fonte é boa. */
    private void confirmarImagem() {
        relogio.removeCallbacks(timeoutPreparo);
        if (renderizou) return;
        renderizou = true;
        cortina.setVisibility(View.GONE);
        android.util.Log.i("CanaisTV", "tocando (exo): " + nome + " fonte " + (indice + 1)
                + " (" + Uri.parse(fontes.get(indice).url).getHost() + ")");

        Fonte fonte = fontes.get(indice);
        long levou = System.currentTimeMillis() - inicioPreparo;
        int altura = player != null ? player.getVideoSize().height : 0;
        RankingFontes.marcarSucesso(this, fonte.url, levou, altura);

        status.setVisibility(View.VISIBLE);
        status.setText(mensagemTocando());
        relogio.removeCallbacks(esconderAviso);
        relogio.postDelayed(esconderAviso, AVISO_MS);
        relogio.removeCallbacks(firme);
        relogio.postDelayed(firme, FIRME_MS);
        andouEm = android.os.SystemClock.elapsedRealtime();
        relogio.removeCallbacks(vigia);
        relogio.postDelayed(vigia, INTERVALO_VIGIA_MS);

        retomarPosicao();
    }

    private void falhou(String motivo) {
        android.util.Log.i("CanaisTV", "falhou (exo): " + nome + " fonte " + (indice + 1) + " (" + motivo + ")");
        Fonte fonte = indice >= 0 && indice < fontes.size() ? fontes.get(indice) : null;
        if (fonte != null) RankingFontes.marcarFalha(this, fonte.url);
        contarQueda();
        liberar();
        indice++;
        if (indice < fontes.size()) iniciar();
        else mostrarSemSinal();
    }

    private void mostrarSemSinal() {
        status.setVisibility(View.VISIBLE);
        status.setText("Sem sinal agora.\n"
                + "OK tenta de novo  ·  ◀ ▶ outra transmissão  ·  Voltar retorna à lista");
    }

    private void trocar(int passo) {
        if (fontes.size() < 2) return;
        indice = (indice + passo + fontes.size()) % fontes.size();
        iniciar();
    }

    private void liberar() {
        resolvendoRedeFlix = null;
        marcarPonto();
        relogio.removeCallbacks(vigia);
        relogio.removeCallbacks(timeoutPreparo);
        relogio.removeCallbacks(semDados);
        relogio.removeCallbacks(reabrir);
        relogio.removeCallbacks(firme);
        relogio.removeCallbacks(esconderAviso);
        relogio.removeCallbacks(aplicarBusca);
        relogio.removeCallbacks(atualizaBarra);
        relogio.removeCallbacks(esconderBarra);
        alvoBusca = -1;
        if (barra != null) barra.setVisibility(View.GONE);
        if (player != null) {
            try {
                player.removeListener(ouvinte);
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        renderizou = false;
    }

    // ------------------------------------------------------------------ posição / continuar

    private SharedPreferences posicoes() {
        return getSharedPreferences("posicoes", MODE_PRIVATE);
    }

    private SharedPreferences prefsLegenda() {
        return getSharedPreferences("legendas", MODE_PRIVATE);
    }

    private void retomarPosicao() {
        long salva = pontoVod > 0 ? pontoVod : posicoes().getLong(nome, 0);
        if (salva > 0 && temDuracao() && player.getDuration() > salva + (pontoVod > 0 ? 0 : 60000)) {
            player.seekTo(salva);
            status.setVisibility(View.VISIBLE);
            status.setText("Continuando de " + tempo(salva) + " · ◀ volta");
            relogio.removeCallbacks(esconderAviso);
            relogio.postDelayed(esconderAviso, AVISO_MS);
        }
    }

    private void guardarPosicao() {
        if (!ehVod() || player == null || !temDuracao()) return;
        long pos = player.getCurrentPosition(), total = player.getDuration();
        if (pos <= 0) return;
        SharedPreferences.Editor e = posicoes().edit();
        if (pos < 60000 || total - pos < 120000) {
            e.remove(nome).remove(nome + "#d");
        } else {
            e.putLong(nome, pos).putLong(nome + "#d", total);
        }
        e.apply();
        ultimaPos = pos;
        ultimaDur = total;
        String chave = getIntent().getStringExtra(PlayerActivity.EXTRA_CHAVE);
        String rotulo = getIntent().getStringExtra(PlayerActivity.EXTRA_ROTULO);
        if (rotulo == null) rotulo = "Parou em " + tempo(pos);
        Inicio.lembrar(this, chave, pos, total, rotulo, getIntent().getStringExtra(PlayerActivity.EXTRA_CAPA));
    }

    private void fimDoVideo(String motivo) {
        if (terminouJa) return;
        terminouJa = true;
        android.util.Log.i("CanaisTV", "fim (exo): " + nome + " (" + motivo + ")");
        posicoes().edit().remove(nome).remove(nome + "#d").apply();
        Inicio.lembrar(this, getIntent().getStringExtra(PlayerActivity.EXTRA_CHAVE), 0, 1, null, null);
        setResult(RESULT_OK, new android.content.Intent().putExtra("terminou", true));
        finish();
    }

    // ------------------------------------------------------------------ barra VOD

    private static String tempo(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s / 60) % 60, seg = s % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, seg)
                : String.format(java.util.Locale.ROOT, "%d:%02d", m, seg);
    }

    private final Runnable esconderAviso = () -> {
        if (player != null && player.isPlaying()) status.setVisibility(View.GONE);
    };

    private final Runnable esconderBarra = () -> {
        if (player != null && !pausadoPeloUsuario && alvoBusca < 0) barra.setVisibility(View.GONE);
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
        if (!ehVod() || !temDuracao()) return;
        long total = player.getDuration();
        long agora = alvoBusca >= 0 ? alvoBusca : player.getCurrentPosition();
        barraProgresso.setFracao(agora / (float) total);
        barra.pausado(pausadoPeloUsuario);
        String texto = tempo(agora) + " / " + tempo(total);
        if (alvoBusca >= 0) {
            long dif = alvoBusca - player.getCurrentPosition();
            texto += "    " + (dif >= 0 ? "+" : "−") + tempo(Math.abs(dif));
        } else if (pausadoPeloUsuario) {
            texto = "Pausado  " + texto;
        }
        barraTempo.setText(texto);
    }

    private void mostrarBarra() {
        if (!ehVod() || !temDuracao()) return;
        String chave = getIntent().getStringExtra(PlayerActivity.EXTRA_CHAVE);
        String rotulo = getIntent().getStringExtra(PlayerActivity.EXTRA_ROTULO);
        barraTitulo.setText(chave != null && rotulo != null
                ? chave.replaceAll(" \\(\\d{4}\\)$", "") : nome.replaceAll(" \\(\\d{4}\\)$", ""));
        StringBuilder sub = new StringBuilder();
        if (rotulo != null && chave != null) sub.append(rotulo).append("  ·  ");
        String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
        if (q != null && !q.isEmpty()) sub.append(q).append("  ·  ");
        sub.append("Legendas: ").append(legendaAtual());
        barraSub.setText(sub.toString());
        String dica = "◀ ▶ 10 s";
        if (fontes.size() > 1) dica += "  ·  ▲ outra transmissão";
        dica += "  ·  ▼ áudio, legendas e timer  ·  OK pausa";
        barraDica.setText(dica);
        status.setVisibility(View.GONE);
        barra.setVisibility(View.VISIBLE);
        desenharBarra();
        relogio.removeCallbacks(atualizaBarra);
        relogio.postDelayed(atualizaBarra, 500);
        relogio.removeCallbacks(esconderBarra);
        if (!pausadoPeloUsuario) relogio.postDelayed(esconderBarra, BARRA_MS);
    }

    private void buscar(int direcao) {
        if (!temDuracao()) return;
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
    }

    private final Runnable aplicarBusca = () -> {
        if (player == null || alvoBusca < 0) return;
        player.seekTo(alvoBusca);
        alvoBusca = -1;
        mostrarBarra();
    };

    // ------------------------------------------------------------------ painel áudio/legendas

    private String legendaAtual() {
        if (player == null) return "desligadas";
        if (player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
            String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
            return CatalogoFilmesSaimo.LEGENDADO.equals(q) ? "na imagem" : "desligadas";
        }
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < g.length; i++) {
                if (g.isTrackSelected(i)) return idioma(g.getTrackFormat(i).language, 1);
            }
        }
        return "ligadas";
    }

    private static String idioma(String l, int n) {
        if (l == null || l.isEmpty() || "und".equals(l)) return "Faixa " + n;
        java.util.Locale loc = new java.util.Locale(l);
        String nome = loc.getDisplayLanguage(new java.util.Locale("pt", "BR"));
        if (nome == null || nome.isEmpty() || nome.equals(l)) return l;
        return Character.toUpperCase(nome.charAt(0)) + nome.substring(1);
    }

    /** Liga a legenda escolhida da última vez, se a fonte tiver a faixa. */
    private void aplicarLegendaSalva() {
        String quer = prefsLegenda().getString("idioma", "");
        if (quer.isEmpty() || player == null) return;
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                String l = g.getTrackFormat(i).language;
                if ("*".equals(quer) || quer.equals(l)) {
                    selecionarFaixa(g, i);
                    return;
                }
            }
        }
    }

    private void selecionarFaixa(Tracks.Group g, int i) {
        if (player == null) return;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(g.getType(), false)
                .setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), i))
                .build());
    }

    private TextView tituloPainel(String t) {
        return ControlesPlayer.tituloPainel(this, t);
    }

    private TextView opcao(String texto, boolean marcada, View.OnClickListener acao) {
        return ControlesPlayer.opcao(this, texto, marcada, acao);
    }

    private void abrirPainel() {
        if (player == null) return;
        painel.removeAllViews();
        Tracks tracks = player.getCurrentTracks();
        boolean textoDesligado = player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT);
        View primeira;

        painel.addView(tituloPainel("LEGENDAS"));
        View desl = opcao("Desligadas", textoDesligado, v -> {
            if (player != null) {
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build());
            }
            legenda.setVisibility(View.GONE);
            prefsLegenda().edit().putString("idioma", "").apply();
            fecharPainel();
        });
        painel.addView(desl);
        primeira = desl;
        int nLeg = 0;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                final Tracks.Group gg = g;
                final int faixa = i;
                nLeg++;
                boolean sel = !textoDesligado && g.isTrackSelected(i);
                String l = g.getTrackFormat(i).language;
                View o = opcao(idioma(l, nLeg), sel, v -> {
                    selecionarFaixa(gg, faixa);
                    prefsLegenda().edit().putString("idioma", l == null || l.isEmpty() ? "*" : l).apply();
                    fecharPainel();
                });
                painel.addView(o);
                if (sel) primeira = o;
            }
        }
        if (nLeg == 0) {
            TextView aviso = new TextView(this);
            String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
            aviso.setText(CatalogoFilmesSaimo.LEGENDADO.equals(q)
                    ? "Nesta versão a legenda já vem gravada na imagem."
                    : !ehVod() ? "Este canal não tem legendas."
                    : "Este vídeo não tem legendas separadas. Para legenda, escolha Legendado na página do título.");
            aviso.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            aviso.setTextColor(Tema.TEXTO_2);
            aviso.setTypeface(Tema.corpo(this));
            painel.addView(aviso);
        }

        painel.addView(tituloPainel("ÁUDIO"));
        int nAudio = 0;
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSupported(i)) continue;
                final Tracks.Group gg = g;
                final int faixa = i;
                nAudio++;
                boolean ativo = g.isTrackSelected(i);
                String nomeAudio = idioma(g.getTrackFormat(i).language, nAudio);
                if (nomeAudio.startsWith("Faixa ") && nAudio == 1) {
                    String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
                    if (CatalogoFilmesSaimo.DUBLADO.equals(q)) nomeAudio = "Português (dublado)";
                    else if (CatalogoFilmesSaimo.LEGENDADO.equals(q)) nomeAudio = "Original";
                }
                painel.addView(opcao(nomeAudio, ativo, v -> {
                    selecionarFaixa(gg, faixa);
                    fecharPainel();
                }));
            }
        }
        if (nAudio == 0) {
            String q = indice < fontes.size() ? fontes.get(indice).qualidade : null;
            painel.addView(opcao(CatalogoFilmesSaimo.DUBLADO.equals(q) ? "Português (dublado)" : "Original",
                    true, v -> fecharPainel()));
        }
        painel.addView(tituloPainel("TIMER DE SONO"));
        painel.addView(opcao(Sono.resumo(), Sono.ligado(), v -> abrirTimer()));
        TextView nota = new TextView(this);
        nota.setText("A escolha de legenda fica guardada. Voltar fecha.");
        nota.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        nota.setTextColor(Tema.TEXTO_2);
        nota.setTypeface(Tema.corpo(this));
        nota.setPadding(0, Tela.dp(this, 14), 0, 0);
        painel.addView(nota);

        relogio.removeCallbacks(esconderBarra);
        painel.setVisibility(View.VISIBLE);
        primeira.requestFocus();
    }

    /** Fecha o app sozinho depois do tempo escolhido. */
    private void abrirTimer() {
        painel.removeAllViews();
        painel.addView(tituloPainel("FECHAR O APP SOZINHO EM"));
        View primeira = null;
        for (int min : Sono.OPCOES) {
            View o = opcao(Sono.rotulo(min), false, v -> escolherTimer(min));
            painel.addView(o);
            if (primeira == null) primeira = o;
        }
        if (Sono.ligado()) {
            painel.addView(opcao("Desligar o timer", false, v -> escolherTimer(0)));
        }
        primeira.requestFocus();
    }

    private void escolherTimer(int min) {
        Sono.ligar(min);
        fecharPainel();
        barra.setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
        status.setText(min == 0 ? "Timer desligado" : "O app fecha sozinho em " + Sono.rotulo(min));
        relogio.removeCallbacks(esconderAviso);
        relogio.postDelayed(esconderAviso, AVISO_MS);
    }

    private void fecharPainel() {
        painel.setVisibility(View.GONE);
        painel.removeAllViews();
        if (barra.getVisibility() == View.VISIBLE) mostrarBarra();
    }

    // ------------------------------------------------------------------ teclas

    private void alternar() {
        if (player == null) {
            indice = 0;
            iniciar();
            return;
        }
        if (player.isPlaying()) {
            pausadoPeloUsuario = true;
            player.pause();
            guardarPosicao();
            if (ehVod() && temDuracao()) {
                mostrarBarra();
            } else {
                status.setVisibility(View.VISIBLE);
                status.setText("Pausado · OK continua · Voltar retorna à lista");
            }
        } else {
            pausadoPeloUsuario = false;
            player.play();
            status.setVisibility(View.GONE);
            if (ehVod() && temDuracao()) mostrarBarra();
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
        boolean vod = ehVod() && temDuracao();
        if (vod) {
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
        if (!vod && podeZapear()) {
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
                event.startTracking(); // pausa ao soltar; segurar abre as opções
                return true;
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_MENU:
                abrirPainel();
                return true;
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

    private static boolean ehOk(int tecla) {
        return tecla == KeyEvent.KEYCODE_DPAD_CENTER || tecla == KeyEvent.KEYCODE_ENTER
                || tecla == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    @Override
    public boolean onKeyLongPress(int tecla, KeyEvent event) {
        if (!ehOk(tecla) || painel.getVisibility() == View.VISIBLE) return super.onKeyLongPress(tecla, event);
        abrirPainel();
        return true;
    }

    @Override
    public boolean onKeyUp(int tecla, KeyEvent event) {
        if (ehOk(tecla) && event.isTracking() && !event.isCanceled()) {
            alternar();
            return true;
        }
        return super.onKeyUp(tecla, event);
    }

    private String mensagemSintonizando() {
        if (fontes.isEmpty()) return nome + " está sem transmissão agora.";
        String qualidade = fontes.get(indice).qualidade;
        return "Abrindo " + Poster.semAno(nome) + "…"
                + (qualidade == null || qualidade.isEmpty() ? "" : " (" + qualidade + ")");
    }

    private String mensagemTocando() {
        String qualidade = fontes.get(indice).qualidade;
        return "Tocando" + (qualidade == null || qualidade.isEmpty() ? "" : " · " + qualidade)
                + (fontes.size() > 1 && !getIntent().getBooleanExtra(PlayerActivity.EXTRA_VOD, false)
                        ? "  ·  ◀ ▶ outra transmissão" : "")
                + (ehVod() ? "" : "  ·  Segure OK: opções");
    }

    // ------------------------------------------------------------------ ciclo de vida

    @Override
    protected void onPause() {
        super.onPause();
        guardarPosicao();
        pausadoPeloUsuario = true;
        if (player != null) player.pause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Fora da tela: solta o stream e a memória; ao voltar, onResume reabre a fonte.
        liberar();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (player == null && !fontes.isEmpty() && !isFinishing()) {
            // Voltou do onStop: reabre a mesma fonte do zero.
            iniciar();
        }
    }

    @Override
    protected void onDestroy() {
        liberar();
        super.onDestroy();
    }
}
