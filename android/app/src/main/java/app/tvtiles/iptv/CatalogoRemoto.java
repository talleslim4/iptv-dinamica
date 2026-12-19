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

    public static List<Channel> carregarFilmes(Context contexto) {
        List<Channel> filmes = new ArrayList<>();
        String[] letras = {"A","B","C","D","E","F","G","H","I","J","K","L","M","N","O","P","Q","R","S","T","U","V","W","X","Y","Z"};
        for (String letra : letras) {
            String url = URL_FILMES_BASE + "filmes-" + letra + ".txt?v=" + System.currentTimeMillis();
            String texto = baixar(url);
            if (texto == null || texto.length() < 80) continue;
            List<CatalogoFilmesSaimo.Filme> lista = CatalogoFilmesSaimo.parse(texto);
            for (CatalogoFilmesSaimo.Filme f : lista) {
                String titulo = f.titulo;
                if (f.ano != null && !f.ano.isEmpty()) titulo = titulo + " (" + f.ano + ")";
                filmes.add(new Channel(titulo, null, "Filmes", f.fontes));
            }
        }
        android.util.Log.i("CatalogoRemoto", "filmes carregados: " + filmes.size());
        return filmes;
    }

    private static String carregarFonte(Context contexto, int indice) {
        File cache = arquivoCache(contexto, indice);

        if (cache != null && fresco(cache)) {
            String texto = ler(cache);
            if (valido(texto, FONTES[indice].catalogo)) {
                return texto;
            }
        }

        String baixado = baixar(FONTES[indice].url);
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
