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
        return construir(canais, java.util.Collections.emptySet(), false, false);
    }

    /**
     * @param favoritos chaves (nome normalizado) marcadas pelo usuário. Vazio sem temLista
     *                  cai na seleção curada abaixo, para o app não abrir sem
     *                  nenhum atalho no primeiro uso.
     */
    public static List<Section> construir(List<Channel> canais, java.util.Set<String> favoritos, boolean temLista, boolean novelinhas) {
        // Filmes e séries do catálogo de um lado, canais ao vivo do outro.
        List<Channel> filmes = new ArrayList<>();
        List<Channel> series = new ArrayList<>();
        List<Channel> aoVivo = new ArrayList<>(canais.size());
        for (Channel canal : canais) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(canal.group)) filmes.add(canal);
            else if (CatalogoRemoto.GRUPO_SERIES.equals(canal.group)) series.add(canal);
            else aoVivo.add(canal);
        }

        // Minha lista: o que o usuário marcou (canais, filmes e séries); sem nada marcado,
        // os canais da curadoria, para o app não abrir sem atalho no primeiro uso.
        List<Channel> minhaLista = new ArrayList<>();
        if (favoritos != null && !favoritos.isEmpty()) {
            for (Channel canal : canais) {
                if (favoritos.contains(canal.name.trim().toLowerCase(java.util.Locale.ROOT))) minhaLista.add(canal);
            }
        }
        if (minhaLista.isEmpty() && !temLista) {
            for (String nome : FAVORITOS) {
                Channel achado = procurar(aoVivo, nome);
                if (achado != null && !minhaLista.contains(achado)) minhaLista.add(achado);
            }
        }
        List<Channel> favoritosAoVivo = new ArrayList<>();
        for (Channel c : minhaLista) if (aoVivo.contains(c)) favoritosAoVivo.add(c);

        // Menu enxuto e fixo; as categorias de canais viram abas dentro de "Ao vivo".
        List<Section> secoes = new ArrayList<>();
        Section inicio = new Section(TITULO_INICIO, new ArrayList<>());
        inicio.esInicio = true;
        secoes.add(inicio);
        secoes.add(new Section(TITULO_BUSCA, new ArrayList<>(), false, false, true));
        if (!aoVivo.isEmpty()) {
            Section vivo = new Section(TITULO_AO_VIVO, aoVivo);
            vivo.esAoVivo = true;
            vivo.abas = abas(aoVivo, favoritosAoVivo);
            secoes.add(vivo);
        }
        if (!filmes.isEmpty()) secoes.add(prateleira(CatalogoRemoto.GRUPO_FILMES, filmes));
        if (!series.isEmpty()) secoes.add(prateleira(CatalogoRemoto.GRUPO_SERIES, series));
        if (novelinhas) {
            Section secaoNovelinhas = new Section("Novelinhas", new ArrayList<>());
            secaoNovelinhas.esNovelinhas = true;
            secoes.add(secaoNovelinhas);
        }
        List<Channel> criancas = infantis(canais);
        if (!criancas.isEmpty()) secoes.add(prateleira(GRUPO_INFANTIL, criancas));
        secoes.add(prateleira(TITULO_MINHA_LISTA, minhaLista));
        Section downloads = new Section("Downloads", new ArrayList<>());
        downloads.esDownloads = true;
        secoes.add(downloads);
        secoes.add(new Section("🔧 Ajustes", new ArrayList<>(), false, true));
        return secoes;
    }

    static final String TITULO_BUSCA = "🔍 Buscar";
    static final String TITULO_AO_VIVO = "📡 Ao vivo";
    static final String TITULO_MINHA_LISTA = "★ Minha lista";

    private static Section prateleira(String titulo, List<Channel> canais) {
        Section s = new Section(titulo, canais);
        s.esPrateleira = true;
        return s;
    }

    /** Abas da grade ao vivo, nesta ordem; aba vazia não aparece. */
    static final String[] ABAS = {"★ Favoritos", "Todos", "TV Aberta", "Notícias", "Esportes",
            "Filmes e séries", "Infantil", "Documentários", "Variedades", "Música", "Religiosos",
            "4K e UHD", "Pluto TV", "Descobertos", "Outros"};

    private static List<Section> abas(List<Channel> aoVivo, List<Channel> favoritos) {
        // Canais com guia de programação (as grandes redes) primeiro, na ordem da lista.
        List<Channel> ordem = new ArrayList<>(aoVivo);
        Collections.sort(ordem, (a, b) -> Boolean.compare(Guia.temGuia(b), Guia.temGuia(a)));
        Map<String, List<Channel>> por = new LinkedHashMap<>();
        for (String a : ABAS) por.put(a, new ArrayList<>());
        por.get("★ Favoritos").addAll(favoritos);
        por.get("Todos").addAll(ordem);
        for (Channel c : ordem) {
            por.get(categoria(c)).add(c);
            if (mostrar4k && eh4k(c.name)) por.get("4K e UHD").add(c);
        }
        if (mostrar4k) {
            por.put("4K e UHD", canais4k(por.get("4K e UHD")));
        }
        List<Section> r = new ArrayList<>();
        for (Map.Entry<String, List<Channel>> e : por.entrySet()) {
            if (!e.getValue().isEmpty()) r.add(new Section(e.getKey(), e.getValue()));
        }
        return r;
    }

    // Pistas no nome, por categoria (ordem importa: "TNT Sports" é esporte antes de ser filme).
    private static final String[][] PISTAS = {
            {"Notícias", "news", "notícia", "noticia", "cnn", "jovem pan", "bandnews", "globonews",
                    "cnbc", "bloomberg", "euronews", "france 24", "al jazeera", "jornal", "uol"},
            {"Esportes", "espn", "sportv", "premiere", "combate", "sports", "esporte", "caze", "cazé",
                    "dazn", "ufc", "nba", "futebol", "fifa", "conmebol", "xsports", "eleven", "golf"},
            {"Filmes e séries", "telecine", "hbo", "cine", "megapix", "warner", "tnt", "universal",
                    "axn", "sony", "paramount", "amc", "star channel", "film", "movie", "filme",
                    "space", "tcm", "prime video", "series", "séries"},
            {"Documentários", "discovery", "history", "nat geo", "national geographic",
                    "animal planet", "smithsonian", "curiosity", "documen", "ciência", "ciencia"},
            {"Música", "mtv", "music", "música", "musica", " bis", "vh1", "rádio", "radio", " fm"},
            {"Religiosos", "gospel", "canção nova", "cancao nova", "rede vida", "aparecida",
                    "novo tempo", "boas novas", "evangel", "católic", "catolic", "igreja", "rit "},
            {"TV Aberta", "globo", "sbt", "record", "band", "redetv", "rede tv", "cultura",
                    "tv brasil", "gazeta", "futura", "senado", "câmara", "camara", "justiça"},
            {"Variedades", "gnt", "multishow", "viva", "tlc", "food", "hgtv", "e!", "lifetime",
                    "comedy", "woohoo", "24h", "24 horas", "novela", "reality", "fazenda", "bbb"},
    };

    /** Aba do canal: categoria explícita da lista, depois o nome, depois a categoria genérica. */
    static String categoria(Channel canal) {
        if (Extras.GRUPO_DESCOBERTOS.equals(canal.group)) return "Descobertos";
        String nome = " " + (canal.name == null ? "" : canal.name.toLowerCase(java.util.Locale.ROOT)) + " ";
        if (nome.contains("pluto")) return "Pluto TV";
        if (infantil(canal)) return "Infantil";
        String r = canal.group == null ? "" : rotulo(canal.group.split(";")[0]);
        switch (r) {
            case "Notícias": return "Notícias";
            case "Esportes": return "Esportes";
            case "Filmes": case "Séries": case "Comédia": case "Clássicos": return "Filmes e séries";
            case "Documentário": case "Educação": case "Cultura": case "Viagem": case "Ao ar livre":
                return "Documentários";
            case "Música": return "Música";
            case "Religioso": return "Religiosos";
            default: break;
        }
        for (String[] grupo : PISTAS) {
            for (int i = 1; i < grupo.length; i++) {
                if (nome.contains(grupo[i])) return grupo[0];
            }
        }
        switch (r) {
            case "TV Aberta": case "Geral": case "Público": case "Legislativo": return "TV Aberta";
            case "Entretenimento": case "Variedades": case "Estilo de vida": case "Culinária":
            case "Família": case "24 Horas": case "Automotivo": case "Compras":
                return "Variedades";
            default: return "Outros";
        }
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
