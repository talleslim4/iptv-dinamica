package app.tvtiles.iptv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Organiza os canais em seções:
 *   1. Favoritos (curados, na ordem definida)
 *   2. Categorias em ordem alfabética: o tipo de conteúdo (group-title
 *      traduzido) e "Pluto TV" (nome contém "pluto")
 */
public final class Sections {

    private static final String[] FAVORITOS = {
            "Globo RJ",
            "TV Globo Brasilia (1080p)",
            "SBT Nacional (1080p)",
            "Rede TV! SD (720p)",
            "Band (720p)",
            "Record (720p)",
            "RecordTV Interior SP",
            "CazeTV",
            "TLC Latin America Brazil (720p)",
            "Telecine Action (1080p)",
            "CNN Brasil (1080p)",
            "Nickelodeon (Brazil) (480p)",
            "MTV Biggest Pop BR (1080p)",
            "TV Brasil (720p)",
    };

    /**
     * Nomes curados que não existem mais no catálogo (os espelhos antigos
     * morreram) e o canal vivo equivalente, na mesma ordem de preferência.
     */
    private static final String[][] APELIDOS = {
            {"Globo RJ", "Rede Globo"},
            {"Globo RJ", "TV Globo Brasilia"},
            {"Rede TV! SD (720p)", "RedeTV!"},
            {"TLC Latin America Brazil (720p)", "TLC"},
            {"MTV Biggest Pop BR (1080p)", "MTV"},
            {"Nickelodeon (Brazil) (480p)", "Nickelodeon"},
    };

    /** chave em inglês -> rótulo em português */
    private static final String[][] TRADUCOES = {
            // listas em inglês (iptv-org, Free-TV, Saimo)
            {"News", "Notícias"},
            {"Sports", "Esportes"},
            {"Movies", "Filmes"},
            {"Series", "Séries"},
            {"Entertainment", "Entretenimento"},
            {"Kids", "Infantil"},
            {"Animation", "Animação"},
            {"Documentary", "Documentário"},
            {"Documentaries", "Documentário"},
            {"Music", "Música"},
            {"Comedy", "Comédia"},
            {"Culture", "Cultura"},
            {"Lifestyle", "Estilo de vida"},
            {"Education", "Educação"},
            {"Religious", "Religioso"},
            {"Cooking", "Culinária"},
            {"Outdoor", "Ao ar livre"},
            {"Classic", "Clássicos"},
            {"Shop", "Compras"},
            {"Auto", "Automotivo"},
            {"Family", "Família"},
            {"Travel", "Viagem"},
            {"Public", "Público"},
            {"Legislative", "Legislativo"},
            {"General", "Geral"},
            // listas em português (Ramys, iptv-com, canais-m3u)
            {"TV Aberta", "TV Aberta"},
            {"Aberta", "TV Aberta"},
            {"Abertos", "TV Aberta"},
            {"Canais Abertos", "TV Aberta"},
            {"24 Horas", "24 Horas"},
            {"Filmes e Séries", "Filmes"},
            {"Filmes e Series", "Filmes"},
            {"Filmes e Seriés", "Filmes"},
            {"Filmes/Séries", "Filmes"},
            {"Filmes", "Filmes"},
            {"Séries", "Séries"},
            {"Series", "Séries"},
            {"Notícias", "Notícias"},
            {"Noticias", "Notícias"},
            {"Esportes", "Esportes"},
            {"Infantil", "Infantil"},
            {"Infantis", "Infantil"},
            {"Variedades", "Variedades"},
            {"Documentário", "Documentário"},
            {"Documentários", "Documentário"},
            {"Documentarios", "Documentário"},
            {"Religioso", "Religioso"},
            {"Religiosos", "Religioso"},
            {"Música", "Música"},
            {"Musica", "Música"},
            {"Culinária", "Culinária"},
            {"Comédia", "Comédia"},
            // grupos por marca, comuns nas listas grandes -> gênero equivalente
            {"Discovery", "Documentário"},
            {"HBO", "Filmes"},
            {"Telecine", "Filmes"},
            {"Premiere", "Filmes"},
            {"ESPN", "Esportes"},
            {"Record", "TV Aberta"},
            {"SBT", "TV Aberta"},
            {"Globo", "TV Aberta"},
            {"Band", "TV Aberta"},
            {"Canais", "Outros canais"},
            {"Canal", "Outros canais"},
    };

