package app.tvtiles.iptv;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Novelinhas de IA do Huangguo Drama (huangguodrama.ai), somente as COMPLETAS.
 *
 * O catalogo vem pre-gerado em docs/huangguo_completas.json (o site tem ~760
 * dramas; conferir todos no celular seria pesado). Os episodios/MP4 de cada
 * titulo sao lidos na hora na pagina publica /pt/video/{id}/ e ficam em cache
 * de memoria.
 */
final class NovelinhasIA {
    static final String PREFIXO = "hg:";
    static final String BASE = "https://huangguodrama.ai";
    private static final String CATALOGO =
            "https://talleslim4.github.io/iptv-dinamica/huangguo_completas.json";
    private static final String CATALOGO_RESERVA =
            "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/main/docs/huangguo_completas.json";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final String ARQUIVO = "huangguo_completas_v2.json";
    private static final String LEGENDAS_GERADAS =
            "https://talleslim4.github.io/iptv-dinamica/legendas/";
    private static final long CACHE_MS = 12L * 60L * 60L * 1000L;
    private static final java.util.regex.Pattern PUSH = java.util.regex.Pattern.compile(
            "self\\.__next_f\\.push\\(\\[1,\"(.*?)\"\\]\\)", java.util.regex.Pattern.DOTALL);

    private static List<Novelinhas.Item> lista;
    private static long listaEm;
    private static final Map<String, List<String>> VIDEOS = new ConcurrentHashMap<>();
    private static final Map<String, List<Legenda>> LEGENDAS = new ConcurrentHashMap<>();

    static final class Legenda {
        final String lang;
        final String label;
        final String url;

        Legenda(String lang, String label, String url) {
            this.lang = lang;
            this.label = label;
            this.url = url;
        }
    }

    private NovelinhasIA() {
    }

    static synchronized List<Novelinhas.Item> carregar(Context ctx) throws Exception {
        long agora = System.currentTimeMillis();
        if (lista != null && agora - listaEm < CACHE_MS) return lista;
        File cache = new File(ctx.getCacheDir(), ARQUIVO);
        if (cache.exists() && agora - cache.lastModified() < CACHE_MS) {
            try {
                List<Novelinhas.Item> lidas = parse(lerArquivo(cache));
                if (!lidas.isEmpty()) {
                    lista = lidas;
                    listaEm = agora;
                    return lidas;
                }
            } catch (Exception ignorada) {
            }
        }
        Exception ultimo = null;
        String[] urls = {CATALOGO, CATALOGO_RESERVA};
        for (String url : urls) {
            try {
                String texto = getTexto(url, "application/json,text/plain,*/*", null);
                List<Novelinhas.Item> lidas = parse(texto);
                if (lidas.isEmpty()) throw new IOException("Catalogo IA vazio");
                gravarArquivo(cache, texto);
                lista = lidas;
                listaEm = agora;
                return lidas;
            } catch (Exception erro) {
                ultimo = erro;
            }
        }
        if (cache.exists()) {
            try {
                List<Novelinhas.Item> antigas = parse(lerArquivo(cache));
                if (!antigas.isEmpty()) {
                    lista = antigas;
                    listaEm = agora;
                    return antigas;
                }
            } catch (Exception ignorada) {
            }
        }
        if (ultimo != null) throw ultimo;
        throw new IOException("Catalogo IA indisponivel");
    }

    private static List<Novelinhas.Item> parse(String texto) throws Exception {
        JSONObject raiz = new JSONObject(texto);
        JSONArray itens = raiz.optJSONArray("itens");
        List<Novelinhas.Item> saida = new ArrayList<>();
        if (itens == null) return saida;
        for (int i = 0; i < itens.length(); i++) {
            JSONObject o = itens.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", "").trim();
            String titulo = Sanitizador.titulo(o.optString("titulo", ""));
            int eps = o.optInt("episodios", 0);
            String audio = o.optString("audio", "").trim();
            if (id.isEmpty() || titulo.isEmpty() || eps <= 0) continue;
            if (audio.isEmpty() || "none".equalsIgnoreCase(audio)) continue;
            boolean dublada = o.optBoolean("dublada", false)
                    || "pt".equalsIgnoreCase(audio);
            saida.add(new Novelinhas.Item(
                    PREFIXO + id,
                    titulo,
                    Sanitizador.url(o.optString("capa", "")),
                    Sanitizador.texto(o.optString("sinopse", "")),
                    Sanitizador.texto(o.optString("generos", "")),
                    eps,
                    dublada));
        }
        return saida;
    }

