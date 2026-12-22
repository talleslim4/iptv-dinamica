package app.tvtiles.iptv;

import android.content.Context;

import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Programação "Agora / A seguir" da grade ao vivo. O GitHub (gerar_guia.py no iptv-dinamica)
 * junta os guias públicos de TV brasileira e publica só as próximas horas em guia.txt;
 * aqui o canal é achado pelo nome normalizado, com a MESMA regra de lá.
 */
final class Guia {
    private Guia() {}

    static final class Programa {
        final long inicio, fim;   // segundos UTC
        final String titulo;

        Programa(long inicio, long fim, String titulo) {
            this.inicio = inicio;
            this.fim = fim;
            this.titulo = titulo;
        }

        /** 0 a 1: quanto já passou. */
        float progresso(long agora) {
            return fim <= inicio ? 0f : Math.max(0f, Math.min(1f, (agora - inicio) / (float) (fim - inicio)));
        }

        String hora() {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(inicio * 1000L);
            return String.format(Locale.ROOT, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY),
                    c.get(java.util.Calendar.MINUTE));
        }
    }

    private static final String URL = "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/guia/guia.txt";
    private static volatile Map<String, List<Programa>> guia = Collections.emptyMap();
    private static volatile long carregadoEm;
    private static final Map<String, String> CACHE_CHAVE = Collections.synchronizedMap(new HashMap<>());

    /** Baixa o guia (cópia local de 1 h). Rede: chamar fora da tela. */
    static boolean carregar(Context contexto) {
        if (System.currentTimeMillis() - carregadoEm < 3600_000L && !guia.isEmpty()) return false;
        File cache = new File(contexto.getCacheDir(), "guia.cache");
        String texto = null;
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 3600_000L) {
            texto = CatalogoRemoto.lerArquivo(cache);
        }
        if (texto == null || texto.length() < 100) {
            String baixado = CatalogoRemoto.baixar(URL);
            if (baixado != null && baixado.length() > 100) {
                CatalogoRemoto.gravarArquivo(cache, baixado);
                texto = baixado;
            } else if (cache.exists()) {
                texto = CatalogoRemoto.lerArquivo(cache);
            }
        }
        if (texto == null) return false;
        Map<String, List<Programa>> novo = new HashMap<>();
        List<Programa> atual = null;
        for (String linha : texto.split("\n")) {
            if (linha.startsWith("@")) {
                atual = new ArrayList<>();
                novo.put(linha.substring(1).trim(), atual);
            } else if (atual != null) {
                String[] c = linha.split("\t", 3);
                if (c.length < 3) continue;
                try {
                    atual.add(new Programa(Long.parseLong(c[0]), Long.parseLong(c[1]), c[2].trim()));
                } catch (NumberFormatException ignorada) {
                    // linha estragada
                }
            }
        }
        guia = novo;
        carregadoEm = System.currentTimeMillis();
        android.util.Log.i("Guia", "programação de " + novo.size() + " canais");
        return true;
    }

    /** [agora, a seguir] do canal; null onde não há. */
    static Programa[] agoraEDepois(Channel canal) {
        Programa[] r = new Programa[2];
        List<Programa> lista = programas(canal.name);
        if (lista == null) return r;
        long agora = System.currentTimeMillis() / 1000L;
        for (int i = 0; i < lista.size(); i++) {
            Programa p = lista.get(i);
            if (p.inicio <= agora && agora < p.fim) {
                r[0] = p;
                if (i + 1 < lista.size()) r[1] = lista.get(i + 1);
                return r;
            }
            if (p.inicio > agora) {
                r[1] = p;
                return r;
            }
        }
        return r;
    }

    static boolean temGuia(Channel canal) {
        return programas(canal.name) != null;
    }

    private static List<Programa> programas(String nome) {
        Map<String, List<Programa>> g = guia;
        if (g.isEmpty() || nome == null) return null;
        String achada = CACHE_CHAVE.get(nome);
        if (achada == null) {
            achada = "";
            for (String k : candidatas(nome)) {
                if (g.containsKey(k)) {
                    achada = k;
                    break;
                }
            }
            CACHE_CHAVE.put(nome, achada);
        }
        return achada.isEmpty() ? null : g.get(achada);
    }

    // ---- Mesma normalização do gerar_guia.py ----

    private static final Set<String> DESCARTAR = new HashSet<>(Arrays.asList(
            "hd", "fhd", "uhd", "sd", "4k", "h264", "h265", "hevc", "tv", "ao", "vivo", "oficial"));
    private static final Set<String> PRACAS = new HashSet<>(Arrays.asList(
            "sp", "rj", "mg", "df", "rs", "pr", "ba", "pe", "ce", "go", "am", "pa", "sc", "es",
            "mt", "ms", "rn", "pb", "al", "se", "pi", "ma", "to", "ro", "ac", "ap", "rr",
            "brasilia", "nacional", "interior", "capital", "rio", "paulo", "sao"));
    private static final Pattern REGIAO = Pattern.compile("^[^/]{2,40}/[a-z]{2}\\s+");
    private static final Pattern PARENTESES = Pattern.compile("[\\(\\[][^\\)\\]]*[\\)\\]]");
    private static final Pattern PALAVRA = Pattern.compile("[a-z0-9]+");
    private static final Pattern RESOLUCAO = Pattern.compile("\\d{3,4}p");

    static List<String> partes(String nome) {
        String s = Normalizer.normalize(nome.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{Mn}", "");
        s = REGIAO.matcher(s.trim()).replaceFirst("");
        s = PARENTESES.matcher(s).replaceAll(" ");
        s = s.replace("+", " plus ").replace("&", " e ").replace(" and ", " e ");
        List<String> r = new ArrayList<>();
        Matcher m = PALAVRA.matcher(s);
        while (m.find()) {
            String p = m.group();
            if (!DESCARTAR.contains(p) && !RESOLUCAO.matcher(p).matches()) r.add(p);
        }
        return r;
    }

    private static final Set<String> PREFIXOS = new HashSet<>(Arrays.asList("rede", "canal", "the"));

    static List<String> candidatas(String nome) {
        List<String> p = partes(nome);
        while (p.size() > 1 && PRACAS.contains(p.get(p.size() - 1))) p.remove(p.size() - 1);
        List<String> base = new ArrayList<>();
        base.add(android.text.TextUtils.join("", p));
        if (p.size() > 1 && PREFIXOS.contains(p.get(0))) {
            base.add(android.text.TextUtils.join("", p.subList(1, p.size())));
        }
        List<String> r = new ArrayList<>();
        for (String t : base) {
            adicionar(r, t);
            if (t.endsWith("tv") && t.length() > 4) adicionar(r, t.substring(0, t.length() - 2));
            if (t.endsWith("channel") && t.length() > 9) adicionar(r, t.substring(0, t.length() - 7));
        }
        return r;
    }

    private static void adicionar(List<String> r, String k) {
        if (!k.isEmpty() && !r.contains(k)) r.add(k);
    }
}
