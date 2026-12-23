package app.tvtiles.iptv;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Busca os catálogos e listas M3U direto da internet, para a TV acompanhar as
 * atualizações sem precisar reinstalar o APK.
 *
 * São várias fontes, baixadas em paralelo e mescladas pelo MainActivity:
 *   - Saimo (catalogo.txt, o mesmo formato "canal:/fonte:" do app);
 *   - stream-net-lab/canais-m3u (catalogo.txt, ~460 canais e ~1800 fontes);
 *   - Ramys/Iptv-Brasil-2026, iptv-org, iptv-com e Free-TV (listas M3U).
 *
 * Cada fonte tem seu próprio cache em getExternalFilesDir(), válido por 6h.
 * Se a rede falhar numa fonte, o cache antigo dela é usado; se nunca houve
 * download, ela é simplesmente ignorada. Um catalogo.txt colocado à mão em
 * getExternalFilesDir() continua vencendo tudo — serve para testar uma lista.
 */
public final class CatalogoRemoto {

    public static final String URL_CATALOGO = "https://canais-saimo.pages.dev/catalogo.txt";

    /** Uma fonte remota: nome, endereço, formato e confiabilidade. */
    private static final class Remota {
        final String nome;
        final String url;
        final boolean catalogo;
        /** Lista cheia de espelhos mortos: só completa canais, nunca manda. */
        final boolean confiavel;

        Remota(String nome, String url, boolean catalogo, boolean confiavel) {
            this.nome = nome;
            this.url = url;
            this.catalogo = catalogo;
            this.confiavel = confiavel;
        }
    }

    /**
     * Lista mantida no GitHub do usuário: só entra o que respondeu com stream
     * de verdade na hora de gerar, então ela vem primeiro e o app sempre
     * puxa a versão mais recente pelo link bruto do repositório.
     */
    public static final String URL_DINAMICA =
            "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/main/catalogo.txt";

    /** Playlist M3U do usuário no GitHub Pages: a primeira de todas na ordem. */
    public static final String URL_PLAYLIST =
            "https://talleslim4.github.io/iptv-dinamica/playlist.m3u";

    private static final Remota[] FONTES = {
            new Remota("Saimo", URL_CATALOGO, true, true),
            new Remota("canais-m3u", "https://raw.githubusercontent.com/stream-net-lab/canais-m3u/main/catalogo.txt", true, false),
            new Remota("Ramys", "https://raw.githubusercontent.com/Ramys/Iptv-Brasil-2026/master/Canais.m3u8", false, false),
            new Remota("iptv-org", "https://raw.githubusercontent.com/iptv-org/iptv/master/streams/br.m3u", false, true),
            new Remota("iptv-com", "https://raw.githubusercontent.com/iptv-com/iptv/main/lists/brazil.m3u", false, true),
            new Remota("Free-TV", "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlists/playlist_brazil.m3u8", false, true),
            new Remota("talleslim4", URL_DINAMICA, true, true),
            new Remota("playlist-dinamica", URL_PLAYLIST, false, true),
    };

    /**
     * Ordem em que as listas entram no catálogo (índices de FONTES). A ordem
     * do array continua sendo a dos arquivos de cache (fonte-N.cache); só a
     * prioridade muda: a lista do GitHub vem primeiro (já filtrada) e as
     * listas com mais URL morta vêm por último, para não ocupar o teto de
     * fontes de cada canal com espelho que nunca abre.
     */
    private static final int[] ORDEM = {7, 6, 0, 3, 4, 5, 1, 2};

    /** Teto de fontes por canal para as listas pouco confiáveis. */
    private static final int TETO_FRACAS = 6;

    private static final long VALIDADE_MS = 6L * 60L * 60L * 1000L;
    private static final int LIMITE_BYTES = 6 * 1024 * 1024;
    private static final int ESPERA_MAXIMA_S = 45;

    private CatalogoRemoto() {
    }

    /** Quantas fontes remotas o app conhece (para os ajustes). */
    public static int totalFontes() {
        return FONTES.length;
    }

