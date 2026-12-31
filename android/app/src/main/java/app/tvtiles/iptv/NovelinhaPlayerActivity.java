package app.tvtiles.iptv;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Player vertical das novelinhas, no estilo Reels: video preenche a largura,
 * deslizar para cima/baixo troca de episodio, toque pausa/retoma, barra de
 * progresso arrastavel, botoes de anterior/proximo/pausa e seletor de episodios.
 */
@OptIn(markerClass = UnstableApi.class)
public class NovelinhaPlayerActivity extends BaseActivity {

    static final String EXTRA_ID = "novelinha_id";
    static final String EXTRA_TITULO = "novelinha_titulo";
    static final String EXTRA_EPISODIOS = "novelinha_episodios";
    static final String EXTRA_DUBLADA = "novelinha_dublada";
    static final String EXTRA_POSTER = "novelinha_poster";
    /** Episódio para abrir direto (vindo de Meus downloads). */
    static final String EXTRA_EPISODIO = "novelinha_episodio";

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/126.0 Mobile Safari/537.36";
    private static final int BARRA_MAX = 1000;

    private final Handler relogio = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private DefaultHttpDataSource.Factory httpFactory;
    private SurfaceView surface;
    private ImageView capaFundo;
    private ImageView centroPlay;
    private FrameLayout raiz;
    private LinearLayout topo;
    private LinearLayout painelBaixo;
    private TextView status;
    private TextView tituloEp;
    private TextView subEp;
    private TextView tempoAtual;
    private TextView tempoTotal;
    private TextView indicador;
    private TextView legendasView;
    private ImageView botaoPausa;
    private TextView botaoCC;
    private TextView botaoDownload;
    private BarraTempo barraTempo;
    private TextView tituloBaixo;
    private FrameLayout cartaoProximo;
    private TextView textoProximo;
    private boolean animandoEp;
    private View gesto;
    private Dialog seletor;
    private List<NovelinhasIA.Legenda> legendasAtuais = new ArrayList<>();
    private boolean legendasLigadas;
    private String idiomaLegenda = "";

    private String id;
    private String titulo;
    private String poster;
    private int totalEp;
    private int atualEp;
    private boolean dublada;
    private boolean carregando;
    private boolean erroAtual;
    private boolean usandoReserva;
    private boolean reservaPreferida;
    private boolean tentouAlternativa;
    private boolean arrastandoBarra;
    private boolean dicaMostrada;
    private boolean ultimoTocando = false;
    private int ultimoCentro = View.GONE;
    private int geracao;
    private long restaurarMs;
    private long duracaoMs;
    private boolean controlesVisiveis = true;
    private long ultimoToqueMs;
    private float ultimoToqueX;
    private int modoPalco = 1; // 0 ajustar, 1 preencher (padrão, igual Reels), 2 esticar
    private TextView botaoVelocidade;
    private android.widget.ProgressBar rodaBuffer;
    private static final float[] VELOCIDADES = {0.75f, 1f, 1.25f, 1.5f, 2f};
    private float proporcaoVideo = 9f / 16f;
    private int ultimoW;
    private int ultimoH;
    private float x0, y0;
    private long t0;

    private final Runnable salvarPeriodico = new Runnable() {
        @Override
        public void run() {
            salvarProgresso();
            relogio.postDelayed(this, 5000);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            atualizarBarra();
            relogio.postDelayed(this, 250);
        }
    };

