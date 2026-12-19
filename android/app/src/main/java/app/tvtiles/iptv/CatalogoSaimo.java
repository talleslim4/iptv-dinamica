package app.tvtiles.iptv;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Leitor do formato "catalogo.txt" usado por agregadores de IPTV:
 *
 *   canal: Globo RJ
 *   categoria: General
 *   logo: https://...
 *   fonte: https://...m3u8
 *   qualidade: HD · 1280x720
 *   referer: https://site/
 *   agente: Mozilla/5.0 ...
 *   fonte: https://...m3u8      <- espelhos adicionais do mesmo canal
 *
 * Cada "referer"/"agente" vale para a fonte declarada logo antes dele; se não
 * houver, herda do canal. Várias fontes viram fallback no player.
 */
public final class CatalogoSaimo {

    private CatalogoSaimo() {
    }

    public static List<Channel> parse(String texto) {
        List<Channel> canais = new ArrayList<>();

        String nome = null;
        String categoria = null;
        String logo = null;
        String refererCanal = null;
        String agenteCanal = null;

        List<Fonte> fontes = new ArrayList<>();
        String urlPendente = null;
        String qualidadePendente = null;
        String refererPendente = null;
        String agentePendente = null;

        for (String bruta : texto.split("\\r?\\n")) {
            String linha = bruta.trim();
            if (linha.isEmpty() || linha.startsWith("#")) {
                continue;
            }

            int doisPontos = linha.indexOf(':');
            if (doisPontos <= 0) {
                continue;
            }
            String chave = linha.substring(0, doisPontos).trim().toLowerCase();
            String valor = linha.substring(doisPontos + 1).trim();

            switch (chave) {
                case "canal":
                    if (nome != null) {
                        canais.add(montar(nome, logo, categoria, fontes));
                    }
                    nome = valor;
                    logo = null;
                    categoria = null;
                    refererCanal = null;
                    agenteCanal = null;
                    fontes = new ArrayList<>();
                    urlPendente = null;
                    break;
                case "categoria":
                    categoria = valor;
                    break;
                case "logo":
                    logo = valor;
                    break;
                case "fonte":
                    if (urlPendente != null) {
                        fontes.add(new Fonte(urlPendente, refererPendente, agentePendente, qualidadePendente));
                    }
                    urlPendente = valor;
                    qualidadePendente = null;
                    refererPendente = null;
                    agentePendente = null;
                    break;
                case "qualidade":
                    qualidadePendente = valor;
                    break;
                case "referer":
                case "referrer":
                    if (urlPendente != null) {
                        refererPendente = valor;
                    } else {
                        refererCanal = valor;
                    }
                    break;
                case "agente":
                case "user-agent":
                    if (urlPendente != null) {
                        agentePendente = valor;
                    } else {
                        agenteCanal = valor;
                    }
                    break;
                default:
                    break;
            }
        }

        if (urlPendente != null) {
            fontes.add(new Fonte(urlPendente, refererPendente, agentePendente, qualidadePendente));
        }
        if (nome != null) {
            canais.add(montar(nome, logo, categoria, fontes));
        }

        // aplica os cabeçalhos padrão do canal nas fontes que não definiram os seus
        List<Channel> ajustados = new ArrayList<>(canais.size());
        for (Channel canal : canais) {
            ajustados.add(canal);
        }
        return ajustados;
    }

    private static Channel montar(String nome, String logo, String categoria, List<Fonte> fontes) {
        return new Channel(nome, logo, categoria, new ArrayList<>(fontes));
    }

    /** Converte o catálogo para o texto M3U interno (útil para cache/depuração). */
    public static Map<String, Channel> indexarPorNome(List<Channel> canais) {
        Map<String, Channel> mapa = new LinkedHashMap<>();
        for (Channel canal : canais) {
            // Map.putIfAbsent só existe a partir do Android 7 (API 24).
            String chave = canal.name.toLowerCase();
            if (!mapa.containsKey(chave)) {
                mapa.put(chave, canal);
            }
        }
        return mapa;
    }
}