    /**
     * Baixa (ou lê do cache) todas as fontes e devolve os canais já lidos, na
     * ordem de prioridade das fontes. Pode devolver lista vazia se não houver
     * rede nem cache.
     */
    public static List<Channel> carregarTudo(Context contexto) {
        Fontes.atualizar(contexto);
        List<Channel> juntos = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<List<Channel>>> futuros = new ArrayList<>(FONTES.length);

        for (int i = 0; i < FONTES.length; i++) {
            final int indice = i;
            futuros.add(pool.submit(new Callable<List<Channel>>() {
                @Override
                public List<Channel> call() {
                    String texto = carregarFonte(contexto, indice);
                    if (texto == null) {
                        return new ArrayList<>();
                    }
                    List<Channel> lidos = FONTES[indice].catalogo
                            ? CatalogoSaimo.parse(texto)
                            : M3uParser.parse(texto);
                    // Lista cheia de espelhos mortos não enche o teto do canal:
                    // sobra espaço para as listas boas que vêm depois.
                    if (!FONTES[indice].confiavel) {
                        for (Channel canal : lidos) {
                            while (canal.fontes.size() > TETO_FRACAS) {
                                canal.fontes.remove(canal.fontes.size() - 1);
                            }
                        }
                    }
                    return lidos;
                }
            }));
        }

        for (int i : ORDEM) {
            try {
                juntos.addAll(futuros.get(i).get(ESPERA_MAXIMA_S, TimeUnit.SECONDS));
            } catch (Exception e) {
                // fonte lenta ou fora do ar: segue com as outras
            }
        }
        pool.shutdownNow();
        return juntos;
    }

    /** Só o catálogo do Saimo (compatibilidade e teste). */
    public static String carregar(Context contexto) {
        return carregarFonte(contexto, 0);
    }

    public static final String URL_FILMES_BASE = "https://filmes-saimo.pages.dev/";

    /** Grupo dos filmes do catálogo: vira a seção em grade, separada dos canais de filmes. */
    public static final String GRUPO_FILMES = "🎬 Filmes";

    /**
     * Títulos infantis ("f:Moana 2 (2024)", "s:Bluey"): gênero Animação, Família ou Infantil
     * e classificação L ou 10 no TMDB (sem classificação, só o gênero Infantil vale).
     */
    private static final java.util.Set<String> INFANTIS =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Filme ou série do catálogo próprio para criança. */
    public static boolean infantil(Channel c) {
        if (GRUPO_FILMES.equals(c.group)) return INFANTIS.contains("f:" + c.name);
        if (GRUPO_SERIES.equals(c.group)) {
            String t = c.name.replaceAll(" \\(\\d{4}\\)$", "");
            return INFANTIS.contains("s:" + t) || INFANTIS.contains("s:" + c.name);
        }
        return false;
    }

    /** "f:Título (ano)" → {ano, nota, classificação, gêneros}, para a página do filme. */
    private static final Map<String, String[]> FICHAS =
            java.util.Collections.synchronizedMap(new HashMap<String, String[]>());

    /** Ano, nota, classificação e gêneros do filme/série; null se o catálogo não tiver. */
    public static String[] ficha(Channel c) {
        String tipo = GRUPO_SERIES.equals(c.group) ? "s:" : "f:";
        String[] f = FICHAS.get(tipo + c.name);
        if (f == null) f = FICHAS.get(tipo + c.name.replaceAll(" \\(\\d{4}\\)$", ""));
        return f;
    }

    /**
     * Sinopses em pt-BR (do TMDB, publicadas no Pages) em 256 arquivos pequenos: são mais de
     * 30 mil títulos, e a TV só baixa e lê o pedaço do título que está na tela.
     */
    public static final String URL_SINOPSES = "https://talleslim4.github.io/iptv-dinamica/sinopses/";
    private static final Map<String, String> SINOPSES =
            java.util.Collections.synchronizedMap(new HashMap<String, String>());
    private static final ExecutorService FILA_SINOPSES = Executors.newSingleThreadExecutor();

