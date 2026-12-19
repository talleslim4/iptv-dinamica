package app.tvtiles.iptv;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ponte HTTP local para o player do Android 4.4.
 *
 * O MediaPlayer do 4.4 usa um HTTPS próprio (chromium do sistema, 2013) que não
 * fecha conexão com os servidores de hoje — todo stream https:// falhava com
 * "SSL handshake failed". O player passa a pedir http://127.0.0.1:PORTA/p?u=…
 * e esta ponte busca o endereço real pelo HttpURLConnection do app, que usa o
 * Conscrypt (ver Tls12). Playlists .m3u8 são reescritas para que sub-playlists,
 * segmentos, chaves e legendas também passem por aqui.
 *
 * Só escuta em 127.0.0.1: nada fora da TV alcança.
 */
final class ProxyHls {

    private static final String TAG = "ProxyHls";
    private static final int LIMITE_PLAYLIST = 4 * 1024 * 1024;
    private static final Pattern URI_ATRIBUTO = Pattern.compile("URI=\"([^\"]+)\"");

    private static ServerSocket servidor;
    private static int porta;
    private static final ExecutorService trabalho = Executors.newCachedThreadPool();

    // ---- leitura antecipada: baixa os próximos segmentos enquanto o player toca
    /** Quantos segmentos à frente baixar (em paralelo). */
    private static final int A_FRENTE = 2;
    /** Segmentos guardados em memória (a TV tem pouca RAM). */
    private static final int MAX_GUARDADOS = 4;
    private static final ExecutorService antecipa = Executors.newFixedThreadPool(A_FRENTE);
    /** url do segmento -> download (em andamento ou pronto). Ordem de inserção. */
    private static final Map<String, Future<byte[]>> guardados = new LinkedHashMap<>();
    /** url do segmento -> próximos segmentos da mesma playlist. */
    private static final Map<String, String[]> seguintes = new ConcurrentHashMap<>();
    private static volatile String refererAtual;
    private static final boolean ANTECIPAR_INICIO = true;
    /** Playlists de mídia já vistas neste canal (o início só é antecipado uma vez). */
    private static final java.util.Set<String> playlistsVistas =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static volatile String agenteAtual;

    private ProxyHls() {
    }

    /** Endereço que o player deve abrir: https passa pela ponte, http vai direto. */
    static synchronized String envolver(String url, String referer, String agente) {
        if (url == null || !url.regionMatches(true, 0, "http", 0, 4)) {
            return url;
        }
        // Novo canal: zera o que foi medido no anterior.
        fpsMedido = -1;
        semVarianteBoa = null;
        playlistsVistas.clear();
        if (!iniciar()) {
            return url;
        }
        return endereco(url, referer, agente);
    }

    private static String endereco(String url, String referer, String agente) {
        StringBuilder s = new StringBuilder("http://127.0.0.1:").append(porta).append("/p?u=").append(cod(url));
        if (referer != null && !referer.isEmpty()) {
            s.append("&r=").append(cod(referer));
        }
        if (agente != null && !agente.isEmpty()) {
            s.append("&a=").append(cod(agente));
        }
        return s.toString();
    }

