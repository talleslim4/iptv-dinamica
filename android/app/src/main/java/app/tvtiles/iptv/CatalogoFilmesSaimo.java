package app.tvtiles.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser do formato de filmes do Saimo (filmes-*.txt).
 * Linha: Titulo (ano opcional)\tdub=... ou leg=...
 * Valores podem ser ids:18:123456 ou URLs http(s). Quando há URL, usa como fonte.
 */
public final class CatalogoFilmesSaimo {

    private static final Pattern ANO = Pattern.compile("\\s*\\((\\d{4})\\)\\s*$");
    private static final Pattern URL = Pattern.compile("https?://[^,\\s]+");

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

    public static List<Filme> parse(String texto) {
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

            List<String> urls = new ArrayList<>();
            // extrai todas as urls http/https do resto
            Matcher mUrl = URL.matcher(resto);
            while (mUrl.find()) {
                String u = mUrl.group().replaceAll("[,;]+$", "");
                if (!urls.contains(u)) urls.add(u);
            }
            if (urls.isEmpty()) continue; // sem url utilizável

            List<Fonte> fontes = new ArrayList<>();
            for (String u : urls) {
                fontes.add(new Fonte(u, null, null));
            }
            filmes.add(new Filme(tituloBruto, ano, fontes));
        }
        return filmes;
    }
}