    /** Põe a sinopse no texto quando ela chegar; sem sinopse, o texto fica escondido. */
    public static void sinopse(Channel c, android.widget.TextView alvo) {
        final String titulo = c.name.replaceAll(" \\(\\d{4}\\)$", "");
        final String tipo = GRUPO_SERIES.equals(c.group) ? "s\t" : "f\t";
        final String chave = tipo + c.name;
        final Context ctx = alvo.getContext().getApplicationContext();
        alvo.setTag(chave);
        String pronta = SINOPSES.get(chave);
        alvo.setText(pronta);
        alvo.setVisibility(pronta == null || pronta.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        if (pronta != null) return;
        FILA_SINOPSES.execute(() -> {
            // Mesma conta do gerar_sinopses.py: o ano fica fora para os dois nomes caírem juntos.
            String nome = String.format(java.util.Locale.ROOT, "%02x", titulo.hashCode() & 0xff);
            String txt = baixarComCache(ctx, "sinopse-" + nome, URL_SINOPSES + nome + ".txt");
            if (txt == null) return; // sem rede: tenta de novo quando o título voltar à tela
            String exata = null, semAno = null;
            for (String linha : txt.split("\n")) {
                if (linha.startsWith(chave + "\t")) exata = linha.substring(chave.length() + 1).trim();
                else if (linha.startsWith(tipo + titulo + "\t")) {
                    semAno = linha.substring(tipo.length() + titulo.length() + 1).trim();
                }
            }
            final String achada = exata != null ? exata : semAno != null ? semAno : "";
            SINOPSES.put(chave, achada);
            alvo.post(() -> {
                if (!chave.equals(alvo.getTag()) || achada.isEmpty()) return;
                alvo.setText(achada);
                alvo.setVisibility(android.view.View.VISIBLE);
            });
        });
    }

    private static void marcarInfantis(String fichas, String detalhes) {
        if (fichas == null) return;
        Map<String, String> idade = new HashMap<>();
        if (detalhes != null) {
            for (String linha : detalhes.split("\n")) {
                String[] c = linha.split("\t", -1);
                if (c.length >= 5 && (c[0].equals("f") || c[0].equals("s"))) {
                    idade.put(c[0] + ":" + c[1], c[4].trim());
                    String[] atual = FICHAS.get(c[0] + ":" + c[1]);
                    FICHAS.put(c[0] + ":" + c[1], new String[]{c[2].trim(), c[3].trim(), c[4].trim(),
                            atual == null ? "" : atual[3]});
                }
            }
        }
        for (String linha : fichas.split("\n")) {
            String[] c = linha.split("\t", -1);
            if (c.length < 5 || !(c[0].equals("f") || c[0].equals("s"))) continue;
            String g = c[4];
            String[] atual = FICHAS.get(c[0] + ":" + c[1]);
            if (atual != null) atual[3] = g.trim();
            else FICHAS.put(c[0] + ":" + c[1], new String[]{"", "", "", g.trim()});
            if (g.contains("Terror")) continue;
            boolean genero = g.contains("Animação") || g.contains("Família") || g.contains("Infantil");
            String chave = c[0] + ":" + c[1];
            String cl = idade.get(chave);
            boolean livre = "L".equals(cl) || "10".equals(cl);
            if (genero && (livre || ((cl == null || cl.isEmpty()) && g.contains("Infantil")))) {
                INFANTIS.add(chave);
            }
        }
    }

    public static List<Channel> carregarFilmes(Context contexto) {
        Fontes.atualizar(contexto);
        // Capas (TMDB), popularidade e "Em alta": arquivos do mesmo site, com cache de 6 h.
        Map<String, String> capas = new HashMap<>();
        String fichas = textoComCache(contexto, "fichas");
        String detalhes = textoComCache(contexto, "detalhes");
        marcarInfantis(fichas, detalhes);
        String baseCapa = lerCapas(fichas, capas);
        Map<String, Integer> popularidade = lerPopularidade(detalhes);
        Map<String, Integer> emAlta = lerEmAlta(textoComCache(contexto, "destaques"));
        Map<String, String> bases = CatalogoFilmesSaimo.lerBases(textoComCache(contexto, "indice"));
        Qualidade.carregar(contexto);
        // Tela de 720p não precisa do pôster de 342 px: o de 185 px baixa 3x mais rápido.
        if (baseCapa != null && alturaInterface() <= 720) {
            baseCapa = baseCapa.replace("/w342", "/w185");
        }

        final List<Channel> filmes = new ArrayList<>();
        final Map<Channel, Integer> ordem = new HashMap<>();
        String[] letras = {"A","B","C","D","E","F","G","H","I","J","K","L","M","N","O","P","Q","R","S","T","U","V","W","X","Y","Z"};
        for (String letra : letras) {
            String url = Fontes.filmes() + "filmes-" + letra + ".txt?v=" + System.currentTimeMillis();
            String texto = baixar(url);
            if (texto == null || texto.length() < 80) continue;
            List<CatalogoFilmesSaimo.Filme> lista = CatalogoFilmesSaimo.parse(texto, bases);
            for (CatalogoFilmesSaimo.Filme f : lista) {
                String titulo = f.titulo;
                if (f.ano != null && !f.ano.isEmpty()) titulo = titulo + " (" + f.ano + ")";
                String caminho = capas.get(titulo);
                if (caminho == null) caminho = capas.get(f.titulo);
                String capa = (caminho == null || baseCapa == null) ? null : baseCapa + caminho;
                // Melhor resolução medida primeiro (Qualidade): o player tenta nessa ordem.
                List<Fonte> fontes = new ArrayList<>(f.fontes);
                Qualidade.ordenar(fontes, null, bases.values());
                Channel filme = new Channel(titulo, capa, GRUPO_FILMES, fontes);
                Integer alta = emAlta.get(titulo);
                Integer pop = popularidade.get(titulo);
                // "Em alta" primeiro, na ordem do site; depois os mais populares; sem capa por último.
                int peso = alta != null ? 1_000_000_000 - alta
                        : (pop == null ? 0 : Math.min(pop, 900_000_000)) - (capa == null ? 1 : 0);
                ordem.put(filme, peso);
                filmes.add(filme);
            }
        }
        Collections.sort(filmes, (a, b) -> Integer.compare(ordem.get(b), ordem.get(a)));
        android.util.Log.i("CatalogoRemoto", "filmes carregados: " + filmes.size()
                + " (" + capas.size() + " capas)");
        return filmes;
    }

    private static int alturaInterface() {
        android.util.DisplayMetrics m = android.content.res.Resources.getSystem().getDisplayMetrics();
        return Math.min(m.widthPixels, m.heightPixels);
    }

    /** fichas.txt: "capa: base" e linhas "f\ttítulo\tid\tpôster\tgêneros". Devolve a base. */
    private static String lerCapas(String texto, Map<String, String> capas) {
        String base = null;
        if (texto == null) return null;
        for (String linha : texto.split("\n")) {
            if (linha.startsWith("capa:")) {
                base = linha.substring(5).trim();
                continue;
            }
            if (!linha.startsWith("f\t")) continue;
            String[] c = linha.split("\t", -1);
            if (c.length >= 4 && c[3].startsWith("/")) capas.put(c[1], c[3].trim());
        }
        return base;
    }

    /** detalhes.txt: "f\ttítulo\tano\tnota\tclassificação\tpopularidade\tpaís". */
    private static Map<String, Integer> lerPopularidade(String texto) {
        Map<String, Integer> pop = new HashMap<>();
        if (texto == null) return pop;
        for (String linha : texto.split("\n")) {
            if (!linha.startsWith("f\t")) continue;
            String[] c = linha.split("\t", -1);
            if (c.length < 6 || c[5].isEmpty()) continue;
            try {
                pop.put(c[1], Integer.parseInt(c[5].trim()));
            } catch (NumberFormatException ignorada) {
                // linha sem número
            }
        }
        return pop;
    }

    /** destaques.txt: filmes "f\ttítulo\t..." na ordem das fileiras da tela inicial do Saimo. */
    private static Map<String, Integer> lerEmAlta(String texto) {
        Map<String, Integer> alta = new HashMap<>();
        if (texto == null) return alta;
        int n = 0;
        for (String linha : texto.split("\n")) {
            if (!linha.startsWith("f\t")) continue;
            String[] c = linha.split("\t", -1);
            if (c.length >= 2 && !alta.containsKey(c[1])) alta.put(c[1], n++);
        }
        return alta;
    }

    /** Baixa URL_FILMES_BASE + nome + ".txt", com cache em disco de 6 h (e o antigo se a rede falhar). */
    public static final String GRUPO_SERIES = "📺 Séries";
    /** Arquivos gerados no GitHub (branch filmes do iptv-dinamica). */
    public static final String URL_FILMES_GITHUB =
            "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/";
    /** Fonte "falsa" de uma série: serie:LETRA|PARTE|TÍTULO — abre a tela da série. */
    public static final String PREFIXO_SERIE = "serie:";

    static String lerArquivo(File arquivo) {
        return ler(arquivo);
    }

    static void gravarArquivo(File arquivo, String texto) {
        gravar(arquivo, texto);
    }

    /** Arquivo do ramo "filmes" do GitHub com cópia local de 6 h (e a antiga se a rede falhar). */
    static String textoGithub(File cache, String nome) {
        if (fresco(cache)) {
            String texto = ler(cache);
            if (texto != null && texto.length() > 10) return texto;
        }
        String baixado = baixar(URL_FILMES_GITHUB + nome);
        if (baixado != null && baixado.length() > 10) {
            gravar(cache, baixado);
            return baixado;
        }
        return cache.exists() ? ler(cache) : null;
    }

    /** Todas as séries (series.txt: título, capa, letra, parte, ano), populares primeiro. */
    public static List<Channel> carregarSeries(Context contexto) {
        File cache = new File(contexto.getCacheDir(), "filmes-series-lista.cache");
        String texto = fresco(cache) ? ler(cache) : null;
        if (texto == null || texto.length() < 1000) {
            String baixado = baixar(URL_FILMES_GITHUB + "series.txt");
            if (baixado != null && baixado.length() > 1000) {
                gravar(cache, baixado);
                texto = baixado;
            } else if (cache.exists()) {
                texto = ler(cache);
            }
        }
        List<Channel> series = new ArrayList<>();
        if (texto == null) return series;
        boolean grande = alturaInterface() > 720;
        for (String linha : texto.split("\n")) {
            String[] c = linha.split("\t", -1);
            if (c.length < 5 || c[0].isEmpty()) continue;
            String capa = c[1].isEmpty() ? null : (grande ? c[1].replace("/w185", "/w342") : c[1]);
            String nome = c[4].isEmpty() ? c[0] : c[0] + " (" + c[4] + ")";
            String marca = PREFIXO_SERIE + c[2] + "|" + c[3] + "|" + c[0];
            series.add(new Channel(nome, capa, GRUPO_SERIES,
                    java.util.Collections.singletonList(new Fonte(marca, null, null))));
        }
        android.util.Log.i("CatalogoRemoto", "séries carregadas: " + series.size());
        return series;
    }

    /** Texto de qualquer arquivo do catálogo de filmes, com cópia local (6 h). */
    static String arquivoFilmes(Context contexto, String nome) {
        File cache = new File(contexto.getCacheDir(), "filmes-" + nome.replace("%23", "0") + ".cache");
        if (fresco(cache)) {
            String texto = ler(cache);
            if (texto != null && texto.length() > 50) return texto;
        }
        String baixado = baixar(Fontes.filmes() + nome);
        if (baixado != null && baixado.length() > 50) {
            gravar(cache, baixado);
            return baixado;
        }
        return cache.exists() ? ler(cache) : null;
    }

    static Map<String, String> basesFilmes(Context contexto) {
        Fontes.atualizar(contexto);
        return CatalogoFilmesSaimo.lerBases(textoComCache(contexto, "indice"));
    }

    /** Texto de um endereço absoluto (fora do site de filmes), com cópia local de 6 h. */
    private static String baixarComCache(Context contexto, String nome, String url) {
        File cache = new File(contexto.getCacheDir(), "filmes-" + nome + ".cache");
        if (fresco(cache)) {
            String texto = ler(cache);
            if (texto != null && texto.length() > 50) return texto;
        }
        String baixado = baixar(url);
        if (baixado != null && baixado.length() > 50) {
            gravar(cache, baixado);
            return baixado;
        }
        return cache.exists() ? ler(cache) : null;
    }

    private static String textoComCache(Context contexto, String nome) {
        File pasta = contexto.getCacheDir();
        File cache = new File(pasta, "filmes-" + nome + ".cache");
        if (fresco(cache)) {
            String texto = ler(cache);
            if (texto != null && texto.length() > 500) return texto;
        }
        String baixado = baixar(Fontes.filmes() + nome + ".txt");
        if (baixado != null && baixado.length() > 500) {
            gravar(cache, baixado);
            return baixado;
        }
        return cache.exists() ? ler(cache) : null;
    }

    private static String carregarFonte(Context contexto, int indice) {
        File cache = arquivoCache(contexto, indice);

        if (cache != null && fresco(cache)) {
            String texto = ler(cache);
            if (valido(texto, FONTES[indice].catalogo)) {
                return texto;
            }
        }

        String endereco = "Saimo".equals(FONTES[indice].nome)
                ? Fontes.canais() + "catalogo.txt" : FONTES[indice].url;
        String baixado = baixar(endereco);
        android.util.Log.i("CatalogoRemoto", FONTES[indice].nome + ": "
                + (baixado == null ? "sem resposta" : (baixado.length() / 1024) + " KB")
                + (valido(baixado, FONTES[indice].catalogo) ? "" : " (inválida)"));
        if (valido(baixado, FONTES[indice].catalogo)) {
            if (cache != null) {
                gravar(cache, baixado);
            }
            return baixado;
        }

        String antigo = cache == null ? null : ler(cache);
        return valido(antigo, FONTES[indice].catalogo) ? antigo : null;
    }

    private static File arquivoCache(Context contexto, int indice) {
        File pasta = contexto.getExternalFilesDir(null);
        if (pasta == null || !(pasta.isDirectory() || pasta.mkdirs()) || !pasta.canWrite()) {
            // TV Haier: o "armazenamento externo" não monta; usa a memória interna.
            pasta = contexto.getFilesDir();
        }
        return new File(pasta, "fonte-" + indice + ".cache");
    }

    private static boolean fresco(File arquivo) {
        return arquivo.exists()
                && arquivo.length() > 500
                && (System.currentTimeMillis() - arquivo.lastModified()) < VALIDADE_MS;
    }

    /** Evita gravar página de erro ou resposta truncada. */
    private static boolean valido(String texto, boolean catalogo) {
        if (texto == null || texto.length() < 500) {
            return false;
        }
        if (catalogo) {
            int ocorrencias = 0;
            int de = 0;
            while (true) {
                int achou = texto.indexOf("canal:", de);
                if (achou < 0) {
                    break;
                }
                ocorrencias++;
                de = achou + 6;
                if (ocorrencias >= 5) {
                    return true;
                }
            }
            return false;
        }
        return texto.contains("#EXTM3U") && texto.contains("#EXTINF");
    }

    /** Também usado pelo ListaRede para o "Baixar pela TV". */
    static String baixar(String endereco) {
        HttpURLConnection conexao = null;
        try {
            URL url = new URL(endereco + (endereco.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis());
            conexao = (HttpURLConnection) url.openConnection();
            conexao.setConnectTimeout(7000);
            conexao.setReadTimeout(20000);
            conexao.setInstanceFollowRedirects(true);
            conexao.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV)");
            conexao.setRequestProperty("Cache-Control", "no-cache");
            conexao.setRequestProperty("Accept", "*/*");

            int codigo = conexao.getResponseCode();
            if (codigo != HttpURLConnection.HTTP_OK) {
                android.util.Log.w("CatalogoRemoto", "HTTP " + codigo + " em " + endereco);
                return null;
            }

            try (InputStream entrada = conexao.getInputStream()) {
                ByteArrayOutputStream saida = new ByteArrayOutputStream(256 * 1024);
                byte[] bloco = new byte[16 * 1024];
                int lidos;
                while ((lidos = entrada.read(bloco)) > 0) {
                    saida.write(bloco, 0, lidos);
                    if (saida.size() > LIMITE_BYTES) {
                        return null;
                    }
                }
                return new String(saida.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            android.util.Log.w("CatalogoRemoto", "falhou ao baixar " + endereco + ": " + e);
            return null;
        } finally {
            if (conexao != null) {
                conexao.disconnect();
            }
        }
    }

    private static String ler(File arquivo) {
        if (arquivo == null || !arquivo.exists()) {
            return null;
        }
        try (InputStream entrada = new FileInputStream(arquivo)) {
            ByteArrayOutputStream saida = new ByteArrayOutputStream((int) arquivo.length());
            byte[] bloco = new byte[16 * 1024];
            int lidos;
            while ((lidos = entrada.read(bloco)) > 0) {
                saida.write(bloco, 0, lidos);
            }
            return new String(saida.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static void gravar(File arquivo, String texto) {
        try (FileOutputStream saida = new FileOutputStream(arquivo)) {
            saida.write(texto.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            // cache é conveniência: se não der para gravar, o app segue com o texto em memória
        }
    }
}