    private Sections() {
    }

    /** MainActivity liga em aparelho com tela/saída 4K. */
    static volatile boolean mostrar4k;

    private static final java.util.regex.Pattern MARCA_4K = java.util.regex.Pattern.compile(
            "(?i)(?<![a-z])(4k|uhd|2160p?|ultra ?hd)(?![a-z])");

    static boolean eh4k(String texto) {
        return texto != null && MARCA_4K.matcher(texto).find();
    }

    /** Canais ao vivo e filmes com alguma fonte 4K; as fontes 4K vão para a frente. */
    static List<Channel> canais4k(List<Channel> canais) {
        List<Channel> lista = new ArrayList<>();
        for (Channel canal : canais) {
            if (CatalogoRemoto.GRUPO_SERIES.equals(canal.group)) continue;
            boolean nome4k = eh4k(canal.name);
            List<Fonte> primeiro = new ArrayList<>();
            List<Fonte> resto = new ArrayList<>();
            for (Fonte f : canal.fontes) {
                if (nome4k || eh4k(f.url) || eh4k(f.qualidade)) primeiro.add(f);
                else resto.add(f);
            }
            if (primeiro.isEmpty()) continue;
            primeiro.addAll(resto);
            String nome = nome4k ? canal.name : canal.name + "  · 4K";
            lista.add(new Channel(nome, canal.logo, canal.group, primeiro));
        }
        return lista;
    }

    public static List<Section> construir(List<Channel> canais) {
        return construir(canais, java.util.Collections.emptySet());
    }