    static String urlEpisodio(String id, int episodio) throws Exception {
        List<String> urls = videos(id);
        if (episodio < 1 || episodio > urls.size()) throw new IOException("Episodio indisponivel");
        return urls.get(episodio - 1);
    }

    static List<Legenda> legendas(String id, int ep) {
        String chave = id + "#" + ep;
        List<Legenda> salvo = LEGENDAS.get(chave);
        if (salvo != null) return salvo;

        // Legendas geradas/traduzidas por nos e hospedadas no GitHub Pages.
        String gerada = LEGENDAS_GERADAS + id + "/"
                + String.format(Locale.ROOT, "%03d", ep) + ".pt.vtt";
        try {
            String vtt = getTexto(gerada, "text/vtt,*/*;q=0.8", BASE + "/");
            if (vttValido(vtt)) {
                List<Legenda> lista = new ArrayList<>();
                lista.add(new Legenda("pt", "Português", gerada));
                LEGENDAS.put(chave, lista);
                return lista;
            }
        } catch (Exception ignorada) {
        }

        String[] caminhos = {
                BASE + "/pt/video/" + Uri.encode(id) + "/" + (ep > 1 ? "ep-" + ep + "/" : ""),
                BASE + "/video/" + Uri.encode(id) + "/" + (ep > 1 ? "ep-" + ep + "/" : "")
        };
        for (String url : caminhos) {
            try {
                String html = getTexto(url, "text/html,application/xhtml+xml,*/*;q=0.8", BASE + "/pt/");
                List<Legenda> lidas = validarLegendas(extrairLegendas(html, id));
                LEGENDAS.put(chave, lidas);
                return lidas;
            } catch (Exception ignorada) {
            }
        }
        List<Legenda> vazio = new ArrayList<>();
        LEGENDAS.put(chave, vazio);
        return vazio;
    }

    private static boolean vttValido(String vtt) {
        if (vtt == null) return false;
        String t = vtt.trim();
        return t.startsWith("WEBVTT") && t.contains("-->") && t.length() > 60;
    }

    /** So devolve faixas em portugues cujo arquivo VTT realmente existe e tem falas. */
    private static List<Legenda> validarLegendas(List<Legenda> candidatas) {
        List<Legenda> validas = new ArrayList<>();
        for (Legenda l : candidatas) {
            if (l.lang == null || !l.lang.toLowerCase(Locale.ROOT).startsWith("pt")) continue;
            try {
                String vtt = getTexto(l.url, "text/vtt,*/*;q=0.8", BASE + "/");
                if (vttValido(vtt)) validas.add(l);
            } catch (Exception ignorada) {
            }
        }
        return validas;
    }

    private static List<Legenda> extrairLegendas(String html, String id) {
        Map<String, String> mapa = new LinkedHashMap<>();
        Pattern p = Pattern.compile("/subtitles/" + Pattern.quote(id)
                + "/[A-Za-z0-9_-]+/([A-Za-z0-9-]+)\\.vtt");
        Matcher m = p.matcher(html);
        while (m.find()) {
            String lang = m.group(1);
            if (!lang.toLowerCase(Locale.ROOT).startsWith("pt")) continue;
            if (mapa.containsKey(lang)) continue;
            mapa.put(lang, Sanitizador.url("https://huangguodrama.ai" + m.group(0)));
        }
        List<Legenda> lista = new ArrayList<>();
        for (Map.Entry<String, String> e : mapa.entrySet()) {
            lista.add(new Legenda(e.getKey(), Sanitizador.langLabel(e.getKey()), e.getValue()));
        }
        return lista;
    }

