package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Memória de saúde das fontes (espelhos) de cada canal.
 *
 * O player avisa aqui quando uma fonte abriu (latência medida + altura do
 * vídeo) e quando falhou. Na próxima abertura, as fontes boas e rápidas vêm
 * primeiro, as desconhecidas no meio e as que falharam recentemente por último.
 * Assim a lista pode ter dezenas de espelhos misturados sem que o player fique
 * tentando um atrás do outro em ordem aleatória.
 *
 * Um sucesso vale por algumas horas e uma falha por alguns minutos: se o CDN
 * cair ou voltar, o app percebe sozinho, sem ninguém limpar nada à mão.
 */
public final class RankingFontes {

    private static final String PREFS = "fontes-saude";

    /** Tempo em que um sucesso ainda conta como "fonte boa". */
    private static final long BOA_MS = 2L * 60L * 60L * 1000L;
    /** Tempo em que uma falha ainda pesa contra a fonte. */
    private static final long FALHA_MS = 20L * 60L * 1000L;
    /** Depois disso o registro é descartado. */
    private static final long EXPIRA_MS = 10L * 24L * 60L * 60L * 1000L;

    /** Quedas seguidas para um servidor ser tratado como instável, e por quanto tempo. */
    private static final int QUEDAS_SERVIDOR = 3;
    private static final long INSTAVEL_MS = 10L * 60L * 1000L;
    /** Registros de servidor ficam no mesmo mapa das URLs, com este prefixo. */
    private static final String SERVIDOR = "srv:";

    private static final Pattern ALTURA = Pattern.compile("(2160|1080|720|576|480|360|240)");
    private static final Pattern TOKEN_ALTURA = Pattern.compile(
            "(?i)\\b(fhd|uhd|4k|8k|hd|sd|h\\.?26[45]|hevc|avc)\\b");

    /** Registro de uma URL, guardado como "estado|quando|latencia|altura|falhas". */
    private static final class Saude {
        boolean boa;
        long quando;
        long latencia = -1L;
        int altura;
        int falhas;
    }

    private static Map<String, Saude> memoria;
    private static SharedPreferences prefs;

    private RankingFontes() {
    }

    /**
     * Devolve as fontes na melhor ordem para tentar agora. A ordem original é
     * preservada dentro de cada grupo (o catálogo do Saimo vem primeiro).
     */
    public static List<Fonte> ordenar(Context contexto, List<Fonte> fontes) {
        if (fontes == null || fontes.size() < 2) {
            return fontes;
        }
        Map<String, Saude> mapa = mapa(contexto);
        long agora = System.currentTimeMillis();
        List<Fonte> copia = new ArrayList<>(fontes);
        Collections.sort(copia, (a, b) -> {
            // A API do Saimo novo e a fonte principal: fica sempre em primeiro.
            boolean aa = api(a.url), ab = api(b.url);
            if (aa != ab) return aa ? -1 : 1;
            Saude sa = mapa.get(a.url);
            Saude sb = mapa.get(b.url);
            // Servidor instável: depois de todo o resto, em qualquer canal.
            int comparacao = Boolean.compare(instavel(mapa, a.url, agora), instavel(mapa, b.url, agora));
            if (comparacao != 0) {
                return comparacao;
            }
            comparacao = Integer.compare(peso(sa, agora), peso(sb, agora));
            if (comparacao != 0) {
                return comparacao;
            }
            int grupo = peso(sa, agora);
            if (grupo == 2) {
                // Duas fontes que falharam: menos falhas e melhor qualidade antes.
                comparacao = Integer.compare(falhas(sa), falhas(sb));
                if (comparacao != 0) {
                    return comparacao;
                }
                return Integer.compare(altura(b), altura(a));
            }
            if (grupo == 1) {
                // Fontes ainda não testadas mantêm a ordem do catálogo: a lista
                // curada (Saimo/base) vem primeiro e um 1080p desconhecido de
                // lista aleatória não pode passar na frente dela.
                return 0;
            }
            // Duas fontes boas: a de imagem melhor e que abriu mais rápido.
            comparacao = Integer.compare(altura(b), altura(a));
            if (comparacao != 0) {
                return comparacao;
            }
            comparacao = Long.compare(latencia(sa), latencia(sb));
            if (comparacao != 0) {
                return comparacao;
            }
            return Integer.compare(falhas(sa), falhas(sb));
        });
        return copia;
    }

    /**
     * Alguma destas fontes é conhecida por já ter funcionado (e ainda está
     * vale)? Se sim, não vale a pena sondar: abre direto na boa.
     */
    public static synchronized boolean algumaBoa(Context contexto, List<Fonte> fontes) {
        if (fontes == null || fontes.isEmpty()) {
            return false;
        }
        Map<String, Saude> mapa = mapa(contexto);
        long agora = System.currentTimeMillis();
        for (Fonte fonte : fontes) {
            Saude saude = mapa.get(fonte.url);
            if (saude != null && peso(saude, agora) == 0 && !instavel(mapa, fonte.url, agora)) {
                return true;
            }
        }
        return false;
    }

    private static boolean api(String url) {
        return url != null
                && (url.startsWith("https://saimo-tv.com.br/api/stream")
                || url.startsWith("http://saimo-tv.com.br/api/stream")
                || RedeFlix.ehUrl(url));
    }

