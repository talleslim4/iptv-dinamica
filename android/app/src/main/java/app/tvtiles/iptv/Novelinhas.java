package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Catalogo das novelinhas (minisseries verticais) direto da API da RedeFlix. */
final class Novelinhas {
    static final String API = RedeFlix.BASE + "/api/reels.php";
    private static final long CACHE_MS = 6L * 60L * 60L * 1000L;
    private static final String PREFS = "novelinhas";
    private static List<Item> lista;
    private static long listaEm;

    static final class Item {
        final String id;
        final String titulo;
        final String poster;
        final String sinopse;
        final String generos;
        final int episodios;
        final boolean dublada;

        Item(String id, String titulo, String poster, String sinopse, String generos,
             int episodios, boolean dublada) {
            this.id = id;
            this.titulo = titulo;
            this.poster = poster;
            this.sinopse = sinopse;
            this.generos = generos;
            this.episodios = episodios;
            this.dublada = dublada;
        }

        String audio() {
            return dublada ? "Dublado" : "Legendado";
        }
    }

    private Novelinhas() {
    }

    static synchronized List<Item> carregar(Context ctx) throws Exception {
        long agora = System.currentTimeMillis();
        if (lista != null && agora - listaEm < CACHE_MS) return lista;
        File cache = new File(ctx.getCacheDir(), "novelinhas-api.json");
        if (cache.exists() && agora - cache.lastModified() < CACHE_MS) {
            try {
                List<Item> lidas = parse(new JSONArray(lerArquivo(cache)));
                if (!lidas.isEmpty()) {
                    lista = lidas;
                    listaEm = agora;
                    return lidas;
                }
            } catch (Exception ignorada) {
            }
        }
        try {
            String texto = baixarTudo();
            List<Item> lidas = parse(new JSONArray(texto));
            if (lidas.isEmpty()) throw new IOException("Catalogo vazio");
            gravarArquivo(cache, texto);
            lista = lidas;
            listaEm = agora;
            return lidas;
        } catch (Exception erro) {
            if (cache.exists()) {
                try {
                    List<Item> antigas = parse(new JSONArray(lerArquivo(cache)));
                    if (!antigas.isEmpty()) {
                        lista = antigas;
                        listaEm = agora;
                        return antigas;
                    }
                } catch (Exception ignorada) {
                }
            }
            throw erro;
        }
    }

    static String urlEpisodio(String id, int episodio) throws Exception {
        String url = API + "?action=episode&id=" + android.net.Uri.encode(id)
                + "&ep=" + episodio;
        String resposta = RedeFlix.getTexto(url, 9000, 20000,
                RedeFlix.BASE + "/novelinha/" + id, "application/json");
        JSONObject raiz = new JSONObject(resposta);
        JSONObject ep = raiz.optJSONObject("episode");
        String video = ep == null ? "" : ep.optString("video_url", "");
        if (video == null || video.isEmpty()) throw new IOException("Episodio indisponivel");
        return video;
    }

    private static String baixarTudo() throws Exception {
        String primeiro = RedeFlix.getTexto(API + "?action=list&page=1", 9000, 20000,
                RedeFlix.BASE + "/novelinhas", "application/json");
        JSONObject raiz = new JSONObject(primeiro);
        int total = raiz.optInt("total", 0);
        int porPagina = raiz.optInt("per_page", 24);
        if (porPagina <= 0) porPagina = 24;
        int paginas = Math.max(1, (total + porPagina - 1) / porPagina);
        final String[] respostas = new String[paginas];
        respostas[0] = primeiro;
        int threads = Math.min(8, Math.max(1, paginas - 1));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<String>> futuros = new ArrayList<>();
            for (int p = 2; p <= paginas; p++) {
                final int pagina = p;
                futuros.add(pool.submit(new Callable<String>() {
                    @Override
                    public String call() throws Exception {
                        return RedeFlix.getTexto(API + "?action=list&page=" + pagina,
                                9000, 20000, RedeFlix.BASE + "/novelinhas", "application/json");
                    }
                }));
            }
            for (int i = 0; i < futuros.size(); i++) {
                try {
                    respostas[i + 1] = futuros.get(i).get(25, TimeUnit.SECONDS);
                } catch (Exception ignorada) {
                    respostas[i + 1] = null;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        JSONArray todos = new JSONArray();
        for (String resposta : respostas) {
            if (resposta == null || resposta.isEmpty()) continue;
            try {
                JSONObject pagina = new JSONObject(resposta);
                JSONArray dados = pagina.optJSONArray("data");
                if (dados == null) continue;
                for (int i = 0; i < dados.length(); i++) {
                    JSONObject item = dados.optJSONObject(i);
                    if (item != null) todos.put(item);
                }
            } catch (Exception ignorada) {
            }
        }
        if (todos.length() == 0) throw new IOException("Nenhuma novelinha retornada");
        return todos.toString();
    }

    private static List<Item> parse(JSONArray array) {
        List<Item> itens = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "");
            String titulo = o.optString("title", "").trim();
            int eps = o.optInt("episode_count", 0);
            if (id.isEmpty() || titulo.isEmpty() || eps <= 0) continue;
            String generos = "";
            JSONArray gs = o.optJSONArray("genres_json");
            if (gs == null) {
                try {
                    gs = new JSONArray(o.optString("genres_json", "[]"));
                } catch (Exception ignorada) {
                    gs = null;
                }
            }
            if (gs != null) {
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < gs.length(); j++) {
                    String g = gs.optString(j, "").trim();
                    if (g.isEmpty()) continue;
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(g);
                }
                generos = sb.toString();
            }
            itens.add(new Item(id, titulo, o.optString("poster", ""),
                    o.optString("synopsis", ""), generos, eps,
                    "dubbed".equalsIgnoreCase(o.optString("audio_type", ""))));
        }
        return itens;
    }

    private static String lerArquivo(File arquivo) throws IOException {
        try (InputStream in = new FileInputStream(arquivo)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void gravarArquivo(File arquivo, String texto) {
        try (FileOutputStream out = new FileOutputStream(arquivo)) {
            out.write(texto.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignorada) {
        }
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** "ep:ms" salvo para a novelinha, ou "" se nunca abriu. */
    static String parada(Context ctx, String id) {
        return prefs(ctx).getString(id, "");
    }

    static int episodioSalvo(Context ctx, String id, int total) {
        String p = parada(ctx, id);
        if (p.isEmpty()) return 1;
        try {
            int ep = Integer.parseInt(p.split(":")[0]);
            return Math.max(1, Math.min(total, ep));
        } catch (Exception ignorada) {
            return 1;
        }
    }

    static long msSalvo(Context ctx, String id) {
        String p = parada(ctx, id);
        if (p.isEmpty()) return 0;
        try {
            String[] c = p.split(":");
            return c.length > 1 ? Long.parseLong(c[1]) : 0;
        } catch (Exception ignorada) {
            return 0;
        }
    }

    static void salvar(Context ctx, String id, int episodio, long ms) {
        prefs(ctx).edit().putString(id, episodio + ":" + Math.max(0, ms))
                .putLong(id + ".quando", System.currentTimeMillis()).apply();
    }
}
