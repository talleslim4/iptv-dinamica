package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.os.Build;
import android.os.StatFs;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Módulo de downloads para assistir offline: filmes, episódios de série
 * (um a um ou a temporada inteira) e episódios de novelinha (um ou todos).
 *
 * Como funciona:
 *  - fila persistente em downloads/indice.json, um download por vez;
 *  - arquivo direto (MP4/MKV/...): baixa com Range e retoma de onde parou;
 *  - HLS (.m3u8) de VOD sem criptografia: baixa os segmentos da melhor
 *    variante até 1080p e junta tudo num arquivo só (.ts ou .mp4);
 *  - fontes são tentadas na ordem (a mesma do player); página da RedeFlix
 *    é resolvida na hora, porque o link assinado expira;
 *  - novelinha guarda só id+episódio e resolve a URL quando chega a vez
 *    dela na fila (a lista de episódios pode mudar até lá);
 *  - legendas VTT (novelinhas de IA) baixam junto e tocam offline.
 *
 * Os arquivos ficam na pasta do app (getExternalFilesDir/downloads, sem
 * pedir permissão) e somem se o app for desinstalado. O DownloadService
 * mantém o processo vivo com notificação enquanto a fila anda.
 */
final class Downloads {

    static final int FILA = 0;
    static final int BAIXANDO = 1;
    static final int PAUSADO = 2;
    static final int CONCLUIDO = 3;
    static final int ERRO = 4;

    static final String TIPO_FILME = "filme";
    static final String TIPO_SERIE = "serie";
    static final String TIPO_NOVELINHA = "novelinha";

    private static final String TAG = "Downloads";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final int BUFFER = 64 * 1024;

    static final class Legenda {
        String lang = "";
        String label = "";
        String url = "";
        String arquivo = ""; // nome do .vtt local, quando baixado
    }

    static final class Item {
        String chave;                 // identidade única (filme/serie/novelinha + versão)
        String tipo = TIPO_FILME;
        String titulo = "";
        String rotulo = "";           // "T2 · Episódio 4", "Dublado", "Ep. 12 de 60"
        String capa = "";
        String chaveContinuar = "";   // nome na lista, p/ Continuar assistindo
        String versao = "";           // dub/leg (filme e série)
        final List<String> urls = new ArrayList<>();
        final List<String> referers = new ArrayList<>();
        final List<String> agentes = new ArrayList<>();
        final List<Legenda> legendas = new ArrayList<>();
        // Novelinha: resolve a URL só na hora de baixar.
        String novelinhaId = "";
        int episodio;
        int totalEp;
        boolean dublada = true;
        // Estado
        volatile int estado = FILA;
        volatile long baixados;
        volatile long total;          // 0 = desconhecido (estimado no HLS)
        volatile long velocidade;     // bytes/s, média móvel
        String erro = "";
        String arquivo = "";          // nome final dentro da pasta de downloads
        long criado;
        long concluidoEm;
        // Retomada HLS: segmentos já gravados e bytes confirmados deles.
        int segFeitos;
        int segTotal;
        long bytesConfirmados;
        volatile boolean pausarPedido;
        volatile boolean excluirPedido;
        volatile HttpURLConnection conexaoAtual;
    }

    private Downloads() {
    }

    // ---------------------------------------------------------------- chaves

    static String chaveFilme(String nome, String versao) {
        return "filme|" + nome + "|" + versao;
    }

    static String chaveSerie(String titulo, int temporada, int episodio, String versao) {
        return "serie|" + titulo + "|T" + temporada + "E" + episodio + "|" + versao;
    }

    static String chaveNovelinha(String id, int episodio) {
        return "novelinha|" + id + "|" + episodio;
    }

    // ------------------------------------------------------------- armazenamento

    private static Context app;
    private static final List<Item> itens = new ArrayList<>();
    private static boolean carregado;
    private static Thread trabalhador;

    static synchronized File pasta(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        File pasta = new File(base, "downloads");
        if (!pasta.exists()) pasta.mkdirs();
        return pasta;
    }

    private static synchronized void garantirCarregado(Context ctx) {
        if (app == null) app = ctx.getApplicationContext();
        if (carregado) return;
        carregado = true;
        File indice = new File(pasta(app), "indice.json");
        if (!indice.exists()) return;
        try {
            String texto = lerTexto(indice);
            JSONArray arr = new JSONArray(texto);
            for (int i = 0; i < arr.length(); i++) {
                Item item = deJson(arr.optJSONObject(i));
                if (item == null) continue;
                // Processo morreu no meio: volta para a fila e retoma do arquivo.
                if (item.estado == BAIXANDO) item.estado = FILA;
                if (item.estado == CONCLUIDO && !arquivoDe(item).exists()) {
                    item.estado = ERRO;
                    item.erro = "Arquivo não encontrado no aparelho";
                }
                itens.add(item);
            }
        } catch (Exception e) {
            Log.w(TAG, "índice ilegível, começando vazio: " + e);
        }
    }

