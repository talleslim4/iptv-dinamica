package app.tvtiles.iptv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cliente da API Xtream Codes (player_api.php).
 *
 * O provedor expõe:
 *   /player_api.php?username=..&password=..                    -> conta + servidor
 *   /player_api.php?...&action=get_live_categories             -> categorias
 *   /player_api.php?...&action=get_live_streams                -> canais
 *   /live/{usuario}/{senha}/{stream_id}.m3u8                   -> o stream em si
 *
 * As credenciais ficam só no aparelho (SharedPreferences) e nas URLs em memória;
 * nada é gravado em asset nem enviado a terceiros.
 */
public final class Xtream {

    private static final String UA = "okhttp/4.9.0";
    private static final String UA_MIDIA = "VLC/3.0.20 LibVLC/3.0.20";

    private Xtream() {
    }

    /** Resultado do login: o que interessa mostrar na tela. */
    public static final class Conta {
        public final boolean ativa;
        public final String status;
        public final String expiraEm;
        public final int conexoes;

        Conta(boolean ativa, String status, String expiraEm, int conexoes) {
            this.ativa = ativa;
            this.status = status;
            this.expiraEm = expiraEm;
            this.conexoes = conexoes;
        }
    }

    /** Normaliza o endereço digitado: exige esquema e remove barra final. */
    public static String base(String servidor) {
        String s = servidor == null ? "" : servidor.trim();
        if (s.isEmpty()) {
            return "";
        }
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private static String api(String servidor, String usuario, String senha, String extra) throws Exception {
        String url = base(servidor)
                + "/player_api.php?username=" + URLEncoder.encode(usuario, "UTF-8")
                + "&password=" + URLEncoder.encode(senha, "UTF-8")
                + extra;
        return ler(url);
    }

    private static String ler(String endereco) throws Exception {
        HttpURLConnection conexao = (HttpURLConnection) new URL(endereco).openConnection();
        conexao.setConnectTimeout(15000);
        conexao.setReadTimeout(30000);
        conexao.setRequestProperty("User-Agent", UA);
        try (InputStream entrada = conexao.getInputStream()) {
            StringBuilder texto = new StringBuilder();
            try (BufferedReader leitor = new BufferedReader(
                    new InputStreamReader(entrada, StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = leitor.readLine()) != null) {
                    texto.append(linha).append('\n');
                }
            }
            return texto.toString();
        } finally {
            conexao.disconnect();
        }
    }

    /** Confirma usuário/senha e devolve o estado da assinatura. */
    public static Conta conta(String servidor, String usuario, String senha) throws Exception {
        if (base(servidor).isEmpty()) {
            throw new IllegalArgumentException("Informe o endereço do servidor.");
        }
        if (usuario == null || usuario.trim().isEmpty() || senha == null || senha.isEmpty()) {
            throw new IllegalArgumentException("Informe usuário e senha.");
        }
        JSONObject raiz = new JSONObject(api(servidor, usuario, senha, ""));
        JSONObject info = raiz.optJSONObject("user_info");
        if (info == null) {
            throw new IllegalStateException("O servidor não respondeu como Xtream.");
        }
        String auth = info.optString("auth", "");
        String status = info.optString("status", "");
        boolean ativa = !"0".equals(auth) && !"Banned".equalsIgnoreCase(status)
                && !"Disabled".equalsIgnoreCase(status) && !"Expired".equalsIgnoreCase(status);
        return new Conta(
                ativa,
                status.isEmpty() ? (ativa ? "Active" : "Desconhecido") : status,
                info.optString("exp_date", ""),
                info.optInt("max_connections", 1));
    }

    /** id da categoria -> nome limpo (sem o prefixo "CANAIS | "). */
    private static Map<String, String> categorias(String servidor, String usuario, String senha) throws Exception {
        JSONArray lista = new JSONArray(api(servidor, usuario, senha, "&action=get_live_categories"));
        Map<String, String> mapa = new HashMap<>();
        for (int i = 0; i < lista.length(); i++) {
            JSONObject item = lista.getJSONObject(i);
            String id = item.optString("category_id", "");
            String nome = item.optString("category_name", "");
            if (!id.isEmpty()) {
                mapa.put(id, limparCategoria(nome));
            }
        }
        return mapa;
    }

    /** "CANAIS | GLOBO" -> "Globo"; "EVENTOS" -> "Eventos". */
    static String limparCategoria(String nome) {
        if (nome == null) {
            return "Outros";
        }
        String limpo = nome;
        int barra = limpo.lastIndexOf('|');
        if (barra >= 0) {
            limpo = limpo.substring(barra + 1);
        }
        limpo = limpo.trim();
        if (limpo.isEmpty()) {
            return "Outros";
        }
        // Evita rótulos gritados: "GLOBO" -> "Globo", mas mantém siglas curtas.
        if (limpo.length() > 3 && limpo.equals(limpo.toUpperCase())) {
            limpo = limpo.charAt(0) + limpo.substring(1).toLowerCase();
        }
        return limpo;
    }

    /**
     * Todos os canais ao vivo, já com dois espelhos: HLS (preferido) e MPEG-TS
     * (fallback, para quando o CDN entrega o HLS quebrado).
     */
    public static List<Channel> canais(String servidor, String usuario, String senha) throws Exception {
        Map<String, String> nomes = categorias(servidor, usuario, senha);
        JSONArray lista = new JSONArray(api(servidor, usuario, senha, "&action=get_live_streams"));

        String raiz = base(servidor);
        String credencial = URLEncoder.encode(usuario, "UTF-8") + "/" + URLEncoder.encode(senha, "UTF-8");

        List<Channel> canais = new ArrayList<>(lista.length());
        for (int i = 0; i < lista.length(); i++) {
            JSONObject item = lista.getJSONObject(i);
            String nome = item.optString("name", "").trim();
            String id = item.optString("stream_id", "");
            if (nome.isEmpty() || id.isEmpty()) {
                continue;
            }
            String logo = item.optString("stream_icon", "");
            String categoria = nomes.get(item.optString("category_id", ""));
            if (categoria == null) {
                categoria = "Outros";
            }

            List<Fonte> fontes = new ArrayList<>(2);
            fontes.add(new Fonte(raiz + "/live/" + credencial + "/" + id + ".m3u8", null, UA_MIDIA, null));
            fontes.add(new Fonte(raiz + "/live/" + credencial + "/" + id + ".ts", null, UA_MIDIA, null));

            canais.add(new Channel(nome, logo, categoria, fontes));
        }
        return canais;
    }
}
