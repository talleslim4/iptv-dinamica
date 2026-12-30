package app.tvtiles.iptv;

import android.content.Context;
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
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Carregador de capas das novelinhas com varias tentativas: proxy images.weserv,
 * proxy wsrv e por fim o host original. Guarda em memoria e em disco.
 */
final class CapaLoader {
    private static final CapaLoader INSTANCIA = new CapaLoader();
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final long ESPERA_REDE_MS = 12000L;
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/126.0 Mobile Safari/537.36";

    static CapaLoader get() {
        return INSTANCIA;
    }

    /** Capa hospedada no proprio GitHub Pages (quando o script ja baixou). */
    static String urlLocal(String id) {
        if (id == null) return "";
        if (id.startsWith(NovelinhasIA.PREFIXO)) {
            String h = id.substring(NovelinhasIA.PREFIXO.length());
            if (h.matches("[0-9]+")) {
                return "https://talleslim4.github.io/iptv-dinamica/capas/ia/" + h + ".jpg";
            }
        } else if (id.matches("[0-9]+")) {
            return "https://talleslim4.github.io/iptv-dinamica/capas/cinevs/" + id + ".jpg";
        }
        return "";
    }

    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(
            (int) Math.max(8 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 10)) {
        @Override
        protected int sizeOf(String chave, Bitmap valor) {
            return Math.max(1, valor.getByteCount() / 1024);
        }
    };
    private final Set<String> baixando = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, Long> adiados = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private final Handler principal = new Handler(Looper.getMainLooper());
    private volatile File pasta;

    private CapaLoader() {
    }

    void carregar(String url, ImageView alvo) {
        carregar(url, null, alvo);
    }

