package app.tvtiles.iptv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Sonda de fontes: testa em paralelo as candidatas de um canal antes do player
 * escolher a primeira.
 *
 * Sem ela, o player só descobre que uma URL está morta (DNS sumido, 403, 404,
 * HTML no lugar do manifesto) depois de gastar até 12 s de timeout — e canais
 * com 20 espelhos passam minutos tentando um por um. Aqui cada teste baixa no
 * máximo 4 KB, desce do manifesto ao primeiro segmento (manifesto bonito com
 * segmento 404 é o caso que trava no meio da noite) e responde em ~2,6 s.
 *
 * O resultado também entra no RankingFontes: quem respondeu bem ganha prioridade
 * nas próximas aberturas, quem não respondeu vai para o fim da fila. Quem não
 * foi testado mantém a ordem do catálogo.
 *
 * Rode na primeira abertura do canal, só quando nenhuma fonte é conhecida por
 * já ter funcionado — se o canal já tem fonte boa, toca na hora, sem esperar.
 */
public final class Sonda {

    /** Tempo máximo de cada teste (conexão + leitura). */
    private static final int POR_FONTES_MS = 2600;
    /** Tempo total antes de seguir com o que se tem. */
    private static final int TOTAL_MS = 4200;
    /** Quantas fontes testar no máximo (as demais ficam "sem informação"). */
    static final int MAX_TESTADAS = 8;
    /** Bytes lidos por resposta — o suficiente para ver o começo do conteúdo. */
    private static final int LIMITE_LEITURA = 4096;
    /** Manifesto → manifesto → segmento: três saltos bastam. */
    private static final int MAX_SALTOS = 3;

    private static final String NAVEGADOR =
            "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 (KHTML, like Gecko)"
                    + " Chrome/126.0 Mobile Safari/537.36";

    /** Um valor por fonte: TRUE = respondeu, FALSE = morta, null = não testada. */
    public interface Retorno {
        void aoTerminar(List<Boolean> resultados);
    }

    private Sonda() {
    }

