package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Catalogo das novelinhas (minisseries verticais).
 *
 * Fonte principal: API publica do CineVS (webcinevs2.com/api/shorts), a mesma
 * base de 683 titulos que a RedeFlix usava, porem com os MP4 diretos.
 * Reservas: espelho b-cdn da API, catalogo da RedeFlix se o CineVS cair, e o
 * resolvedor HLS do novelinhas.tv quando o host de video do CineVS falhar.
 */
final class Novelinhas {
    static final String GRUPO_BUSCA = "novelinhas";
    private static final String BASE = "https://webcinevs2.com";
    private static final String BASE_RESERVA = "http://utxptx-api.b-cdn.net";
    private static final String URL_LISTA = BASE + "/api/shorts";
    private static final String URL_LISTA_RESERVA = BASE_RESERVA + "/api/v1/shorts";
    private static final String NOVELINHAS_TV = "https://novelinhas.tv";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final int POR_PAGINA = 50;
    private static final long CACHE_MS = 6L * 60L * 60L * 1000L;
    private static final String PREFS = "novelinhas";
    private static final String PREFIXO_CHAVE = "cv2:";
    private static final String ARQUIVO_CACHE = "novelinhas-cinevs.json";
    private static final Pattern CARD_TV = Pattern.compile(
            "<a class=\"mcard\" href=\"([^\"]+)\"([\\s\\S]*?)</a>");
    private static final Pattern ALT_TV = Pattern.compile("alt=\"([^\"]*)\"");
    private static final Pattern EPS_TV = Pattern.compile("data-eps='([^']+)'");
    private static final Pattern PARAM_B = Pattern.compile("[?&]b=([^&]+)");

    private static List<Item> lista;
    private static long listaEm;
    private static final Map<String, List<String>> EPISODIOS = new ConcurrentHashMap<>();
    private static final Map<String, String> LIVROS_TV = new ConcurrentHashMap<>();
    private static final Map<String, String> RESERVA = new ConcurrentHashMap<>();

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

    private static final class Pagina {
        final int ultima;
        final JSONArray itens;

        Pagina(int ultima, JSONArray itens) {
            this.ultima = ultima;
            this.itens = itens;
        }
    }

    private Novelinhas() {
    }