    private static String servidor(String url) {
        String host = android.net.Uri.parse(url).getHost();
        return host == null ? null : SERVIDOR + host.toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean instavel(Map<String, Saude> mapa, String url, long agora) {
        Saude s = mapa.get(servidor(url));
        return s != null && s.falhas >= QUEDAS_SERVIDOR && agora - s.quando < INSTAVEL_MS;
    }

    /** Uma transmissão ao vivo deste servidor caiu ou não abriu. True = ele já é instável. */
    public static synchronized boolean servidorCaiu(Context contexto, String url) {
        String chave = servidor(url);
        if (chave == null) return false;
        Map<String, Saude> mapa = mapa(contexto);
        Saude antiga = mapa.get(chave);
        long agora = System.currentTimeMillis();
        Saude s = new Saude();
        s.quando = agora;
        s.falhas = antiga == null || agora - antiga.quando > INSTAVEL_MS ? 1 : antiga.falhas + 1;
        mapa.put(chave, s);
        prefs.edit().putString(chave, codificar(s)).apply();
        return s.falhas >= QUEDAS_SERVIDOR;
    }

    /** Tocou firme: o servidor volta à ordem normal. */
    public static synchronized void servidorFirme(Context contexto, String url) {
        String chave = servidor(url);
        if (chave != null && mapa(contexto).remove(chave) != null) prefs.edit().remove(chave).apply();
    }

    /** 0 = boa agora, 1 = desconhecida/vencida, 2 = falhou agora há pouco. */
    private static int peso(Saude saude, long agora) {
        if (saude == null) {
            return 1;
        }
        long idade = agora - saude.quando;
        if (saude.boa && idade < BOA_MS) {
            return 0;
        }
        if (!saude.boa && idade < FALHA_MS) {
            return 2;
        }
        return 1;
    }

    private static long latencia(Saude saude) {
        return saude == null || saude.latencia <= 0 ? Long.MAX_VALUE : saude.latencia;
    }

    private static int falhas(Saude saude) {
        return saude == null ? 0 : saude.falhas;
    }

    /** Altura conhecida da fonte: a medida no player ou a declarada no catálogo. */
    private static int altura(Fonte fonte) {
        if (fonte == null) {
            return 0;
        }
        Saude saude = memoria == null ? null : memoria.get(fonte.url);
        if (saude != null && saude.boa && saude.altura > 0) {
            return saude.altura;
        }
        return alturaDeclarada(fonte.qualidade);
    }

    static int alturaDeclarada(String qualidade) {
        if (qualidade == null || qualidade.isEmpty()) {
            return 0;
        }
        Matcher numero = ALTURA.matcher(qualidade);
        if (numero.find()) {
            try {
                return Integer.parseInt(numero.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        String texto = qualidade.toLowerCase(java.util.Locale.ROOT);
        if (TOKEN_ALTURA.matcher(texto).find()) {
            if (texto.contains("4k") || texto.contains("uhd") || texto.contains("2160")) {
                return 2160;
            }
            return 1080;
        }
        return 0;
    }

    public static synchronized void marcarSucesso(Context contexto, String url, long latenciaMs, int altura) {
        if (url == null || url.isEmpty()) {
            return;
        }
        Map<String, Saude> mapa = mapa(contexto);
        Saude saude = new Saude();
        saude.boa = true;
        saude.quando = System.currentTimeMillis();
        saude.latencia = Math.max(1L, latenciaMs);
        saude.altura = altura;
        saude.falhas = 0;
        mapa.put(url, saude);
        prefs.edit().putString(url, codificar(saude)).apply();
    }

    public static synchronized void marcarFalha(Context contexto, String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        Map<String, Saude> mapa = mapa(contexto);
        Saude antiga = mapa.get(url);
        Saude saude = new Saude();
        saude.boa = false;
        saude.quando = System.currentTimeMillis();
        saude.altura = antiga == null ? 0 : antiga.altura;
        saude.falhas = antiga == null ? 1 : antiga.falhas + 1;
        mapa.put(url, saude);
        prefs.edit().putString(url, codificar(saude)).apply();
    }

    /** Quantas fontes o app já viu funcionar (para exibir nos ajustes). */
    public static synchronized int conhecidas(Context contexto) {
        Map<String, Saude> mapa = mapa(contexto);
        int total = 0;
        long agora = System.currentTimeMillis();
        for (Saude saude : mapa.values()) {
            if (saude.boa && agora - saude.quando < EXPIRA_MS) {
                total++;
            }
        }
        return total;
    }

    public static synchronized void limpar(Context contexto) {
        Map<String, Saude> mapa = mapa(contexto);
        mapa.clear();
        prefs.edit().clear().apply();
    }

    private static synchronized Map<String, Saude> mapa(Context contexto) {
        if (memoria != null) {
            return memoria;
        }
        Map<String, Saude> mapa = new HashMap<>();
        Context app = contexto.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long agora = System.currentTimeMillis();
        for (Map.Entry<String, ?> entrada : prefs.getAll().entrySet()) {
            Saude saude = decodificar(String.valueOf(entrada.getValue()));
            if (saude != null && agora - saude.quando < EXPIRA_MS) {
                mapa.put(entrada.getKey(), saude);
            }
        }
        memoria = mapa;
        return memoria;
    }

    private static String codificar(Saude saude) {
        return (saude.boa ? "1" : "0") + "|" + saude.quando + "|" + saude.latencia
                + "|" + saude.altura + "|" + saude.falhas;
    }

    private static Saude decodificar(String bruto) {
        if (bruto == null) {
            return null;
        }
        String[] partes = bruto.split("\\|");
        if (partes.length < 5) {
            return null;
        }
        try {
            Saude saude = new Saude();
            saude.boa = "1".equals(partes[0]);
            saude.quando = Long.parseLong(partes[1]);
            saude.latencia = Long.parseLong(partes[2]);
            saude.altura = Integer.parseInt(partes[3]);
            saude.falhas = Integer.parseInt(partes[4]);
            return saude;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
