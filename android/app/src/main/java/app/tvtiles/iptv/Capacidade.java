package app.tvtiles.iptv;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

import java.util.HashMap;
import java.util.Map;

/**
 * O que este aparelho consegue tocar, para escolher a qualidade de cada canal.
 *
 * Android 6+ (TVs 4K e boxes atuais): pergunta ao próprio aparelho, pela lista
 * de decodificadores de hardware, se aquele codec (H.264, H.265, VP9, AV1) toca
 * naquela resolução e fps, e usa a resolução física do painel (2160p numa TV 4K,
 * mesmo com a interface em 1080p).
 *
 * Android 5.1 e anteriores: regras fixas, testadas na TV box S805 e no stick 4.4:
 * só H.264, até 30 fps (60 na camada de vídeo Amlogic) e até a altura da tela.
 */
final class Capacidade {

    private static final String TAG = "Capacidade";

    /** Android 6+: decide pelo hardware em vez das regras fixas. */
    static final boolean PELO_HARDWARE = Build.VERSION.SDK_INT >= 23;

    private static volatile int alturaPainel;
    private static final Map<String, Boolean> respostas = new HashMap<>();

    private Capacidade() {
    }

    /** Lê a resolução física do painel. Chamar no onCreate das telas. */
    static void iniciar(Context c) {
        if (alturaPainel > 0) {
            return;
        }
        int altura = 0;
        try {
            WindowManager wm = (WindowManager) c.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
            Display tela = wm.getDefaultDisplay();
            if (Build.VERSION.SDK_INT >= 23) {
                for (Display.Mode modo : tela.getSupportedModes()) {
                    altura = Math.max(altura, Math.min(modo.getPhysicalWidth(), modo.getPhysicalHeight()));
                }
            }
            if (altura <= 0) {
                android.util.DisplayMetrics m = new android.util.DisplayMetrics();
                tela.getRealMetrics(m);
                altura = Math.min(m.widthPixels, m.heightPixels);
            }
        } catch (Throwable e) {
            altura = 0;
        }
        alturaPainel = altura;
        Log.i(TAG, "painel " + altura + "p; decisão " + (PELO_HARDWARE ? "pelo hardware" : "por regras fixas"));
    }

    /** Maior altura de vídeo que vale a pena pedir. */
    static int alturaMaxima(int alturaInterface) {
        if (PELO_HARDWARE && alturaPainel > 0) {
            return Math.max(alturaPainel, alturaInterface);
        }
        return alturaInterface;
    }

    /** Teto de fps nas regras fixas. */
    static double fpsMaximo(boolean camadaAmlogic) {
        if (PELO_HARDWARE) {
            return 61;
        }
        return camadaAmlogic ? 61 : 31;
    }

    /**
     * true se o aparelho decodifica este codec. Nas regras fixas, só H.264.
     * codecs: atributo CODECS da playlist ("avc1.64002a,mp4a.40.2"); vazio = supõe H.264.
     * largura/altura/fps: 0 quando a playlist não declara.
     */
    static boolean decodifica(String codecs, int largura, int altura, double fps) {
        String mime = mimeDoVideo(codecs);
        if (!PELO_HARDWARE) {
            return "video/avc".equals(mime);
        }
        if (mime == null) {
            return false;
        }
        if (altura > 0 && largura <= 0) {
            largura = altura * 16 / 9;
        }
        String chave = mime + " " + largura + "x" + altura + "@" + Math.round(fps);
        synchronized (respostas) {
            Boolean pronta = respostas.get(chave);
            if (pronta != null) {
                return pronta;
            }
        }
        boolean ok = consultar(mime, largura, altura, fps);
        synchronized (respostas) {
            respostas.put(chave, ok);
        }
        if (!ok) {
            Log.d(TAG, "não decodifica " + chave);
        }
        return ok;
    }

    private static boolean consultar(String mime, int largura, int altura, double fps) {
        try {
            MediaCodecInfo[] lista = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
            for (MediaCodecInfo info : lista) {
                if (info.isEncoder() || !hardware(info)) {
                    continue;
                }
                for (String tipo : info.getSupportedTypes()) {
                    if (!tipo.equalsIgnoreCase(mime)) {
                        continue;
                    }
                    MediaCodecInfo.VideoCapabilities v =
                            info.getCapabilitiesForType(tipo).getVideoCapabilities();
                    if (v == null) {
                        continue;
                    }
                    if (largura <= 0 || altura <= 0) {
                        return true;
                    }
                    boolean cabe = fps > 0
                            ? v.areSizeAndRateSupported(largura, altura, fps)
                            : v.isSizeSupported(largura, altura);
                    if (cabe) {
                        return true;
                    }
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "consulta de decodificador falhou: " + e);
            return "video/avc".equals(mime);
        }
        return false;
    }

    private static boolean hardware(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= 29) {
            return info.isHardwareAccelerated();
        }
        String nome = info.getName().toLowerCase(java.util.Locale.ROOT);
        return !nome.startsWith("omx.google.") && !nome.startsWith("c2.android.")
                && !nome.contains(".sw.");
    }

    /** Tipo MIME do vídeo a partir do CODECS do HLS; null se não for vídeo conhecido. */
    static String mimeDoVideo(String codecs) {
        if (codecs == null || codecs.trim().isEmpty()) {
            return "video/avc";
        }
        String c = codecs.toLowerCase(java.util.Locale.ROOT);
        if (c.contains("avc1") || c.contains("avc3")) return "video/avc";
        if (c.contains("hvc1") || c.contains("hev1")) return "video/hevc";
        if (c.contains("vp09")) return "video/x-vnd.on2.vp9";
        if (c.contains("av01")) return "video/av01";
        if (c.contains("dvh1") || c.contains("dvhe")) return "video/dolby-vision";
        return null; // só áudio ou codec desconhecido
    }
}