    public static void testar(final Context contexto, final List<Fonte> fontes,
                              final Retorno retorno) {
        final Handler principal = new Handler(Looper.getMainLooper());
        final List<Boolean> resultados = new ArrayList<>();
        for (int i = 0; i < fontes.size(); i++) {
            resultados.add(null);
        }

        final int limite = Math.min(fontes.size(), MAX_TESTADAS);
        final CountDownLatch latch = new CountDownLatch(limite);
        final java.util.concurrent.atomic.AtomicBoolean entregue = new java.util.concurrent.atomic.AtomicBoolean();
        for (int i = 0; i < limite; i++) {
            final int posicao = i;
            final Fonte fonte = fontes.get(i);
            new Thread(() -> {
                boolean ok = false;
                long inicio = System.currentTimeMillis();
                try {
                    ok = testarFonte(fonte);
                } catch (Throwable ignorada) {
                    ok = false;
                }
                long latencia = Math.max(1L, System.currentTimeMillis() - inicio);
                synchronized (resultados) {
                    resultados.set(posicao, ok);
                }
                try {
                    if (ok) {
                        RankingFontes.marcarSucesso(contexto, fonte.url, latencia, 0);
                    } else {
                        RankingFontes.marcarFalha(contexto, fonte.url);
                    }
                } catch (Throwable ignorada) {
                    // memória de saúde é conforto, não pode derrubar a sonda
                }
                latch.countDown();
                // Não espera as outras: assim que a melhor fonte (na ordem) que
                // ainda pode ganhar respondeu bem, já dá para tocar.
                if (primeiraBoaDecidida(resultados, limite)) {
                    entregar(resultados, entregue, principal, retorno);
                }
            }, "sonda-" + i).start();
        }

        new Thread(() -> {
            try {
                latch.await(TOTAL_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignorada) {
                Thread.currentThread().interrupt();
            }
            entregar(resultados, entregue, principal, retorno);
        }, "sonda-espera").start();
    }

    /** A primeira fonte (na ordem) que respondeu bem já não pode ser superada? */
    private static boolean primeiraBoaDecidida(List<Boolean> resultados, int limite) {
        synchronized (resultados) {
            for (int i = 0; i < limite; i++) {
                Boolean r = resultados.get(i);
                if (r == null) {
                    return false; // uma melhor colocada ainda não respondeu
                }
                if (r) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void entregar(List<Boolean> resultados, java.util.concurrent.atomic.AtomicBoolean entregue,
                                 Handler principal, final Retorno retorno) {
        if (!entregue.compareAndSet(false, true)) {
            return;
        }
        {
            final List<Boolean> copia;
            synchronized (resultados) {
                copia = new ArrayList<>(resultados);
            }
            int boas = 0;
            int mortas = 0;
            for (Boolean r : copia) {
                if (Boolean.TRUE.equals(r)) {
                    boas++;
                } else if (Boolean.FALSE.equals(r)) {
                    mortas++;
                }
            }
            android.util.Log.i("CanaisTV", "sonda: " + boas + " respondem, "
                    + mortas + " mortas, " + (copia.size() - boas - mortas)
                    + " sem teste de " + copia.size() + " fontes");
            principal.post(() -> retorno.aoTerminar(copia));
        }
    }

    /** Uma URL responde conteúdo jogável? Sobe do manifesto até o segmento. */
    private static boolean testarFonte(Fonte fonte) {
        if (fonte == null || !Fonte.utilizavel(fonte.url)) {
            return false;
        }
        // A URL da RedeFlix e uma pagina com ticket, nao o video: quem resolve e o player.
        if (RedeFlix.ehUrl(fonte.url)) return true;
        String url = fonte.url;
        for (int salto = 0; salto < MAX_SALTOS; salto++) {
            HttpURLConnection conexao = abrir(url, fonte);
            if (conexao == null) {
                return false;
            }
            int codigo;
            try {
                codigo = conexao.getResponseCode();
            } catch (Exception e) {
                conexao.disconnect();
                return false;
            }
            if (codigo < 200 || codigo >= 400) {
                conexao.disconnect();
                return false;
            }
            String corpo;
            try {
                corpo = ler(conexao);
            } catch (Exception e) {
                corpo = null;
            } finally {
                conexao.disconnect();
            }
            if (corpo == null || corpo.isEmpty()) {
                return false;
            }
            String comeco = corpo.trim();
            if (comeco.startsWith("<")) {
                // HTML/XML de página de erro no lugar do stream.
                return false;
            }
            boolean pareceManifesto = url.toLowerCase(Locale.ROOT).contains(".m3u8")
                    || corpo.contains("#EXTM3U");
            if (!pareceManifesto) {
                // Binário direto (ts/mp4/php): o servidor já entregou bytes de stream.
                return true;
            }
            if (!corpo.contains("#EXTM3U")) {
                return false;
            }
            String proxima = primeiraUri(corpo);
            if (proxima == null) {
                return true;
            }
            try {
                url = new URL(new URL(url), proxima).toString();
            } catch (Exception e) {
                return false;
            }
        }
        return true;
    }

    private static HttpURLConnection abrir(String url, Fonte fonte) {
        HttpURLConnection conexao;
        try {
            conexao = (HttpURLConnection) new URL(url).openConnection();
        } catch (Exception e) {
            return null;
        }
        try {
            conexao.setConnectTimeout(POR_FONTES_MS);
            conexao.setReadTimeout(POR_FONTES_MS);
            conexao.setInstanceFollowRedirects(true);
            conexao.setRequestProperty("Accept", "*/*");
            String agente = fonte != null ? fonte.userAgent : null;
            conexao.setRequestProperty("User-Agent",
                    agente == null || agente.isEmpty() ? NAVEGADOR : agente);
            String referer = fonte != null ? fonte.referer : null;
            if (referer != null && !referer.isEmpty()) {
                conexao.setRequestProperty("Referer", referer);
            }
            conexao.connect();
            return conexao;
        } catch (Exception e) {
            conexao.disconnect();
            return null;
        }
    }

    private static String ler(HttpURLConnection conexao) throws Exception {
        try (InputStream entrada = conexao.getInputStream();
             ByteArrayOutputStream saida = new ByteArrayOutputStream()) {
            byte[] pedaco = new byte[1024];
            int lidos;
            while (saida.size() < LIMITE_LEITURA
                    && (lidos = entrada.read(pedaco, 0,
                    Math.min(pedaco.length, LIMITE_LEITURA - saida.size()))) > 0) {
                saida.write(pedaco, 0, lidos);
            }
            return new String(saida.toByteArray(), "ISO-8859-1");
        }
    }

    /** Primeira URI do manifesto que não seja comentário do M3U. */
    private static String primeiraUri(String manifesto) {
        for (String linha : manifesto.split("\r?\n")) {
            String limpa = linha.trim();
            if (limpa.isEmpty() || limpa.startsWith("#")) {
                continue;
            }
            return limpa;
        }
        return null;
    }
}
