package app.tvtiles.iptv;

import android.content.Context;
import android.util.Log;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deixa canais e filmes com volume parecido: mede o som aos poucos e corrige devagar, para não
 * subir o sussurro nem abaixar a explosão de uma cena. Som que vai direto para o receptor
 * (Dolby sem decodificar) não passa por aqui.
 *
 * Ideia e níveis do Saimo TV (NormalizadorAudioProcessor.kt), licença MIT: assets/LICENCA-SaimoTV.txt.
 */
@OptIn(markerClass = UnstableApi.class)
final class VolumeIgual extends BaseAudioProcessor {

    private static final float ALVO = 0.12f;      // cerca de -18 dBFS, fala de TV
    private static final float MIN = 0.35f;       // -9 dB
    private static final float MAX = 2.8f;        // +9 dB
    private static final float SILENCIO = 0.006f; // -44 dBFS: pausa e fundo não contam
    private static final float JOELHO = 0.8f;     // daqui para cima o pico é arredondado, sem estourar

    /** Ganho aprendido por canal ou título: ao voltar nele, o volume já começa certo. */
    private static final Map<String, Float> APRENDIDO = new ConcurrentHashMap<>();

    private final String nome;
    private double energia;      // média do som ouvido (rms²)
    private double ouvido;       // segundos de som já medidos
    private float ganho;
    private double registro, saida;
    private long amostrasSaida;

    private VolumeIgual(String nome) {
        this.nome = nome;
        Float g = APRENDIDO.get(nome);
        ganho = g == null ? 1f : g;
    }

    static DefaultRenderersFactory fabrica(Context contexto, String nome) {
        return new DefaultRenderersFactory(contexto) {
            @Override
            protected AudioSink buildAudioSink(Context c, boolean flutuante, boolean parametros) {
                return new DefaultAudioSink.Builder(c)
                        .setEnableFloatOutput(flutuante)
                        .setEnableAudioTrackPlaybackParams(parametros)
                        .setAudioProcessors(new AudioProcessor[]{new VolumeIgual(nome)})
                        .build();
            }
        };
    }

    @Override
    protected AudioProcessor.AudioFormat onConfigure(AudioProcessor.AudioFormat f) {
        return f.encoding == C.ENCODING_PCM_16BIT ? f : AudioProcessor.AudioFormat.NOT_SET;
    }

    @Override
    public void queueInput(ByteBuffer entrada) {
        int bytes = entrada.remaining();
        if (bytes == 0) return;
        ByteBuffer sai = replaceOutputBuffer(bytes);
        int n = bytes / 2, inicio = entrada.position();
        double soma = 0;
        for (int i = 0; i < n; i++) {
            float s = entrada.getShort(inicio + i * 2) / 32768f;
            soma += s * s;
        }
        double potencia = soma / n;
        double seg = n / (double) (inputAudioFormat.channelCount * inputAudioFormat.sampleRate);
        float antes = ganho;
        if (potencia > SILENCIO * SILENCIO) {
            ouvido += seg;
            double janela = Math.min(12, Math.max(1, ouvido)); // rápido no começo, calmo depois
            energia += (potencia - energia) * Math.min(1, seg / janela);
            float quer = Math.max(MIN, Math.min(MAX, ALVO / (float) Math.sqrt(energia)));
            // No máximo 6 dB por segundo no começo e 1,5 dB depois.
            double passo = Math.pow(10, (ouvido < 4 ? 6 : 1.5) * seg / 20);
            ganho = (float) Math.max(ganho / passo, Math.min(ganho * passo, quer));
            if (ouvido > 5) APRENDIDO.put(nome, ganho);
        }
        double somaSaida = 0;
        for (int i = 0; i < n; i++) {
            float g = antes + (ganho - antes) * i / n;
            float v = entrada.getShort(inicio + i * 2) / 32768f * g, m = Math.abs(v);
            if (m > JOELHO) {
                float x = (m - JOELHO) / (1 - JOELHO);
                v = Math.copySign(JOELHO + (1 - JOELHO) * x / (1 + x), v);
            }
            somaSaida += v * v;
            sai.putShort((short) (v * 32767f));
        }
        entrada.position(inicio + n * 2);
        sai.flip();
        saida += somaSaida;
        amostrasSaida += n;
        registro += seg;
        if (registro >= 5) {
            if (Log.isLoggable("VolumeIgual", Log.DEBUG)) {
                Log.d("VolumeIgual", nome + ": entrou " + db(energia) + " saiu " + db(saida / amostrasSaida)
                        + " dB, ganho " + ganho);
            }
            registro = saida = 0;
            amostrasSaida = 0;
        }
    }

    private static long db(double potencia) {
        return Math.round(10 * Math.log10(Math.max(1e-9, potencia)));
    }
}