    static synchronized List<Item> carregar(Context ctx) throws Exception {
        long agora = System.currentTimeMillis();
        if (lista != null && agora - listaEm < CACHE_MS) return lista;
        File cache = new File(ctx.getCacheDir(), ARQUIVO_CACHE);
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

    static boolean ehIA(String id) {
        return id != null && id.startsWith(NovelinhasIA.PREFIXO);
    }

    /** URL direta do episodio (1 = primeiro da lista, nao o numero interno). */
    static String urlEpisodio(String id, int episodio) throws Exception {
        if (ehIA(id)) {
            return NovelinhasIA.urlEpisodio(id.substring(NovelinhasIA.PREFIXO.length()), episodio);
        }
        List<String> videos = videos(id);
        if (videos == null || episodio < 1 || episodio > videos.size()) {
            throw new IOException("Episodio indisponivel");
        }
        return videos.get(episodio - 1);
    }

    /** Direto da fonte; se falhar (so no CineVS), tenta o resolvedor do novelinhas.tv. */
    static String urlEpisodioComReserva(String id, String titulo, int episodio) throws Exception {
        if (ehIA(id)) return urlEpisodio(id, episodio);
        try {
            return urlEpisodio(id, episodio);
        } catch (Exception erro) {
            Log.i("CanaisTV", "Novelinhas detalhe CineVS " + id + ": " + erro);
            String reserva = urlReserva(titulo, episodio);
            if (reserva != null && !reserva.isEmpty()) return reserva;
            throw erro;
        }
    }

    /** Fonte reserva: novelinhas.tv (resolve o titulo no catalogo deles e devolve HLS). */
    static String urlReserva(String titulo, int episodio) {
        if (titulo == null || titulo.trim().isEmpty() || episodio <= 0) return null;
        String chave = normalizar(titulo) + "#" + episodio;
        String salvo = RESERVA.get(chave);
        if (salvo != null && !salvo.isEmpty()) return salvo;
        try {
            String livro = livroNovelinhasTv(titulo);
            if (livro == null || livro.isEmpty()) return null;
            String url = resolverNovelinhasTv(livro, episodio);
            if (url != null && !url.isEmpty()) {
                RESERVA.put(chave, url);
                return url;
            }
        } catch (Exception erro) {
            Log.i("CanaisTV", "Novelinhas reserva " + titulo + ": " + erro);
        }
        return null;
    }

    private static List<String> videos(String id) throws Exception {
        List<String> salvo = EPISODIOS.get(id);
        if (salvo != null) return salvo;
        Exception ultimo = null;
        String[] urls = {
                BASE + "/api/shorts/" + Uri.encode(id),
                URL_LISTA_RESERVA + "/" + Uri.encode(id)
        };
        for (String url : urls) {
            try {
                String texto = getTexto(url, "application/json", BASE + "/shorts/" + id);
                JSONObject raiz = new JSONObject(texto);
                JSONArray eps = raiz.optJSONArray("episodes");
                List<Ep> ordenados = new ArrayList<>();
                if (eps != null) {
                    for (int i = 0; i < eps.length(); i++) {
                        JSONObject e = eps.optJSONObject(i);
                        if (e == null) continue;
                        String v = Sanitizador.url(e.optString("video_url", ""));
                        if (v.isEmpty()) continue;
                        ordenados.add(new Ep(e.optInt("number", i + 1), i, v));
                    }
                }
                Collections.sort(ordenados, new Comparator<Ep>() {
                    @Override
                    public int compare(Ep a, Ep b) {
                        if (a.numero != b.numero) return a.numero < b.numero ? -1 : 1;
                        return a.ordem < b.ordem ? -1 : (a.ordem > b.ordem ? 1 : 0);
                    }
                });
                List<String> videos = new ArrayList<>();
                for (Ep e : ordenados) videos.add(e.url);
                if (!videos.isEmpty()) {
                    EPISODIOS.put(id, videos);
                    return videos;
                }
                ultimo = new IOException("Sem episodios");
            } catch (Exception erro) {
                ultimo = erro;
            }
        }
        if (ultimo != null) throw ultimo;
        throw new IOException("Sem episodios");
    }

    private static final class Ep {
        final int numero;
        final int ordem;
        final String url;

        Ep(int numero, int ordem, String url) {
            this.numero = numero;
            this.ordem = ordem;
            this.url = url;
        }
    }

    private static String livroNovelinhasTv(String titulo) throws Exception {
        String chave = normalizar(titulo);
        if (chave.isEmpty()) return null;
        String salvo = LIVROS_TV.get(chave);
        if (salvo != null) return salvo.isEmpty() ? null : salvo;

        String href = null;
        try {
            href = cardTvPorBusca(titulo, chave);
        } catch (Exception ignorada) {
        }
        if (href == null) {
            try {
                href = postTvPorBusca(titulo, chave);
            } catch (Exception ignorada) {
            }
        }
        if (href == null) {
            try {
                href = tvPorSlug(chave);
            } catch (Exception ignorada) {
            }
        }
        if (href == null || href.isEmpty()) {
            LIVROS_TV.put(chave, "");
            return null;
        }
        if (href.startsWith("//")) href = "https:" + href;
        else if (href.startsWith("/")) href = NOVELINHAS_TV + href;
        if (!href.endsWith("/")) href += "/";
        String pagina;
        try {
            pagina = getTexto(href + "episodio/1/", "text/html,application/xhtml+xml,*/*;q=0.8",
                    NOVELINHAS_TV + "/");
        } catch (Exception erro) {
            LIVROS_TV.put(chave, "");
            return null;
        }
        Matcher eps = EPS_TV.matcher(pagina);
        if (!eps.find()) {
            LIVROS_TV.put(chave, "");
            return null;
        }
        JSONArray listaEps;
        try {
            listaEps = new JSONArray(desescaparHtml(eps.group(1)));
        } catch (Exception erro) {
            LIVROS_TV.put(chave, "");
            return null;
        }
        String livro = "";
        if (listaEps.length() > 0) {
            JSONObject primeiro = listaEps.optJSONObject(0);
            if (primeiro != null) {
                Matcher b = PARAM_B.matcher(primeiro.optString("resolve", ""));
                if (b.find()) livro = Uri.decode(b.group(1));
            }
        }
        LIVROS_TV.put(chave, livro);
        return livro.isEmpty() ? null : livro;
    }

    private static String cardTvPorBusca(String titulo, String chave) throws Exception {
        String busca = NOVELINHAS_TV + "/wp-json/nv/v1/search?q="
                + URLEncoder.encode(titulo, "UTF-8");
        String resposta = getTexto(busca, "application/json", NOVELINHAS_TV + "/");
        String html = resposta;
        try {
            html = new JSONObject(resposta).optString("html", resposta);
        } catch (Exception ignorada) {
        }
        Matcher m = CARD_TV.matcher(html);
        while (m.find()) {
            Matcher alt = ALT_TV.matcher(m.group(2));
            if (!alt.find()) continue;
            if (normalizar(desescaparHtml(alt.group(1))).equals(chave)) {
                return desescaparHtml(m.group(1));
            }
        }
        return null;
    }

    private static String postTvPorBusca(String titulo, String chave) throws Exception {
        String busca = NOVELINHAS_TV + "/wp-json/wp/v2/posts?search="
                + URLEncoder.encode(titulo, "UTF-8") + "&per_page=10&_fields=link,title";
        String resposta = getTexto(busca, "application/json", NOVELINHAS_TV + "/");
        JSONArray arr = new JSONArray(resposta);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            JSONObject t = o.optJSONObject("title");
            String nome = t == null ? o.optString("title", "") : t.optString("rendered", "");
            if (normalizar(desescaparHtml(nome)).equals(chave)) {
                return o.optString("link", "");
            }
        }
        return null;
    }

