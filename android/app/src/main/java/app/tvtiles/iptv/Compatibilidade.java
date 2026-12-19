package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fontes que esta TV não consegue mostrar direito e por isso saem da lista:
 * vídeo a 50/60 quadros por segundo (a TV só desenha ~20) e H.265/HEVC (o
 * player do Android 4.4 não decodifica).
 *
 * Nada é fixo por canal: a TV descobre sozinha, de dois jeitos —
 *   1. em segundo plano, lendo a playlist mestre de cada fonte (FRAME-RATE e
 *      CODECS declarados);
 *   2. ao tocar, a ponte mede os quadros por segundo de verdade no vídeo (para
 *      as playlists que não declaram nada) e o player marca a fonte aqui.
 * Cada veredito vale 7 dias; depois a fonte é conferida de novo.
 */
final class Compatibilidade {

    private static final String TAG = "Compatibilidade";
    private static final String PREFS = "compatibilidade";
    private static final long VALIDADE_MS = 7L * 24 * 60 * 60 * 1000;
    private static final String BOA = "ok";

    private Compatibilidade() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** "motivo|quando" */
    private static String[] ler(SharedPreferences p, String url) {
        String v = p.getString(url, null);
        if (v == null) {
            return null;
        }
        int bar = v.lastIndexOf('|');
        if (bar < 0) {
            return null;
        }
        try {
            long quando = Long.parseLong(v.substring(bar + 1));
            if (System.currentTimeMillis() - quando > VALIDADE_MS) {
                return null; // vencido: confere de novo
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return new String[]{v.substring(0, bar)};
    }

    /** Fontes marcadas como incompatíveis (vereditos ainda válidos). */
    static Set<String> incompativeis(Context c) {
        Set<String> ruins = new HashSet<>();
        SharedPreferences p = prefs(c);
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            String[] v = ler(p, e.getKey());
            if (v != null && !BOA.equals(v[0])) {
                ruins.add(e.getKey());
            }
        }
        return ruins;
    }

    static void marcar(Context c, String url, String motivo) {
        prefs(c).edit().putString(url, motivo + "|" + System.currentTimeMillis()).apply();
        Log.i(TAG, "fonte marcada (" + motivo + "): " + url);
    }

    private static void marcarBoa(SharedPreferences.Editor ed, String url) {
        ed.putString(url, BOA + "|" + System.currentTimeMillis());
    }

    /** Tira da lista as fontes incompatíveis; canal sem fonte boa sai. Devolve quantos canais saíram. */
    static int filtrar(List<Channel> canais, Set<String> ruins) {
        if (ruins.isEmpty()) {
            return 0;
        }
        int removidos = 0;
        for (Iterator<Channel> it = canais.iterator(); it.hasNext(); ) {
            Channel canal = it.next();
            for (int i = canal.fontes.size() - 1; i >= 0; i--) {
                if (ruins.contains(canal.fontes.get(i).url)) {
                    canal.fontes.remove(i);
                }
            }
            if (canal.fontes.isEmpty()) {
                it.remove();
                removidos++;
            }
        }
        return removidos;
    }

    // ------------------------------------------------------------------ verificação em segundo plano

    private static final AtomicInteger rodando = new AtomicInteger();

    /**
     * Lê a playlist mestre das fontes ainda não conferidas (só alguns KB cada)
     * e marca as que só oferecem 50/60 fps ou H.265. Chama aoTerminar se algo
     * novo foi marcado. Roda uma vez por vez, em poucas conexões, para não
     * disputar o Wi-Fi com o vídeo.
     */
    static void verificarEmSegundoPlano(final Context contexto, List<Channel> canais, final Runnable aoTerminar) {
        if (!rodando.compareAndSet(0, 1)) {
            return;
        }
        final SharedPreferences p = prefs(contexto);
        final List<String> pendentes = new ArrayList<>();
        for (Channel canal : canais) {
            for (Fonte f : canal.fontes) {
                String u = f.url;
                if (u != null && u.startsWith("http") && u.toLowerCase().contains(".m3u8") && ler(p, u) == null) {
                    pendentes.add(u);
                }
            }
        }
        if (pendentes.isEmpty()) {
            rodando.set(0);
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                Log.i(TAG, "conferindo " + pendentes.size() + " fontes em segundo plano");
                final AtomicInteger novas = new AtomicInteger();
                ExecutorService pool = Executors.newFixedThreadPool(3);
                for (final String url : pendentes) {
                    pool.execute(new Runnable() {
                        @Override
                        public void run() {
                            String motivo = conferir(url);
                            if (motivo == null) {
                                return; // sem resposta: não conclui nada
                            }
                            SharedPreferences.Editor ed = p.edit();
                            if (BOA.equals(motivo)) {
                                marcarBoa(ed, url);
                            } else {
                                ed.putString(url, motivo + "|" + System.currentTimeMillis());
                                novas.incrementAndGet();
                                Log.i(TAG, "fonte incompatível (" + motivo + "): " + url);
                            }
                            ed.apply();
                        }
                    });
                }
                pool.shutdown();
                try {
                    pool.awaitTermination(30, TimeUnit.MINUTES);
                } catch (InterruptedException ignored) {
                }
                Log.i(TAG, "conferência terminou: " + novas.get() + " fonte(s) incompatível(is)");
                rodando.set(0);
                if (novas.get() > 0 && aoTerminar != null) {
                    aoTerminar.run();
                }
            }
        }, "Compatibilidade");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    /** "ok", um motivo de incompatibilidade, ou null se não deu para saber. */
    private static String conferir(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV)");
            if (c.getResponseCode() != 200) {
                return null;
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream(8192);
            byte[] bloco = new byte[8192];
            int n;
            while ((n = in.read(bloco)) > 0 && b.size() < 64 * 1024) {
                b.write(bloco, 0, n);
            }
            String texto = new String(b.toByteArray(), StandardCharsets.UTF_8);
            if (!texto.startsWith("#EXTM3U")) {
                return null;
            }
            return ProxyHls.motivoIncompativel(texto);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }
}
