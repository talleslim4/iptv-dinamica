package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cliente Stremio (protocolo de addons) do app, como FONTE EXTRA — não cria seções nem catálogo próprio.
 *
 * A interface do app continua sendo a de sempre (Ao vivo, Filmes, Séries, Infantil, Minha lista).
 * O addon configurado em Ajustes entra por trás dela, somando fontes aos itens que já existem:
 *   - filmes: ao abrir a página do filme, busca o ID IMDb pelo título/ano (Cinemeta) e pede
 *     /stream/movie/{id}.json ao addon; as fontes viram uma opção a mais em "Idioma de reprodução";
 *   - séries: ao escolher um episódio, mesma coisa com /stream/series/{id}:{temporada}:{episódio}.json;
 *   - canais ao vivo: o catálogo "tv" do addon é lido uma vez ao carregar a lista; os canais entram
 *     no Ao vivo (os que já existem ganham a fonte extra; os novos viram canal novo) e o /stream/tv/{id}.json
 *     só é pedido quando o canal é aberto/zapeado — nunca em massa.
 *
 * O addon de catálogo (padrão: Cinemeta, público) serve só para descobrir o ID IMDb pelo título/ano.
 * Nada é copiado, reempacotado nem redistribuído; o app consulta o addon sob demanda, como mais um
 * cliente. Use apenas addons que você tem direito de usar. O link do addon fica só nas
 * SharedPreferences privadas do app; ele nunca é escrito no log.
 *
 * Só entram fontes com URL direta http(s) que o player do Android abre; torrent (infoHash),
 * YouTube (ytId) e externalUrl são ignorados.
 */
public final class Stremio {

    static final String PREFS = "stremio";
    static final String K_CATALOGO = "catalogo";
    static final String K_FONTES = "fontes";
    static final String K_SERIES = "series";

    /** Addon público de metadados do Stremio: busca de título/ano -> ID IMDb (tt…). */
    public static final String URL_CATALOGO_PADRAO = "https://v3-cinemeta.strem.io/manifest.json";

    private static final long CACHE_MANIFESTO_MS = 10 * 60 * 1000L;
    private static final int LIMITE_BYTES = 4 * 1024 * 1024;
    private static final int LIMITE_ITENS = 80;
    private static final int LIMITE_FONTES = 20;
    private static final Pattern QUALIDADE = Pattern.compile(
            "(?i)(?<![a-z0-9])(2160p|4k|uhd|1080p|fhd|720p|hd|480p|sd)(?![a-z0-9])");
    private static final Pattern ANO = Pattern.compile("(19|20)\\d{2}");
    private static final Pattern AUTH = Pattern.compile(
            "(?i)(autentica|unauth|auth[-_ ]?required|requer (login|autentica)|fa[çc]a login)");

    // ------------------------------------------------------------------ modelos

    public static final class Addon {
        public String url = "", base = "", sufixo = "", id = "", nome = "addon", versao = "", descricao = "";
        public final List<String> recursos = new ArrayList<>();
        public final List<String> tipos = new ArrayList<>();
        public final List<Catalogo> catalogos = new ArrayList<>();

        boolean pode(String recurso) {
            return recursos.contains(recurso);
        }
    }

    public static final class Catalogo {
        public String tipo = "", id = "", nome = "";
        public final List<String> generos = new ArrayList<>();
        public boolean busca;
    }

    public static final class Item {
        public String id = "", tipo = "", nome = "", poster = "", fundo = "", descricao = "", ano = "", nota = "";
        public final List<String> generos = new ArrayList<>();
    }

    /** Resultado de uma consulta de fontes: as jogáveis e, se vazio, o motivo em português. */
    public static final class Resultado {
        public final List<Fonte> fontes = new ArrayList<>();
        public String erro = "";
    }

    /** Resultado do "Salvar e testar" da tela de Ajustes. */
    public static final class Teste {
        public Addon catalogo, fontes;
        public String erroCatalogo = "", erroFontes = "", aviso = "";
        public int canaisAoVivo = 0;
    }

    private Stremio() {
    }

    // ------------------------------------------------------------------ preferências

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Para usar de threads em segundo plano (Activity não segura o Context à toa). */
    static Context app(Context c) {
        if (c == null) return null;
        try {
            Context app = c.getApplicationContext();
            return app != null ? app : c;
        } catch (Exception e) {
            return c;
        }
    }

    /** URL do addon de metadados (só para achar o ID IMDb); padrão: Cinemeta. Vazio = não usar. */
    static String addonCatalogo(Context c) {
        String salvo = prefs(c).getString(K_CATALOGO, null);
        return salvo == null ? URL_CATALOGO_PADRAO : salvo;
    }

    /** URL do addon de fontes (streams). Vazio = módulo desligado. */
    static String addonFontes(Context c) {
        return prefs(c).getString(K_FONTES, "");
    }

