package app.tvtiles.iptv;

import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolve paginas /filme/{tmdb} e /serie/{tmdb}/{temporada}/{episodio} da RedeFlix
 * no MP4 assinado entregue pelo source.php (o mesmo R2 da API do Saimo).
 *
 * O link assinado vale por algumas horas; por isso nao vai no catalogo: o app
 * pede na hora em que a fonte reserva e guarda na memoria para as retomadas.
 */
final class RedeFlix {
    static final String BASE = "https://redeflixapi.autos";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final long VALIDADE_MS = 4L * 60L * 60L * 1000L;
    private static final Pattern TICKETS = Pattern.compile(
            "fastLaunchTickets\\s*=\\s*(\\{.*?\\})\\s*;", Pattern.DOTALL);
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> CACHE_EM = new ConcurrentHashMap<>();

    private RedeFlix() {
    }

    /** URL que o player precisa resolver antes de abrir (pagina da RedeFlix, nao video direto). */
    static boolean ehUrl(String url) {
        if (url == null) return false;
        if (!(url.startsWith(BASE + "/") || url.startsWith("https://redeflixapi.my/")
                || url.startsWith("https://redeflixapi.store/"))) {
            return false;
        }
        return url.contains("/filme/") || url.contains("/serie/");
    }

    /** Monta o endereco reserva a partir da URL da API do Saimo (se for dela). */
    static String deSaimo(String url) {
        if (url == null || !(url.startsWith("https://saimo-tv.com.br/api/stream")
                || url.startsWith("http://saimo-tv.com.br/api/stream"))) {
            return null;
        }
        try {
            Uri u = Uri.parse(url);
            String tipo = u.getQueryParameter("tipo");
            String id = u.getQueryParameter("id");
            if (id == null || !id.matches("\\d+")) return null;
            String versao = u.getQueryParameter("versao");
            if (!"leg".equalsIgnoreCase(versao)) versao = "dub";
            if ("movie".equalsIgnoreCase(tipo)) {
                return BASE + "/filme/" + id + "?versao=" + versao;
            }
            if ("series".equalsIgnoreCase(tipo)) {
                String t = u.getQueryParameter("temporada");
                String e = u.getQueryParameter("episodio");
                if (t != null && e != null && t.matches("\\d+") && e.matches("\\d+")) {
                    return BASE + "/serie/" + id + "/" + t + "/" + e + "?versao=" + versao;
                }
            }
        } catch (Exception ignorada) {
        }
        return null;
    }

    /** Devolve o MP4 assinado ou null se a RedeFlix nao tiver/recusar o titulo. */
    static String resolver(String url) {
        if (!ehUrl(url)) return url;
        String salvo = CACHE.get(url);
        Long quando = CACHE_EM.get(url);
        if (salvo != null && quando != null
                && System.currentTimeMillis() - quando < VALIDADE_MS) {
            return salvo;
        }
        try {
            boolean leg = "leg".equalsIgnoreCase(Uri.parse(url).getQueryParameter("versao"));
            String html = getTexto(url, 10000, 20000, null, "text/html,application/xhtml+xml,*/*;q=0.8");
            Matcher m = TICKETS.matcher(html);
            if (!m.find()) return null;
            JSONObject tickets = new JSONObject(m.group(1));
            String ticket = leg ? tickets.optString("legendado", "")
                    : tickets.optString("default", "");
            if (ticket == null || ticket.trim().isEmpty()) return null;
            String corpo = new JSONObject().put("ticket", ticket.trim()).toString();
            String resposta = postJson(BASE + "/playerkys/source.php", corpo, url);
            if (resposta == null || resposta.trim().isEmpty()) return null;
            String finalUrl = new JSONObject(resposta).optString("url", "").trim();
            if (finalUrl.startsWith("/")) finalUrl = BASE + finalUrl;
            if (!finalUrl.startsWith("http")) return null;
            CACHE.put(url, finalUrl);
            CACHE_EM.put(url, System.currentTimeMillis());
            return finalUrl;
        } catch (Exception erro) {
            android.util.Log.i("CanaisTV", "RedeFlix " + url + ": " + erro);
            return null;
        }
    }

    static String getTexto(String url, int connectMs, int readMs, String referer, String accept)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", accept == null ? "application/json,text/html,*/*" : accept);
        c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8");
        if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
            String texto = in == null ? "" : ler(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return texto;
        } finally {
            c.disconnect();
        }
    }

    private static String postJson(String url, String json, String referer) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("X-Requested-With", "RedeFlixPlayer");
        if (referer != null) c.setRequestProperty("Referer", referer);
        c.setRequestProperty("Origin", BASE);
        try {
            byte[] dados = json.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(dados.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(dados);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
            String texto = in == null ? "" : ler(in);
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            return texto;
        } finally {
            c.disconnect();
        }
    }

    private static String ler(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try (InputStream entrada = in) {
            while ((n = entrada.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 4 * 1024 * 1024) break;
            }
        }
        return out.toString("UTF-8");
    }
}
