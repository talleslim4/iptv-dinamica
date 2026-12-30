package app.tvtiles.iptv;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolução real das fontes de filmes e séries, medida todo dia no GitHub
 * (medir_qualidade.py no iptv-dinamica, arquivo qualidade.txt do ramo "filmes").
 * Ordena as fontes da melhor para a pior e dá o selo FHD/HD.
 */
final class Qualidade {
    private Qualidade() {}

    /** link do filme → altura da imagem (0 = não abriu na medição). */
    private static final Map<String, Integer> FILMES = Collections.synchronizedMap(new HashMap<>());
    /** "título da série\tservidor" → altura (medida no 1º episódio). */
    private static final Map<String, Integer> SERIES = Collections.synchronizedMap(new HashMap<>());
    private static volatile long carregadoEm;

    /** Baixa o qualidade.txt (cópia local de 6 h). Rede: chamar fora da tela. */
    static void carregar(Context contexto) {
        if (System.currentTimeMillis() - carregadoEm < 6 * 3600_000L) return;
        File cache = new File(contexto.getCacheDir(), "filmes-qualidade.cache");
        String texto = CatalogoRemoto.textoGithub(cache, "qualidade.txt");
        if (texto == null) return;
        for (String linha : texto.split("\n")) {
            String[] c = linha.split("\t", -1);
            try {
                if (c.length >= 4 && c[0].equals("f")) FILMES.put(c[1], Integer.parseInt(c[2]));
                else if (c.length >= 5 && c[0].equals("s")) SERIES.put(c[1] + "\t" + c[2], Integer.parseInt(c[3]));
            } catch (NumberFormatException ignorada) {
                // linha estragada
            }
        }
        carregadoEm = System.currentTimeMillis();
        android.util.Log.i("Qualidade", "medidos: " + FILMES.size() + " links de filmes, " + SERIES.size() + " de séries");
    }

    /** Altura medida (-1 = não medido). serie = título da série, ou null para filme. */
    static int altura(Fonte f, String serie) {
        Integer a = serie == null ? FILMES.get(f.url) : SERIES.get(serie + "\t" + servidor(f.url));
        return a == null ? -1 : a;
    }

    /**
     * Fontes por código (de uma base do indice.txt) do melhor para o pior; os links diretos,
     * de velocidade limitada, continuam por último. Não medido ou que não abriu na medição
     * (servidor ocupado, quase sempre) fica no meio, como se fosse 500p.
     */
    static void ordenar(List<Fonte> fontes, String serie, Collection<String> bases) {
        if (fontes.size() < 2 || (FILMES.isEmpty() && SERIES.isEmpty())) return;
        List<Fonte> copia = new ArrayList<>(fontes);
        Collections.sort(copia, (a, b) -> {
            // A API do Saimo novo e a fonte principal: fica sempre na frente, mesmo que ainda
            // nao tenha medida ou que tenha falhado uma vez em outro titulo.
            int aa = api(a) ? 0 : 1, ab = api(b) ? 0 : 1;
            if (aa != ab) return Integer.compare(aa, ab);
            int da = direto(a, bases), db = direto(b, bases);
            if (da != db) return Integer.compare(da, db);
            return Integer.compare(peso(b, serie), peso(a, serie));
        });
        fontes.clear();
        fontes.addAll(copia);
    }

    /** "FHD", "HD" ou "" pela melhor fonte medida. */
    static String selo(List<Fonte> fontes, String serie) {
        int melhor = 0;
        for (Fonte f : fontes) melhor = Math.max(melhor, altura(f, serie));
        return melhor >= 1000 ? "FHD" : melhor >= 700 ? "HD" : "";
    }

    private static int peso(Fonte f, String serie) {
        int a = altura(f, serie);
        return a <= 0 ? 500 : a;
    }

    static boolean api(Fonte f) {
        return f != null && f.url != null
                && (f.url.startsWith("https://saimo-tv.com.br/api/stream")
                || f.url.startsWith("http://saimo-tv.com.br/api/stream")
                || RedeFlix.ehUrl(f.url));
    }

    private static int direto(Fonte f, Collection<String> bases) {
        if (bases == null) return 0;
        for (String b : bases) if (f.url.startsWith(b)) return 0;
        return 1;
    }

    static String servidor(String url) {
        try {
            java.net.URI u = new java.net.URI(url);
            return u.getPort() < 0 ? u.getHost() : u.getHost() + ":" + u.getPort();
        } catch (Exception e) {
            return "";
        }
    }
}
