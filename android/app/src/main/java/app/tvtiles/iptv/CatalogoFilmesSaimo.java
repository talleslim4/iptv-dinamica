package app.tvtiles.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser do formato de filmes do Saimo (filmes-*.txt).
 * Linha: Titulo (ano opcional)\tdub=... ou leg=...
 * Valores podem ser ids:18:123456 ou URLs http(s). Quando há URL, usa como fonte.
 */
public final class CatalogoFilmesSaimo {

    private static final Pattern ANO = Pattern.compile("\\s*\\((\\d{4})\\)\\s*$");

    private CatalogoFilmesSaimo() {
    }

    public static class Filme {
        public final String titulo;
        public final String ano;
        public final List<Fonte> fontes;

        public Filme(String titulo, String ano, List<Fonte> fontes) {
            this.titulo = titulo;
            this.ano = ano;
            this.fontes = fontes;
        }
    }

    public static final String DUBLADO = "Dublado";
    public static final String LEGENDADO = "Legendado";

    /**
     * Servidores numerados do indice.txt ("base: N url"). Os códigos "N:id" apontam para eles
     * (Cloudflare R2 e afins, sem limite). Os links diretos das listas caem numa conta de teste
     * com velocidade limitada: o filme começa e para. Por isso os códigos vão primeiro.
     */
    public static Map<String, String> lerBases(String indice) {
        Map<String, String> bases = new HashMap<>();
        if (indice == null) return bases;
        for (String linha : indice.split("\r?\n")) {
            if (!linha.startsWith("base:")) continue;
            String[] partes = linha.substring(5).trim().split("\\s+");
            if (partes.length >= 2 && !partes[1].contains("desativado.invalid")) {
                bases.put(partes[0], partes[1]);
            }
        }
        return bases;
    }

    static List<String> links(String valor, Map<String, String> bases) {
        // Mantem a ordem do arquivo (a API do Saimo vem como primeiro link direto) e tira repetidos.
        List<String> saida = new ArrayList<>();
        for (String parte : valor.split(",")) {
            String p = parte.trim();
            if (p.isEmpty()) continue;
            String url;
            if (p.startsWith("http")) {
                url = p;
            } else {
                int dois = p.indexOf(':');
                if (dois <= 0) continue;
                String base = bases.get(p.substring(0, dois));
                String id = p.substring(dois + 1);
                if (base == null || id.isEmpty()) continue;
                String ultimo = id.substring(id.lastIndexOf('/') + 1);
                if (!ultimo.contains(".")) id = id + ".mp4";
                url = base + id;
            }
            if (!saida.contains(url)) saida.add(url);
            // Fonte reserva: a mesma API da RedeFlix por tras do redirecionador do Saimo.
            String reserva = RedeFlix.deSaimo(url);
            if (reserva != null && !saida.contains(reserva)) saida.add(reserva);
        }
        return saida;
    }

    public static List<Filme> parse(String texto) {
        return parse(texto, new HashMap<>());
    }

    public static List<Filme> parse(String texto, Map<String, String> bases) {
        List<Filme> filmes = new ArrayList<>();
        if (texto == null) return filmes;
        for (String bruta : texto.split("\\r?\\n")) {
            String linha = bruta.trim();
            if (linha.isEmpty()) continue;
            int tab = linha.indexOf('\t');
            if (tab <= 0) continue;
            String tituloBruto = linha.substring(0, tab).trim();
            String resto = linha.substring(tab + 1).trim();
            if (tituloBruto.isEmpty() || resto.isEmpty()) continue;

            String ano = null;
            Matcher mAno = ANO.matcher(tituloBruto);
            if (mAno.find()) {
                ano = mAno.group(1);
                tituloBruto = tituloBruto.substring(0, mAno.start()).trim();
            }

            // "dub=..." e "leg=..." viram fontes marcadas "Dublado" / "Legendado".
            List<Fonte> fontes = new ArrayList<>();
            for (String campo : resto.split("\t")) {
                int igual = campo.indexOf('=');
                if (igual <= 0) continue;
                String chave = campo.substring(0, igual).trim().toLowerCase(java.util.Locale.ROOT);
                String rotulo = chave.equals("dub") ? DUBLADO : chave.equals("leg") ? LEGENDADO : null;
                if (rotulo == null) continue;
                for (String u : links(campo.substring(igual + 1), bases)) {
                    fontes.add(new Fonte(u, null, null, rotulo));
                }
            }
            if (fontes.isEmpty()) continue; // sem link utilizável
            filmes.add(new Filme(tituloBruto, ano, fontes));
        }
        return filmes;
    }
}
