package app.tvtiles.iptv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Carregador de logos: decodifica em escala reduzida e limita o cache por bytes.
 * Sem o downsample o app estourava a RAM do stick (logos de 960 px x 278 canais).
 *
 * Para ficar rápido em TV box fraca:
 *  - baixa cada logo uma vez só (antes eram duas conexões: medir e decodificar);
 *  - guarda a logo já reduzida no disco (cache/logos), e na próxima abertura do app
 *    ela sai do disco em milissegundos, sem rede;
 *  - lembra os links quebrados, que não voltam a ocupar a fila por 8 s cada;
 *  - pula logos de linhas que já saíram da tela antes de baixar.
 */
public final class LogoLoader {

    /** Logo de 72dp: 128 px na TV box (densidade 1.0), 256 px na TV 4K (UI 1080p, densidade 2.0). */
    private static final int ALVO_PX = Math.round(128 * Math.max(1f,
            android.content.res.Resources.getSystem().getDisplayMetrics().density));
    /** 1/8 da memória do app (antes 12 MB fixos: logos saíam do cache e a linha piscava vazia). */
    private static final int CACHE_KB = (int) Math.max(12 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 8);
    private static final int MAX_BYTES = 3 * 1024 * 1024;

    /** Tamanho de arte de fundo (banner e página do título): decodifica 3x maior que uma capa. */
    private static final String GRANDE = "/w780/";

    /** Mesmo pôster do TMDB em tamanho de arte de fundo; outras imagens voltam iguais. */
    static String grande(String url) {
        return url == null ? null : url.replaceFirst("/w\\d+/", GRANDE);
    }

    private static final LogoLoader INSTANCIA = new LogoLoader();

    public static LogoLoader get() {
        return INSTANCIA;
    }

    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(CACHE_KB) {
        @Override
        protected int sizeOf(String chave, Bitmap valor) {
            return Math.max(1, valor.getByteCount() / 1024);
        }
    };

    /** Logo que falhou DE VEZ (HTTP 4xx, arquivo inválido): não se tenta mais nesta sessão. */
    private final Set<String> quebrados = Collections.synchronizedSet(new HashSet<String>());
    /** Falha de REDE (timeout/queda de Wi-Fi): adia a logo por um tempo e tenta de novo
     *  depois, em vez de bani-la pela sessão toda — antes a capa sumia até reiniciar o app. */
    private final java.util.Map<String, Long> adiados = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long ESPERA_REDE_MS = 12000;
    /** Downloads em andamento: a mesma logo não é baixada duas vezes ao mesmo tempo. */
    private final Set<String> baixando = Collections.synchronizedSet(new HashSet<String>());
    private final ExecutorService pool = Executors.newFixedThreadPool(Loader.aparelhoFraco() ? 2 : 4);
    private final Handler principal = new Handler(Looper.getMainLooper());
    private volatile File pasta;

    private LogoLoader() {
    }

    public void carregar(final String url, final ImageView alvo) {
        if (url == null || url.isEmpty() || quebrados.contains(url) || adiado(url)) {
            alvo.setTag(null);
            alvo.setImageDrawable(null);
            return;
        }
        Bitmap emCache = cache.get(url);
        if (emCache != null) {
            alvo.setTag(url);
            alvo.setImageBitmap(emCache);
            return;
        }
        if (pasta == null) {
            File p = new File(alvo.getContext().getApplicationContext().getCacheDir(), "logos");
            p.mkdirs();
            pasta = p;
        }
        // Já está mostrando esta logo (rebind da mesma linha): não apaga.
        if (url.equals(alvo.getTag()) && alvo.getDrawable() != null) {
            return;
        }
        alvo.setImageDrawable(null);
        alvo.setTag(url);

        pool.execute(() -> {
            // A linha foi reaproveitada para outro canal enquanto esperava na fila.
            if (!url.equals(alvo.getTag())) {
                return;
            }
            Bitmap pronto = cache.get(url);
            if (pronto == null) {
                pronto = doDisco(url);
            }
            if (pronto == null) {
                if (!baixando.add(url)) {
                    // Outra linha já está baixando esta logo: espera ela terminar.
                    for (int i = 0; i < 100 && baixando.contains(url); i++) {
                        try { Thread.sleep(100); } catch (InterruptedException e) { return; }
                    }
                    pronto = cache.get(url);
                    if (pronto == null) { liberar(alvo, url); return; }
                } else {
                    try {
                        pronto = baixar(url);
                    } finally {
                        baixando.remove(url);
                    }
                    if (pronto == null) {
                        liberar(alvo, url);
                        return;
                    }
                    adiados.remove(url);
                }
            }
            cache.put(url, pronto);
            final Bitmap mostrar = pronto;
            principal.post(() -> {
                if (url.equals(alvo.getTag())) {
                    alvo.setImageBitmap(mostrar);
                }
            });
        });
    }