    static void salvar(Context c, String catalogo, String fontes) {
        prefs(c).edit().putString(K_CATALOGO, catalogo == null ? "" : catalogo)
                .putString(K_FONTES, fontes == null ? "" : fontes).apply();
    }

    /** O módulo só age quando há um addon de fontes configurado. */
    static boolean ativo(Context c) {
        return c != null && !addonFontes(c).isEmpty();
    }

    /** Usar o addon também em séries (alguns addons só entregam streams de filmes). Padrão: ligado. */
    static boolean usarEmSeries(Context c) {
        if (c == null) return false;
        try {
            return prefs(c).getBoolean(K_SERIES, true);
        } catch (Exception e) {
            return true;
        }
    }

    static void definirUsarEmSeries(Context c, boolean usar) {
        if (c == null) return;
        prefs(c).edit().putBoolean(K_SERIES, usar).apply();
    }

    // ------------------------------------------------------------------ URL

    /** Põe https:// se faltar e completa com manifest.json; "" se não parecer endereço. */
    static String normalizarManifest(String digitado) {
        String t = digitado == null ? "" : digitado.trim();
        if (t.isEmpty()) return "";
        t = t.replaceAll("\\s+", "");
        if (!t.contains("://")) t = "https://" + t;
        String minusculo = t.toLowerCase(Locale.ROOT);
        if (!minusculo.startsWith("http://") && !minusculo.startsWith("https://")) return "";
        try {
            URL u = new URL(t);
            String host = u.getHost();
            if (host == null || host.indexOf('.') < 0) return "";
        } catch (Exception e) {
            return "";
        }
        int hash = t.indexOf('#');
        if (hash >= 0) t = t.substring(0, hash);
        String base = t, query = "";
        int q = t.indexOf('?');
        if (q >= 0) {
            base = t.substring(0, q);
            query = t.substring(q);
        }
        if (!base.toLowerCase(Locale.ROOT).endsWith(".json")) {
            if (!base.endsWith("/")) base += "/";
            base += "manifest.json";
        }
        return base + query;
    }

    /** Tira o manifest.json do fim e devolve a raiz do addon, com barra no fim. */
    static String baseDe(String manifestUrl) {
        String u = manifestUrl == null ? "" : manifestUrl.trim();
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        String minusculo = u.toLowerCase(Locale.ROOT);
        if (minusculo.endsWith("manifest.json")) u = u.substring(0, u.length() - "manifest.json".length());
        if (!u.endsWith("/")) u += "/";
        return u;
    }

    static String sufixoDe(String manifestUrl) {
        String u = manifestUrl == null ? "" : manifestUrl.trim();
        int q = u.indexOf('?');
        return q >= 0 ? u.substring(q) : "";
    }

    /**
     * encodeURIComponent para o caminho (como o Saimo TV e os clientes Stremio fazem): espaços viram
     * %20 e ":" vira %3A (ex.: tt0903747:1:1 -> tt0903747%3A1%3A1). O addon (Node/Express) decodifica
     * de volta; alguns servidores atrás de WAF recusam o ":" cru no caminho.
     */
    static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    static String urlCatalogo(Addon a, Catalogo cat, String genero, String busca, int skip) {
        StringBuilder extra = new StringBuilder();
        if (genero != null && !genero.isEmpty()) extra.append("genre=").append(enc(genero));
        if (busca != null && !busca.isEmpty()) {
            if (extra.length() > 0) extra.append('&');
            extra.append("search=").append(enc(busca));
        }
        if (skip > 0) {
            if (extra.length() > 0) extra.append('&');
            extra.append("skip=").append(skip);
        }
        return a.base + "catalog/" + cat.tipo + "/" + enc(cat.id)
                + (extra.length() > 0 ? "/" + extra : "") + ".json" + a.sufixo;
    }

    // ------------------------------------------------------------------ HTTP

    private static final class Resp {
        int codigo;
        String corpo;
        String erro;
    }