    private final Runnable esconderIndicadorRunnable = new Runnable() {
        @Override
        public void run() {
            if (indicador != null) indicador.setVisibility(View.GONE);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        id = getIntent().getStringExtra(EXTRA_ID);
        titulo = getIntent().getStringExtra(EXTRA_TITULO);
        poster = getIntent().getStringExtra(EXTRA_POSTER);
        totalEp = getIntent().getIntExtra(EXTRA_EPISODIOS, 0);
        dublada = getIntent().getBooleanExtra(EXTRA_DUBLADA, true);
        if (id == null || id.isEmpty() || totalEp <= 0) {
            finish();
            return;
        }
        if (titulo == null) titulo = "Novelinha";

        if (!Capacidade.PELO_HARDWARE) {
            tocarEmPlayerAntigo();
            return;
        }

        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);

        capaFundo = new ImageView(this);
        capaFundo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capaFundo.setAlpha(0.30f);
        raiz.addView(capaFundo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if ((poster != null && poster.startsWith("http")) || !CapaLoader.urlLocal(id).isEmpty()) {
            String local = CapaLoader.urlLocal(id);
            CapaLoader.get().carregar(local.isEmpty() ? poster : local, poster, capaFundo);
        }

        cartaoProximo = new FrameLayout(this);
        cartaoProximo.setBackgroundColor(0xFF0A1233);
        ImageView capaProximo = new ImageView(this);
        capaProximo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capaProximo.setAlpha(0.55f);
        cartaoProximo.addView(capaProximo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if ((poster != null && poster.startsWith("http")) || !CapaLoader.urlLocal(id).isEmpty()) {
            String local = CapaLoader.urlLocal(id);
            CapaLoader.get().carregar(local.isEmpty() ? poster : local, poster, capaProximo);
        }
        textoProximo = Tema.texto(this, "", 22, Color.WHITE, Tema.forte(this));
        textoProximo.setGravity(Gravity.CENTER);
        textoProximo.setShadowLayer(6f, 0f, 2f, Color.BLACK);
        cartaoProximo.addView(textoProximo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        cartaoProximo.setVisibility(View.GONE);
        raiz.addView(cartaoProximo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        surface = new SurfaceView(this);
        raiz.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        centroPlay = new ImageView(this);
        centroPlay.setImageResource(R.drawable.ic_play);
        centroPlay.setColorFilter(Color.WHITE);
        centroPlay.setBackground(Tema.forma(0x55000000, Tela.dp(this, 42)));
        int padCentro = Tela.dp(this, 24);
        centroPlay.setPadding(padCentro, padCentro, padCentro, padCentro);
        centroPlay.setScaleType(ImageView.ScaleType.FIT_CENTER);
        centroPlay.setVisibility(View.GONE);
        centroPlay.setClickable(false);
        raiz.addView(centroPlay, new FrameLayout.LayoutParams(
                Tela.dp(this, 84), Tela.dp(this, 84), Gravity.CENTER));

        gesto = new View(this);
        gesto.setBackgroundColor(Color.TRANSPARENT);
        gesto.setOnTouchListener((v, ev) -> onGesto(ev));
        raiz.addView(gesto, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        montarTopo();
        montarPainelBaixo();
        rodaBuffer = new android.widget.ProgressBar(this);
        rodaBuffer.setVisibility(View.GONE);
        raiz.addView(rodaBuffer, new FrameLayout.LayoutParams(
                Tela.dp(this, 54), Tela.dp(this, 54), Gravity.CENTER));
        montarLegendasView();
        montarIndicador();
        montarStatus();

        raiz.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l;
            int h = b - t;
            if (w != ultimoW || h != ultimoH) {
                ultimoW = w;
                ultimoH = h;
                ajustarPalco();
            }
        });

        setContentView(raiz);

        httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(20000);
        DefaultMediaSourceFactory fabrica = new DefaultMediaSourceFactory(
                new DefaultDataSource.Factory(this, httpFactory));
        fabrica.setLoadErrorHandlingPolicy(
                new androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(1));
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(fabrica)
                .build();
        player.setVideoSurfaceView(surface);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int estado) {
                if (estado == Player.STATE_READY) {
                    status.setVisibility(View.GONE);
                    if (rodaBuffer != null) rodaBuffer.setVisibility(View.GONE);
                    relogio.removeCallbacks(bufferDemorado);
                    erroAtual = false;
                    if (restaurarMs > 0) {
                        try {
                            player.seekTo(restaurarMs);
                        } catch (Exception ignorada) {
                        }
                        restaurarMs = 0;
                    }
                    atualizarTitulo();
                    atualizarBarra();
                    if (!dicaMostrada) {
                        dicaMostrada = true;
                        mostrarAviso("Deslize ↑↓ para trocar de episódio", 3500);
                    }
                } else if (estado == Player.STATE_ENDED) {
                    salvarProgresso();
                    if (atualEp < totalEp) {
                        restaurarMs = 0;
                        irParaEpisodio(atualEp + 1);
                    } else {
                        status.setText("Fim da novelinha.");
                        status.setVisibility(View.VISIBLE);
                        Novelinhas.salvar(NovelinhaPlayerActivity.this, id, atualEp, 0, 0);
                    }
                } else if (estado == Player.STATE_BUFFERING) {
                    if (rodaBuffer != null) rodaBuffer.setVisibility(View.VISIBLE);
                    relogio.removeCallbacks(bufferDemorado);
                    relogio.postDelayed(bufferDemorado, 12000);
                    if (!erroAtual && status.getVisibility() != View.VISIBLE) {
                        status.setText("Carregando...");
                        status.setVisibility(View.VISIBLE);
                    }
                } else if (rodaBuffer != null) {
                    rodaBuffer.setVisibility(View.GONE);
                    relogio.removeCallbacks(bufferDemorado);
                }
                atualizarBotaoPausa();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                atualizarBotaoPausa();
            }

            @Override
            public void onCues(CueGroup cueGroup) {
                if (legendasView == null) return;
                if (!legendasLigadas || cueGroup == null || cueGroup.cues.isEmpty()) {
                    legendasView.setVisibility(View.GONE);
                    return;
                }
                StringBuilder sb = new StringBuilder();
                for (Cue cue : cueGroup.cues) {
                    if (cue.text == null) continue;
                    String s = cue.text.toString().trim();
                    if (s.isEmpty()) continue;
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(s);
                }
                if (sb.length() == 0) {
                    legendasView.setVisibility(View.GONE);
                } else {
                    legendasView.setText(sb.toString());
                    legendasView.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    float px = videoSize.pixelWidthHeightRatio > 0 ? videoSize.pixelWidthHeightRatio : 1f;
                    float nova = (videoSize.width * px) / videoSize.height;
                    if (Math.abs(nova - proporcaoVideo) > 0.01f) {
                        proporcaoVideo = nova;
                        ajustarPalco();
                    }
                }
            }

            @Override
            public void onPlayerError(PlaybackException erro) {
                carregando = false;
                erroAtual = true;
                if (restaurarMs <= 0 && player != null) {
                    try {
                        long pos = player.getCurrentPosition();
                        if (pos > 0) restaurarMs = pos;
                    } catch (Exception ignorada) {
                    }
                }
                atualizarBotaoPausa();
                if (!Novelinhas.ehIA(id) && !tentouAlternativa) {
                    tentarAlternativa();
                } else {
                    status.setText("Não foi possível abrir este episódio.\n"
                            + "Toque na tela para tentar de novo ou deslize para outro.");
                    status.setVisibility(View.VISIBLE);
                }
            }
        });

        int ep = getIntent().getIntExtra(EXTRA_EPISODIO, 0);
        if (ep < 1 || ep > totalEp) ep = Novelinhas.episodioSalvo(this, id, totalEp);
        if (ep == Novelinhas.episodioSalvo(this, id, totalEp)
                && (ep > 1 || Novelinhas.msSalvo(this, id) > 0)) {
            restaurarMs = Novelinhas.msSalvo(this, id);
        }
        relogio.postDelayed(salvarPeriodico, 5000);
        carregarEpisodio(ep);
    }

    private void montarTopo() {
        topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.setPadding(Tela.dp(this, 12), Tela.dp(this, 12), Tela.dp(this, 12), Tela.dp(this, 24));
        topo.setBackground(degrade(0xE6000000, 0x99000000, 0x00000000));
        topo.setClickable(true);

        ImageView voltar = botaoIcone(R.drawable.ic_voltar, 46, 0x88000000, v -> finish());
        voltar.setContentDescription("Voltar");
        topo.addView(voltar, new LinearLayout.LayoutParams(Tela.dp(this, 46), Tela.dp(this, 46)));

        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        tituloEp = Tema.texto(this, titulo, 16, Color.WHITE, Tema.forte(this));
        tituloEp.setMaxLines(1);
        tituloEp.setEllipsize(TextUtils.TruncateAt.END);
        subEp = Tema.texto(this, "", 12, 0xCCFFFFFF, Tema.corpo(this));
        subEp.setMaxLines(1);
        subEp.setEllipsize(TextUtils.TruncateAt.END);
        textos.addView(tituloEp);
        textos.addView(subEp);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lt.leftMargin = Tela.dp(this, 12);
        topo.addView(textos, lt);

        botaoDownload = Tema.texto(this, "⬇", 15, Color.WHITE, Tema.forte(this));
        botaoDownload.setGravity(Gravity.CENTER);
        botaoDownload.setPadding(Tela.dp(this, 10), 0, Tela.dp(this, 10), 0);
        botaoDownload.setBackground(Tema.forma(0x88000000, Tela.dp(this, 10)));
        botaoDownload.setClickable(true);
        botaoDownload.setFocusable(true);
        botaoDownload.setContentDescription("Baixar para assistir offline");
        botaoDownload.setOnClickListener(v -> menuDownload());
        LinearLayout.LayoutParams ldl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Tela.dp(this, 36));
        ldl.leftMargin = Tela.dp(this, 8);
        topo.addView(botaoDownload, ldl);