    /** Está adiada por falha de rede recente? Libera sozinha quando o tempo passa. */
    private boolean adiado(String url) {
        Long ate = adiados.get(url);
        if (ate == null) return false;
        if (System.currentTimeMillis() >= ate) {
            adiados.remove(url);
            return false;
        }
        return true;
    }

    /** Falhou agora: solta a tag para a mesma ImageView poder tentar de novo depois. */
    private void liberar(final ImageView alvo, final String url) {
        principal.post(() -> {
            if (url.equals(alvo.getTag())) alvo.setTag(null);
        });
    }

    private File arquivo(String url) {
        return new File(pasta, Integer.toHexString(url.hashCode()) + "_" + url.length() + ".png");
    }

    private Bitmap doDisco(String url) {
        File f = arquivo(url);
        if (!f.exists()) {
            return null;
        }
        try (InputStream entrada = new FileInputStream(f)) {
            return BitmapFactory.decodeStream(entrada);
        } catch (Exception e) {
            return null;
        }
    }

    private Bitmap baixar(String url) {
        byte[] dados;
        try {
            dados = ler(url);
        } catch (Throwable e) {
            // Timeout/queda de Wi-Fi: adia e tenta de novo depois (não bane pela sessão toda).
            adiados.put(url, System.currentTimeMillis() + ESPERA_REDE_MS);
            return null;
        }
        if (dados == null) {
            quebrados.add(url); // HTTP 4xx/5xx ou arquivo grande demais
            return null;
        }
        try {
            BitmapFactory.Options medidas = new BitmapFactory.Options();
            medidas.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(dados, 0, dados.length, medidas);
            if (medidas.outWidth <= 0 || medidas.outHeight <= 0) {
                quebrados.add(url); // não é imagem
                return null;
            }

            int alvoPx = url.contains(GRANDE) ? ALVO_PX * 3 : ALVO_PX;
            if (Loader.aparelhoFraco()) alvoPx = Math.max(120, alvoPx / 2);
            int escala = 1;
            int menor = Math.min(medidas.outWidth, medidas.outHeight);
            while (menor / (escala * 2) >= alvoPx) {
                escala *= 2;
            }

            BitmapFactory.Options opcoes = new BitmapFactory.Options();
            opcoes.inSampleSize = escala;
            Bitmap bitmap = BitmapFactory.decodeByteArray(dados, 0, dados.length, opcoes);
            if (bitmap != null) {
                salvar(url, bitmap);
            }
            return bitmap;
        } catch (Throwable e) {
            return null;
        }
    }

    private void salvar(String url, Bitmap bitmap) {
        File destino = arquivo(url);
        File temp = new File(destino.getPath() + ".tmp");
        try (FileOutputStream saida = new FileOutputStream(temp)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, saida);
        } catch (Exception e) {
            temp.delete();
            return;
        }
        temp.renameTo(destino);
    }

    private byte[] ler(String url) throws Exception {
        HttpURLConnection conexao = (HttpURLConnection) new URL(url).openConnection();
        conexao.setConnectTimeout(5000);
        conexao.setReadTimeout(6000);
        conexao.setInstanceFollowRedirects(true);
        conexao.setRequestProperty("User-Agent", "tvtiles/1.0");
        try (InputStream entrada = conexao.getInputStream()) {
            if (conexao.getResponseCode() >= 400) {
                return null;
            }
            ByteArrayOutputStream saida = new ByteArrayOutputStream(32 * 1024);
            byte[] buffer = new byte[16 * 1024];
            int lidos;
            while ((lidos = entrada.read(buffer)) != -1) {
                saida.write(buffer, 0, lidos);
                if (saida.size() > MAX_BYTES) {
                    return null;
                }
            }
            return saida.toByteArray();
        } finally {
            conexao.disconnect();
        }
    }
}