    void carregar(String urlPrincipal, String urlReserva, ImageView alvo) {
        final List<String> originais = new ArrayList<>();
        String p = Sanitizador.url(Sanitizador.urlOriginal(urlPrincipal));
        if (p.startsWith("http")) originais.add(p);
        String r = Sanitizador.url(Sanitizador.urlOriginal(urlReserva));
        if (r.startsWith("http") && !originais.contains(r)) originais.add(r);
        if (originais.isEmpty()) {
            alvo.setTag(null);
            alvo.setImageDrawable(null);
            return;
        }
        final String chave = originais.get(0);
        Long ate = adiados.get(chave);
        if (ate != null && System.currentTimeMillis() < ate) {
            if (!chave.equals(alvo.getTag())) alvo.setImageDrawable(null);
            alvo.setTag(null);
            return;
        }
        Bitmap emCache = cache.get(chave);
        if (emCache != null) {
            alvo.setTag(chave);
            alvo.setImageBitmap(emCache);
            return;
        }
        if (chave.equals(alvo.getTag()) && alvo.getDrawable() != null) {
            return;
        }
        alvo.setTag(chave);
        alvo.setImageDrawable(null);
        final Context appCtx = alvo.getContext().getApplicationContext();
        pool.execute(() -> {
            if (!chave.equals(alvo.getTag())) return;
            Bitmap pronto = cache.get(chave);
            if (pronto == null) pronto = doDisco(chave, appCtx);
            if (pronto == null) {
                if (!baixando.add(chave)) {
                    for (int i = 0; i < 120 && baixando.contains(chave); i++) {
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    pronto = cache.get(chave);
                    if (pronto == null) pronto = doDisco(chave, appCtx);
                } else {
                    try {
                        pronto = baixar(originais);
                        if (pronto != null) {
                            cache.put(chave, pronto);
                            salvar(chave, pronto, appCtx);
                            adiados.remove(chave);
                        } else {
                            adiados.put(chave, System.currentTimeMillis() + ESPERA_REDE_MS);
                        }
                    } finally {
                        baixando.remove(chave);
                    }
                }
            }
            final Bitmap mostrar = pronto;
            principal.post(() -> {
                if (mostrar != null && chave.equals(alvo.getTag())) {
                    alvo.setImageBitmap(mostrar);
                } else if (mostrar == null && chave.equals(alvo.getTag())) {
                    alvo.setTag(null);
                }
            });
        });
    }

    private List<String> variantes(List<String> originais) {
        List<String> urls = new ArrayList<>();
        for (String original : originais) {
            if (original.contains("talleslim4.github.io")) {
                if (!urls.contains(original)) urls.add(original);
                continue;
            }
            boolean huangguo = original.contains("huangguo.chat")
                    || original.contains("huangguodrama.ai")
                    || original.contains("media.huangguodrama.ai");
            try {
                String enc = URLEncoder.encode(original, "UTF-8").replace("+", "%20");
                if (huangguo && !urls.contains(original)) urls.add(original);
                String u1 = "https://images.weserv.nl/?url=" + enc + "&w=500&output=jpeg";
                String u2 = "https://wsrv.nl/?url=" + enc + "&w=500&output=jpeg";
                String u3 = "https://wsrv.nl/?url=" + enc + "&w=500";
                if (!urls.contains(u1)) urls.add(u1);
                if (!urls.contains(u2)) urls.add(u2);
                if (!urls.contains(u3)) urls.add(u3);
                if (!huangguo && !urls.contains(original)) urls.add(original);
            } catch (Exception erro) {
                if (!urls.contains(original)) urls.add(original);
            }
        }
        return urls;
    }

    private Bitmap baixar(List<String> originais) {
        for (String url : variantes(originais)) {
            try {
                byte[] dados = ler(url);
                if (dados == null) continue;
                Bitmap b = decodificar(dados);
                if (b != null) return b;
            } catch (Throwable ignorado) {
            }
        }
        return null;
    }

    private Bitmap decodificar(byte[] dados) {
        try {
            BitmapFactory.Options medidas = new BitmapFactory.Options();
            medidas.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(dados, 0, dados.length, medidas);
            if (medidas.outWidth <= 0 || medidas.outHeight <= 0) return null;
            float densidade = android.content.res.Resources.getSystem()
                    .getDisplayMetrics().density;
            int alvoPx = Math.round(190 * Math.max(1f, densidade));
            int escala = 1;
            int menor = Math.min(medidas.outWidth, medidas.outHeight);
            while (menor / (escala * 2) >= alvoPx) escala *= 2;
            BitmapFactory.Options opcoes = new BitmapFactory.Options();
            opcoes.inSampleSize = escala;
            return BitmapFactory.decodeByteArray(dados, 0, dados.length, opcoes);
        } catch (Throwable erro) {
            return null;
        }
    }

    private byte[] ler(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(7000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "image/*,*/*;q=0.8");
        try {
            if (c.getResponseCode() >= 400) return null;
            try (InputStream entrada = c.getInputStream()) {
                ByteArrayOutputStream saida = new ByteArrayOutputStream(32 * 1024);
                byte[] buffer = new byte[16 * 1024];
                int lidos;
                while ((lidos = entrada.read(buffer)) != -1) {
                    saida.write(buffer, 0, lidos);
                    if (saida.size() > MAX_BYTES) return null;
                }
                return saida.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    private File arquivo(String chave, Context ctx) {
        File p = pasta;
        if (p == null) {
            p = new File(ctx.getApplicationContext().getCacheDir(), "capas_novelinhas");
            p.mkdirs();
            pasta = p;
        }
        return new File(p, Integer.toHexString(chave.hashCode()) + "_" + chave.length() + ".jpg");
    }

    private Bitmap doDisco(String chave, Context ctx) {
        File f = arquivo(chave, ctx);
        if (!f.exists()) return null;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(32 * 1024);
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) return null;
            }
            byte[] dados = out.toByteArray();
            return BitmapFactory.decodeByteArray(dados, 0, dados.length);
        } catch (Exception e) {
            return null;
        }
    }

    private void salvar(String chave, Bitmap bitmap, Context ctx) {
        File destino = arquivo(chave, ctx);
        File temp = new File(destino.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
        } catch (Exception e) {
            temp.delete();
            return;
        }
        if (destino.exists()) destino.delete();
        if (!temp.renameTo(destino)) temp.delete();
    }
}
