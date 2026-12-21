package app.tvtiles.iptv;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fontes extras das listas públicas (agregar_listas.py no iptv-dinamica, ramo "listas").
 * Dá a cada canal nosso fontes de reserva — o player troca sozinho quando uma cai — e traz
 * os canais "Descobertos" (FAST: Pluto, Samsung, Plex), sem mexer na nossa playlist.
 *
 * extras.txt:  =chave1 chave2 ...   depois  +url\tfonte\tconfiança   (fontes de um canal nosso)
 *              *nome\tlogo\tcat     depois  +url\tfonte\tconfiança   (canal descoberto)
 */
final class Extras {
    private Extras() {}

    private static final String URL = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/listas/extras.txt";
    static final String GRUPO_DESCOBERTOS = "Descobertos";
    /** Descoberto só entra se a melhor fonte tiver esta confiança (deixa FAST, corta duvidoso). */
    private static final int CONF_MINIMA_DESCOBERTO = 80;
    private static final int MAX_EXTRA = 6;

    private static final class Bloco {
        final List<String> chaves;      // apelidos do canal nosso (=linha); vazio em descoberto
        final String nome, logo;        // descoberto
        final List<Fonte> fontes = new ArrayList<>();
        int melhorConf;

        Bloco(List<String> chaves, String nome, String logo) {
            this.chaves = chaves;
            this.nome = nome;
            this.logo = logo;
        }
    }

    /** Baixa e aplica: anexa reservas aos canais e devolve os descobertos a somar à lista. */
    static List<Channel> aplicar(Context contexto, List<Channel> aoVivo) {
        List<Bloco> blocos = carregar(contexto);
        if (blocos.isEmpty()) return Collections.emptyList();

        // Índice das nossas chaves -> canal, e o conjunto do que já é nosso (evita descoberto repetido).
        Map<String, Channel> porChave = new HashMap<>();
        Set<String> nossas = new HashSet<>();
        for (Channel c : aoVivo) {
            for (String k : Guia.candidatas(c.name)) {
                nossas.add(k);
                if (!porChave.containsKey(k)) porChave.put(k, c);
            }
        }

        int reforcados = 0;
        int casados = 0;
        List<Channel> descobertos = new ArrayList<>();
        for (Bloco b : blocos) {
            if (!b.chaves.isEmpty()) {
                Channel alvo = null;
                for (String k : b.chaves) {
                    alvo = porChave.get(k);
                    if (alvo != null) break;
                }
                if (alvo != null) casados++;
                if (alvo != null && anexar(alvo, b.fontes)) {
                    reforcados++;
                    Log.i("Extras", "reforço: " + alvo.name);
                }
            } else if (b.melhorConf >= CONF_MINIMA_DESCOBERTO && !b.fontes.isEmpty()) {
                // Canal que não temos: entra como "Descoberto", se não bater com um nosso.
                boolean repetido = false;
                for (String k : Guia.candidatas(b.nome)) {
                    if (nossas.contains(k)) { repetido = true; break; }
                }
                if (!repetido) {
                    List<Fonte> f = b.fontes.size() > MAX_EXTRA ? b.fontes.subList(0, MAX_EXTRA) : b.fontes;
                    descobertos.add(new Channel(b.nome, b.logo, GRUPO_DESCOBERTOS, new ArrayList<>(f)));
                }
            }
        }
        Log.i("Extras", casados + " canais casados, " + reforcados + " com reserva nova, "
                + descobertos.size() + " descobertos");
        return descobertos;
    }

    /** Anexa até MAX_EXTRA fontes novas no fim (a nossa continua sendo a primeira tentada). */
    private static boolean anexar(Channel canal, List<Fonte> novas) {
        int somadas = 0;
        for (Fonte nova : novas) {
            if (somadas >= MAX_EXTRA) break;
            boolean jaTem = false;
            for (Fonte f : canal.fontes) {
                if (f.url.equals(nova.url)) { jaTem = true; break; }
            }
            if (!jaTem) { canal.fontes.add(nova); somadas++; }
        }
        return somadas > 0;
    }

    private static List<Bloco> carregar(Context contexto) {
        File cache = new File(contexto.getCacheDir(), "extras.cache");
        String texto = null;
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 86_400_000L) {
            texto = CatalogoRemoto.lerArquivo(cache);
        }
        if (texto == null || texto.length() < 50) {
            String baixado = CatalogoRemoto.baixar(URL);
            if (baixado != null && baixado.length() > 50) {
                CatalogoRemoto.gravarArquivo(cache, baixado);
                texto = baixado;
            } else if (cache.exists()) {
                texto = CatalogoRemoto.lerArquivo(cache);
            }
        }
        if (texto == null) return Collections.emptyList();

        List<Bloco> blocos = new ArrayList<>();
        Bloco atual = null;
        for (String linha : texto.split("\n")) {
            if (linha.isEmpty() || linha.charAt(0) == '#') continue;
            char t = linha.charAt(0);
            if (t == '=') {
                List<String> chaves = new ArrayList<>();
                for (String k : linha.substring(1).trim().split(" ")) {
                    if (!k.isEmpty()) chaves.add(k);
                }
                atual = new Bloco(chaves, null, null);
                blocos.add(atual);
            } else if (t == '*') {
                String[] c = linha.substring(1).split("\t", -1);
                atual = new Bloco(Collections.emptyList(), c[0].trim(),
                        c.length > 1 ? c[1].trim() : "");
                blocos.add(atual);
            } else if (t == '+' && atual != null) {
                String[] c = linha.substring(1).split("\t");
                if (c.length < 1 || c[0].isEmpty()) continue;
                atual.fontes.add(new Fonte(c[0].trim(), null, null));
                int conf = 0;
                if (c.length >= 3) {
                    try { conf = Integer.parseInt(c[2].trim()); } catch (NumberFormatException ignorada) {}
                }
                if (conf > atual.melhorConf) atual.melhorConf = conf;
            }
        }
        return blocos;
    }
}