    private static synchronized void salvar() {
        if (app == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (Item item : itens) arr.put(paraJson(item));
            File pasta = pasta(app);
            File tmp = new File(pasta, "indice.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
            File indice = new File(pasta, "indice.json");
            if (indice.exists()) indice.delete();
            if (!tmp.renameTo(indice)) tmp.delete();
        } catch (Exception e) {
            Log.w(TAG, "não consegui salvar o índice: " + e);
        }
    }

    private static JSONObject paraJson(Item it) throws Exception {
        JSONObject o = new JSONObject();
        o.put("chave", it.chave);
        o.put("tipo", it.tipo);
        o.put("titulo", it.titulo);
        o.put("rotulo", it.rotulo);
        o.put("capa", it.capa);
        o.put("chaveContinuar", it.chaveContinuar);
        o.put("versao", it.versao);
        o.put("urls", new JSONArray(it.urls));
        o.put("referers", new JSONArray(it.referers));
        o.put("agentes", new JSONArray(it.agentes));
        JSONArray legs = new JSONArray();
        for (Legenda l : it.legendas) {
            JSONObject lo = new JSONObject();
            lo.put("lang", l.lang);
            lo.put("label", l.label);
            lo.put("url", l.url);
            lo.put("arquivo", l.arquivo);
            legs.put(lo);
        }
        o.put("legendas", legs);
        o.put("novelinhaId", it.novelinhaId);
        o.put("episodio", it.episodio);
        o.put("totalEp", it.totalEp);
        o.put("dublada", it.dublada);
        o.put("estado", it.estado);
        o.put("baixados", it.baixados);
        o.put("total", it.total);
        o.put("erro", it.erro);
        o.put("arquivo", it.arquivo);
        o.put("criado", it.criado);
        o.put("concluidoEm", it.concluidoEm);
        o.put("segFeitos", it.segFeitos);
        o.put("segTotal", it.segTotal);
        o.put("bytesConfirmados", it.bytesConfirmados);
        return o;
    }

    private static Item deJson(JSONObject o) {
        if (o == null) return null;
        try {
            Item it = new Item();
            it.chave = o.optString("chave", "");
            if (it.chave.isEmpty()) return null;
            it.tipo = o.optString("tipo", TIPO_FILME);
            it.titulo = o.optString("titulo", "");
            it.rotulo = o.optString("rotulo", "");
            it.capa = o.optString("capa", "");
            it.chaveContinuar = o.optString("chaveContinuar", "");
            it.versao = o.optString("versao", "");
            lerLista(o.optJSONArray("urls"), it.urls);
            lerLista(o.optJSONArray("referers"), it.referers);
            lerLista(o.optJSONArray("agentes"), it.agentes);
            JSONArray legs = o.optJSONArray("legendas");
            if (legs != null) {
                for (int i = 0; i < legs.length(); i++) {
                    JSONObject lo = legs.optJSONObject(i);
                    if (lo == null) continue;
                    Legenda l = new Legenda();
                    l.lang = lo.optString("lang", "");
                    l.label = lo.optString("label", "");
                    l.url = lo.optString("url", "");
                    l.arquivo = lo.optString("arquivo", "");
                    it.legendas.add(l);
                }
            }
            it.novelinhaId = o.optString("novelinhaId", "");
            it.episodio = o.optInt("episodio", 0);
            it.totalEp = o.optInt("totalEp", 0);
            it.dublada = o.optBoolean("dublada", true);
            it.estado = o.optInt("estado", FILA);
            it.baixados = o.optLong("baixados", 0);
            it.total = o.optLong("total", 0);
            it.erro = o.optString("erro", "");
            it.arquivo = o.optString("arquivo", "");
            it.criado = o.optLong("criado", 0);
            it.concluidoEm = o.optLong("concluidoEm", 0);
            it.segFeitos = o.optInt("segFeitos", 0);
            it.segTotal = o.optInt("segTotal", 0);
            it.bytesConfirmados = o.optLong("bytesConfirmados", 0);
            return it;
        } catch (Exception e) {
            return null;
        }
    }

    private static void lerLista(JSONArray arr, List<String> destino) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) destino.add(arr.optString(i, ""));
    }

    private static String lerTexto(File arquivo) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader leitor = new BufferedReader(new InputStreamReader(
                new FileInputStream(arquivo), StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = leitor.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ fila

    /** Enfileira (ou retoma, se já existia pausado/com erro). Devolve o item da fila. */
    static synchronized Item enfileirar(Context ctx, Item novo) {
        garantirCarregado(ctx);
        Item existente = porChave(novo.chave);
        if (existente != null) {
            if (existente.estado == PAUSADO || existente.estado == ERRO) {
                existente.estado = FILA;
                existente.erro = "";
                existente.pausarPedido = false;
                salvar();
                garantirTrabalho();
            }
            return existente;
        }
        novo.estado = FILA;
        novo.criado = System.currentTimeMillis();
        itens.add(novo);
        salvar();
        garantirTrabalho();
        return novo;
    }

    static synchronized Item porChave(Context ctx, String chave) {
        garantirCarregado(ctx);
        return porChave(chave);
    }

    private static Item porChave(String chave) {
        for (Item it : itens) if (it.chave.equals(chave)) return it;
        return null;
    }

    static synchronized List<Item> todos(Context ctx) {
        garantirCarregado(ctx);
        return new ArrayList<>(itens);
    }

    static synchronized boolean temTrabalho(Context ctx) {
        garantirCarregado(ctx);
        for (Item it : itens) if (it.estado == FILA || it.estado == BAIXANDO) return true;
        return false;
    }

    static synchronized Item baixandoAgora(Context ctx) {
        garantirCarregado(ctx);
        for (Item it : itens) if (it.estado == BAIXANDO) return it;
        return null;
    }

    /** Quantos episódios desta novelinha já estão no aparelho. */
    static synchronized int concluidosDaNovelinha(Context ctx, String id) {
        garantirCarregado(ctx);
        int n = 0;
        for (Item it : itens) {
            if (TIPO_NOVELINHA.equals(it.tipo) && id.equals(it.novelinhaId)
                    && it.estado == CONCLUIDO) n++;
        }
        return n;
    }

    static void pausar(Context ctx, Item item) {
        synchronized (Downloads.class) {
            garantirCarregado(ctx);
            if (item.estado == FILA) {
                item.estado = PAUSADO;
                salvar();
                return;
            }
            if (item.estado != BAIXANDO) return;
            item.pausarPedido = true;
        }
        HttpURLConnection c = item.conexaoAtual;
        if (c != null) c.disconnect(); // acorda a leitura na hora
    }

    static void retomar(Context ctx, Item item) {
        synchronized (Downloads.class) {
            garantirCarregado(ctx);
            if (item.estado == CONCLUIDO || item.estado == BAIXANDO) return;
            item.estado = FILA;
            item.erro = "";
            item.pausarPedido = false;
            item.excluirPedido = false;
            salvar();
        }
        garantirTrabalho();
    }

    /** Cancela e apaga o arquivo (parcial ou completo). */
    static void excluir(Context ctx, Item item) {
        boolean estavaBaixando;
        synchronized (Downloads.class) {
            garantirCarregado(ctx);
            estavaBaixando = item.estado == BAIXANDO;
            item.excluirPedido = true;
            item.pausarPedido = true;
            if (!estavaBaixando) {
                itens.remove(item);
                apagarArquivos(item);
                salvar();
            }
        }
        if (estavaBaixando) {
            HttpURLConnection c = item.conexaoAtual;
            if (c != null) c.disconnect();
        }
    }

    private static void apagarArquivos(Item item) {
        if (app == null) return;
        File pasta = pasta(app);
        if (!item.arquivo.isEmpty()) {
            new File(pasta, item.arquivo).delete();
            new File(pasta, item.arquivo + ".part").delete();
        }
        for (Legenda l : item.legendas) {
            if (!l.arquivo.isEmpty()) new File(pasta, l.arquivo).delete();
        }
    }

    /** Android 13+: sem a permissão a notificação de progresso não aparece. */
    static void pedirPermissaoNotificacao(Activity atividade) {
        if (Build.VERSION.SDK_INT >= 33
                && atividade.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
            atividade.requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
        }
    }

    /** Na abertura do app: o que ficou na fila volta a andar sozinho. */
    static void retomarPendentes(Context ctx) {
        synchronized (Downloads.class) {
            garantirCarregado(ctx);
        }
        if (temTrabalho(ctx)) garantirTrabalho();
    }

    private static void garantirTrabalho() {
        synchronized (Downloads.class) {
            if (trabalhador == null || !trabalhador.isAlive()) {
                trabalhador = new Thread(Downloads::laco, "downloads");
                trabalhador.setDaemon(true);
                trabalhador.start();
            }
        }
        if (app != null) {
            try {
                Intent servico = new Intent(app, DownloadService.class);
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(servico);
                else app.startService(servico);
            } catch (Exception e) {
                // App em segundo plano: o motor roda no processo mesmo assim.
                Log.i(TAG, "serviço não subiu agora: " + e);
            }
        }
    }

    private static void laco() {
        while (true) {
            Item proximo = null;
            synchronized (Downloads.class) {
                for (Item it : itens) {
                    if (it.estado == FILA) {
                        proximo = it;
                        break;
                    }
                }
                if (proximo == null) return;
                proximo.estado = BAIXANDO;
                proximo.pausarPedido = false;
                proximo.erro = "";
                salvar();
            }
            baixar(proximo);
        }
    }

    // ------------------------------------------------------------------ motor

    private static final class Pausado extends Exception {
    }

    private static final class NaoSuportado extends Exception {
        NaoSuportado(String msg) {
            super(msg);
        }
    }

    private static void baixar(Item item) {
        try {
            prepararFontes(item);
            if (item.urls.isEmpty()) throw new IOException("Sem fonte para baixar");
            Exception ultimo = null;
            for (int i = 0; i < item.urls.size(); i++) {
                String url = item.urls.get(i);
                if (url == null || url.isEmpty()) continue;
                try {
                    baixarDaFonte(item, i);
                    ultimo = null;
                    break;
                } catch (Pausado p) {
                    throw p;
                } catch (NaoSuportado ns) {
                    ultimo = ns;
                    // Formato que não baixa nesta fonte; outra fonte pode ser arquivo.
                    if (item.baixados > 0) break;
                } catch (Exception e) {
                    ultimo = e;
                    Log.i(TAG, item.titulo + " fonte " + (i + 1) + ": " + e);
                    // Já baixou um pedaço: trocar de fonte jogaria o progresso fora.
                    // Fica em erro e "Retomar" tenta a mesma fonte de onde parou.
                    if (item.baixados > 0) break;
                }
            }
            if (ultimo != null) throw ultimo;
            baixarLegendas(item);
            synchronized (Downloads.class) {
                item.estado = CONCLUIDO;
                item.concluidoEm = System.currentTimeMillis();
                item.velocidade = 0;
                if (item.total <= 0) item.total = item.baixados;
                salvar();
            }
            Log.i(TAG, "pronto: " + item.titulo + " " + item.rotulo
                    + " (" + formatarBytes(item.baixados) + ")");
        } catch (Pausado p) {
            synchronized (Downloads.class) {
                if (item.excluirPedido) {
                    itens.remove(item);
                    apagarArquivos(item);
                } else {
                    item.estado = PAUSADO;
                }
                item.velocidade = 0;
                salvar();
            }
        } catch (Exception e) {
            synchronized (Downloads.class) {
                if (item.excluirPedido) {
                    itens.remove(item);
                    apagarArquivos(item);
                } else {
                    item.estado = ERRO;
                    item.erro = mensagem(e);
                }
                item.velocidade = 0;
                salvar();
            }
            Log.w(TAG, "falhou: " + item.titulo + " " + item.rotulo + ": " + e);
        } finally {
            item.conexaoAtual = null;
        }
    }

    /** Novelinha: resolve a URL (e as legendas) só quando chega a vez na fila. */
    private static void prepararFontes(Item item) throws Exception {
        if (!TIPO_NOVELINHA.equals(item.tipo)) return;
        String url = Novelinhas.urlEpisodioComReserva(item.novelinhaId, item.titulo, item.episodio);
        item.urls.clear();
        item.referers.clear();
        item.agentes.clear();
        item.urls.add(url);
        item.referers.add("");
        item.agentes.add("");
        if (Novelinhas.ehIA(item.novelinhaId) && !item.dublada && item.legendas.isEmpty()) {
            try {
                for (NovelinhasIA.Legenda l : NovelinhasIA.legendas(
                        item.novelinhaId.substring(NovelinhasIA.PREFIXO.length()), item.episodio)) {
                    Legenda leg = new Legenda();
                    leg.lang = l.lang;
                    leg.label = l.label;
                    leg.url = l.url;
                    item.legendas.add(leg);
                }
            } catch (Exception ignorada) {
            }
        }
        synchronized (Downloads.class) {
            salvar();
        }
    }

    private static void baixarDaFonte(Item item, int indiceFonte) throws Exception {
        String url = item.urls.get(indiceFonte);
        // Página da RedeFlix vira MP4 assinado; resolve de novo a cada tentativa.
        if (RedeFlix.ehUrl(url)) {
            String resolvida = RedeFlix.resolver(url);
            if (resolvida == null || resolvida.isEmpty()) {
                throw new IOException("A fonte reserva não respondeu");
            }
            url = resolvida;
        }
        String referer = indiceFonte < item.referers.size() ? item.referers.get(indiceFonte) : "";
        String agente = indiceFonte < item.agentes.size() ? item.agentes.get(indiceFonte) : "";
        if (ehHls(url)) baixarHls(item, url, referer, agente);
        else baixarArquivo(item, url, referer, agente);
    }

    private static boolean ehHls(String url) {
        String limpa = url.toLowerCase(Locale.ROOT);
        int q = limpa.indexOf('?');
        if (q >= 0) limpa = limpa.substring(0, q);
        return limpa.endsWith(".m3u8");
    }

    // ---------------------------------------------------------- arquivo direto

    private static void baixarArquivo(Item item, String url, String referer, String agente)
            throws Exception {
        if (item.arquivo.isEmpty()) {
            item.arquivo = nomeArquivo(item, extensaoDaUrl(url, "mp4"));
        }
        File parcial = new File(pasta(app), item.arquivo + ".part");
        long jaTem = parcial.exists() ? parcial.length() : 0;
        item.baixados = jaTem;

        int tentativas = 0;
        while (true) {
            if (item.pausarPedido) throw new Pausado();
            try {
                Resposta r = abrir(item, url, referer, agente, jaTem, -1);
                try {
                    if (r.codigo == 416 && jaTem > 0) {
                        // Servidor diz que já temos tudo.
                        concluirArquivo(item, parcial);
                        return;
                    }
                    if (r.codigo < 200 || r.codigo >= 300) {
                        throw new IOException("HTTP " + r.codigo + " na fonte");
                    }
                    String tipo = r.conexao.getContentType();
                    if (tipo != null && tipo.toLowerCase(Locale.ROOT).contains("text/html")) {
                        throw new NaoSuportado("Esta fonte não é um arquivo de vídeo");
                    }
                    boolean retomou = jaTem > 0 && r.codigo == 206;
                    if (jaTem > 0 && !retomou) {
                        // Servidor ignorou o Range: recomeça do zero.
                        jaTem = 0;
                        item.baixados = 0;
                        item.segFeitos = 0;
                        item.bytesConfirmados = 0;
                    }
                    long total = totalDaResposta(r.conexao, jaTem);
                    if (total > 0) item.total = total;
                    conferirEspaco(item, item.total - jaTem);
                    gravarFluxo(item, r.entrada, parcial, jaTem);
                    jaTem = parcial.length();
                    if (item.total > 0 && jaTem < item.total) {
                        throw new IOException("Conexão caiu em " + formatarBytes(jaTem)
                                + " de " + formatarBytes(item.total));
                    }
                    concluirArquivo(item, parcial);
                    return;
                } finally {
                    fechar(r);
                }
            } catch (Pausado | NaoSuportado e) {
                throw e;
            } catch (IOException e) {
                jaTem = parcial.exists() ? parcial.length() : 0;
                item.baixados = jaTem;
                if (item.pausarPedido) throw new Pausado();
                if (++tentativas > 3) throw e;
                esperar(2000L * tentativas, item);
            }
        }
    }

    private static void concluirArquivo(Item item, File parcial) throws IOException {
        File destino = new File(pasta(app), item.arquivo);
        if (destino.exists()) destino.delete();
        if (!parcial.renameTo(destino)) throw new IOException("Não consegui gravar o arquivo final");
        item.baixados = destino.length();
        item.bytesConfirmados = item.baixados;
        synchronized (Downloads.class) {
            salvar();
        }
    }

    /** Copia o fluxo para o .part a partir de "inicio", atualizando progresso e velocidade. */
    private static void gravarFluxo(Item item, InputStream entrada, File parcial, long inicio)
            throws IOException, Pausado {
        RandomAccessFile saida = new RandomAccessFile(parcial, "rw");
        try {
            saida.setLength(inicio);
            saida.seek(inicio);
            byte[] buf = new byte[BUFFER];
            long gravados = inicio;
            long ultimoSalvar = System.currentTimeMillis();
            long bytesNaJanela = 0;
            long janelaDesde = System.currentTimeMillis();
            int n;
            while ((n = entrada.read(buf)) > 0) {
                if (item.pausarPedido) {
                    item.baixados = gravados;
                    throw new Pausado();
                }
                saida.write(buf, 0, n);
                gravados += n;
                bytesNaJanela += n;
                item.baixados = gravados;
                long agora = System.currentTimeMillis();
                if (agora - janelaDesde >= 1000) {
                    long vel = bytesNaJanela * 1000 / Math.max(1, agora - janelaDesde);
                    item.velocidade = item.velocidade == 0 ? vel : (item.velocidade + vel) / 2;
                    bytesNaJanela = 0;
                    janelaDesde = agora;
                }
                if (agora - ultimoSalvar > 4000) {
                    ultimoSalvar = agora;
                    synchronized (Downloads.class) {
                        salvar();
                    }
                }
            }
            item.baixados = gravados;
        } finally {
            try {
                saida.close();
            } catch (IOException ignorada) {
            }
        }
    }

    // --------------------------------------------------------------------- HLS

    private static final class Segmento {
        String url;
        long inicio = -1; // byte-range, -1 = arquivo inteiro
        long fim = -1;
    }

    private static final class Variante {
        String url;
        long banda;
        int altura;
        String grupoAudio = "";
    }

    private static void baixarHls(Item item, String url, String referer, String agente)
            throws Exception {
        String playlist = baixarTexto(item, url, referer, agente);
        if (!playlist.contains("#EXTM3U")) throw new NaoSuportado("Playlist inválida");
        long banda = 0;
        if (playlist.contains("#EXT-X-STREAM-INF")) {
            Variante v = escolherVariante(playlist, url);
            if (v == null) throw new NaoSuportado("Nenhuma qualidade baixável nesta fonte");
            banda = v.banda;
            url = v.url;
            playlist = baixarTexto(item, url, referer, agente);
        }
        if (!playlist.contains("#EXT-X-ENDLIST")) {
            throw new NaoSuportado("Transmissão ao vivo não pode ser baixada");
        }
        List<Segmento> segmentos = lerSegmentos(playlist, url);
        if (segmentos.isEmpty()) throw new NaoSuportado("Playlist sem segmentos");
        double duracao = duracaoPlaylist(playlist);
        if (banda > 0 && duracao > 0) item.total = (long) (banda / 8.0 * duracao);
        conferirEspaco(item, item.total - item.bytesConfirmados);

        boolean fmp4 = playlist.contains("#EXT-X-MAP");
        if (item.arquivo.isEmpty()) {
            item.arquivo = nomeArquivo(item, fmp4 ? "mp4" : "ts");
        }
        File parcial = new File(pasta(app), item.arquivo + ".part");
        // Playlist mudou desde a última tentativa: o parcial não serve mais.
        if (item.segTotal != segmentos.size() || !parcial.exists()) {
            item.segFeitos = 0;
            item.bytesConfirmados = 0;
        }
        item.segTotal = segmentos.size();
        truncar(parcial, item.bytesConfirmados);
        item.baixados = item.bytesConfirmados;

        for (int i = item.segFeitos; i < segmentos.size(); i++) {
            if (item.pausarPedido) throw new Pausado();
            Segmento seg = segmentos.get(i);
            int tentativas = 0;
            while (true) {
                try {
                    Resposta r = abrir(item, seg.url, referer, agente, seg.inicio, seg.fim);
                    try {
                        if (r.codigo < 200 || r.codigo >= 300) {
                            throw new IOException("HTTP " + r.codigo + " num segmento");
                        }
                        anexarFluxo(item, r.entrada, parcial);
                    } finally {
                        fechar(r);
                    }
                    break;
                } catch (Pausado e) {
                    throw e;
                } catch (IOException e) {
                    truncar(parcial, item.bytesConfirmados);
                    item.baixados = item.bytesConfirmados;
                    if (item.pausarPedido) throw new Pausado();
                    if (++tentativas > 3) throw e;
                    esperar(2000L * tentativas, item);
                }
            }
            item.segFeitos = i + 1;
            item.bytesConfirmados = parcial.length();
            item.baixados = item.bytesConfirmados;
            if (i % 8 == 0) {
                synchronized (Downloads.class) {
                    salvar();
                }
            }
        }
        concluirArquivo(item, parcial);
    }

    private static void anexarFluxo(Item item, InputStream entrada, File parcial)
            throws IOException, Pausado {
        long base = parcial.exists() ? parcial.length() : 0;
        gravarFluxo(item, entrada, parcial, base);
    }

    private static void truncar(File arquivo, long tamanho) throws IOException {
        if (!arquivo.exists()) {
            if (tamanho > 0) throw new IOException("Arquivo parcial sumiu");
            return;
        }
        if (arquivo.length() == tamanho) return;
        RandomAccessFile raf = new RandomAccessFile(arquivo, "rw");
        try {
            raf.setLength(tamanho);
        } finally {
            raf.close();
        }
    }

    /** Melhor variante até 1080p; áudio em faixa separada não baixa (sem mux). */
    private static Variante escolherVariante(String playlist, String base) throws NaoSuportado {
        java.util.Set<String> gruposAudioSeparado = new java.util.HashSet<>();
        List<Variante> variantes = new ArrayList<>();
        String[] linhas = playlist.split("\n");
        for (int i = 0; i < linhas.length; i++) {
            String l = linhas[i].trim();
            if (l.startsWith("#EXT-X-MEDIA:") && l.contains("TYPE=AUDIO")
                    && atributo(l, "URI") != null) {
                String grupo = atributo(l, "GROUP-ID");
                if (grupo != null) gruposAudioSeparado.add(grupo);
            } else if (l.startsWith("#EXT-X-STREAM-INF:")) {
                Variante v = new Variante();
                v.banda = numeroAtributo(l, "BANDWIDTH");
                String res = atributo(l, "RESOLUTION");
                if (res != null && res.contains("x")) {
                    try {
                        v.altura = Integer.parseInt(res.split("x")[1].trim());
                    } catch (Exception ignorada) {
                    }
                }
                String audio = atributo(l, "AUDIO");
                v.grupoAudio = audio == null ? "" : audio;
                for (int j = i + 1; j < linhas.length; j++) {
                    String prox = linhas[j].trim();
                    if (prox.isEmpty() || prox.startsWith("#")) continue;
                    v.url = resolverUrl(base, prox);
                    break;
                }
                if (v.url != null) variantes.add(v);
            }
        }
        Variante melhor = null;
        for (Variante v : variantes) {
            if (gruposAudioSeparado.contains(v.grupoAudio)) continue;
            if (v.altura > 1080) continue;
            if (melhor == null || v.altura > melhor.altura
                    || (v.altura == melhor.altura && v.banda > melhor.banda)) {
                melhor = v;
            }
        }
        if (melhor == null) {
            // Só tem acima de 1080p (ou sem resolução): pega a menor banda.
            for (Variante v : variantes) {
                if (gruposAudioSeparado.contains(v.grupoAudio)) continue;
                if (melhor == null || v.banda < melhor.banda) melhor = v;
            }
        }
        if (melhor == null && !variantes.isEmpty()) {
            throw new NaoSuportado("Esta fonte tem o áudio separado e não pode ser baixada");
        }
        return melhor;
    }

    private static List<Segmento> lerSegmentos(String playlist, String base) throws NaoSuportado {
        List<Segmento> segmentos = new ArrayList<>();
        long proximoOffset = 0;
        String ultimoUrl = "";
        long[] faixaPendente = null;
        for (String bruta : playlist.split("\n")) {
            String l = bruta.trim();
            if (l.isEmpty()) continue;
            if (l.startsWith("#EXT-X-KEY:")) {
                String metodo = atributo(l, "METHOD");
                if (metodo != null && !"NONE".equalsIgnoreCase(metodo)) {
                    throw new NaoSuportado("Este vídeo é protegido e não pode ser baixado");
                }
            } else if (l.startsWith("#EXT-X-MAP:")) {
                String uri = atributo(l, "URI");
                if (uri != null) {
                    Segmento init = new Segmento();
                    init.url = resolverUrl(base, uri);
                    String faixa = atributo(l, "BYTERANGE");
                    if (faixa != null) aplicarFaixa(init, faixa, 0);
                    segmentos.add(init);
                }
            } else if (l.startsWith("#EXT-X-BYTERANGE:")) {
                faixaPendente = parseFaixa(l.substring("#EXT-X-BYTERANGE:".length()));
            } else if (!l.startsWith("#")) {
                Segmento seg = new Segmento();
                seg.url = resolverUrl(base, l);
                if (faixaPendente != null) {
                    long offset = faixaPendente[1] >= 0 ? faixaPendente[1]
                            : (seg.url.equals(ultimoUrl) ? proximoOffset : 0);
                    seg.inicio = offset;
                    seg.fim = offset + faixaPendente[0] - 1;
                    proximoOffset = seg.fim + 1;
                    faixaPendente = null;
                }
                ultimoUrl = seg.url;
                segmentos.add(seg);
            }
        }
        return segmentos;
    }

    private static void aplicarFaixa(Segmento seg, String faixa, long offsetPadrao) {
        long[] f = parseFaixa(faixa);
        if (f == null) return;
        seg.inicio = f[1] >= 0 ? f[1] : offsetPadrao;
        seg.fim = seg.inicio + f[0] - 1;
    }

    private static long[] parseFaixa(String texto) {
        try {
            String[] partes = texto.trim().split("@");
            long tamanho = Long.parseLong(partes[0].trim());
            long offset = partes.length > 1 ? Long.parseLong(partes[1].trim()) : -1;
            return new long[]{tamanho, offset};
        } catch (Exception e) {
            return null;
        }
    }

    private static double duracaoPlaylist(String playlist) {
        double total = 0;
        for (String l : playlist.split("\n")) {
            String t = l.trim();
            if (t.startsWith("#EXTINF:")) {
                try {
                    total += Double.parseDouble(t.substring(8).split(",")[0].trim());
                } catch (Exception ignorada) {
                }
            }
        }
        return total;
    }

    private static String atributo(String linha, String nome) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:^|[:,])" + nome + "=(?:\"([^\"]*)\"|([^,]*))")
                .matcher(linha);
        if (!m.find()) return null;
        String v = m.group(1) != null ? m.group(1) : m.group(2);
        return v == null ? null : v.trim();
    }

    private static long numeroAtributo(String linha, String nome) {
        String v = atributo(linha, nome);
        try {
            return v == null ? 0 : Long.parseLong(v);
        } catch (Exception e) {
            return 0;
        }
    }

    private static String resolverUrl(String base, String relativa) {
        try {
            return new URL(new URL(base), relativa).toString();
        } catch (Exception e) {
            return relativa;
        }
    }

    // ---------------------------------------------------------------- legendas

    private static void baixarLegendas(Item item) {
        for (Legenda leg : item.legendas) {
            if (leg.url == null || leg.url.isEmpty()) continue;
            if (!leg.arquivo.isEmpty() && new File(pasta(app), leg.arquivo).exists()) continue;
            try {
                String nome = idArquivo(item) + "." + (leg.lang.isEmpty() ? "leg" : leg.lang) + ".vtt";
                String texto = baixarTexto(item, leg.url, "", "");
                if (!texto.contains("-->")) continue;
                try (FileOutputStream out = new FileOutputStream(new File(pasta(app), nome))) {
                    out.write(texto.getBytes(StandardCharsets.UTF_8));
                }
                leg.arquivo = nome;
            } catch (Exception e) {
                Log.i(TAG, "legenda não baixou (" + leg.lang + "): " + e);
            }
        }
        synchronized (Downloads.class) {
            salvar();
        }
    }

    // -------------------------------------------------------------------- HTTP

    private static final class Resposta {
        HttpURLConnection conexao;
        InputStream entrada;
        int codigo;
    }

    /** GET seguindo redirecionamentos (inclusive http<->https), com Range opcional. */
    private static Resposta abrir(Item item, String url, String referer, String agente,
                                  long inicio, long fim) throws IOException {
        String atual = url;
        for (int salto = 0; salto < 6; salto++) {
            HttpURLConnection c = (HttpURLConnection) new URL(atual).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent",
                    agente != null && !agente.isEmpty() ? agente : UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8");
            if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
            if (inicio > 0 || fim >= 0) {
                c.setRequestProperty("Range", "bytes=" + Math.max(0, inicio) + "-"
                        + (fim >= 0 ? String.valueOf(fim) : ""));
            }
            item.conexaoAtual = c;
            int codigo = c.getResponseCode();
            if (codigo == 301 || codigo == 302 || codigo == 303 || codigo == 307 || codigo == 308) {
                String destino = c.getHeaderField("Location");
                c.disconnect();
                if (destino == null || destino.isEmpty()) throw new IOException("HTTP " + codigo);
                atual = resolverUrl(atual, destino);
                continue;
            }
            Resposta r = new Resposta();
            r.conexao = c;
            r.codigo = codigo;
            r.entrada = codigo >= 200 && codigo < 400 ? c.getInputStream() : c.getErrorStream();
            return r;
        }
        throw new IOException("Redirecionamentos demais na fonte");
    }

    private static void fechar(Resposta r) {
        try {
            if (r.entrada != null) r.entrada.close();
        } catch (Exception ignorada) {
        }
        r.conexao.disconnect();
    }

    private static String baixarTexto(Item item, String url, String referer, String agente)
            throws IOException {
        Resposta r = abrir(item, url, referer, agente, -1, -1);
        try {
            if (r.codigo < 200 || r.codigo >= 300) throw new IOException("HTTP " + r.codigo);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader leitor = new BufferedReader(new InputStreamReader(
                    r.entrada, StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = leitor.read(buf)) > 0) {
                    sb.append(buf, 0, n);
                    if (sb.length() > 8 * 1024 * 1024) throw new IOException("Resposta grande demais");
                }
            }
            return sb.toString();
        } finally {
            fechar(r);
        }
    }

    private static long totalDaResposta(HttpURLConnection c, long jaTem) {
        String faixa = c.getHeaderField("Content-Range");
        if (faixa != null && faixa.contains("/")) {
            try {
                return Long.parseLong(faixa.substring(faixa.indexOf('/') + 1).trim());
            } catch (Exception ignorada) {
            }
        }
        long tamanho = c.getContentLength();
        return tamanho > 0 ? jaTem + tamanho : 0;
    }

    private static void esperar(long ms, Item item) throws Pausado {
        long fim = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < fim) {
            if (item.pausarPedido) throw new Pausado();
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Pausado();
            }
        }
    }

    // --------------------------------------------------------------- utilidades

    private static String idArquivo(Item item) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] hash = md.digest(item.chave.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format(Locale.ROOT, "%02x", hash[i]));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(Math.abs(item.chave.hashCode()));
        }
    }

    private static String nomeArquivo(Item item, String extensao) {
        String base = (item.titulo + " " + item.rotulo)
                .replaceAll("[^\\p{L}\\p{N} ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (base.length() > 60) base = base.substring(0, 60).trim();
        if (base.isEmpty()) base = "video";
        return base + " [" + idArquivo(item) + "]." + extensao;
    }

    private static String extensaoDaUrl(String url, String padrao) {
        String limpa = url.toLowerCase(Locale.ROOT);
        int q = limpa.indexOf('?');
        if (q >= 0) limpa = limpa.substring(0, q);
        String[] conhecidas = {"mp4", "mkv", "webm", "mov", "m4v", "ts", "avi"};
        for (String ext : conhecidas) if (limpa.endsWith("." + ext)) return ext;
        return padrao;
    }

    static File arquivoDe(Item item) {
        if (app == null || item.arquivo.isEmpty()) return new File("");
        return new File(pasta(app), item.arquivo);
    }

    /** Arquivo local pronto para tocar, ou null. */
    static File arquivoPronto(Context ctx, String chave) {
        Item item = porChave(ctx, chave);
        if (item == null || item.estado != CONCLUIDO) return null;
        File arquivo = arquivoDe(item);
        return arquivo.exists() && arquivo.length() > 0 ? arquivo : null;
    }

    static Item itemPronto(Context ctx, String chave) {
        Item item = porChave(ctx, chave);
        return item != null && arquivoPronto(ctx, chave) != null ? item : null;
    }

    /** 0..1, ou -1 quando não dá para saber. */
    static float progresso(Item item) {
        if (item.estado == CONCLUIDO) return 1f;
        if (item.segTotal > 0 && item.total <= 0) {
            return item.segFeitos / (float) item.segTotal;
        }
        if (item.total > 0) {
            return Math.min(1f, item.baixados / (float) item.total);
        }
        return -1f;
    }

    static String rotuloEstado(Item item) {
        switch (item.estado) {
            case CONCLUIDO:
                return "Baixado";
            case BAIXANDO: {
                float p = progresso(item);
                StringBuilder sb = new StringBuilder("Baixando");
                if (p >= 0) sb.append(" · ").append(Math.round(p * 100)).append('%');
                return sb.toString();
            }
            case FILA:
                return "Na fila";
            case PAUSADO:
                float p = progresso(item);
                return p > 0 ? "Pausado · " + Math.round(p * 100) + "%" : "Pausado";
            default:
                return "Não baixou" + (item.erro.isEmpty() ? "" : " · " + item.erro);
        }
    }

    static String formatarBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.ROOT, mb < 10 ? "%.1f MB" : "%.0f MB", mb);
        return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0);
    }

    /** Sem espaço não adianta começar: erro claro em vez de falhar no meio. */
    private static void conferirEspaco(Item item, long necessario) throws IOException {
        if (necessario <= 0 || app == null) return;
        long livre = espacoLivre(app);
        // Margem para o sistema respirar.
        if (livre > 0 && necessario > livre - 200L * 1024 * 1024) {
            throw new IOException("Espaço insuficiente no aparelho para este download");
        }
    }

    static long espacoLivre(Context ctx) {
        try {
            StatFs stat = new StatFs(pasta(ctx).getPath());
            return stat.getAvailableBytes();
        } catch (Exception e) {
            return 0;
        }
    }

    static synchronized long espacoUsado(Context ctx) {
        garantirCarregado(ctx);
        long total = 0;
        for (Item it : itens) {
            File f = arquivoDe(it);
            if (f.exists()) total += f.length();
            File parcial = new File(pasta(app), it.arquivo + ".part");
            if (!it.arquivo.isEmpty() && parcial.exists()) total += parcial.length();
        }
        return total;
    }

    private static String mensagem(Exception e) {
        String texto = e.getMessage();
        if (texto == null || texto.trim().isEmpty()) texto = e.getClass().getSimpleName();
        return texto;
    }

    // ------------------------------------------------------------------ tocar

    /** Abre o item baixado no player certo (filme/série ou novelinha). */
    static void abrir(Context ctx, Item item) {
        if (TIPO_NOVELINHA.equals(item.tipo)) {
            Intent i = new Intent(ctx, NovelinhaPlayerActivity.class);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_ID, item.novelinhaId);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_TITULO, item.titulo);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_EPISODIOS, Math.max(item.totalEp, item.episodio));
            i.putExtra(NovelinhaPlayerActivity.EXTRA_DUBLADA, item.dublada);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_POSTER, item.capa);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_EPISODIO, item.episodio);
            ctx.startActivity(i);
            return;
        }
        File arquivo = arquivoDe(item);
        Intent abrir = new Intent(ctx, PlayerActivity.classeDoPlayer());
        abrir.putExtra(PlayerActivity.EXTRA_NOME,
                TIPO_SERIE.equals(item.tipo) ? item.titulo + " " + rotuloCurto(item) : item.titulo);
        abrir.putExtra(PlayerActivity.EXTRA_CHAVE, item.chaveContinuar);
        abrir.putExtra(PlayerActivity.EXTRA_CAPA, item.capa);
        abrir.putExtra(PlayerActivity.EXTRA_ROTULO, item.rotulo);
        abrir.putExtra(PlayerActivity.EXTRA_URL, "file://" + arquivo.getAbsolutePath());
        abrir.putExtra(PlayerActivity.EXTRA_VOD, true);
        PlayerActivity.zapLista = null;
        ctx.startActivity(abrir);
    }

    private static String rotuloCurto(Item item) {
        // "T2 · Episódio 4 · Dublado" -> "T2E4" (mesma chave de posição da tela da série)
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("T(\\d+)\\s*·\\s*Episódio\\s*(\\d+)").matcher(item.rotulo);
        return m.find() ? "T" + m.group(1) + "E" + m.group(2) : item.rotulo;
    }

    /** Item pronto para enfileirar a partir das fontes de um filme/episódio. */
    static Item novoItem(String chave, String tipo, String titulo, String rotulo, String capa,
                         String chaveContinuar, String versao, List<Fonte> fontes) {
        Item item = new Item();
        item.chave = chave;
        item.tipo = tipo;
        item.titulo = titulo == null ? "" : titulo;
        item.rotulo = rotulo == null ? "" : rotulo;
        item.capa = capa == null ? "" : capa;
        item.chaveContinuar = chaveContinuar == null ? "" : chaveContinuar;
        item.versao = versao == null ? "" : versao;
        if (fontes != null) {
            for (Fonte f : fontes) {
                if (f == null || f.url == null || !Fonte.utilizavel(f.url)) continue;
                item.urls.add(f.url);
                item.referers.add(f.referer == null ? "" : f.referer);
                item.agentes.add(f.userAgent == null ? "" : f.userAgent);
            }
        }
        return item;
    }

    static Item novoItemNovelinha(String id, String titulo, String capa, boolean dublada,
                                  int episodio, int totalEp) {
        Item item = new Item();
        item.chave = chaveNovelinha(id, episodio);
        item.tipo = TIPO_NOVELINHA;
        item.titulo = titulo == null ? "" : titulo;
        item.rotulo = "Ep. " + episodio + " de " + totalEp + " · " + (dublada ? "Dublado" : "Legendado");
        item.capa = capa == null ? "" : capa;
        item.novelinhaId = id;
        item.episodio = episodio;
        item.totalEp = totalEp;
        item.dublada = dublada;
        return item;
    }
}
