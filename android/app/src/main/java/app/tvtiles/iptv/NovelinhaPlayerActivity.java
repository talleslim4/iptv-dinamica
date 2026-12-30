package app.tvtiles.iptv;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

/** Player vertical das novelinhas: desliza para cima/baixo troca de episódio, toque pausa. */
@OptIn(markerClass = UnstableApi.class)
public class NovelinhaPlayerActivity extends BaseActivity {

    static final String EXTRA_ID = "novelinha_id";
    static final String EXTRA_TITULO = "novelinha_titulo";
    static final String EXTRA_EPISODIOS = "novelinha_episodios";
    static final String EXTRA_DUBLADA = "novelinha_dublada";

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/126.0 Mobile Safari/537.36";

    private final Handler relogio = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private DefaultHttpDataSource.Factory httpFactory;
    private SurfaceView surface;
    private TextView status;
    private TextView tituloEp;
    private TextView dica;
    private LinearLayout topo;
    private String id;
    private String titulo;
    private int totalEp;
    private int atualEp;
    private boolean dublada;
    private boolean carregando;
    private boolean erroAtual;
    private boolean usandoReserva;
    private boolean reservaPreferida;
    private boolean tentouAlternativa;
    private long restaurarMs;
    private float x0, y0;
    private long t0;
    private boolean gestoUsado;