    private static boolean iniciar() {
        if (servidor != null && !servidor.isClosed()) {
            return true;
        }
        try {
            servidor = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            porta = servidor.getLocalPort();
            final ServerSocket s = servidor;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (!s.isClosed()) {
                        try {
                            final Socket cliente = s.accept();
                            trabalho.execute(new Runnable() {
                                @Override
                                public void run() {
                                    atender(cliente);
                                }
                            });
                        } catch (Exception e) {
                            if (!s.isClosed()) {
                                Log.w(TAG, "accept", e);
                            }
                        }
                    }
                }
            }, "ProxyHls");
            t.setDaemon(true);
            t.start();
            Log.i(TAG, "ponte em 127.0.0.1:" + porta);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "não consegui abrir a ponte", e);
            servidor = null;
            return false;
        }
    }

    // ------------------------------------------------------------------ pedido

    private static void atender(Socket cliente) {
        HttpURLConnection conexao = null;
        String resumo = "?";
        long inicio = System.currentTimeMillis();
        long enviados = 0;
        try {
            cliente.setSoTimeout(30000);
            InputStream entrada = cliente.getInputStream();
            OutputStream saida = cliente.getOutputStream();

            String linha = lerLinha(entrada);
            if (linha == null) {
                return;
            }
            String[] partes = linha.split(" ");
            String caminho = partes.length > 1 ? partes[1] : "";
            String range = null;
            String cab;
            while ((cab = lerLinha(entrada)) != null && !cab.isEmpty()) {
                if (cab.regionMatches(true, 0, "Range:", 0, 6)) {
                    range = cab.substring(6).trim();
                }
            }

            String url = parametro(caminho, "u");
            resumo = partes[0] + " " + (url == null ? caminho : arquivo(url)) + (range != null ? " [" + range + "]" : "");
            String referer = parametro(caminho, "r");
            String agente = parametro(caminho, "a");
            if (url == null) {
                responderErro(saida, 400);
                return;
            }

            if (range == null && !url.toLowerCase().contains(".m3u8")) {
                antecipar(url);
                byte[] pronto = pegarGuardado(url);
                if (pronto != null) {
                    escreverCabecalho(saida, 200, "video/mp2t", pronto.length, null);
                    saida.write(pronto);
                    saida.flush();
                    enviados = pronto.length;
                    Log.d(TAG, resumo + " -> antecipado " + enviados + "B " + (System.currentTimeMillis() - inicio) + "ms");
                    return;
                }
            }

            conexao = abrir(url, referer, agente, range);
            int codigo = conexao.getResponseCode();
            if (codigo >= 400) {
                Log.w(TAG, "HTTP " + codigo + " em " + host(url));
                responderErro(saida, codigo);
                return;
            }

            String tipo = conexao.getContentType();
            String urlFinal = conexao.getURL().toString(); // depois de redirecionar
            boolean playlist = (tipo != null && tipo.toLowerCase().contains("mpegurl"))
                    || urlFinal.toLowerCase().contains(".m3u8") || url.toLowerCase().contains(".m3u8");

            InputStream corpo = conexao.getInputStream();
            if (playlist) {
                String texto = lerTudo(corpo);
                if (texto.startsWith("#EXTM3U")) {
                    if (texto.contains("#EXT-X-STREAM-INF")) {
                        texto = escolherVariante(texto);
                    } else {
                        anotarSequencia(texto, urlFinal, referer, agente);
                    }
                    byte[] reescrito = reescrever(texto, urlFinal, referer, agente)
                            .getBytes(StandardCharsets.UTF_8);
                    escreverCabecalho(saida, 200, "application/vnd.apple.mpegurl", reescrito.length, null);
                    saida.write(reescrito);
                    saida.flush();
                    Log.d(TAG, resumo + " -> playlist " + reescrito.length + "B " + (System.currentTimeMillis() - inicio) + "ms");
                    return;
                }
                // Disse que era playlist mas não é: entrega como veio.
                byte[] bruto = texto.getBytes(StandardCharsets.ISO_8859_1);
                escreverCabecalho(saida, codigo, tipo, bruto.length, null);
                saida.write(bruto);
                saida.flush();
                return;
            }

            long tamanho = conexao.getContentLength();
            escreverCabecalho(saida, codigo, tipo, tamanho, conexao.getHeaderField("Content-Range"));
            byte[] bloco = new byte[32 * 1024];
            byte[] amostra = fpsMedido < 0 ? new byte[512 * 1024] : null;
            int naAmostra = 0;
            int n;
            while ((n = corpo.read(bloco)) > 0) {
                saida.write(bloco, 0, n);
                enviados += n;
                if (amostra != null && naAmostra < amostra.length) {
                    int cabe = Math.min(n, amostra.length - naAmostra);
                    System.arraycopy(bloco, 0, amostra, naAmostra, cabe);
                    naAmostra += cabe;
                    if (naAmostra == amostra.length) {
                        medirFps(amostra, naAmostra);
                        amostra = null;
                    }
                }
            }
            if (amostra != null && naAmostra > 0) {
                medirFps(amostra, naAmostra);
            }
            saida.flush();
            registrarVelocidade(enviados, System.currentTimeMillis() - inicio);
            Log.d(TAG, resumo + " -> " + codigo + " " + enviados + "B " + (System.currentTimeMillis() - inicio) + "ms");
        } catch (Exception e) {
            // player fechou a conexão, rede caiu, etc.: a falha aparece para o player normalmente
            Log.d(TAG, resumo + " falhou após " + enviados + "B " + (System.currentTimeMillis() - inicio) + "ms: " + e);
        } finally {
            if (conexao != null) {
                conexao.disconnect();
            }
            try {
                cliente.close();
            } catch (Exception ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ antecipação

    private static HttpURLConnection abrir(String url, String referer, String agente, String range) throws Exception {
        HttpURLConnection conexao = (HttpURLConnection) new URL(url).openConnection();
        conexao.setConnectTimeout(8000);
        conexao.setReadTimeout(20000);
        conexao.setInstanceFollowRedirects(true);
        conexao.setRequestProperty("User-Agent", agente != null ? agente
                : "Mozilla/5.0 (Linux; Android 9; Android TV) AppleWebKit/537.36 Chrome/120 Safari/537.36");
        if (referer != null) {
            conexao.setRequestProperty("Referer", referer);
        }
        if (range != null) {
            conexao.setRequestProperty("Range", range);
        }
        conexao.setRequestProperty("Accept-Encoding", "identity");
        return conexao;
    }

    /** Guarda, para cada segmento da playlist, quais vêm depois dele. */
    private static void anotarSequencia(String texto, String base, String referer, String agente) {
        try {
            URL baseUrl = new URL(base);
            java.util.List<String> segs = new java.util.ArrayList<>();
            for (String linha : texto.split("\r?\n")) {
                String l = linha.trim();
                if (!l.isEmpty() && !l.startsWith("#")) {
                    segs.add(new URL(baseUrl, l).toString());
                }
            }
            if (seguintes.size() > 2000) {
                seguintes.clear();
            }
            for (int i = 0; i < segs.size(); i++) {
                int fim = Math.min(segs.size(), i + 1 + A_FRENTE);
                seguintes.put(segs.get(i), segs.subList(i + 1, fim).toArray(new String[0]));
            }
            refererAtual = referer;
            agenteAtual = agente;
            // Primeira vez que vemos esta playlist ao vivo: o player do 4.4
            // começa 3 segmentos antes do fim e baixa um por vez. Puxa esses já,
            // em paralelo, para a imagem aparecer antes.
            if (ANTECIPAR_INICIO && !texto.contains("#EXT-X-ENDLIST") && segs.size() >= 3
                    && playlistsVistas.add(base) && playlistsVistas.size() < 50) {
                int primeiro = segs.size() - 3;
                synchronized (guardados) {
                    for (int i = primeiro; i < primeiro + A_FRENTE && i < segs.size(); i++) {
                        final String seg = segs.get(i);
                        if (guardados.containsKey(seg)) {
                            continue;
                        }
                        guardados.put(seg, antecipa.submit(new Callable<byte[]>() {
                            @Override
                            public byte[] call() throws Exception {
                                return baixarInteiro(seg, referer, agente);
                            }
                        }));
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** O player pediu este segmento: começa a baixar os próximos. */
    private static void antecipar(String url) {
        String[] proximos = seguintes.get(url);
        if (proximos == null) {
            return;
        }
        final String referer = refererAtual;
        final String agente = agenteAtual;
        synchronized (guardados) {
            for (final String prox : proximos) {
                if (guardados.containsKey(prox)) {
                    continue;
                }
                guardados.put(prox, antecipa.submit(new Callable<byte[]>() {
                    @Override
                    public byte[] call() throws Exception {
                        return baixarInteiro(prox, referer, agente);
                    }
                }));
            }
            Iterator<Map.Entry<String, Future<byte[]>>> it = guardados.entrySet().iterator();
            while (guardados.size() > MAX_GUARDADOS && it.hasNext()) {
                Map.Entry<String, Future<byte[]>> velho = it.next();
                if (velho.getKey().equals(url)) {
                    continue;
                }
                velho.getValue().cancel(true);
                it.remove();
            }
        }
    }

    /** Segmento já baixado (ou baixando) antes: espera terminar e entrega. */
    private static byte[] pegarGuardado(String url) {
        Future<byte[]> f;
        synchronized (guardados) {
            f = guardados.remove(url);
        }
        if (f == null) {
            return null;
        }
        try {
            return f.get(25, TimeUnit.SECONDS);
        } catch (Exception e) {
            f.cancel(true);
            return null; // falhou: o pedido segue pelo caminho normal
        }
    }

    private static byte[] baixarInteiro(String url, String referer, String agente) throws Exception {
        long inicio = System.currentTimeMillis();
        HttpURLConnection c = abrir(url, referer, agente, null);
        try {
            if (c.getResponseCode() != 200) {
                throw new java.io.IOException("HTTP " + c.getResponseCode());
            }
            InputStream in = c.getInputStream();
            int tam = c.getContentLength();
            ByteArrayOutputStream b = new ByteArrayOutputStream(tam > 0 ? tam : 512 * 1024);
            byte[] bloco = new byte[32 * 1024];
            int n;
            while ((n = in.read(bloco)) > 0) {
                b.write(bloco, 0, n);
                if (b.size() > 16 * 1024 * 1024) {
                    throw new java.io.IOException("segmento grande demais");
                }
            }
            registrarVelocidade(b.size(), System.currentTimeMillis() - inicio);
            byte[] tudo = b.toByteArray();
            medirFps(tudo, tudo.length);
            return tudo;
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ compatibilidade

    /** Quadros por segundo medidos no vídeo do canal atual (-1 = ainda não). */
    private static volatile double fpsMedido = -1;
    /** Playlist mestre sem nenhuma variante que esta TV toque. */
    private static volatile String semVarianteBoa;

    /** Por que o canal atual não serve nesta TV, ou null se serve (ou não se sabe ainda). */
    static String incompatibilidadeAtual() {
        if (semVarianteBoa != null && !"ok".equals(semVarianteBoa)) {
            return semVarianteBoa;
        }
        double fps = fpsMedido;
        if (fps > FPS_MAX) {
            return Math.round(fps) + " fps";
        }
        return null;
    }

    /**
     * Para uma playlist: "ok" se tem ao menos uma variante que esta TV toca
     * (H.264, até 30 fps declarados) ou se não declara nada; senão o motivo.
     */
    static String motivoIncompativel(String texto) {
        boolean temVariante = false;
        boolean soCodecRuim = true;
        for (String linha : texto.split("\r?\n")) {
            String l = linha.trim();
            if (!l.startsWith("#EXT-X-STREAM-INF")) {
                continue;
            }
            temVariante = true;
            Variante v = new Variante(l);
            if (v.soAudio) {
                continue;
            }
            if (v.codecTocavel()) {
                soCodecRuim = false;
            }
            if (v.tocavel()) {
                return "ok";
            }
        }
        if (!temVariante) {
            return "ok"; // playlist de mídia: só dá para saber tocando
        }
        return soCodecRuim ? "H.265" : "60 fps";
    }

    /** Uma linha #EXT-X-STREAM-INF já lida. */
    private static final class Variante {
        final String codecs;
        final int largura;
        final int altura;
        final double fps;
        final long banda;
        final boolean soAudio;

        Variante(String l) {
            Matcher c = CODECS.matcher(l);
            codecs = c.find() ? c.group(1).toLowerCase() : "";
            Matcher r = RESOLUCAO_WH.matcher(l);
            boolean temRes = r.find();
            largura = temRes ? Integer.parseInt(r.group(1)) : 0;
            altura = temRes ? Integer.parseInt(r.group(2)) : 0;
            Matcher q = QUADROS.matcher(l);
            fps = q.find() ? Double.parseDouble(q.group(1)) : 0;
            Matcher b = BANDA.matcher(l);
            banda = b.find() ? Long.parseLong(b.group(1)) : 0;
            soAudio = !codecs.isEmpty() && Capacidade.mimeDoVideo(codecs) == null && !temRes;
        }

        /** O codec (sem olhar fps) toca aqui? Nas regras fixas, só H.264. */
        boolean codecTocavel() {
            return Capacidade.decodifica(codecs, 0, 0, 0);
        }

        /** Codec, resolução e fps tocam aqui? */
        boolean tocavel() {
            if (!Capacidade.decodifica(codecs, largura, altura, fps)) {
                return false;
            }
            return fps <= FPS_MAX;
        }
    }

    /**
     * Mede os quadros por segundo pelo carimbo de tempo (DTS/PTS) dos pacotes
     * de vídeo do MPEG-TS. Precisa de uns 8 quadros; com menos, não conclui.
     */
    private static void medirFps(byte[] d, int len) {
        if (fpsMedido >= 0) {
            return;
        }
        int ini = -1;
        for (int i = 0; i + 188 * 2 < len && i < 188 * 4; i++) {
            if (d[i] == 0x47 && d[i + 188] == 0x47 && d[i + 376] == 0x47) {
                ini = i;
                break;
            }
        }
        if (ini < 0) {
            return; // não é MPEG-TS
        }
        long[] tempos = new long[256];
        int qt = 0;
        for (int p = ini; p + 188 <= len && qt < tempos.length; p += 188) {
            if (d[p] != 0x47 || (d[p + 1] & 0x40) == 0) {
                continue;
            }
            int afc = (d[p + 3] >> 4) & 3;
            if (afc == 2 || afc == 0) {
                continue;
            }
            int s = p + 4;
            if (afc == 3) {
                s += 1 + (d[p + 4] & 0xff);
            }
            if (s + 19 > p + 188) {
                continue;
            }
            if (d[s] != 0 || d[s + 1] != 0 || d[s + 2] != 1 || (d[s + 3] & 0xF0) != 0xE0) {
                continue; // não é PES de vídeo
            }
            int flags = (d[s + 7] >> 6) & 3;
            if (flags < 2) {
                continue;
            }
            int at = flags == 3 ? s + 14 : s + 9; // DTS (em ordem) se houver
            long t = (((long) (d[at] >> 1) & 7) << 30)
                    | ((long) (d[at + 1] & 0xff) << 22)
                    | ((long) ((d[at + 2] & 0xff) >> 1) << 15)
                    | ((long) (d[at + 3] & 0xff) << 7)
                    | ((d[at + 4] & 0xff) >> 1);
            tempos[qt++] = t;
        }
        if (qt < 8) {
            return;
        }
        java.util.Arrays.sort(tempos, 0, qt);
        long[] dif = new long[qt - 1];
        int nd = 0;
        for (int i = 1; i < qt; i++) {
            long x = tempos[i] - tempos[i - 1];
            if (x > 0 && x < 90000) {
                dif[nd++] = x;
            }
        }
        if (nd < 6) {
            return;
        }
        java.util.Arrays.sort(dif, 0, nd);
        double fps = 90000.0 / dif[nd / 2];
        fpsMedido = fps;
        Log.d(TAG, "vídeo a ~" + Math.round(fps) + " fps");
    }

    /**
     * Quadros por segundo que o aparelho mostra sem engasgar. Amlogic com Android 5+
     * (ex.: TV box S805) manda o vídeo do decodificador por hardware direto para a
     * camada de vídeo, sem passar pela GPU: 60 fps H.264 até 720p/1080p tocam lisos.
     * Nos demais (o stick Android 4.4 mostrava ~20 fps) o teto segue 30.
     */
    static final double FPS_MAX = Capacidade.fpsMaximo(camadaDeVideoAmlogic());

    private static boolean camadaDeVideoAmlogic() {
        return android.os.Build.VERSION.SDK_INT >= 21
                && new java.io.File("/sys/class/video/fps_info").exists();
    }

    private static final Pattern BANDA = Pattern.compile("BANDWIDTH=([0-9]+)");
    private static final Pattern CODECS = Pattern.compile("CODECS=\"([^\"]*)\"");
    private static final Pattern QUADROS = Pattern.compile("FRAME-RATE=([0-9.]+)");
    private static final Pattern RESOLUCAO_WH = Pattern.compile("RESOLUTION=([0-9]+)x([0-9]+)");

    /** Altura da tela (720 nesta TV); vídeo até aqui a GPU compõe sem travar. */
    private static int alturaTela() {
        android.util.DisplayMetrics m = android.content.res.Resources.getSystem().getDisplayMetrics();
        int altura = Math.min(m.widthPixels, m.heightPixels);
        return Math.max(altura, 576);
    }

    /** Velocidade de download medida pela própria ponte (bits/s); 0 = ainda não medida. */
    private static volatile long bpsMedido;
    /**
     * Até medir, supõe uma rede modesta. Na TV box Amlogic (Wi-Fi faz ~6-7 Mbps)
     * 4 Mbps já abre o primeiro canal em 720p em vez de 480p.
     */
    private static final long BPS_INICIAL = Capacidade.PELO_HARDWARE ? 8000000L
            : camadaDeVideoAmlogic() ? 4000000L : 2000000L;

    /** Atualiza a média com um download real (só conta arquivos grandes o bastante). */
    private static void registrarVelocidade(long bytes, long ms) {
        if (bytes < 150 * 1024 || ms <= 0) {
            return;
        }
        long bps = bytes * 8L * 1000L / ms;
        long atual = bpsMedido;
        bpsMedido = atual == 0 ? bps : (atual * 7 + bps * 3) / 10;
    }

    /** Bitrate máximo de vídeo que a rede aguenta com folga. */
    private static long tetoBanda() {
        long medido = bpsMedido;
        return medido > 0 ? medido * 7 / 10 : BPS_INICIAL;
    }

    /**
     * Deixa na playlist mestre só uma variante que este aparelho consegue tocar,
     * para qualquer canal: descarta H.265/HEVC e AV1/VP9 (o player do 4.4 só
     * decodifica H.264), descarta variante só de áudio e fica com a de maior
     * qualidade que cabe na velocidade medida da rede (ou a menor, se nenhuma
     * couber). O player do 4.4 escolhe mal sozinho e trava trocando de qualidade.
     */
    static String escolherVariante(String texto) {
        String[] linhas = texto.split("\r?\n");
        long teto = tetoBanda();
        int melhor = -1;
        long bandaMelhor = -1;
        int menor = -1;
        long bandaMenor = Long.MAX_VALUE;
        for (int i = 0; i < linhas.length; i++) {
            String l = linhas[i].trim();
            if (!l.startsWith("#EXT-X-STREAM-INF")) {
                continue;
            }
            Variante v = new Variante(l);
            if (v.soAudio || !v.codecTocavel()) {
                continue;
            }
            long banda = v.banda;
            if (banda < bandaMenor) {
                bandaMenor = banda;
                menor = i;
            }
            // Regras fixas (Android 5.1-): acima da altura da tela a GPU não dá conta de
            // reduzir cada quadro, e na TV box S805 1080p60 (~6,7 Mbps) travava no Wi-Fi
            // 2,4 GHz porque o player do 5.1 não troca de qualidade no meio.
            // Android 6+: até a resolução física do painel (2160p numa TV 4K), se o
            // decodificador de hardware der conta (Capacidade.decodifica).
            int alturaMax = Capacidade.alturaMaxima(alturaTela());
            boolean cabeNaTela = (v.altura == 0 || v.altura <= alturaMax) && v.tocavel();
            if (cabeNaTela && banda <= teto && banda > bandaMelhor) {
                bandaMelhor = banda;
                melhor = i;
            }
        }
        int escolhida = melhor >= 0 ? melhor : menor;
        if (escolhida < 0) {
            semVarianteBoa = motivoIncompativel(texto);
            Log.d(TAG, "nenhuma variante compatível: " + semVarianteBoa);
            return texto; // deixa o player tentar; a fonte cai para a próxima
        }
        StringBuilder out = new StringBuilder();
        boolean pularUri = false;
        for (int i = 0; i < linhas.length; i++) {
            String l = linhas[i].trim();
            if (l.startsWith("#EXT-X-I-FRAME-STREAM-INF")) {
                continue; // o 4.4 não usa
            }
            if (l.startsWith("#EXT-X-STREAM-INF")) {
                pularUri = i != escolhida;
                if (!pularUri) {
                    out.append(l).append('\n');
                }
                continue;
            }
            if (pularUri && !l.isEmpty() && !l.startsWith("#")) {
                pularUri = false;
                continue;
            }
            out.append(l).append('\n');
        }
        Log.d(TAG, "rede ~" + (teto * 10 / 7 / 1000) + " kbps; variante: " + linhas[escolhida]);
        return out.toString();
    }

    /** Troca todo endereço da playlist por um absoluto; https passa pela ponte. */
    private static String reescrever(String texto, String base, String referer, String agente) throws Exception {
        URL baseUrl = new URL(base);
        StringBuilder out = new StringBuilder(texto.length() + 1024);
        for (String linha : texto.split("\r?\n")) {
            String l = linha.trim();
            if (l.isEmpty()) {
                out.append('\n');
                continue;
            }
            if (l.startsWith("#")) {
                Matcher m = URI_ATRIBUTO.matcher(l);
                StringBuffer sb = new StringBuffer();
                while (m.find()) {
                    String novo = alvo(baseUrl, m.group(1), referer, agente);
                    m.appendReplacement(sb, Matcher.quoteReplacement("URI=\"" + novo + "\""));
                }
                m.appendTail(sb);
                out.append(sb).append('\n');
            } else {
                out.append(alvo(baseUrl, l, referer, agente)).append('\n');
            }
        }
        return out.toString();
    }

    private static String alvo(URL base, String ref, String referer, String agente) {
        try {
            String absoluto = new URL(base, ref).toString();
            if (absoluto.regionMatches(true, 0, "https://", 0, 8)) {
                return endereco(absoluto, referer, agente);
            }
            return absoluto;
        } catch (Exception e) {
            return ref;
        }
    }

    // ------------------------------------------------------------------ utilidades

    private static void escreverCabecalho(OutputStream saida, int codigo, String tipo, long tamanho,
                                          String contentRange) throws Exception {
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(codigo).append(codigo == 206 ? " Partial Content" : " OK").append("\r\n");
        if (tipo != null) {
            h.append("Content-Type: ").append(tipo).append("\r\n");
        }
        if (tamanho >= 0) {
            h.append("Content-Length: ").append(tamanho).append("\r\n");
        }
        if (contentRange != null) {
            h.append("Content-Range: ").append(contentRange).append("\r\n");
        }
        h.append("Connection: close\r\n\r\n");
        saida.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));
    }

    private static void responderErro(OutputStream saida, int codigo) {
        try {
            saida.write(("HTTP/1.1 " + codigo + " Erro\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            saida.flush();
        } catch (Exception ignored) {
        }
    }

    private static String parametro(String caminho, String nome) {
        int q = caminho.indexOf('?');
        if (q < 0) {
            return null;
        }
        for (String par : caminho.substring(q + 1).split("&")) {
            int igual = par.indexOf('=');
            if (igual > 0 && par.substring(0, igual).equals(nome)) {
                try {
                    return URLDecoder.decode(par.substring(igual + 1), "UTF-8");
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String cod(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String arquivo(String url) {
        int q = url.indexOf('?');
        String sem = q > 0 ? url.substring(0, q) : url;
        int b = sem.lastIndexOf('/');
        return b >= 0 ? sem.substring(b + 1) : sem;
    }

    private static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return "?";
        }
    }

    private static String lerLinha(InputStream entrada) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(128);
        int c;
        while ((c = entrada.read()) != -1) {
            if (c == '\n') {
                break;
            }
            if (c != '\r') {
                b.write(c);
            }
            if (b.size() > 16384) {
                break;
            }
        }
        if (c == -1 && b.size() == 0) {
            return null;
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static String lerTudo(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream(16 * 1024);
        byte[] bloco = new byte[16 * 1024];
        int n;
        while ((n = in.read(bloco)) > 0) {
            b.write(bloco, 0, n);
            if (b.size() > LIMITE_PLAYLIST) {
                break;
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