    /** GET simples. O log nunca mostra o endereço completo: o link do addon pode ser pessoal. */
    private static Resp http(String endereco) {
        Resp r = new Resp();
        HttpURLConnection conexao = null;
        try {
            URL url = new URL(endereco);
            conexao = (HttpURLConnection) url.openConnection();
            conexao.setConnectTimeout(7000);
            conexao.setReadTimeout(15000);
            conexao.setInstanceFollowRedirects(true);
            conexao.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV)");
            conexao.setRequestProperty("Accept", "application/json, */*");
            conexao.setRequestProperty("Cache-Control", "no-cache");
            r.codigo = conexao.getResponseCode();
            if (r.codigo != HttpURLConnection.HTTP_OK) {
                r.erro = "HTTP " + r.codigo;
                return r;
            }
            try (InputStream entrada = conexao.getInputStream()) {
                ByteArrayOutputStream saida = new ByteArrayOutputStream(64 * 1024);
                byte[] bloco = new byte[16 * 1024];
                int lidos;
                while ((lidos = entrada.read(bloco)) > 0) {
                    saida.write(bloco, 0, lidos);
                    if (saida.size() > LIMITE_BYTES) {
                        r.erro = "resposta grande demais";
                        return r;
                    }
                }
                r.corpo = new String(saida.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            r.erro = "sem resposta (" + e.getClass().getSimpleName() + ")";
            Log.w("Stremio", "falha HTTP: " + r.erro);
        } finally {
            if (conexao != null) conexao.disconnect();
        }
        return r;
    }

    private static JSONObject obterJson(String endereco) throws Exception {
        Resp r = http(endereco);
        if (r.erro != null) throw new Exception(r.erro);
        try {
            return new JSONObject(r.corpo);
        } catch (Exception e) {
            throw new Exception("resposta não é JSON");
        }
    }

    private static String texto(JSONObject o, String chave) {
        if (o == null || !o.has(chave) || o.isNull(chave)) return "";
        Object v = o.opt(chave);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static String umaLinha(String s, int max) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return t.length() > max ? t.substring(0, max - 1).trim() + "…" : t;
    }

    /** Nome comparável: sem caixa, sem acento e só letras/números. */
    static String normalizar(String s) {
        if (s == null) return "";
        String t = java.text.Normalizer.normalize(s.trim().toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return t.replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static final Pattern GRUPO_PARENTESES = Pattern.compile("\\(([^)]*)\\)");
    private static final Pattern MARCA_QUALIDADE = Pattern.compile(
            "(?i)(?<![a-z0-9])(4k|uhd|2160p?|fhd|full ?hd|1080p?|hd|720p?|480p?|sd|hq|hls)(?![a-z0-9])");
    private static final Pattern SUFIXO_QUALIDADE = Pattern.compile(
            "(?i)\\s+[-–|·]?\\s*(4k|uhd|2160p?|fhd|full ?hd|1080p?|hd|720p?|480p?|sd|hq)\\s*$");

    /**
     * Nome de canal comparável para casar a lista do app com o catálogo do addon: igual a
     * normalizar(), mas tira marcas de qualidade do nome — "Record News (720p)", "Record News HD" e
     * "Record News" viram a mesma chave. Regiões entre parênteses ("(RJ)") são preservadas.
     */
    static String chaveCanal(String nome) {
        if (nome == null) return "";
        String t = nome;
        Matcher m = GRUPO_PARENTESES.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String dentro = m.group(1) == null ? "" : m.group(1);
            if (MARCA_QUALIDADE.matcher(dentro).find() || dentro.toLowerCase(Locale.ROOT).contains("opção")
                    || dentro.toLowerCase(Locale.ROOT).contains("opcao")) {
                m.appendReplacement(sb, " ");
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        t = SUFIXO_QUALIDADE.matcher(sb.toString()).replaceFirst("");
        return normalizar(t);
    }

    // ------------------------------------------------------------------ manifest

    private static final Map<String, Addon> MANIFESTOS = Collections.synchronizedMap(new HashMap<String, Addon>());
    private static final Map<String, Long> MANIFESTOS_EM = Collections.synchronizedMap(new HashMap<String, Long>());

    static Addon manifesto(String url) throws Exception {
        String u = normalizarManifest(url);
        if (u.isEmpty()) throw new Exception("endereço do addon vazio ou inválido");
        synchronized (MANIFESTOS) {
            Long quando = MANIFESTOS_EM.get(u);
            Addon salvo = MANIFESTOS.get(u);
            if (salvo != null && quando != null && System.currentTimeMillis() - quando < CACHE_MANIFESTO_MS) return salvo;
        }
        JSONObject raiz = obterJson(u);
        if (!raiz.has("id") || !raiz.has("name")) {
            throw new Exception("o endereço não devolveu um manifest.json de addon Stremio");
        }
        Addon a = new Addon();
        a.url = u;
        a.base = baseDe(u);
        a.sufixo = sufixoDe(u);
        a.id = texto(raiz, "id");
        a.nome = texto(raiz, "name");
        if (a.nome.isEmpty()) a.nome = "addon";
        a.versao = texto(raiz, "version");
        a.descricao = texto(raiz, "description");

        JSONArray rec = raiz.optJSONArray("resources");
        if (rec != null) {
            for (int i = 0; i < rec.length(); i++) {
                Object o = rec.opt(i);
                String nome = o instanceof JSONObject ? texto((JSONObject) o, "name") : String.valueOf(o);
                if (!nome.isEmpty() && !a.recursos.contains(nome)) a.recursos.add(nome);
            }
        }
        JSONArray tipos = raiz.optJSONArray("types");
        if (tipos != null) {
            for (int i = 0; i < tipos.length(); i++) {
                String t = tipos.optString(i, "").trim();
                if (!t.isEmpty() && !a.tipos.contains(t)) a.tipos.add(t);
            }
        }
        JSONArray cats = raiz.optJSONArray("catalogs");
        if (cats != null) {
            for (int i = 0; i < cats.length(); i++) {
                JSONObject o = cats.optJSONObject(i);
                if (o == null) continue;
                Catalogo c = new Catalogo();
                c.tipo = texto(o, "type");
                c.id = texto(o, "id");
                c.nome = texto(o, "name");
                if (c.nome.isEmpty()) c.nome = c.id;
                JSONArray gen = o.optJSONArray("genres");
                if (gen != null) {
                    for (int j = 0; j < gen.length(); j++) {
                        String g = gen.optString(j, "").trim();
                        if (!g.isEmpty() && !c.generos.contains(g)) c.generos.add(g);
                    }
                }
                JSONArray extra = o.optJSONArray("extra");
                if (extra != null) {
                    for (int j = 0; j < extra.length(); j++) {
                        JSONObject e = extra.optJSONObject(j);
                        if (e == null) continue;
                        String nome = texto(e, "name");
                        if ("search".equals(nome)) c.busca = true;
                        if ("genre".equals(nome)) {
                            JSONArray op = e.optJSONArray("options");
                            if (op != null) {
                                for (int k = 0; k < op.length(); k++) {
                                    String g = op.optString(k, "").trim();
                                    if (!g.isEmpty() && !c.generos.contains(g)) c.generos.add(g);
                                }
                            }
                        }
                    }
                }
                a.catalogos.add(c);
            }
        }
        synchronized (MANIFESTOS) {
            MANIFESTOS.put(u, a);
            MANIFESTOS_EM.put(u, System.currentTimeMillis());
        }
        return a;
    }

    static String nomeAddon(Context ctx) {
        String u = normalizarManifest(addonFontes(ctx));
        synchronized (MANIFESTOS) {
            Addon a = MANIFESTOS.get(u);
            if (a != null && !a.nome.isEmpty()) return a.nome;
        }
        return "addon";
    }

    // ------------------------------------------------------------------ catálogo / meta / streams

    private static Item lerItem(JSONObject o, String tipoPadrao) {
        Item it = new Item();
        it.id = texto(o, "id");
        it.tipo = texto(o, "type");
        if (it.tipo.isEmpty()) it.tipo = tipoPadrao == null ? "" : tipoPadrao;
        it.nome = texto(o, "name");
        it.poster = texto(o, "poster");
        it.fundo = texto(o, "background");
        it.descricao = texto(o, "description");
        if (it.descricao.isEmpty()) it.descricao = texto(o, "overview");
        it.ano = texto(o, "releaseInfo");
        if (it.ano.isEmpty()) it.ano = texto(o, "year");
        if (it.ano.isEmpty()) it.ano = texto(o, "released");
        Matcher m = ANO.matcher(it.ano);
        it.ano = m.find() ? m.group() : "";
        it.nota = texto(o, "imdbRating");
        JSONArray gen = o.optJSONArray("genres");
        if (gen == null) gen = o.optJSONArray("genre");
        if (gen != null) {
            for (int i = 0; i < gen.length(); i++) {
                String g = gen.optString(i, "").trim();
                if (!g.isEmpty()) it.generos.add(g);
            }
        }
        return it;
    }

    static List<Item> lerCatalogo(Addon a, Catalogo cat, String genero, String busca, int skip) throws Exception {
        JSONObject raiz = obterJson(urlCatalogo(a, cat, genero, busca, skip));
        JSONArray metas = raiz.optJSONArray("metas");
        List<Item> itens = new ArrayList<>();
        if (metas == null) return itens;
        for (int i = 0; i < metas.length() && itens.size() < LIMITE_ITENS; i++) {
            JSONObject o = metas.optJSONObject(i);
            if (o == null) continue;
            Item it = lerItem(o, cat.tipo);
            if (it.id.isEmpty() || it.nome.isEmpty()) continue;
            itens.add(it);
        }
        return itens;
    }

    private static String qualidadeDe(String texto) {
        Matcher m = QUALIDADE.matcher(texto == null ? "" : texto);
        if (!m.find()) return "";
        String q = m.group(1).toLowerCase(Locale.ROOT);
        if (q.equals("2160p") || q.equals("uhd")) return "4K";
        if (q.equals("fhd")) return "1080p";
        if (q.equals("sd")) return "480p";
        if (q.equals("hd")) return "HD";
        return q;
    }

    /**
     * Lê os streams do addon. Só devolve o que o player abre: URL http(s) direta.
     * O resto (torrent, YouTube, página externa) é contado em "ignorados" (índice 0 do array).
     */
    static List<Fonte> lerFontes(Addon a, String tipo, String id, int[] ignorados, String[] resposta) throws Exception {
        JSONObject raiz = obterJson(a.base + "stream/" + enc(tipo) + "/" + enc(id) + ".json" + a.sufixo);
        JSONArray streams = raiz.optJSONArray("streams");
        List<Fonte> fontes = new ArrayList<>();
        List<String> vistas = new ArrayList<>();
        if (streams == null) return fontes;
        for (int i = 0; i < streams.length(); i++) {
            JSONObject s = streams.optJSONObject(i);
            if (s == null) continue;
            String url = texto(s, "url").trim();
            String nome = texto(s, "name");
            String titulo = texto(s, "title");
            if (titulo.isEmpty()) titulo = texto(s, "description");
            if (resposta != null && resposta[0].isEmpty() && (!nome.isEmpty() || !titulo.isEmpty())) {
                resposta[0] = nome + (titulo.isEmpty() ? "" : (nome.isEmpty() ? "" : " — ") + titulo);
            }
            if (url.isEmpty() || !Fonte.utilizavel(url)) {
                if (ignorados != null) ignorados[0]++;
                continue;
            }
            if (vistas.contains(url) || fontes.size() >= LIMITE_FONTES) continue;
            vistas.add(url);
            String referer = null, agente = null;
            JSONObject hints = s.optJSONObject("behaviorHints");
            if (hints != null) {
                JSONObject proxy = hints.optJSONObject("proxyHeaders");
                if (proxy != null) {
                    JSONObject req = proxy.optJSONObject("request");
                    if (req != null) {
                        Iterator<String> chaves = req.keys();
                        while (chaves.hasNext()) {
                            String k = chaves.next();
                            if (k.equalsIgnoreCase("referer") || k.equalsIgnoreCase("referrer")) referer = req.optString(k, null);
                            else if (k.equalsIgnoreCase("user-agent")) agente = req.optString(k, null);
                        }
                    }
                }
            }
            String qualidade = qualidadeDe(nome + " " + titulo);
            fontes.add(new Fonte(url, referer, agente, qualidade.isEmpty() ? null : qualidade, a.nome));
        }
        return fontes;
    }

    /** Fontes de um item (movie/series/tv) no addon configurado, sob demanda. Cada uma leva a origem (nome do addon). */
    static Resultado fontes(Context ctx, String tipo, String id) {
        Resultado res = new Resultado();
        String url = addonFontes(ctx);
        if (url.isEmpty()) {
            res.erro = "Nenhum addon de fontes configurado. Abra Ajustes → Fontes extras (Stremio).";
            return res;
        }
        try {
            Addon a = manifesto(url);
            if (!a.pode("stream")) {
                res.erro = a.nome + " não oferece streams (fontes).";
                return res;
            }
            int[] ignorados = {0};
            String[] resposta = {""};
            List<Fonte> fs;
            try {
                fs = lerFontes(a, tipo, id, ignorados, resposta);
            } catch (Exception e) {
                res.erro = "O addon não respondeu (" + mensagem(e) + ").";
                return res;
            }
            res.fontes.addAll(fs);
            if (fs.isEmpty()) {
                String r = umaLinha(resposta[0], 280);
                if (!r.isEmpty() && (AUTH.matcher(resposta[0]).find() || ignorados[0] == 0)) {
                    res.erro = "O addon respondeu: " + r;
                } else if (ignorados[0] > 0) {
                    res.erro = "O addon só trouxe fontes sem link direto (torrent, YouTube ou página externa), que este app não toca.";
                } else {
                    res.erro = "O addon não trouxe fontes para este título.";
                }
            }
        } catch (Exception e) {
            res.erro = "Não consegui falar com o addon: " + mensagem(e);
        }
        return res;
    }

    static String mensagem(Exception e) {
        String m = e == null ? null : e.getMessage();
        return m == null || m.trim().isEmpty() ? (e == null ? "erro" : e.getClass().getSimpleName()) : m.trim();
    }

    // ------------------------------------------------------------------ ID IMDb pelo título/ano (Cinemeta)

    private static final Map<String, String> IDS = Collections.synchronizedMap(new HashMap<String, String>());
    private static final Pattern ANO_NO_FIM = Pattern.compile("\\((\\d{4})\\)\\s*$");

    /**
     * Descobre o ID IMDb ("tt…") de um filme/série pelo título e ano, usando o addon de catálogo.
     * Só aceita resultado com o mesmo nome normalizado (e prefere o mesmo ano), para não pegar o
     * título errado (ex.: "Matrix" x "Matrix Resurrections"). O que achar fica guardado no aparelho.
     */
    static String idImdb(Context ctx, String tipo, String nome, String ano) {
        if (ctx == null || nome == null) return "";
        String titulo = nome.trim();
        String anoFinal = ano == null ? "" : ano.trim();
        Matcher mAno = ANO_NO_FIM.matcher(titulo);
        if (mAno.find()) {
            if (anoFinal.isEmpty()) anoFinal = mAno.group(1);
            titulo = titulo.substring(0, mAno.start()).trim();
        }
        if (titulo.isEmpty()) return "";
        String chave = tipo + "|" + normalizar(titulo) + "|" + anoFinal;
        if (IDS.containsKey(chave)) return IDS.get(chave);
        try {
            String salvo = prefs(ctx).getString("id:" + chave, "");
            if (!salvo.isEmpty()) {
                IDS.put(chave, salvo);
                return salvo;
            }
        } catch (Exception ignorada) {
        }
        String achado = "";
        try {
            String urlCat = addonCatalogo(ctx);
            if (!urlCat.isEmpty()) {
                Addon cat = manifesto(urlCat);
                if (cat.pode("catalog")) {
                    Catalogo c = null;
                    for (Catalogo x : cat.catalogos) {
                        if (!tipo.equals(x.tipo)) continue;
                        if (c == null) c = x;
                        if ("top".equals(x.id)) {
                            c = x;
                            break;
                        }
                    }
                    if (c != null) {
                        String busca = titulo + (anoFinal.isEmpty() ? "" : " " + anoFinal);
                        List<Item> itens = lerCatalogo(cat, c, null, busca, 0);
                        String alvo = normalizar(titulo);
                        Item melhor = null;
                        for (Item it : itens) {
                            if (it.id == null || !it.id.startsWith("tt")) continue;
                            if (!normalizar(it.nome).equals(alvo)) continue;
                            if (melhor == null) melhor = it;
                            if (!anoFinal.isEmpty() && anoFinal.equals(it.ano)) {
                                melhor = it;
                                break;
                            }
                        }
                        if (melhor != null) {
                            achado = melhor.id;
                            try {
                                prefs(ctx).edit().putString("id:" + chave, achado).apply();
                            } catch (Exception ignorada) {
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w("Stremio", "busca do ID IMDb falhou: " + mensagem(e));
        }
        IDS.put(chave, achado);
        return achado;
    }

    /**
     * Fontes extras do addon para um filme/série do catálogo do app.
     * Devolve Resultado vazio (sem erro) quando o módulo está desligado ou o título não foi
     * encontrado no catálogo de metadados — nesses casos o app segue só com as fontes de sempre.
     */
    static Resultado fontesPara(Context ctx, String tipo, String nome, String ano, int temporada, int episodio) {
        Resultado vazio = new Resultado();
        if (!ativo(ctx)) return vazio;
        if ("series".equals(tipo) && !usarEmSeries(ctx)) return vazio;
        try {
            String tt = idImdb(ctx, tipo, nome, ano);
            if (tt.isEmpty()) return vazio;
            String id = "series".equals(tipo) ? tt + ":" + temporada + ":" + episodio : tt;
            return fontes(ctx, tipo, id);
        } catch (Exception e) {
            vazio.erro = mensagem(e);
            return vazio;
        }
    }

    /** Episódio vindo do /meta/series/{id}.json do addon de catálogo (Cinemeta). */
    public static final class EpisodioAddon {
        public String id = "", nome = "";
        public int temporada, episodio;
    }

    /**
     * Lista de episódios de uma série pelo addon de catálogo (Cinemeta), usada como plano B quando
     * os arquivos de episódios do site de séries não abrem. Resolve o ID IMDb pelo nome/ano.
     */
    static List<EpisodioAddon> episodios(Context ctx, String nomeSerie) {
        List<EpisodioAddon> lista = new ArrayList<>();
        if (ctx == null || nomeSerie == null) return lista;
        String urlCat = addonCatalogo(ctx);
        if (urlCat.isEmpty()) return lista;
        try {
            String tt = idImdb(ctx, "series", nomeSerie, "");
            if (tt.isEmpty()) return lista;
            Addon cat = manifesto(urlCat);
            if (!cat.pode("meta")) return lista;
            JSONObject raiz = obterJson(cat.base + "meta/series/" + enc(tt) + ".json" + cat.sufixo);
            JSONObject m = raiz.optJSONObject("meta");
            if (m == null) return lista;
            JSONArray vids = m.optJSONArray("videos");
            if (vids == null) return lista;
            for (int i = 0; i < vids.length(); i++) {
                JSONObject v = vids.optJSONObject(i);
                if (v == null) continue;
                EpisodioAddon e = new EpisodioAddon();
                e.id = texto(v, "id");
                e.nome = texto(v, "name");
                if (e.nome.isEmpty()) e.nome = texto(v, "title");
                e.temporada = v.optInt("season", -1);
                e.episodio = v.optInt("number", -1);
                if (e.episodio < 0) e.episodio = v.optInt("episode", -1);
                // Só temporadas normais (a 0 é "Especiais", que costuma não ter fontes no addon).
                if (e.temporada <= 0 || e.episodio <= 0) continue;
                if (e.id.isEmpty()) e.id = tt + ":" + e.temporada + ":" + e.episodio;
                lista.add(e);
            }
        } catch (Exception e) {
            Log.w("Stremio", "episodios pelo addon falhou: " + mensagem(e));
        }
        return lista;
    }

    // ------------------------------------------------------------------ canais ao vivo (agregados ao Ao vivo)

    private static volatile List<Item> CANAIS = Collections.emptyList();
    private static volatile String SITUACAO = "";

    /** Resumo do último carregamento (erro, aviso de autenticação) para a tela de Ajustes. */
    static String situacao() {
        return SITUACAO;
    }

    private static boolean ehPlaceholder(Item it) {
        String tudo = (it.id + " " + it.nome + " " + it.descricao).toLowerCase(Locale.ROOT);
        return tudo.contains("auth-required") || tudo.contains("auth_required") || AUTH.matcher(tudo).find();
    }

    private static List<Item> itensDoCatalogo(Addon a, Catalogo c) throws Exception {
        List<Item> itens = lerCatalogo(a, c, null, null, 0);
        if (itens.isEmpty() && !c.generos.isEmpty()) itens = lerCatalogo(a, c, c.generos.get(0), null, 0);
        return itens;
    }

    private static String avisoPlaceholder(List<Item> itens) {
        for (Item it : itens) {
            if (ehPlaceholder(it)) {
                String nome = it.nome.replaceAll("[^\\p{L}\\p{N} ]+", " ").replaceAll("\\s+", " ").trim();
                String d = umaLinha(it.descricao, 200);
                return (nome.isEmpty() ? "" : nome + ": ") + d;
            }
        }
        return "";
    }

    /**
     * Lê o catálogo "tv" do addon de fontes (uma requisição ao manifest e uma ao catálogo). Rede:
     * chamar fora da thread da tela. Sem addon de fontes configurado, limpa tudo e não faz nada.
     * O /stream/tv de cada canal NÃO é pedido aqui: só quando o canal for aberto.
     */
    static void atualizar(Context ctx) {
        List<Item> todos = new ArrayList<>();
        StringBuilder sit = new StringBuilder();
        String url = addonFontes(ctx);
        if (url.isEmpty()) {
            CANAIS = todos;
            SITUACAO = "";
            return;
        }
        try {
            Addon f = manifesto(url);
            if (f.pode("catalog")) {
                for (Catalogo c : f.catalogos) {
                    if (!"tv".equals(c.tipo)) continue;
                    try {
                        List<Item> itens = itensDoCatalogo(f, c);
                        String aviso = avisoPlaceholder(itens);
                        if (!aviso.isEmpty()) {
                            sit.append(c.nome).append(": ").append(aviso).append(" ");
                            continue;
                        }
                        todos.addAll(itens);
                    } catch (Exception e) {
                        sit.append(c.nome).append(": ").append(mensagem(e)).append(". ");
                    }
                }
            }
        } catch (Exception e) {
            sit.append(mensagem(e)).append(". ");
        }
        CANAIS = todos;
        SITUACAO = sit.toString().trim();
    }

    /**
     * Agrega os canais do addon à lista que o app já tem (chamada na thread de carregamento).
     * Canal com o mesmo nome normalizado ganha o id do addon numa lista de pendências (a fonte
     * extra é resolvida ao abrir); canal que não existe entra como canal novo, também pendente.
     * Nada é baixado além do catálogo: as URLs de stream só são buscadas quando o canal abre.
     * Devolve quantos canais foram anexados/ganharam pendência.
     */
    static int anexarCanaisAoVivo(Context ctx, List<Channel> canais) {
        List<Item> itens = CANAIS;
        if (itens.isEmpty() || canais == null) return 0;
        int mexidos = 0;
        for (Item it : itens) {
            if (ehPlaceholder(it) || it.id.isEmpty() || it.nome.isEmpty()) continue;
            String chave = chaveCanal(it.nome);
            if (chave.isEmpty()) continue;
            Channel achado = null;
            for (Channel c : canais) {
                if (c == null || CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group)) continue;
                if (chave.equals(chaveCanal(c.name))) {
                    achado = c;
                    break;
                }
            }
            if (achado != null) {
                if (!achado.stremioLive.contains(it.id)) {
                    achado.stremioLive.add(it.id);
                    mexidos++;
                }
            } else {
                String grupo = it.generos.isEmpty() ? "Stremio" : it.generos.get(0);
                Channel novo = new Channel(it.nome, it.poster, grupo, new ArrayList<Fonte>());
                novo.stremioLive.add(it.id);
                if (!Preferencias.adulto(novo)) {
                    canais.add(novo);
                    mexidos++;
                }
            }
        }
        return mexidos;
    }

    static boolean temPendente(Channel canal) {
        return canal != null && canal.stremioLive != null && !canal.stremioLive.isEmpty();
    }

    /**
     * Resolve as fontes extras de um canal com pendência do addon (uma requisição /stream/tv por
     * id, sob demanda). Troca só as fontes de origem addon do canal, preservando as nativas, e
     * chama aoFim na thread principal. Cacheia o resultado em memória por 2 min para o zapping.
     */
    static void resolverCanal(final Context ctx, final Channel canal, final Runnable aoFim) {
        if (!temPendente(canal)) {
            new Handler(Looper.getMainLooper()).post(aoFim);
            return;
        }
        final Context app = app(ctx);
        final List<String> ids = new ArrayList<>(canal.stremioLive);
        new Thread(() -> {
            List<Fonte> extras = new ArrayList<>();
            String erro = "";
            for (String id : ids) {
                Cache c = cacheDe(id);
                if (c != null) {
                    extras.addAll(c.fontes);
                    if (c.erro != null && erro.isEmpty()) erro = c.erro;
                    continue;
                }
                Resultado r = fontes(app, "tv", id);
                extras.addAll(r.fontes);
                if (r.fontes.isEmpty() && erro.isEmpty()) erro = r.erro;
                guardarCache(id, r.fontes, r.erro);
            }
            synchronized (canal) {
                for (int i = canal.fontes.size() - 1; i >= 0; i--) {
                    if (canal.fontes.get(i).origem != null) canal.fontes.remove(i);
                }
                canal.fontes.addAll(extras);
            }
            ULTIMO_ERRO_CANAL = erro;
            new Handler(Looper.getMainLooper()).post(aoFim);
        }, "stremio-canal").start();
    }

    private static volatile String ULTIMO_ERRO_CANAL = "";

    static String ultimoErroCanal() {
        return ULTIMO_ERRO_CANAL;
    }

    private static final class Cache {
        final List<Fonte> fontes;
        final String erro;
        final long em;

        Cache(List<Fonte> fontes, String erro, long em) {
            this.fontes = fontes;
            this.erro = erro;
            this.em = em;
        }
    }

    private static final Map<String, Cache> CACHE_CANAL = Collections.synchronizedMap(new HashMap<String, Cache>());
    private static final long CACHE_CANAL_MS = 2 * 60 * 1000L;

    private static Cache cacheDe(String id) {
        Cache c = CACHE_CANAL.get(id);
        if (c == null || System.currentTimeMillis() - c.em > CACHE_CANAL_MS) return null;
        return c;
    }

    private static void guardarCache(String id, List<Fonte> fontes, String erro) {
        if (fontes == null || fontes.isEmpty()) return; // erro não fica em cache: tenta de novo na próxima
        CACHE_CANAL.put(id, new Cache(new ArrayList<>(fontes), erro, System.currentTimeMillis()));
    }

    // ------------------------------------------------------------------ teste (Ajustes)

    static Teste testar(String catalogoDigitado, String fontesDigitado) {
        Teste t = new Teste();
        String cat = normalizarManifest(catalogoDigitado);
        String fon = normalizarManifest(fontesDigitado);
        if (!cat.isEmpty() || (catalogoDigitado != null && !catalogoDigitado.trim().isEmpty())) {
            try {
                t.catalogo = manifesto(cat);
            } catch (Exception e) {
                t.erroCatalogo = cat.isEmpty() ? "endereço inválido" : mensagem(e);
            }
        }
        if (!fon.isEmpty() || (fontesDigitado != null && !fontesDigitado.trim().isEmpty())) {
            try {
                t.fontes = manifesto(fon);
            } catch (Exception e) {
                t.erroFontes = fon.isEmpty() ? "endereço inválido" : mensagem(e);
            }
        }
        if (t.fontes != null && t.fontes.pode("catalog")) {
            for (Catalogo c : t.fontes.catalogos) {
                if (!"tv".equals(c.tipo)) continue;
                try {
                    List<Item> itens = itensDoCatalogo(t.fontes, c);
                    String aviso = avisoPlaceholder(itens);
                    if (!aviso.isEmpty()) t.aviso = c.nome + ": " + aviso;
                    else t.canaisAoVivo = itens.size();
                } catch (Exception e) {
                    t.aviso = c.nome + ": " + mensagem(e);
                }
                break;
            }
        }
        return t;
    }

    static String descrever(Addon a) {
        if (a == null) return "";
        StringBuilder s = new StringBuilder();
        s.append(a.nome);
        if (!a.versao.isEmpty()) s.append(' ').append(a.versao);
        boolean stream = a.pode("stream"), catalog = a.pode("catalog"), meta = a.pode("meta");
        s.append(" — ").append(stream ? "fontes (stream)" : "sem stream");
        if (catalog || meta) s.append(catalog ? " + catálogo" : "").append(meta ? " + meta" : "");
        List<String> cats = new ArrayList<>();
        for (Catalogo c : a.catalogos) {
            String r = c.nome + " (" + c.tipo + ")";
            if (!cats.contains(r)) cats.add(r);
        }
        if (!cats.isEmpty()) s.append(": ").append(umaLinha(TextUtils.join(", ", cats), 120));
        return s.toString();
    }
}