    private final Runnable salvarPeriodico = new Runnable() {
        @Override
        public void run() {
            salvarProgresso();
            relogio.postDelayed(this, 5000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        id = getIntent().getStringExtra(EXTRA_ID);
        titulo = getIntent().getStringExtra(EXTRA_TITULO);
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

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);

        surface = new SurfaceView(this);
        int larguraTela = getResources().getDisplayMetrics().widthPixels;
        int alturaTela = getResources().getDisplayMetrics().heightPixels;
        int larguraVideo;
        int alturaVideo;
        if (alturaTela >= larguraTela) {
            // Retrato: o video vertical ocupa a largura e fica centralizado na tela.
            larguraVideo = Math.max(1, larguraTela);
            alturaVideo = Math.max(1, Math.round(larguraVideo * 16f / 9f));
            if (alturaVideo > alturaTela) {
                alturaVideo = alturaTela;
                larguraVideo = Math.max(1, Math.round(alturaVideo * 9f / 16f));
            }
        } else {
            // Paisagem (fallback em aparelhos que ignorarem o retrato).
            alturaVideo = Math.max(1, alturaTela);
            larguraVideo = Math.max(1, Math.round(alturaVideo * 9f / 16f));
            if (larguraVideo > larguraTela) {
                larguraVideo = larguraTela;
                alturaVideo = Math.max(1, Math.round(larguraVideo * 16f / 9f));
            }
        }
        raiz.addView(surface, new FrameLayout.LayoutParams(
                larguraVideo, alturaVideo, Gravity.CENTER));

        topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.setBackgroundColor(0x88000000);
        topo.setPadding(Tela.dp(this, 10), Tela.dp(this, 6), Tela.dp(this, 10), Tela.dp(this, 6));
        topo.addView(Tema.voltar(this, v -> finish()));
        tituloEp = Tema.texto(this, titulo, 15, Tema.TEXTO, Tema.forte(this));
        tituloEp.setMaxLines(1);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, -2, 1f);
        lt.leftMargin = Tela.dp(this, 8);
        topo.addView(tituloEp, lt);
        raiz.addView(topo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        status = Tema.texto(this, "", 18, Color.WHITE, Tema.corpo(this));
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(0x99000000);
        status.setPadding(Tela.dp(this, 16), Tela.dp(this, 12), Tela.dp(this, 16), Tela.dp(this, 12));
        status.setVisibility(View.GONE);
        raiz.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        dica = Tema.texto(this, "Deslize ↑↓ para trocar de episódio  ·  toque pausa", 13,
                Tema.TEXTO_2, Tema.corpo(this));
        dica.setGravity(Gravity.CENTER);
        dica.setBackgroundColor(0x66000000);
        dica.setPadding(Tela.dp(this, 12), Tela.dp(this, 6), Tela.dp(this, 12), Tela.dp(this, 6));
        FrameLayout.LayoutParams ld = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ld.bottomMargin = Tela.dp(this, 16);
        raiz.addView(dica, ld);
        relogio.postDelayed(() -> dica.setVisibility(View.GONE), 5000);

        setContentView(raiz);

        httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(20000);
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpFactory))
                .build();
        player.setVideoSurfaceView(surface);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int estado) {
                if (estado == Player.STATE_READY) {
                    status.setVisibility(View.GONE);
                    erroAtual = false;
                    if (restaurarMs > 0) {
                        try {
                            player.seekTo(restaurarMs);
                        } catch (Exception ignorada) {
                        }
                        restaurarMs = 0;
                    }
                    atualizarTitulo();
                } else if (estado == Player.STATE_ENDED) {
                    salvarProgresso();
                    if (atualEp < totalEp) {
                        restaurarMs = 0;
                        carregarEpisodio(atualEp + 1);
                    } else {
                        status.setText("Fim da novelinha.");
                        status.setVisibility(View.VISIBLE);
                        Novelinhas.salvar(NovelinhaPlayerActivity.this, id, atualEp, 0);
                    }
                }
            }

            @Override
            public void onPlayerError(PlaybackException erro) {
                carregando = false;
                erroAtual = true;
                if (!tentouAlternativa) {
                    tentarAlternativa();
                } else {
                    status.setText("Não foi possível abrir este episódio.\n"
                            + "Toque para tentar de novo ou deslize para outro.");
                    status.setVisibility(View.VISIBLE);
                }
            }
        });

        int ep = Novelinhas.episodioSalvo(this, id, totalEp);
        if (ep > 1 || Novelinhas.msSalvo(this, id) > 0) restaurarMs = Novelinhas.msSalvo(this, id);
        carregarEpisodio(ep);
        relogio.postDelayed(salvarPeriodico, 5000);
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

    private void atualizarTitulo() {
        if (tituloEp == null) return;
        tituloEp.setText(titulo + "  ·  Ep. " + atualEp + " de " + totalEp
                + "  ·  " + (dublada ? "Dublado" : "Legendado"));
    }

    private void carregarEpisodio(final int ep) {
        if (carregando || ep < 1 || ep > totalEp) return;
        carregando = true;
        erroAtual = false;
        tentouAlternativa = false;
        atualEp = ep;
        atualizarTitulo();
        status.setText("Carregando episódio " + ep + " de " + totalEp + "...");
        status.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String url = null;
            String motivo = null;
            boolean reserva = false;
            if (reservaPreferida) {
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
            if ((url == null || url.isEmpty()) && !reservaPreferida) {
                String alt = Novelinhas.urlReserva(titulo, ep);
                if (alt != null && !alt.isEmpty()) {
                    url = alt;
                    reserva = true;
                }
            }
            final String furl = url;
            final String fmotivo = motivo;
            final boolean freserva = reserva;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                carregando = false;
                if (furl == null || furl.isEmpty()) {
                    erroAtual = true;
                    status.setText("Não foi possível abrir o episódio"
                            + (fmotivo == null ? "" : " (" + fmotivo + ")")
                            + ".\nToque para tentar de novo ou deslize para outro.");
                    status.setVisibility(View.VISIBLE);
                    return;
                }
                usandoReserva = freserva;
                if (freserva) reservaPreferida = true;
                tocarUrl(furl);
            });
        }, "novelinha-ep").start();
    }

    /** Se a fonte atual falhar (ex.: host do CineVS recusando conexao), tenta a outra. */
    private void tentarAlternativa() {
        if (tentouAlternativa) return;
        tentouAlternativa = true;
        final int ep = atualEp;
        final boolean tentarReserva = !usandoReserva;
        carregando = true;
        status.setText(tentarReserva ? "Tentando pelo novelinhas.tv..." : "Tentando pelo CineVS...");
        status.setVisibility(View.VISIBLE);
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
                if (isFinishing() || isDestroyed()) return;
                carregando = false;
                if (furl == null || furl.isEmpty()) {
                    erroAtual = true;
                    status.setText("Não foi possível abrir este episódio.\n"
                            + "Toque para tentar de novo ou deslize para outro.");
                    status.setVisibility(View.VISIBLE);
                    return;
                }
                usandoReserva = tentarReserva;
                if (tentarReserva) reservaPreferida = true;
                erroAtual = false;
                tocarUrl(furl);
            });
        }, "novelinha-alt").start();
    }

    private void tocarUrl(String url) {
        if (player == null || url == null || url.isEmpty()) return;
        MediaItem item = MediaItem.fromUri(Uri.parse(url));
        if (url.toLowerCase().contains("m3u8")) {
            player.setMediaSource(new HlsMediaSource.Factory(httpFactory).createMediaSource(item));
        } else {
            player.setMediaItem(item);
        }
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void trocarEpisodio(int delta) {
        int novo = atualEp + delta;
        if (novo < 1) {
            status.setText("Primeiro episódio");
            status.setVisibility(View.VISIBLE);
            relogio.postDelayed(() -> {
                if (!carregando && !erroAtual) status.setVisibility(View.GONE);
            }, 1200);
            return;
        }
        if (novo > totalEp) {
            status.setText("Último episódio");
            status.setVisibility(View.VISIBLE);
            relogio.postDelayed(() -> {
                if (!carregando && !erroAtual) status.setVisibility(View.GONE);
            }, 1200);
            return;
        }
        salvarProgresso();
        restaurarMs = 0;
        carregando = false;
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignorada) {
            }
        }
        carregarEpisodio(novo);
    }

    private void salvarProgresso() {
        if (player == null || atualEp <= 0) return;
        long ms = 0;
        try {
            ms = player.getCurrentPosition();
        } catch (Exception ignorada) {
        }
        Novelinhas.salvar(this, id, atualEp, ms);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (topo != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN
                && ev.getY() <= topo.getHeight() + Tela.dp(this, 8)) {
            return super.dispatchTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = ev.getRawX();
                y0 = ev.getRawY();
                t0 = ev.getEventTime();
                gestoUsado = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!gestoUsado) {
                    float dx = ev.getRawX() - x0;
                    float dy = ev.getRawY() - y0;
                    long dt = ev.getEventTime() - t0;
                    if (Math.abs(dy) >= Tela.dp(this, 64) && Math.abs(dy) > Math.abs(dx) * 1.3f
                            && dt <= 1200) {
                        gestoUsado = true;
                        trocarEpisodio(dy < 0 ? 1 : -1);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!gestoUsado) {
                    if (erroAtual) {
                        carregarEpisodio(atualEp);
                    } else if (player != null) {
                        if (player.isPlaying()) player.pause();
                        else player.play();
                    }
                    dica.setVisibility(View.VISIBLE);
                    relogio.postDelayed(() -> dica.setVisibility(View.GONE), 3000);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        salvarProgresso();
        if (player != null) {
            try {
                player.pause();
            } catch (Exception ignorada) {
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        salvarProgresso();
    }

    @Override
    protected void onDestroy() {
        relogio.removeCallbacksAndMessages(null);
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