    /**
     * @param favoritos chaves (nome normalizado) marcadas pelo usuário. Vazio
     *                  cai na seleção curada abaixo, para o app não abrir sem
     *                  nenhum atalho no primeiro uso.
     */
    public static List<Section> construir(List<Channel> canais, java.util.Set<String> favoritos) {
        List<Section> secoes = new ArrayList<>();
        Section inicio = new Section(TITULO_INICIO, new ArrayList<>());
        inicio.esInicio = true;
        secoes.add(inicio);
        secoes.add(new Section("🔧 Ajustes", new ArrayList<>(), false, true));
        secoes.add(new Section("🔍 Buscar canais", new ArrayList<>(), false, false, true));
        // "Jogos de hoje" (agenda ESPN) removida a pedido. Para religar:
        // secoes.add(new Section("Jogos de hoje  ›", new ArrayList<>(), true));

        // Favoritos do usuário; se ele ainda não marcou nada, usa a curadoria.
        List<Channel> favoritosVivos = new ArrayList<>();
        if (favoritos != null && !favoritos.isEmpty()) {
            for (Channel canal : canais) {
                if (favoritos.contains(canal.name.trim().toLowerCase(java.util.Locale.ROOT))) {
                    favoritosVivos.add(canal);
                }
            }
        }
        if (!favoritosVivos.isEmpty()) {
            secoes.add(new Section("★ Favoritos", favoritosVivos));
        } else {
            List<Channel> curados = new ArrayList<>();
            for (String nome : FAVORITOS) {
                Channel achado = procurar(canais, nome);
                if (achado != null && !curados.contains(achado)) {
                    curados.add(achado);
                }
            }
            if (!curados.isEmpty()) {
                secoes.add(new Section("★ Favoritos", curados));
            }
        }

        // Aparelho 4K (Mi Stick): seção que junta o que as fontes têm em 4K/UHD, com as
        // fontes 4K na frente. Na TV box (720p) não aparece.
        if (mostrar4k) {
            List<Channel> uhd = canais4k(canais);
            if (!uhd.isEmpty()) secoes.add(new Section("✨ 4K e UHD", uhd));
        }

        // Filmes do catálogo (com capa) ganham seção própria, em grade, logo depois dos favoritos.
        List<Channel> filmes = new ArrayList<>();
        List<Channel> series = new ArrayList<>();
        List<Channel> semFilmes = new ArrayList<>(canais.size());
        for (Channel canal : canais) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(canal.group)) {
                filmes.add(canal);
            } else if (CatalogoRemoto.GRUPO_SERIES.equals(canal.group)) {
                series.add(canal);
            } else {
                semFilmes.add(canal);
            }
        }
        if (!filmes.isEmpty()) {
            Section grade = new Section(CatalogoRemoto.GRUPO_FILMES, filmes);
            grade.esGrade = true;
            secoes.add(grade);
        }
        if (!series.isEmpty()) {
            Section grade = new Section(CatalogoRemoto.GRUPO_SERIES, series);
            grade.esGrade = true;
            secoes.add(grade);
        }
        List<Channel> criancas = infantis(canais);
        if (!criancas.isEmpty()) {
            Section grade = new Section(GRUPO_INFANTIL, criancas);
            grade.esGrade = true;
            secoes.add(grade);
        }
        canais = semFilmes;

        List<Channel> pluto = new ArrayList<>();
        for (Channel canal : canais) {
            if (canal.name.toLowerCase().contains("pluto")) {
                pluto.add(canal);
            }
        }

        Map<String, List<Channel>> porRotulo = new LinkedHashMap<>();
        if (!pluto.isEmpty()) {
            porRotulo.put("Pluto TV", pluto);
        }
        java.util.Set<Channel> doPluto = new java.util.HashSet<>(pluto);
        for (Channel canal : canais) {
            if (doPluto.contains(canal)) {
                continue;
            }
            String rotulo = rotuloDe(canal);
            List<Channel> lista = porRotulo.get(rotulo);
            if (lista == null) {
                lista = new ArrayList<>();
                porRotulo.put(rotulo, lista);
            }
            lista.add(canal);
        }

        // Categorias em ordem alfabética (sem diferenciar acento nem maiúscula:
        // "Música" fica entre "Infantil" e "Notícias").
        final java.text.Collator alfabeto = java.text.Collator.getInstance(new java.util.Locale("pt", "BR"));
        alfabeto.setStrength(java.text.Collator.PRIMARY);
        List<String> rotulos = new ArrayList<>(porRotulo.keySet());
        Collections.sort(rotulos, alfabeto);
        for (String rotulo : rotulos) {
            List<Channel> lista = porRotulo.get(rotulo);
            if (lista != null && !lista.isEmpty()) {
                secoes.add(new Section(rotulo, lista));
            }
        }

        return organizar(secoes);
    }

    /** Desenhos para adulto: ficam fora da seção Kids mesmo sendo animação. */
    private static final String[] NAO_INFANTIS = {
            "south park", "adult swim", "family guy", "rick and morty", "rick e morty",
            "beavis", "comedy central", "+18", "adulto",
    };

    /** Pistas no nome de canal infantil, de desenho ou de anime. */
    private static final String[] PISTAS_INFANTIS = {
            "kids", "infantil", "cartoon", "desenho", "anime", "nick", "gloob", "disney",
            "toon", "boomerang", "baby", "bebê", "dragon ball", "naruto", "one piece",
            "pokemon", "pokémon", "turma da m", "bob esponja", "ra tim bum", "rá tim bum",
            "zoomoo", "dumdum", "peppa", "patati", "galinha pintadinha", "tokusat",
            "oggy", "avatar: a lenda",
    };

    /** Canal infantil, de desenho ou de anime (pela categoria ou pelo nome). */
    public static boolean infantil(Channel canal) {
        String nome = canal.name == null ? "" : canal.name.toLowerCase(java.util.Locale.ROOT);
        for (String fora : NAO_INFANTIS) {
            if (nome.contains(fora)) {
                return false;
            }
        }
        if (canal.group != null) {
            for (String parte : canal.group.split(";")) {
                String r = rotulo(parte);
                if (r.equals("Infantil") || r.equals("Animação")) {
                    return true;
                }
            }
            String grupo = canal.group.toLowerCase(java.util.Locale.ROOT);
            if (grupo.contains("infant") || grupo.contains("kids") || grupo.contains("desenho")
                    || grupo.contains("anime") || grupo.contains("cartoon")) {
                return true;
            }
        }
        for (String pista : PISTAS_INFANTIS) {
            if (nome.contains(pista)) {
                return true;
            }
        }
        return false;
    }

    static final String GRUPO_INFANTIL = "🧸 Infantil";
    static final String TITULO_INICIO = "Início";

    /**
     * Menu na ordem do esboço: Início, Buscar, Favoritos, Filmes, Séries, Infantil, 4K;
     * depois o título "AO VIVO" com as categorias de canais; Ajustes por último.
     */
    private static List<Section> organizar(List<Section> secoes) {
        String[] ordem = {TITULO_INICIO, "🔍 Buscar canais", "★ Favoritos", CatalogoRemoto.GRUPO_FILMES,
                CatalogoRemoto.GRUPO_SERIES, GRUPO_INFANTIL, "✨ 4K e UHD"};
        List<Section> topo = new ArrayList<>();
        List<Section> resto = new ArrayList<>(secoes);
        for (String t : ordem) {
            for (Section s : secoes) {
                if (s.titulo.equals(t)) {
                    topo.add(s);
                    resto.remove(s);
                    break;
                }
            }
        }
        Section ajustes = null;
        for (Section s : resto) {
            if (s.esAjustes) ajustes = s;
        }
        resto.remove(ajustes);
        List<Section> fim = new ArrayList<>(topo);
        if (!resto.isEmpty()) {
            Section cab = new Section("AO VIVO", new ArrayList<>());
            cab.esCabecalho = true;
            fim.add(cab);
            fim.addAll(resto);
        }
        if (ajustes != null) fim.add(ajustes);
        return fim;
    }

    /**
     * Tudo que é de criança junto: canais infantis ao vivo primeiro, depois desenhos e
     * séries, depois filmes (estes já vêm dos mais populares para os menos).
     */
    static List<Channel> infantis(List<Channel> canais) {
        List<Channel> aoVivo = new ArrayList<>();
        List<Channel> series = new ArrayList<>();
        List<Channel> filmes = new ArrayList<>();
        for (Channel c : canais) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group)) {
                if (CatalogoRemoto.infantil(c)) filmes.add(c);
            } else if (CatalogoRemoto.GRUPO_SERIES.equals(c.group)) {
                if (CatalogoRemoto.infantil(c)) series.add(c);
            } else if (infantil(c)) {
                aoVivo.add(c);
            }
        }
        final java.text.Collator alfabeto = java.text.Collator.getInstance(new java.util.Locale("pt", "BR"));
        alfabeto.setStrength(java.text.Collator.PRIMARY);
        Collections.sort(aoVivo, (a, b) -> alfabeto.compare(a.name, b.name));
        List<Channel> todos = new ArrayList<>(aoVivo);
        todos.addAll(series);
        todos.addAll(filmes);
        return todos;
    }

    /** Modo Kids: uma seção só, com os infantis, desenhos e animes de A a Z. */
    public static List<Section> construirKids(List<Channel> canais) {
        List<Section> secoes = new ArrayList<>();
        Section grade = new Section(GRUPO_INFANTIL, infantis(canais));
        grade.esGrade = true;
        secoes.add(grade);
        return secoes;
    }

    private static String rotuloDe(Channel canal) {
        return rotulo(canal.group);
    }

    /**
     * Rótulo já calculado por group-title. Milhares de canais/filmes dividem poucas dezenas de
     * grupos; sem isso eram 3 regex compiladas por canal na thread da tela (~58 s de CPU no S805,
     * o app dava ANR). O ChannelAdapter também chama rotulo() a cada linha desenhada.
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, String> ROTULOS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.regex.Pattern PREFIXO_CANAIS =
            java.util.regex.Pattern.compile("(?i)^canais\\s*:\\s*");
    private static final java.util.regex.Pattern SIMBOLOS =
            java.util.regex.Pattern.compile("[^\\p{L}\\p{N} &+/.-]");
    private static final java.util.regex.Pattern LIXO_FINAL =
            java.util.regex.Pattern.compile("[?*\\s]+$");
    private static final java.util.regex.Pattern ESPACOS =
            java.util.regex.Pattern.compile("\\s+");

    /** Rótulo de seção para um group-title, já traduzido e sem lixo. */
    public static String rotulo(String group) {
        if (group == null) {
            return "Outros canais";
        }
        String pronto = ROTULOS.get(group);
        if (pronto == null) {
            pronto = calcularRotulo(group);
            ROTULOS.put(group, pronto);
        }
        return pronto;
    }

    private static String calcularRotulo(String group) {
        if (group.trim().isEmpty()) {
            return "Outros canais";
        }
        String primeiro = group.split(";")[0].trim();
        // listas como a do Ramys usam "CANAIS: FILMES E SÉRIES ?"
        primeiro = PREFIXO_CANAIS.matcher(primeiro).replaceFirst("");
        primeiro = limparSimbolos(primeiro);
        if (primeiro.isEmpty()
                || primeiro.equalsIgnoreCase("Undefined")
                || primeiro.equalsIgnoreCase("Outros")) {
            return "Outros canais";
        }
        String traduzido = traduzir(primeiro);
        if (traduzido != null) {
            return traduzido;
        }
        return embelezar(primeiro);
    }

    /** Tira emoji, "?" e "✨" que algumas listas colam no nome do grupo. */
    private static String limparSimbolos(String rotulo) {
        String s = SIMBOLOS.matcher(rotulo).replaceAll(" ");
        s = LIXO_FINAL.matcher(s).replaceAll(" ");
        return ESPACOS.matcher(s).replaceAll(" ").trim();
    }

    /** "DISCOVERY" -> "Discovery"; nomes já em caixa mista ficam como estão. */
    private static String embelezar(String rotulo) {
        if (!rotulo.equals(rotulo.toUpperCase(java.util.Locale.ROOT))) {
            return rotulo;
        }
        String[] palavras = rotulo.split(" ");
        String[] minusculas = rotulo.toLowerCase(java.util.Locale.ROOT).split(" ");
        StringBuilder saida = new StringBuilder();
        for (int i = 0; i < palavras.length; i++) {
            if (palavras[i].isEmpty()) {
                continue;
            }
            if (saida.length() > 0) {
                saida.append(' ');
            }
            if (palavras[i].length() <= 2 || i >= minusculas.length) {
                saida.append(palavras[i]);
            } else {
                saida.append(palavras[i].substring(0, 1).toUpperCase(java.util.Locale.ROOT))
                        .append(minusculas[i].substring(1));
            }
        }
        return saida.toString();
    }

    public static String traduzir(String chave) {
        if (chave == null) {
            return null;
        }
        for (String[] par : TRADUCOES) {
            if (par[0].equalsIgnoreCase(chave)) {
                return par[1];
            }
        }
        return null;
    }

    private static Channel procurar(List<Channel> canais, String nome) {
        for (Channel canal : canais) {
            if (canal.name.equalsIgnoreCase(nome)) {
                return canal;
            }
        }
        String alvo = nome.toLowerCase().split(" \\(")[0];
        for (Channel canal : canais) {
            String limpo = canal.name.toLowerCase().split(" \\(")[0];
            if (limpo.equals(alvo)) {
                return canal;
            }
        }
        for (String[] apelido : APELIDOS) {
            if (apelido[0].equalsIgnoreCase(nome)) {
                Channel achado = procurar(canais, apelido[1]);
                if (achado != null) {
                    return achado;
                }
            }
        }
        // último recurso: o nome do catálogo começa com o que foi curado
        for (Channel canal : canais) {
            if (canal.name.toLowerCase().startsWith(alvo)) {
                return canal;
            }
        }
        return null;
    }
}