    private static String tvPorSlug(String chave) {
        String slug = chave.replace(' ', '-');
        if (slug.isEmpty()) return null;
        String[] slugs = {slug, slug + "-2"};
        for (String s : slugs) {
            String href = NOVELINHAS_TV + "/" + s + "/";
            try {
                String pagina = getTexto(href + "episodio/1/",
                        "text/html,application/xhtml+xml,*/*;q=0.8", NOVELINHAS_TV + "/");
                if (EPS_TV.matcher(pagina).find()) return href;
            } catch (Exception ignorada) {
            }
        }
        return null;
    }

    private static String resolverNovelinhasTv(String livro, int episodio) throws Exception {
        String[] apis = {
                NOVELINHAS_TV + "/wp-json/nvxrs/v1/play?b=",
                NOVELINHAS_TV + "/wp-json/nv/v1/play?b="
        };
        for (String api : apis) {
            try {
                String url = api + Uri.encode(livro) + "&e=" + episodio + "&rv=3.9.0";
                String texto = getTexto(url, "application/json", NOVELINHAS_TV + "/");
                JSONObject raiz = new JSONObject(texto);
                if (!raiz.optBoolean("ok", false)) continue;
                String video = Sanitizador.url(raiz.optString("url", ""));
                if (!video.startsWith("http")) continue;
                return video;
            } catch (Exception ignorada) {
            }
        }
        return null;
    }

    private static String baixarTudo() throws Exception {
        Exception erroCinevs;
        try {
            return baixarCinevs();
        } catch (Exception erro) {
            erroCinevs = erro;
        }
        try {
            return baixarRedeFlix();
        } catch (Exception erro) {
            throw erroCinevs;
        }
    }

    private static String baixarCinevs() throws Exception {
        Pagina primeira = baixarPagina(1);
        int paginas = Math.max(1, primeira.ultima);
        JSONArray todos = new JSONArray();
        anexar(todos, primeira.itens);
        if (paginas > 1) {
            int threads = Math.min(5, paginas - 1);
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            try {
                List<Future<Pagina>> futuros = new ArrayList<>();
                for (int p = 2; p <= paginas; p++) {
                    final int pagina = p;
                    futuros.add(pool.submit(new Callable<Pagina>() {
                        @Override
                        public Pagina call() throws Exception {
                            return baixarPagina(pagina);
                        }
                    }));
                }
                for (Future<Pagina> futuro : futuros) {
                    try {
                        Pagina pg = futuro.get(40, TimeUnit.SECONDS);
                        if (pg != null) anexar(todos, pg.itens);
                    } catch (Exception ignorada) {
                    }
                }
            } finally {
                pool.shutdownNow();
            }
        }
        if (todos.length() == 0) throw new IOException("Nenhuma novelinha retornada");
        return todos.toString();
    }

    private static Pagina baixarPagina(int pagina) throws Exception {
        Exception ultimo = null;
        String[] bases = {URL_LISTA, URL_LISTA_RESERVA};
        for (String base : bases) {
            try {
                String resp = getTexto(base + "?page=" + pagina + "&per_page=" + POR_PAGINA,
                        "application/json", BASE + "/shorts");
                JSONObject raiz = new JSONObject(resp);
                int ultima = Math.max(1, raiz.optInt("last_page", 1));
                JSONArray dados = raiz.optJSONArray("data");
                JSONArray compactos = new JSONArray();
                if (dados != null) {
                    for (int i = 0; i < dados.length(); i++) {
                        JSONObject o = dados.optJSONObject(i);
                        if (o == null) continue;
                        JSONObject c = compactarCinevs(o);
                        if (c != null) compactos.put(c);
                    }
                }
                if (compactos.length() == 0 && pagina <= ultima) {
                    throw new IOException("Pagina vazia");
                }
                return new Pagina(ultima, compactos);
            } catch (Exception erro) {
                ultimo = erro;
            }
        }
        if (ultimo != null) throw ultimo;
        throw new IOException("Falha ao baixar pagina");
    }