        botaoVelocidade = Tema.texto(this, rotuloVelocidade(), 13, Color.WHITE, Tema.forte(this));
        botaoVelocidade.setGravity(Gravity.CENTER);
        botaoVelocidade.setPadding(Tela.dp(this, 10), 0, Tela.dp(this, 10), 0);
        botaoVelocidade.setBackground(Tema.forma(0x88000000, Tela.dp(this, 10)));
        botaoVelocidade.setClickable(true);
        botaoVelocidade.setFocusable(true);
        botaoVelocidade.setContentDescription("Velocidade de reprodução");
        botaoVelocidade.setOnClickListener(v -> trocarVelocidade());
        LinearLayout.LayoutParams lvel = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Tela.dp(this, 36));
        lvel.leftMargin = Tela.dp(this, 8);
        topo.addView(botaoVelocidade, lvel);

        TextView botaoPalco = Tema.texto(this, "⛶", 15, Color.WHITE, Tema.forte(this));
        botaoPalco.setGravity(Gravity.CENTER);
        botaoPalco.setPadding(Tela.dp(this, 10), 0, Tela.dp(this, 10), 0);
        botaoPalco.setBackground(Tema.forma(0x88000000, Tela.dp(this, 10)));
        botaoPalco.setClickable(true);
        botaoPalco.setFocusable(true);
        botaoPalco.setContentDescription("Proporção da imagem: ajustar, preencher ou esticar");
        botaoPalco.setOnClickListener(v -> {
            modoPalco = (modoPalco + 1) % 3;
            ajustarPalco();
            mostrarAviso(modoPalco == 0 ? "Imagem: ajustar"
                    : modoPalco == 1 ? "Imagem: preencher" : "Imagem: esticar", 1200);
            mostrarControles();
        });
        LinearLayout.LayoutParams lpalco = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Tela.dp(this, 36));
        lpalco.leftMargin = Tela.dp(this, 8);
        topo.addView(botaoPalco, lpalco);

        botaoCC = Tema.texto(this, "CC", 13, Color.WHITE, Tema.forte(this));
        botaoCC.setGravity(Gravity.CENTER);
        botaoCC.setPadding(Tela.dp(this, 10), 0, Tela.dp(this, 10), 0);
        botaoCC.setBackground(Tema.forma(0x88000000, Tela.dp(this, 10)));
        botaoCC.setVisibility(View.GONE);
        botaoCC.setClickable(true);
        botaoCC.setFocusable(true);
        botaoCC.setContentDescription("Legendas");
        botaoCC.setOnClickListener(v -> alternarLegendas());
        LinearLayout.LayoutParams lcc = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Tela.dp(this, 36));
        lcc.leftMargin = Tela.dp(this, 8);
        topo.addView(botaoCC, lcc);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        raiz.addView(topo, lp);
    }

    /** Cartão de controles igual ao player de séries, adaptado ao vertical. */
    private void montarPainelBaixo() {
        painelBaixo = new LinearLayout(this);
        painelBaixo.setOrientation(LinearLayout.VERTICAL);
        painelBaixo.setPadding(Tela.dp(this, 16), Tela.dp(this, 12),
                Tela.dp(this, 16), Tela.dp(this, 12));
        painelBaixo.setBackground(Tema.forma(0xE60A1233, Tela.dp(this, 22)));
        painelBaixo.setClickable(true);

        tituloBaixo = Tema.texto(this, "", 15, Tema.TEXTO, Tema.forte(this));
        tituloBaixo.setMaxLines(1);
        tituloBaixo.setEllipsize(TextUtils.TruncateAt.END);
        painelBaixo.addView(tituloBaixo);

        barraTempo = new BarraTempo(this, true);
        barraTempo.setAoArrastar((fracao, soltou) -> {
            if (duracaoMs <= 0) return;
            arrastandoBarra = !soltou;
            long pos = (long) (duracaoMs * fracao);
            tempoAtual.setText(formatar(pos) + " / " + formatar(duracaoMs));
            barraTempo.setFracao(fracao);
            if (soltou && player != null) {
                try {
                    player.seekTo(pos);
                } catch (Exception ignorada) {
                }
                mostrarControles();
            }
        });
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Tela.dp(this, 30));
        lb.topMargin = Tela.dp(this, 2);
        painelBaixo.addView(barraTempo, lb);

        LinearLayout linhaTempos = new LinearLayout(this);
        linhaTempos.setOrientation(LinearLayout.HORIZONTAL);
        tempoAtual = Tema.texto(this, "00:00 / --:--", 13, Tema.TEXTO_2, Tema.mono(this));
        linhaTempos.addView(tempoAtual, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tempoTotal = Tema.texto(this, "", 13, Tema.TEXTO_2, Tema.mono(this));
        tempoTotal.setGravity(Gravity.END);
        linhaTempos.addView(tempoTotal);
        painelBaixo.addView(linhaTempos);

        LinearLayout acoes = new LinearLayout(this);
        acoes.setOrientation(LinearLayout.HORIZONTAL);
        acoes.setGravity(Gravity.CENTER_VERTICAL);
        acoes.setPadding(0, Tela.dp(this, 8), 0, 0);

        ImageView anterior = botaoIcone(R.drawable.ic_recuar, 44, 0x00000000,
                v -> trocarEpisodioAnimado(-1));
        anterior.setContentDescription("Episódio anterior");
        TextView voltar10 = botaoTexto("-10s", v -> pular(-10000));
        voltar10.setContentDescription("Voltar 10 segundos");
        botaoPausa = botaoIcone(R.drawable.ic_play, 56, Tema.CIANO, v -> alternarPausa());
        botaoPausa.setColorFilter(Tema.SOBRE_CIANO);
        botaoPausa.setContentDescription("Pausar ou retomar");
        TextView avancar10 = botaoTexto("+10s", v -> pular(10000));
        avancar10.setContentDescription("Avançar 10 segundos");
        ImageView proximo = botaoIcone(R.drawable.ic_avancar, 44, 0x00000000,
                v -> trocarEpisodioAnimado(1));
        proximo.setContentDescription("Próximo episódio");
        TextView episodios = Tema.botao(this, R.drawable.ic_lista, "Eps", false,
                v -> abrirEpisodios());
        episodios.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        episodios.setContentDescription("Lista de episódios");

        acoes.addView(anterior, new LinearLayout.LayoutParams(0, Tela.dp(this, 48), 1f));
        acoes.addView(voltar10, new LinearLayout.LayoutParams(0, Tela.dp(this, 48), 1.2f));
        acoes.addView(botaoPausa, new LinearLayout.LayoutParams(Tela.dp(this, 56), Tela.dp(this, 56)));
        acoes.addView(avancar10, new LinearLayout.LayoutParams(0, Tela.dp(this, 48), 1.2f));
        acoes.addView(proximo, new LinearLayout.LayoutParams(0, Tela.dp(this, 48), 1f));
        acoes.addView(episodios, new LinearLayout.LayoutParams(0, Tela.dp(this, 48), 1.2f));
        painelBaixo.addView(acoes);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        lp.leftMargin = Tela.dp(this, 12);
        lp.rightMargin = Tela.dp(this, 12);
        lp.bottomMargin = Tela.dp(this, 12);
        raiz.addView(painelBaixo, lp);
    }

    private void montarLegendasView() {
        legendasView = Tema.texto(this, "", 18, Color.WHITE, Tema.forte(this));
        legendasView.setGravity(Gravity.CENTER);
        legendasView.setMaxLines(5);
        legendasView.setEllipsize(TextUtils.TruncateAt.END);
        legendasView.setShadowLayer(4f, 0f, 2f, Color.BLACK);
        legendasView.setBackground(Tema.forma(0x99000000, Tela.dp(this, 8)));
        legendasView.setPadding(Tela.dp(this, 10), Tela.dp(this, 5),
                Tela.dp(this, 10), Tela.dp(this, 5));
        legendasView.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Tela.dp(this, 126);
        lp.leftMargin = Tela.dp(this, 16);
        lp.rightMargin = Tela.dp(this, 16);
        raiz.addView(legendasView, lp);
    }

    private void montarIndicador() {
        indicador = Tema.texto(this, "", 15, Color.WHITE, Tema.forte(this));
        indicador.setGravity(Gravity.CENTER);
        indicador.setBackground(Tema.forma(0xDD000000, Tela.dp(this, 24)));
        indicador.setPadding(Tela.dp(this, 18), Tela.dp(this, 10), Tela.dp(this, 18), Tela.dp(this, 10));
        indicador.setVisibility(View.GONE);
        raiz.addView(indicador, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    private void montarStatus() {
        status = Tema.texto(this, "", 15, Color.WHITE, Tema.corpo(this));
        status.setGravity(Gravity.CENTER);
        status.setBackground(Tema.forma(0xCC000000, Tela.dp(this, 14)));
        status.setPadding(Tela.dp(this, 18), Tela.dp(this, 12), Tela.dp(this, 18), Tela.dp(this, 12));
        status.setVisibility(View.GONE);
        status.setClickable(true);
        status.setOnClickListener(v -> {
            if (!erroAtual) return;
            erroAtual = false;
            carregando = false;
            status.setVisibility(View.GONE);
            carregarEpisodio(atualEp);
        });
        raiz.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    private ImageView botaoIcone(int res, int tamanhoDp, int fundoCor, View.OnClickListener acao) {
        ImageView b = new ImageView(this);
        b.setImageResource(res);
        b.setColorFilter(Color.WHITE);
        b.setBackground(Tema.forma(fundoCor, Tela.dp(this, tamanhoDp / 2)));
        int pad = Tela.dp(this, Math.max(8, (tamanhoDp - 22) / 2));
        b.setPadding(pad, pad, pad, pad);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(acao);
        return b;
    }

    private static GradientDrawable degrade(int... cores) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, cores);
    }

    private void ajustarPalco() {
        if (raiz == null || surface == null) return;
        int W = raiz.getWidth();
        int H = raiz.getHeight();
        if (W <= 0 || H <= 0) return;
        float prop = proporcaoVideo;
        if (!(prop > 0.2f && prop < 3f)) prop = 9f / 16f;
        int largura;
        int altura;
        if (modoPalco == 2) {
            largura = W;
            altura = H;
        } else if (modoPalco == 1) {
            // Preencher: cobre a tela toda e corta o excesso.
            if (W / (float) H > prop) {
                largura = W;
                altura = Math.round(largura / prop);
            } else {
                altura = H;
                largura = Math.round(altura * prop);
            }
        } else if (prop <= 1f) {
            largura = W;
            altura = Math.round(largura / prop);
            if (altura > H) {
                altura = H;
                largura = Math.round(altura * prop);
            }
        } else {
            altura = H;
            largura = Math.round(altura * prop);
            if (largura > W) {
                largura = W;
                altura = Math.round(largura / prop);
            }
        }
        ViewGroup.LayoutParams atual = surface.getLayoutParams();
        if (atual instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) atual;
            if (flp.width == largura && flp.height == altura) return;
        }
        surface.setLayoutParams(new FrameLayout.LayoutParams(
                Math.max(1, largura), Math.max(1, altura), Gravity.CENTER));
    }

    private void tocarEmPlayerAntigo() {
        final int ep = Novelinhas.episodioSalvo(this, id, totalEp);
        new Thread(() -> {
            try {
                final String url = Novelinhas.urlEpisodioComReserva(id, titulo, ep);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    Intent i = new Intent(this, PlayerActivity.classeDoPlayer());
                    i.putExtra(PlayerActivity.EXTRA_NOME, titulo + " - Episódio " + ep);
                    i.putExtra(PlayerActivity.EXTRA_URL, url);
                    i.putExtra(PlayerActivity.EXTRA_VOD, true);
                    startActivity(i);
                    finish();
                });
            } catch (Exception erro) {
                runOnUiThread(() -> finish());
            }
        }, "novelinha-url").start();
    }

    private void menuDownload() {
        String[] opcoes = {"Baixar este episódio (Ep. " + atualEp + ")",
                "Baixar todos os episódios (" + totalEp + ")", "Meus downloads"};
        new android.app.AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(titulo)
                .setItems(opcoes, (d, qual) -> {
                    if (qual == 2) {
                        startActivity(new Intent(this, DownloadsActivity.class));
                        return;
                    }
                    Downloads.pedirPermissaoNotificacao(this);
                    int de = qual == 0 ? atualEp : 1;
                    int ate = qual == 0 ? atualEp : totalEp;
                    int novos = 0;
                    for (int ep = de; ep <= ate; ep++) {
                        Downloads.Item existente = Downloads.porChave(this,
                                Downloads.chaveNovelinha(id, ep));
                        if (existente != null
                                && existente.estado == Downloads.CONCLUIDO) continue;
                        Downloads.enfileirar(this, Downloads.novoItemNovelinha(
                                id, titulo, poster, dublada, ep, totalEp));
                        novos++;
                    }
                    android.widget.Toast.makeText(this, novos
                            + " episódio(s) na fila de downloads",
                            android.widget.Toast.LENGTH_LONG).show();
                    atualizarBotaoDownload();
                })
                .show();
    }

    private void atualizarBotaoDownload() {
        if (botaoDownload == null) return;
        Downloads.Item item = Downloads.porChave(this,
                Downloads.chaveNovelinha(id, atualEp));
        if (item != null && item.estado == Downloads.CONCLUIDO) {
            botaoDownload.setText("⬇✓");
            botaoDownload.setBackground(Tema.forma(Tema.CIANO, Tela.dp(this, 10)));
            botaoDownload.setTextColor(Tema.SOBRE_CIANO);
        } else if (item != null && item.estado == Downloads.BAIXANDO) {
            float p = Downloads.progresso(item);
            botaoDownload.setText(p >= 0 ? Math.round(p * 100) + "%" : "⬇…");
            botaoDownload.setBackground(Tema.forma(0x88000000, Tela.dp(this, 10)));
            botaoDownload.setTextColor(Color.WHITE);
        } else {
            botaoDownload.setText("⬇");
            botaoDownload.setBackground(Tema.forma(0x88000000, Tela.dp(this, 10)));
            botaoDownload.setTextColor(Color.WHITE);
        }
    }

    private void atualizarTitulo() {
        atualizarBotaoDownload();
        if (tituloEp != null) tituloEp.setText(titulo);
        if (subEp != null) {
            subEp.setText("Ep. " + atualEp + " de " + totalEp + "  ·  "
                    + (dublada ? "Dublado" : "Legendado"));
        }
    }

    private void atualizarBotaoPausa() {
        if (player == null || botaoPausa == null) return;
        boolean tocando = player.isPlaying();
        if (tocando != ultimoTocando) {
            ultimoTocando = tocando;
            botaoPausa.setImageResource(tocando ? R.drawable.ic_pausa : R.drawable.ic_play);
        }
        if (centroPlay != null) {
            int estado = player.getPlaybackState();
            boolean pronto = estado == Player.STATE_READY || estado == Player.STATE_ENDED;
            int vis = (!tocando && pronto && !erroAtual && !carregando) ? View.VISIBLE : View.GONE;
            if (vis != ultimoCentro) {
                ultimoCentro = vis;
                centroPlay.setVisibility(vis);
            }
        }
    }

    private TextView botaoTexto(String rotulo, View.OnClickListener acao) {
        TextView b = Tema.texto(this, rotulo, 14, Color.WHITE, Tema.forte(this));
        b.setGravity(Gravity.CENTER);
        b.setPadding(Tela.dp(this, 12), 0, Tela.dp(this, 12), 0);
        b.setBackground(Tema.forma(0x66000000, Tela.dp(this, 22)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(acao);
        return b;
    }

    private void pular(long deltaMs) {
        if (player == null || duracaoMs <= 0) return;
        long pos = Math.max(0, Math.min(duracaoMs - 500,
                player.getCurrentPosition() + deltaMs));
        try {
            player.seekTo(pos);
        } catch (Exception ignorada) {
        }
        mostrarAviso((deltaMs < 0 ? "−10s  ·  " : "+10s  ·  ") + formatar(pos)
                + " de " + formatar(duracaoMs), 1100);
        mostrarControles();
    }

    private float velocidadeSalva() {
        return getSharedPreferences("player", MODE_PRIVATE).getFloat("velocidade", 1f);
    }

    private String rotuloVelocidade() {
        float v = velocidadeSalva();
        return v == 1f ? "1x" : (v + "x").replace(".0x", "x");
    }

    private void trocarVelocidade() {
        float atual = velocidadeSalva();
        float proxima = VELOCIDADES[0];
        for (int i = 0; i < VELOCIDADES.length; i++) {
            if (Math.abs(VELOCIDADES[i] - atual) < 0.01f) {
                proxima = VELOCIDADES[(i + 1) % VELOCIDADES.length];
                break;
            }
        }
        getSharedPreferences("player", MODE_PRIVATE).edit()
                .putFloat("velocidade", proxima).apply();
        if (player != null) player.setPlaybackSpeed(proxima);
        if (botaoVelocidade != null) botaoVelocidade.setText(rotuloVelocidade());
        mostrarAviso("Velocidade " + rotuloVelocidade(), 1100);
        mostrarControles();
    }

    private final Runnable esconderControlesRunnable = () -> {
        if (player != null && player.isPlaying()) {
            controlesVisiveis = false;
            if (topo != null) topo.setVisibility(View.GONE);
            if (painelBaixo != null) painelBaixo.setVisibility(View.GONE);
        }
    };

    private void mostrarControles() {
        controlesVisiveis = true;
        if (topo != null) topo.setVisibility(View.VISIBLE);
        if (painelBaixo != null) painelBaixo.setVisibility(View.VISIBLE);
        relogio.removeCallbacks(esconderControlesRunnable);
        relogio.postDelayed(esconderControlesRunnable, 3500);
    }

    private void alternarControles() {
        if (controlesVisiveis) {
            relogio.removeCallbacks(esconderControlesRunnable);
            esconderControlesRunnable.run();
            if (player != null && !player.isPlaying()) mostrarControles();
        } else {
            mostrarControles();
        }
    }

    private void alternarPausa() {
        if (erroAtual) {
            carregarEpisodio(atualEp);
            return;
        }
        if (player == null) return;
        if (player.isPlaying()) {
            player.pause();
        } else {
            int estado = player.getPlaybackState();
            if (estado == Player.STATE_IDLE) {
                carregarEpisodio(atualEp);
                return;
            } else if (estado == Player.STATE_ENDED) {
                try {
                    player.seekTo(0);
                } catch (Exception ignorada) {
                }
                player.play();
            } else {
                player.play();
            }
        }
        atualizarBotaoPausa();
        mostrarControles();
    }

    private void carregarEpisodio(final int ep) {
        if (carregando || ep < 1 || ep > totalEp) return;
        final int g = ++geracao;
        carregando = true;
        erroAtual = false;
        tentouAlternativa = false;
        atualEp = ep;
        atualizarTitulo();
        if (barraTempo != null) barraTempo.setFracao(0);
        if (tempoAtual != null) tempoAtual.setText("00:00 / --:--");
        if (tempoTotal != null) tempoTotal.setText("");
        status.setText("Carregando episódio " + ep + " de " + totalEp + "...");
        status.setVisibility(View.VISIBLE);
        legendasAtuais = new ArrayList<>();
        legendasLigadas = false;
        idiomaLegenda = "";
        if (legendasView != null) legendasView.setVisibility(View.GONE);
        atualizarBotaoCC();
        atualizarBotaoPausa();
        // Episódio já baixado: toca do aparelho, com a legenda local se houver.
        Downloads.Item baixado = Downloads.itemPronto(this,
                Downloads.chaveNovelinha(id, ep));
        if (baixado != null) {
            carregando = false;
            usandoReserva = false;
            List<NovelinhasIA.Legenda> legs = new ArrayList<>();
            for (Downloads.Legenda leg : baixado.legendas) {
                if (leg.arquivo == null || leg.arquivo.isEmpty()) continue;
                java.io.File vtt = new java.io.File(Downloads.pasta(this), leg.arquivo);
                if (vtt.exists()) {
                    legs.add(new NovelinhasIA.Legenda(leg.lang, leg.label,
                            "file://" + vtt.getAbsolutePath()));
                }
            }
            legendasAtuais = legs;
            escolherLegendaPadrao();
            atualizarBotaoCC();
            tocarUrl("file://" + Downloads.arquivoDe(baixado).getAbsolutePath(), legs);
            atualizarBotaoPausa();
            return;
        }
        new Thread(() -> {
            String url = null;
            String motivo = null;
            boolean reserva = false;
            boolean ehIA = Novelinhas.ehIA(id);
            if (!ehIA && reservaPreferida) {
                url = Novelinhas.urlReserva(titulo, ep);
                if (url != null && !url.isEmpty()) reserva = true;
                else url = null;
            }
            if (url == null || url.isEmpty()) {
                try {
                    url = Novelinhas.urlEpisodio(id, ep);
                    reserva = false;
                } catch (Exception erro) {
                    motivo = erro.getMessage();
                    url = null;
                }
            }
            if (!ehIA && (url == null || url.isEmpty()) && !reservaPreferida) {
                String alt = Novelinhas.urlReserva(titulo, ep);
                if (alt != null && !alt.isEmpty()) {
                    url = alt;
                    reserva = true;
                }
            }
            List<NovelinhasIA.Legenda> legs = new ArrayList<>();
            if (Novelinhas.ehIA(id) && !dublada && url != null && !url.isEmpty()) {
                try {
                    legs = NovelinhasIA.legendas(id.substring(NovelinhasIA.PREFIXO.length()), ep);
                } catch (Exception ignorada) {
                }
            }
            final String furl = url;
            final String fmotivo = motivo;
            final boolean freserva = reserva;
            final List<NovelinhasIA.Legenda> flegs = legs;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || g != geracao) return;
                carregando = false;
                if (furl == null || furl.isEmpty()) {
                    erroAtual = true;
                    status.setText("Não foi possível abrir o episódio"
                            + (fmotivo == null ? "" : " (" + fmotivo + ")")
                            + ".\nToque na tela para tentar de novo ou deslize para outro.");
                    status.setVisibility(View.VISIBLE);
                    atualizarBotaoPausa();
                    return;
                }
                usandoReserva = freserva;
                if (freserva) reservaPreferida = true;
                legendasAtuais = flegs;
                escolherLegendaPadrao();
                atualizarBotaoCC();
                tocarUrl(furl, flegs);
                atualizarBotaoPausa();
            });
        }, "novelinha-ep").start();
    }

    /** Se a fonte atual falhar (ex.: host do CineVS recusando conexao), tenta a outra. */
    private void tentarAlternativa() {
        if (tentouAlternativa || Novelinhas.ehIA(id)) return;
        tentouAlternativa = true;
        final int ep = atualEp;
        final int g = geracao;
        final boolean tentarReserva = !usandoReserva;
        carregando = true;
        status.setText(tentarReserva ? "Tentando pelo novelinhas.tv..." : "Tentando pelo CineVS...");
        status.setVisibility(View.VISIBLE);
        atualizarBotaoPausa();
        new Thread(() -> {
            String url = null;
            if (tentarReserva) {
                url = Novelinhas.urlReserva(titulo, ep);
            } else {
                try {
                    url = Novelinhas.urlEpisodio(id, ep);
                } catch (Exception ignorada) {
                }
            }
            final String furl = url;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || g != geracao) return;
                carregando = false;
                if (furl == null || furl.isEmpty()) {
                    erroAtual = true;
                    status.setText("Não foi possível abrir este episódio.\n"
                            + "Toque na tela para tentar de novo ou deslize para outro.");
                    status.setVisibility(View.VISIBLE);
                    atualizarBotaoPausa();
                    return;
                }
                usandoReserva = tentarReserva;
                if (tentarReserva) reservaPreferida = true;
                erroAtual = false;
                legendasAtuais = new ArrayList<>();
                legendasLigadas = false;
                idiomaLegenda = "";
                atualizarBotaoCC();
                tocarUrl(furl, new ArrayList<>());
                atualizarBotaoPausa();
            });
        }, "novelinha-alt").start();
    }

    private void escolherLegendaPadrao() {
        legendasLigadas = false;
        idiomaLegenda = "";
        if (legendasAtuais == null || legendasAtuais.isEmpty()) return;
        for (NovelinhasIA.Legenda l : legendasAtuais) {
            if (l.lang != null && l.lang.toLowerCase(Locale.ROOT).startsWith("pt")) {
                legendasLigadas = true;
                idiomaLegenda = l.lang;
                return;
            }
        }
        idiomaLegenda = legendasAtuais.get(0).lang;
    }

    private void atualizarBotaoCC() {
        if (botaoCC == null) return;
        if (legendasAtuais == null || legendasAtuais.isEmpty()) {
            botaoCC.setVisibility(View.GONE);
            return;
        }
        botaoCC.setVisibility(View.VISIBLE);
        int raio = Tela.dp(this, 10);
        if (legendasLigadas) {
            botaoCC.setBackground(Tema.forma(Tema.CIANO, raio));
            botaoCC.setTextColor(Tema.SOBRE_CIANO);
        } else {
            botaoCC.setBackground(Tema.forma(0x88000000, raio));
            botaoCC.setTextColor(Color.WHITE);
        }
    }

    private void alternarLegendas() {
        if (legendasAtuais == null || legendasAtuais.isEmpty()) return;
        legendasLigadas = !legendasLigadas;
        if (legendasLigadas && (idiomaLegenda == null || idiomaLegenda.isEmpty())) {
            idiomaLegenda = legendasAtuais.get(0).lang;
        }
        atualizarBotaoCC();
        aplicarSelecaoLegendas();
        String aviso = "Legendas desativadas";
        if (legendasLigadas) {
            String rotulo = idiomaLegenda;
            for (NovelinhasIA.Legenda l : legendasAtuais) {
                if (l.lang.equalsIgnoreCase(idiomaLegenda)) {
                    rotulo = l.label;
                    break;
                }
            }
            aviso = "Legendas: " + rotulo;
        }
        mostrarAviso(aviso, 1400);
    }

    private void aplicarSelecaoLegendas() {
        if (player == null) return;
        try {
            TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon();
            if (legendasAtuais == null || legendasAtuais.isEmpty() || !legendasLigadas) {
                b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
                if (legendasView != null) legendasView.setVisibility(View.GONE);
            } else {
                b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
                if (idiomaLegenda != null && !idiomaLegenda.isEmpty()) {
                    b.setPreferredTextLanguage(idiomaLegenda);
                }
                b.setSelectUndeterminedTextLanguage(false);
            }
            player.setTrackSelectionParameters(b.build());
        } catch (Exception ignorada) {
        }
    }

    private void tocarUrl(String url, List<NovelinhasIA.Legenda> legendas) {
        if (player == null || url == null || url.isEmpty()) return;
        MediaItem.Builder construtor = new MediaItem.Builder().setUri(Uri.parse(url));
        if (legendas != null && !legendas.isEmpty()) {
            List<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
            for (NovelinhasIA.Legenda l : legendas) {
                MediaItem.SubtitleConfiguration.Builder sb =
                        new MediaItem.SubtitleConfiguration.Builder(Uri.parse(l.url))
                                .setMimeType(MimeTypes.TEXT_VTT)
                                .setLanguage(l.lang)
                                .setLabel(l.label);
                if (l.lang != null && l.lang.toLowerCase(Locale.ROOT).startsWith("pt")) {
                    sb.setSelectionFlags(C.SELECTION_FLAG_DEFAULT | C.SELECTION_FLAG_AUTOSELECT);
                }
                subs.add(sb.build());
            }
            construtor.setSubtitleConfigurations(subs);
        }
        MediaItem item = construtor.build();
        if (url.toLowerCase(Locale.ROOT).contains("m3u8")) {
            player.setMediaSource(new HlsMediaSource.Factory(httpFactory).createMediaSource(item));
        } else {
            player.setMediaItem(item);
        }
        player.setPlaybackSpeed(velocidadeSalva());
        player.prepare();
        aplicarSelecaoLegendas();
        player.setPlayWhenReady(true);
        mostrarControles();
    }

    /** O vídeo acompanha o dedo e o episódio vizinho entra deslizando (igual Reels). */
    private void arrastarEpisodio(float dy) {
        int altura = raiz.getHeight();
        if (altura <= 0) return;
        int delta = dy < 0 ? 1 : -1;
        boolean temVizinho = delta > 0 ? atualEp < totalEp : atualEp > 1;
        float desloc = temVizinho ? dy : dy * 0.35f;
        surface.setTranslationY(desloc);
        if (temVizinho && cartaoProximo != null) {
            textoProximo.setText(titulo + "\nEpisódio " + (atualEp + delta)
                    + " de " + totalEp);
            cartaoProximo.setVisibility(View.VISIBLE);
            cartaoProximo.setTranslationY(desloc + (delta > 0 ? altura : -altura));
        } else if (cartaoProximo != null) {
            cartaoProximo.setVisibility(View.GONE);
        }
    }

    private void voltarArrasto() {
        if (animandoEp) return;
        surface.animate().translationY(0).setDuration(200).start();
        if (cartaoProximo != null && cartaoProximo.getVisibility() == View.VISIBLE) {
            int altura = raiz.getHeight();
            float destino = cartaoProximo.getTranslationY() > 0 ? altura : -altura;
            cartaoProximo.animate().translationY(destino).setDuration(200)
                    .withEndAction(() -> cartaoProximo.setVisibility(View.GONE)).start();
        }
    }

    private void concluirArrasto(int delta) {
        int novo = atualEp + delta;
        if (novo < 1 || novo > totalEp) {
            mostrarAviso(delta > 0 ? "Último episódio" : "Primeiro episódio", 1200);
            voltarArrasto();
            return;
        }
        animandoEp = true;
        int altura = raiz.getHeight();
        if (cartaoProximo != null) {
            textoProximo.setText(titulo + "\nEpisódio " + novo + " de " + totalEp);
            cartaoProximo.setVisibility(View.VISIBLE);
            if (cartaoProximo.getTranslationY() == 0) {
                cartaoProximo.setTranslationY(delta > 0 ? altura : -altura);
            }
            cartaoProximo.animate().translationY(0).setDuration(240).start();
        }
        surface.animate().translationY(delta > 0 ? -altura : altura).setDuration(240)
                .withEndAction(() -> {
                    irParaEpisodio(novo);
                    surface.setTranslationY(delta > 0 ? altura * 0.25f : -altura * 0.25f);
                    surface.animate().translationY(0).setDuration(240)
                            .withEndAction(() -> {
                                animandoEp = false;
                                if (cartaoProximo != null) {
                                    cartaoProximo.setVisibility(View.GONE);
                                    cartaoProximo.setTranslationY(0);
                                }
                            }).start();
                }).start();
    }

    /** Loader não gira pra sempre: 12s carregando troca de fonte; sem reserva, erro com saída. */
    private final Runnable bufferDemorado = () -> {
        if (player == null || player.getPlaybackState() != Player.STATE_BUFFERING) return;
        if (!Novelinhas.ehIA(id) && !tentouAlternativa) {
            tentarAlternativa();
            return;
        }
        erroAtual = true;
        carregando = false;
        if (rodaBuffer != null) rodaBuffer.setVisibility(View.GONE);
        status.setText("Demorou demais para carregar.\n"
                + "Pode ser a internet ou a fonte deste episódio.\n"
                + "Toque aqui para tentar de novo.");
        status.setVisibility(View.VISIBLE);
    };

    private void trocarEpisodioAnimado(int delta) {
        int novo = atualEp + delta;
        if (novo < 1 || novo > totalEp || animandoEp) {
            trocarEpisodio(delta);
            return;
        }
        concluirArrasto(delta);
    }

    private void trocarEpisodio(int delta) {
        int novo = atualEp + delta;
        if (novo < 1) {
            mostrarAviso("Primeiro episódio", 1200);
            return;
        }
        if (novo > totalEp) {
            mostrarAviso("Último episódio", 1200);
            return;
        }
        irParaEpisodio(novo);
    }

    private void irParaEpisodio(int ep) {
        if (ep < 1 || ep > totalEp) return;
        if (ep == atualEp && !erroAtual && player != null
                && player.getPlaybackState() != Player.STATE_IDLE) {
            if (!player.isPlaying()) player.play();
            atualizarBotaoPausa();
            return;
        }
        salvarProgresso();
        restaurarMs = 0;
        carregando = false;
        erroAtual = false;
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignorada) {
            }
        }
        carregarEpisodio(ep);
    }

    private boolean onGesto(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = ev.getRawX();
                y0 = ev.getRawY();
                t0 = ev.getEventTime();
                return true;
            case MotionEvent.ACTION_MOVE:
                float dxm = ev.getRawX() - x0;
                float dym = ev.getRawY() - y0;
                if (!animandoEp && Math.abs(dym) > Tela.dp(this, 16)
                        && Math.abs(dym) > Math.abs(dxm) * 1.25f) {
                    arrastarEpisodio(dym);
                }
                return true;
            case MotionEvent.ACTION_UP:
                float dxu = ev.getRawX() - x0;
                float dyu = ev.getRawY() - y0;
                long dtu = ev.getEventTime() - t0;
                esconderIndicador();
                boolean vertical = Math.abs(dyu) > Math.abs(dxu) * 1.25f;
                int altura = raiz != null ? raiz.getHeight() : 0;
                boolean encaixa = vertical && altura > 0
                        && (Math.abs(dyu) >= altura * 0.18f
                        || (dtu <= 280 && Math.abs(dyu) >= Tela.dp(this, 56)));
                if (encaixa && !animandoEp) {
                    concluirArrasto(dyu < 0 ? 1 : -1);
                } else if (vertical && Math.abs(dyu) > Tela.dp(this, 16)) {
                    voltarArrasto();
                } else if (Math.abs(dyu) < Tela.dp(this, 12)
                        && Math.abs(dxu) < Tela.dp(this, 12)) {
                    long agora = ev.getEventTime();
                    float largura = raiz != null ? raiz.getWidth() : 0;
                    boolean duplo = agora - ultimoToqueMs < 350
                            && Math.abs(ev.getRawX() - ultimoToqueX) < Tela.dp(this, 90);
                    ultimoToqueMs = agora;
                    ultimoToqueX = ev.getRawX();
                    if (duplo) {
                        ultimoToqueMs = 0;
                        if (largura > 0 && ev.getRawX() < largura * 0.35f) pular(-10000);
                        else if (largura > 0 && ev.getRawX() > largura * 0.65f) pular(10000);
                        else alternarPausa();
                    } else {
                        alternarControles();
                    }
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                esconderIndicador();
                voltarArrasto();
                return true;
            default:
                return true;
        }
    }

    private void mostrarIndicador(String texto) {
        if (indicador == null) return;
        relogio.removeCallbacks(esconderIndicadorRunnable);
        indicador.setText(texto);
        indicador.setVisibility(View.VISIBLE);
    }

    private void mostrarAviso(String texto, long ms) {
        mostrarIndicador(texto);
        relogio.postDelayed(esconderIndicadorRunnable, ms);
    }

    private void esconderIndicador() {
        relogio.removeCallbacks(esconderIndicadorRunnable);
        if (indicador != null) indicador.setVisibility(View.GONE);
    }

    private void atualizarBarra() {
        if (player == null || barraTempo == null) return;
        long pos = 0;
        long dur = 0;
        try {
            pos = player.getCurrentPosition();
            dur = player.getDuration();
        } catch (Exception ignorada) {
        }
        if (dur == C.TIME_UNSET || dur < 0) dur = 0;
        duracaoMs = dur;
        if (dur > 0) {
            if (!arrastandoBarra) {
                barraTempo.setFracao(pos / (float) dur);
                try {
                    barraTempo.setFracaoBuffer(player.getBufferedPosition() / (float) dur);
                } catch (Exception ignorada) {
                }
                if (tempoAtual != null) {
                    tempoAtual.setText(formatar(pos) + " / " + formatar(dur));
                }
            }
            if (tempoTotal != null) {
                tempoTotal.setText("faltam " + formatar(Math.max(0, dur - pos)));
            }
        } else {
            if (!arrastandoBarra && tempoAtual != null) {
                tempoAtual.setText(formatar(pos) + " / --:--");
            }
            if (tempoTotal != null) tempoTotal.setText("");
        }
        if (tituloBaixo != null) {
            tituloBaixo.setText("Episódio " + atualEp + " de " + totalEp
                    + "  ·  " + (dublada ? "Dublado" : "Legendado"));
        }
        atualizarBotaoPausa();
    }

    private static String formatar(long ms) {
        if (ms < 0) ms = 0;
        long totalSeg = ms / 1000;
        long h = totalSeg / 3600;
        long m = (totalSeg % 3600) / 60;
        long s = totalSeg % 60;
        if (h > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.ROOT, "%02d:%02d", m, s);
    }

    private void salvarProgresso() {
        if (player == null || atualEp <= 0) return;
        long ms = 0;
        try {
            ms = player.getCurrentPosition();
        } catch (Exception ignorada) {
        }
        Novelinhas.salvar(this, id, atualEp, ms, duracaoMs);
    }

    private void abrirEpisodios() {
        if (totalEp <= 0) return;
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        corpo.setPadding(Tela.dp(this, 16), Tela.dp(this, 14),
                Tela.dp(this, 16), Tela.dp(this, 10));
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(0xFF0A1233);
        float raio = Tela.dp(this, 22);
        fundo.setCornerRadii(new float[]{raio, raio, raio, raio, 0, 0, 0, 0});
        corpo.setBackground(fundo);

        LinearLayout cabecalho = new LinearLayout(this);
        cabecalho.setGravity(Gravity.CENTER_VERTICAL);
        if ((poster != null && poster.startsWith("http")) || !CapaLoader.urlLocal(id).isEmpty()) {
            ImageView capa = new ImageView(this);
            capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
            capa.setBackground(Tema.forma(Tema.TRILHO, Tela.dp(this, 8)));
            Tema.arredondar(capa, Tela.dp(this, 8));
            String local = CapaLoader.urlLocal(id);
            CapaLoader.get().carregar(local.isEmpty() ? poster : local, poster, capa);
            cabecalho.addView(capa, new LinearLayout.LayoutParams(
                    Tela.dp(this, 46), Tela.dp(this, 68)));
        }
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        TextView nome = Tema.texto(this, titulo, 16, Tema.TEXTO, Tema.forte(this));
        nome.setMaxLines(2);
        nome.setEllipsize(TextUtils.TruncateAt.END);
        TextView resumo = Tema.texto(this, totalEp + " episódios  ·  escolha um",
                12, Tema.TEXTO_2, Tema.corpo(this));
        textos.addView(nome);
        textos.addView(resumo);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lt.leftMargin = (poster != null && poster.startsWith("http")) ? Tela.dp(this, 12) : 0;
        cabecalho.addView(textos, lt);

        TextView fechar = Tema.texto(this, "✕", 16, Tema.TEXTO, Tema.forte(this));
        fechar.setGravity(Gravity.CENTER);
        fechar.setBackground(Tema.forma(Tema.CARTAO_ALTO, Tela.dp(this, 20)));
        fechar.setClickable(true);
        fechar.setOnClickListener(v -> dialog.dismiss());
        cabecalho.addView(fechar, new LinearLayout.LayoutParams(
                Tela.dp(this, 40), Tela.dp(this, 40)));

        LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lc.bottomMargin = Tela.dp(this, 12);
        corpo.addView(cabecalho, lc);

        GridView grade = new GridView(this);
        grade.setBackgroundColor(Color.TRANSPARENT);
        int larguraDp = getResources().getConfiguration().screenWidthDp;
        if (larguraDp <= 0) {
            larguraDp = Math.round(getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density);
        }
        int cols = Math.max(4, Math.min(8, Math.round(larguraDp / 64f)));
        grade.setNumColumns(cols);
        grade.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grade.setHorizontalSpacing(Tela.dp(this, 8));
        grade.setVerticalSpacing(Tela.dp(this, 8));
        grade.setVerticalScrollBarEnabled(false);
        grade.setClipToPadding(false);
        grade.setPadding(0, Tela.dp(this, 2), 0, Tela.dp(this, 8));
        grade.setAdapter(new EpAdapter());
        grade.setOnItemClickListener((pai, view, pos, id1) -> {
            dialog.dismiss();
            irParaEpisodio(pos + 1);
        });
        corpo.addView(grade, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(corpo);
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            int alturaMax = Tela.dp(this, 560);
            int alturaTela = getResources().getDisplayMetrics().heightPixels;
            lp.height = Math.min(alturaMax, Math.round(alturaTela * 0.68f));
            lp.gravity = Gravity.BOTTOM;
            lp.dimAmount = 0.65f;
            w.setAttributes(lp);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            if (Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(Color.TRANSPARENT);
                w.setNavigationBarColor(0xFF0A1233);
            }
        }
        grade.setSelection(Math.max(0, Math.min(totalEp - 1, atualEp - 1)));
        seletor = dialog;
        dialog.setOnDismissListener(d -> {
            if (seletor == dialog) seletor = null;
        });
    }

    private final class EpAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return totalEp;
        }

        @Override
        public Object getItem(int pos) {
            return pos + 1;
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            TextView celula;
            if (reuso instanceof TextView) {
                celula = (TextView) reuso;
            } else {
                celula = new TextView(NovelinhaPlayerActivity.this);
                celula.setGravity(Gravity.CENTER);
                celula.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                celula.setTypeface(Tema.forte(NovelinhaPlayerActivity.this));
                celula.setLayoutParams(new GridView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Tela.dp(NovelinhaPlayerActivity.this, 48)));
            }
            int ep = pos + 1;
            celula.setText(String.valueOf(ep));
            if (ep == atualEp) {
                celula.setTextColor(Tema.SOBRE_CIANO);
                celula.setBackground(Tema.forma(Tema.CIANO, Tela.dp(NovelinhaPlayerActivity.this, 10)));
            } else {
                celula.setTextColor(Tema.TEXTO);
                celula.setBackground(Tema.forma(NovelinhaPlayerActivity.this, Tema.CARTAO_ALTO,
                        Tela.dp(NovelinhaPlayerActivity.this, 10), Tema.CONTORNO, 1));
            }
            return celula;
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (raiz != null) raiz.post(this::ajustarPalco);
    }

    @Override
    protected void onResume() {
        super.onResume();
        relogio.removeCallbacks(tick);
        relogio.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        relogio.removeCallbacks(tick);
        salvarProgresso();
        if (player != null) {
            try {
                player.pause();
            } catch (Exception ignorada) {
            }
        }
        atualizarBotaoPausa();
    }

    @Override
    protected void onStop() {
        super.onStop();
        salvarProgresso();
    }

    @Override
    public void onBackPressed() {
        salvarProgresso();
        finish();
    }

    @Override
    protected void onDestroy() {
        relogio.removeCallbacksAndMessages(null);
        if (seletor != null && seletor.isShowing()) {
            try {
                seletor.dismiss();
            } catch (Exception ignorada) {
            }
        }
        seletor = null;
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignorada) {
            }
            player = null;
        }
        super.onDestroy();
    }
}
