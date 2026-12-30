package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Links das listas, trocados na Central de atualizações. O link fica salvo; quando ele cai, o
 * backup assume sozinho (a lista e o site oficiais e, sem rede, a última cópia do aparelho).
 */
final class Links {

    static final String CANAIS = "canais";
    static final String FILMES = "filmes";

    static final int PELO_LINK = 1;
    static final int BACKUP = 2;
    static final int COPIA = 3;

    private Links() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("links", Context.MODE_PRIVATE);
    }

    /** O link trocado pela pessoa; "" quando vale o original. */
    static String trocado(Context c, String tipo) {
        return prefs(c).getString(tipo, "");
    }

    /** O link em uso agora. */
    static String atual(Context c, String tipo) {
        String t = trocado(c, tipo);
        if (!t.isEmpty()) return t;
        return CANAIS.equals(tipo) ? CatalogoRemoto.URL_PLAYLIST : Fontes.filmes();
    }

    static void trocar(Context c, String tipo, String link) {
        prefs(c).edit().putString(tipo, link).remove(tipo + "_como").remove(tipo + "_quando")
                .remove(tipo + "_total").apply();
        vencerCopias(c);
    }

    /** Guarda de onde veio a última leitura. total: canais na lista (0 = não se aplica). */
    static void marcar(Context c, String tipo, int como, int total) {
        SharedPreferences.Editor e = prefs(c).edit().putInt(tipo + "_como", como).putInt(tipo + "_total", total);
        if (como != COPIA) e.putLong(tipo + "_quando", System.currentTimeMillis());
        e.apply();
    }

    /** "funcionando · versão de 24/12 às 10:32 · 550 canais". */
    static String situacao(Context c, String tipo) {
        SharedPreferences p = prefs(c);
        int como = p.getInt(tipo + "_como", 0);
        if (como == 0) return "guardada no aparelho";
        StringBuilder s = new StringBuilder(como == PELO_LINK ? "funcionando"
                : CANAIS.equals(tipo) ? "link sem resposta, usando o backup" : "link sem resposta");
        long quando = p.getLong(tipo + "_quando", 0);
        if (quando > 0) {
            s.append(" · versão de ").append(new SimpleDateFormat("dd/MM 'às' HH:mm", Locale.ROOT).format(new Date(quando)));
        }
        int total = p.getInt(tipo + "_total", 0);
        if (total > 0) s.append(" · ").append(total).append(" canais");
        return s.toString();
    }

    static boolean caiu(Context c, String tipo) {
        return prefs(c).getInt(tipo + "_como", 0) > PELO_LINK;
    }

    /** Põe https:// quando falta; o site de filmes termina em "/". "" se não parecer um endereço. */
    static String arrumar(String tipo, String digitado) {
        String t = digitado == null ? "" : digitado.trim().replace(" ", "");
        if (t.isEmpty()) return "";
        // Campo já vem com "https://": quem digita o endereço inteiro fica com dois.
        int ultimo = Math.max(t.lastIndexOf("http://"), t.lastIndexOf("https://"));
        if (t.startsWith("https://http") && ultimo == 8) t = t.substring(8);
        if (!t.contains("://")) t = "https://" + t;
        String minusculo = t.toLowerCase(Locale.ROOT);
        if (!(minusculo.startsWith("http://") || minusculo.startsWith("https://"))
                || t.indexOf('.', t.indexOf("://") + 3) < 0) return "";
        if (FILMES.equals(tipo) && !t.endsWith("/")) t += "/";
        return t;
    }

    /** O endereço responde com uma lista que o app entende? Rede: fora da thread da tela. */
    static boolean serve(String tipo, String link) {
        if (CANAIS.equals(tipo)) return contarCanais(CatalogoRemoto.baixarPuro(link)) > 0;
        String indice = CatalogoRemoto.baixar(link + "indice.txt");
        return indice != null && indice.contains("base:");
    }

    static int contarCanais(String m3u) {
        int n = 0;
        if (m3u == null) return 0;
        for (int i = m3u.indexOf("#EXTINF"); i >= 0; i = m3u.indexOf("#EXTINF", i + 7)) n++;
        return n;
    }

    /** As cópias continuam no aparelho (servem de backup), mas a próxima leitura busca de novo. */
    static void vencerCopias(Context c) {
        for (File pasta : new File[]{c.getExternalFilesDir(null), c.getFilesDir(), c.getCacheDir()}) {
            File[] arquivos = pasta == null ? null : pasta.listFiles();
            if (arquivos == null) continue;
            for (File f : arquivos) {
                String n = f.getName();
                if (n.startsWith("fonte-") || n.startsWith("filmes-") || n.equals("fontes.json")) {
                    f.setLastModified(1000);
                }
            }
        }
    }

    /** "Baixar listas agora": confere os dois links já; o resto a tela inicial baixa ao voltar. */
    static void baixarAgora(Context c) {
        vencerCopias(c);
        CatalogoRemoto.lerPlaylist(c);
        CatalogoRemoto.basesFilmes(c);
    }
}
