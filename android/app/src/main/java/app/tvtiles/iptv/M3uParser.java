package app.tvtiles.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leitor de playlist M3U.
 *
 * Entende também as opções que o VLC usa e que vários CDNs exigem:
 *   #EXTVLCOPT:http-referrer=https://site/
 *   #EXTVLCOPT:http-user-agent=Mozilla/5.0 ...
 *
 * A qualidade (1080p, 720p, FHD…) é extraída do nome quando a lista não a
 * informa em outro campo; o player usa isso para preferir a melhor fonte.
 */
public final class M3uParser {

    private static final Pattern ATTR = Pattern.compile("([a-zA-Z-]+)=\"([^\"]*)\"");
    private static final String REFERER = "#EXTVLCOPT:http-referrer=";
    private static final String AGENTE = "#EXTVLCOPT:http-user-agent=";

    private static final Pattern QUALIDADE = Pattern.compile(
            "(?i)\\b(2160p|1080p|720p|576p|480p|360p|4k|uhd|fhd|hd|sd)\\b");

    private M3uParser() {
    }

    public static List<Channel> parse(String texto) {
        List<Channel> canais = new ArrayList<>();
        String nome = null;
        String logo = null;
        String grupo = null;
        String qualidade = null;
        String referer = null;
        String agente = null;

        for (String bruta : texto.split("\\r?\\n")) {
            String linha = bruta.trim();
            if (linha.isEmpty()) {
                continue;
            }

            if (linha.startsWith("#EXTINF")) {
                nome = nomeExibicao(linha);
                logo = atributo(linha, "tvg-logo");
                grupo = atributo(linha, "group-title");
                qualidade = qualidadeDe(nome);
                referer = null;
                agente = null;
                continue;
            }

            if (linha.startsWith(REFERER)) {
                referer = linha.substring(REFERER.length()).trim();
                continue;
            }
            if (linha.startsWith(AGENTE)) {
                agente = linha.substring(AGENTE.length()).trim();
                continue;
            }
            if (linha.startsWith("#")) {
                continue;
            }

            if (nome != null && (linha.startsWith("http://") || linha.startsWith("https://"))) {
                canais.add(new Channel(nome, logo, grupo,
                        Collections.singletonList(new Fonte(linha, referer, agente, qualidade))));
            }
            nome = null;
            logo = null;
            grupo = null;
            qualidade = null;
            referer = null;
            agente = null;
        }
        return canais;
    }

    private static String atributo(String linha, String chave) {
        Matcher m = ATTR.matcher(linha);
        while (m.find()) {
            if (chave.equalsIgnoreCase(m.group(1))) {
                return m.group(2);
            }
        }
        return null;
    }

    /** O nome vem depois da última vírgula do #EXTINF. */
    private static String nomeExibicao(String linha) {
        int virgula = linha.lastIndexOf(',');
        if (virgula < 0 || virgula == linha.length() - 1) {
            return "Canal";
        }
        return linha.substring(virgula + 1).trim();
    }

    private static String qualidadeDe(String nome) {
        if (nome == null) {
            return null;
        }
        Matcher m = QUALIDADE.matcher(nome);
        return m.find() ? m.group(1) : null;
    }
}