    private static String baixarRedeFlix() throws Exception {
        String api = RedeFlix.BASE + "/api/reels.php";
        String primeiro = RedeFlix.getTexto(api + "?action=list&page=1", 9000, 20000,
                RedeFlix.BASE + "/novelinhas", "application/json");
        JSONObject raiz = new JSONObject(primeiro);
        int total = raiz.optInt("total", 0);
        int porPagina = raiz.optInt("per_page", 24);
        if (porPagina <= 0) porPagina = 24;
        int paginas = Math.max(1, (total + porPagina - 1) / porPagina);
        JSONArray todos = new JSONArray();
        JSONArray primeira = raiz.optJSONArray("data");
        if (primeira != null) {
            for (int i = 0; i < primeira.length(); i++) {
                JSONObject c = compactarRedeFlix(primeira.optJSONObject(i));
                if (c != null) todos.put(c);
            }
        }
        if (paginas > 1) {
            ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, paginas - 1));
            try {
                List<Future<JSONArray>> futuros = new ArrayList<>();
                for (int p = 2; p <= paginas; p++) {
                    final int pagina = p;
                    futuros.add(pool.submit(new Callable<JSONArray>() {
                        @Override
                        public JSONArray call() throws Exception {
                            String resp = RedeFlix.getTexto(api + "?action=list&page=" + pagina,
                                    9000, 20000, RedeFlix.BASE + "/novelinhas", "application/json");
                            JSONObject pg = new JSONObject(resp);
                            JSONArray dados = pg.optJSONArray("data");
                            JSONArray saida = new JSONArray();
                            if (dados != null) {
                                for (int i = 0; i < dados.length(); i++) {
                                    JSONObject c = compactarRedeFlix(dados.optJSONObject(i));
                                    if (c != null) saida.put(c);
                                }
                            }
                            return saida;
                        }
                    }));
                }
                for (Future<JSONArray> futuro : futuros) {
                    try {
                        JSONArray pg = futuro.get(30, TimeUnit.SECONDS);
                        if (pg != null) anexar(todos, pg);
                    } catch (Exception ignorada) {
                    }
                }
            } finally {
                pool.shutdownNow();
            }
        }
        if (todos.length() == 0) throw new IOException("Nenhuma novelinha retornada");
        return todos.toString();
    }

    private static JSONObject compactarCinevs(JSONObject o) {
        try {
            String id = textoId(o.opt("id"));
            String titulo = o.optString("title", "").trim();
            if (id.isEmpty() || titulo.isEmpty()) return null;
            JSONArray eps = o.optJSONArray("episodes");
            int episodios = eps != null ? eps.length() : o.optInt("episode_count", 0);
            if (episodios <= 0) return null;
            JSONObject c = new JSONObject();
            c.put("id", id);
            c.put("title", Sanitizador.titulo(titulo));
            c.put("poster", proxyPoster(o.optString("poster", "")));
            c.put("description", Sanitizador.texto(o.optString("description", "")));
            c.put("audio_type", o.optString("audio_type", ""));
            c.put("genres", Sanitizador.texto(generosCinevs(o.optJSONArray("genres"))));
            c.put("episodes", episodios);
            return c;
        } catch (Exception erro) {
            return null;
        }
    }

    private static String generosCinevs(JSONArray gs) {
        if (gs == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < gs.length(); i++) {
            Object v = gs.opt(i);
            String nome = "";
            if (v instanceof JSONObject) nome = ((JSONObject) v).optString("name", "").trim();
            else if (v != null && v != JSONObject.NULL) nome = String.valueOf(v).trim();
            if (nome.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(nome);
        }
        return sb.toString();
    }

    private static JSONObject compactarRedeFlix(JSONObject o) {
        if (o == null) return null;
        try {
            String id = textoId(o.opt("id"));
            String titulo = o.optString("title", "").trim();
            int eps = o.optInt("episode_count", 0);
            if (id.isEmpty() || titulo.isEmpty() || eps <= 0) return null;
            JSONObject c = new JSONObject();
            c.put("id", id);
            c.put("title", Sanitizador.titulo(titulo));
            c.put("poster", proxyPoster(o.optString("poster", "")));
            c.put("description", Sanitizador.texto(o.optString("synopsis", "")));
            c.put("audio_type", o.optString("audio_type", ""));
            c.put("genres", Sanitizador.texto(generosRedeFlix(o.optString("genres_json", "[]"))));
            c.put("episodes", eps);
            return c;
        } catch (Exception erro) {
            return null;
        }
    }

    private static String generosRedeFlix(String json) {
        try {
            JSONArray gs = new JSONArray(json);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < gs.length(); i++) {
                String g = gs.optString(i, "").trim();
                if (g.isEmpty()) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(g);
            }
            return sb.toString();
        } catch (Exception erro) {
            return "";
        }
    }

    private static String textoId(Object valor) {
        if (valor == null || valor == JSONObject.NULL) return "";
        String s = String.valueOf(valor).trim();
        return "null".equals(s) ? "" : s;
    }

    /** Guarda a capa original; o CapaLoader tenta os proxies e depois o host original. */
    private static String proxyPoster(String poster) {
        if (poster == null) return "";
        String p = Sanitizador.url(poster);
        if (p.contains("wsrv.nl") && p.endsWith("&output=jpg")) {
            p = p.substring(0, p.length() - 3) + "jpeg";
        }
        return p;
    }

    private static void anexar(JSONArray destino, JSONArray origem) {
        if (origem == null) return;
        for (int i = 0; i < origem.length(); i++) {
            Object o = origem.opt(i);
            if (o != null) destino.put(o);
        }
    }

    private static List<Item> parse(JSONArray array) {
        List<Item> itens = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "").trim();
            String titulo = Sanitizador.titulo(o.optString("title", ""));
            int eps = o.optInt("episodes", 0);
            if (id.isEmpty() || titulo.isEmpty() || eps <= 0) continue;
            String poster = Sanitizador.url(o.optString("poster", ""));
            // Corrige o cache antigo que pedia output=jpg (o wsrv devolve 404 nesse caso).
            if (poster.contains("wsrv.nl") && poster.endsWith("&output=jpg")) {
                poster = poster.substring(0, poster.length() - 3) + "jpeg";
            }
            itens.add(new Item(id, titulo, poster,
                    Sanitizador.texto(o.optString("description", "")),
                    Sanitizador.texto(o.optString("genres", "")), eps,
                    "dubbed".equalsIgnoreCase(o.optString("audio_type", ""))));
        }
        return itens;
    }

    private static String getTexto(String url, String accept, String referer) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", accept == null ? "application/json,*/*" : accept);
        c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8");
        c.setRequestProperty("X-Client-Platform", "web");
        c.setRequestProperty("X-Device-Id", "minhatv-android");
        if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
            String texto = in == null ? "" : ler(in, 4 * 1024 * 1024);
            if (code < 200 || code >= 400) throw new IOException("HTTP " + code);
            return texto;
        } finally {
            c.disconnect();
        }
    }

    private static String ler(InputStream in, int maximo) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        try (InputStream entrada = in) {
            while ((n = entrada.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > maximo) throw new IOException("Resposta grande demais");
            }
        }
        return out.toString("UTF-8");
    }

    static String normalizar(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        t = t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
        return t;
    }

    private static String desescaparHtml(String s) {
        if (s == null) return "";
        return s.replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&#8211;", "-")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&#038;", "&")
                .replace("&amp;", "&");
    }

    private static String lerArquivo(File arquivo) throws IOException {
        try (InputStream in = new FileInputStream(arquivo)) {
            return ler(in, 12 * 1024 * 1024);
        }
    }

    private static void gravarArquivo(File arquivo, String texto) {
        File temp = new File(arquivo.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(texto.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignorada) {
            temp.delete();
            return;
        }
        if (arquivo.exists()) arquivo.delete();
        if (!temp.renameTo(arquivo)) temp.delete();
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String chave(Context ctx, String id) {
        return PREFIXO_CHAVE + id;
    }

    /** "ep:ms" salvo para a novelinha, ou "" se nunca abriu. */
    static String parada(Context ctx, String id) {
        return prefs(ctx).getString(chave(ctx, id), "");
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

    static long duracaoSalva(Context ctx, String id) {
        String p = parada(ctx, id);
        if (p.isEmpty()) return 0;
        try {
            String[] c = p.split(":");
            return c.length > 2 ? Long.parseLong(c[2]) : 0;
        } catch (Exception ignorada) {
            return 0;
        }
    }

    static void salvar(Context ctx, String id, int episodio, long ms) {
        salvar(ctx, id, episodio, ms, 0);
    }

    static void salvar(Context ctx, String id, int episodio, long ms, long duracaoMs) {
        prefs(ctx).edit().putString(chave(ctx, id),
                        episodio + ":" + Math.max(0, ms) + ":" + Math.max(0, duracaoMs))
                .putLong(chave(ctx, id) + ".quando", System.currentTimeMillis()).apply();
    }
}