    private static List<String> videos(String id) throws Exception {
        List<String> salvo = VIDEOS.get(id);
        if (salvo != null) return salvo;
        String html = null;
        Exception ultimo = null;
        String[] caminhos = {
                BASE + "/pt/video/" + Uri.encode(id) + "/",
                BASE + "/video/" + Uri.encode(id) + "/"
        };
        for (String url : caminhos) {
            try {
                html = getTexto(url, "text/html,application/xhtml+xml,*/*;q=0.8", BASE + "/pt/");
                break;
            } catch (Exception erro) {
                ultimo = erro;
            }
        }
        if (html == null) {
            if (ultimo != null) throw ultimo;
            throw new IOException("Pagina indisponivel");
        }
        LEGENDAS.put(id + "#1", validarLegendas(extrairLegendas(html, id)));
        JSONArray eps = extrairEpisodios(html);
        if (eps == null) throw new IOException("Episodios nao encontrados");
        List<Ep> ordenados = new ArrayList<>();
        for (int i = 0; i < eps.length(); i++) {
            JSONObject e = eps.optJSONObject(i);
            if (e == null) continue;
            String video = Sanitizador.url(e.optString("video", ""));
            if (!video.startsWith("http")) continue;
            ordenados.add(new Ep(e.optInt("n", i + 1), i, video));
        }
        Collections.sort(ordenados, new Comparator<Ep>() {
            @Override
            public int compare(Ep a, Ep b) {
                if (a.numero != b.numero) return a.numero < b.numero ? -1 : 1;
                return a.ordem < b.ordem ? -1 : (a.ordem > b.ordem ? 1 : 0);
            }
        });
        List<String> urls = new ArrayList<>();
        for (Ep e : ordenados) urls.add(e.url);
        if (urls.isEmpty()) throw new IOException("Sem episodios");
        VIDEOS.put(id, urls);
        return urls;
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

    private static JSONArray extrairEpisodios(String html) {
        java.util.regex.Matcher m = PUSH.matcher(html);
        while (m.find()) {
            String trecho = m.group(1);
            if (!trecho.contains("episodeList")) continue;
            String raw;
            try {
                raw = (String) new JSONTokener("\"" + trecho + "\"").nextValue();
            } catch (Exception erro) {
                raw = trecho.replace("\\\"", "\"").replace("\\\\", "\\");
            }
            int i = raw.indexOf("\"episodeList\":[");
            if (i < 0) continue;
            int inicio = raw.indexOf('[', i);
            int fim = fimDoArray(raw, inicio);
            if (inicio < 0 || fim < 0) continue;
            try {
                return new JSONArray(raw.substring(inicio, fim));
            } catch (Exception erro) {
                Log.i("CanaisTV", "NovelinhasIA episodeList: " + erro);
            }
        }
        return null;
    }

    private static int fimDoArray(String s, int inicio) {
        if (inicio < 0 || inicio >= s.length()) return -1;
        int depth = 0;
        boolean dentro = false;
        boolean esc = false;
        for (int i = inicio; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (dentro) {
                if (esc) esc = false;
                else if (ch == '\\') esc = true;
                else if (ch == '"') dentro = false;
                continue;
            }
            if (ch == '"') dentro = true;
            else if (ch == '[') depth++;
            else if (ch == ']') {
                depth--;
                if (depth == 0) return i + 1;
            }
        }
        return -1;
    }

    private static String getTexto(String url, String accept, String referer) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", accept == null ? "*/*" : accept);
        c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8");
        if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
            String texto = in == null ? "" : ler(in, 5 * 1024 * 1024);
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

    private static String lerArquivo(File arquivo) throws IOException {
        try (InputStream in = new FileInputStream(arquivo)) {
            return ler(in, 5 * 1024 * 1024);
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
}
