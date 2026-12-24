package app.tvtiles.iptv;

import android.net.Uri;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.Map;

/**
 * Filme e episódio em arquivo: quando o servidor corta a conexão no meio, reabre no mesmo byte
 * por baixo do player, que segue tocando o que já baixou e a imagem não para. A primeira
 * abertura não insiste: fonte ruim continua passando rápido para a próxima.
 *
 * Adaptado do Saimo TV (RetomaDataSource.kt), licença MIT: assets/LICENCA-SaimoTV.txt.
 */
@OptIn(markerClass = UnstableApi.class)
final class RetomaDataSource implements DataSource {

    /** Cerca de 30 s ao todo: o servidor costuma recusar a reconexão imediata. */
    private static final long[] ESPERAS = {0, 500, 1000, 2000, 3000, 3000, 3000, 3000, 3000, 3000, 3000, 3000};

    private final DataSource origem;
    private DataSpec pedido;
    private long posicao, fim;
    private boolean aberto;
    private int falhas;

    private RetomaDataSource(DataSource origem) {
        this.origem = origem;
    }

    static DataSource.Factory fabrica(DataSource.Factory origem) {
        return () -> new RetomaDataSource(origem.createDataSource());
    }

    @Override
    public long open(DataSpec spec) throws IOException {
        pedido = spec;
        posicao = spec.position;
        falhas = 0;
        long resta = origem.open(spec);
        fim = resta == C.LENGTH_UNSET ? -1 : posicao + resta;
        aberto = true;
        return resta;
    }

    @Override
    public int read(byte[] destino, int inicio, int tamanho) throws IOException {
        if (tamanho == 0) return 0;
        while (true) {
            if (fim >= 0 && posicao >= fim) return C.RESULT_END_OF_INPUT;
            IOException erro;
            try {
                if (!aberto) {
                    origem.open(pedido.buildUpon().setPosition(posicao)
                            .setLength(pedido.length == C.LENGTH_UNSET ? C.LENGTH_UNSET
                                    : pedido.position + pedido.length - posicao).build());
                    aberto = true;
                    android.util.Log.i("CanaisTV", "conexão refeita no byte " + posicao);
                }
                int n = origem.read(destino, inicio, tamanho);
                if (n > 0) {
                    posicao += n;
                    falhas = 0;
                    return n;
                }
                // Sem tamanho conhecido não dá para saber se foi corte ou fim.
                if (n == 0 || fim < 0) return n;
                erro = new IOException("a fonte fechou em " + posicao + " de " + fim);
            } catch (IOException e) {
                if (fim < 0 || Thread.currentThread().isInterrupted() || e instanceof InterruptedIOException
                        && !(e instanceof java.net.SocketTimeoutException) || perdido(e)) throw e;
                erro = e;
            }
            fecharOrigem();
            if (falhas >= ESPERAS.length) throw erro;
            try {
                Thread.sleep(ESPERAS[falhas++]);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
        }
    }

    /** O arquivo mudou ou acabou antes: insistir no mesmo byte não resolve. */
    private static boolean perdido(IOException e) {
        return e instanceof HttpDataSource.InvalidResponseCodeException
                && ((HttpDataSource.InvalidResponseCodeException) e).responseCode == 416;
    }

    private void fecharOrigem() {
        aberto = false;
        try {
            origem.close();
        } catch (IOException ignorada) {
            // a conexão já tinha caído
        }
    }

    @Override
    public void close() {
        fecharOrigem();
        pedido = null;
    }

    @Override
    public Uri getUri() {
        Uri u = origem.getUri();
        return u != null || pedido == null ? u : pedido.uri;
    }

    @Override
    public Map<String, List<String>> getResponseHeaders() {
        return origem.getResponseHeaders();
    }

    @Override
    public void addTransferListener(TransferListener ouvinte) {
        origem.addTransferListener(ouvinte);
    }
}
