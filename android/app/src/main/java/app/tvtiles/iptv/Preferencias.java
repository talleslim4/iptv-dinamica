package app.tvtiles.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Preferências do app que não são credenciais: favoritos e filtro de adultos.
 *
 * Os favoritos são guardados como uma linha por canal, preservando a ordem em
 * que foram marcados (SharedPreferences não garante ordem em StringSet).
 */
public final class Preferencias {

    private static final String K_FAVORITOS = "favoritos";
    private static final String K_OCULTAR_ADULTOS = "ocultar_adultos";
    private static final String K_LISTAS_EXTRAS = "listas_extras";
    private static final String K_NOVELINHAS = "novelinhas_liberadas";

    /** Novelinhas só aparecem depois do código de acesso (Ajustes). */
    public static boolean novelinhasLiberadas(Context contexto) {
        return prefs(contexto).getBoolean(K_NOVELINHAS, false);
    }

    public static boolean liberarNovelinhas(Context contexto, String codigo) {
        if (!"5205".equals(codigo == null ? "" : codigo.trim())) return false;
        prefs(contexto).edit().putBoolean(K_NOVELINHAS, true).apply();
        return true;
    }

    public static void bloquearNovelinhas(Context contexto) {
        prefs(contexto).edit().putBoolean(K_NOVELINHAS, false).apply();
    }

    /**
     * Termos que denunciam categoria/conteúdo adulto. Conservador de propósito:
     * evita palavras ambíguas como "hot" ou "private", que apareceriam em canais
     * de notícia e de filmes.
     */
    private static final String[] TERMOS_ADULTOS = {
            "adulto", "adultos", "adult", "xxx", "porn", "erotic", "erótic",
            "erotico", "sexo", "sexual", "brazzers", "playboy", "sensual",
            "+18", "18+", "18 +", "conteudo adulto", "conteúdo adulto",
    };

    private Preferencias() {
    }

    private static SharedPreferences prefs(Context contexto) {
        return contexto.getSharedPreferences(LoginActivity.PREFS, Context.MODE_PRIVATE);
    }

    /** Chave estável de comparação: sem espaços nas pontas, sem caixa. */
    public static String chave(String nome) {
        return nome == null ? "" : nome.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ favoritos

    public static List<String> favoritos(Context contexto) {
        String bruto = prefs(contexto).getString(K_FAVORITOS, "");
        List<String> lista = new ArrayList<>();
        if (bruto == null || bruto.isEmpty()) {
            return lista;
        }
        for (String linha : bruto.split("\n")) {
            String limpa = linha.trim();
            if (!limpa.isEmpty()) {
                lista.add(limpa);
            }
        }
        return lista;
    }

    public static Set<String> conjuntoFavoritos(Context contexto) {
        return new LinkedHashSet<>(favoritos(contexto));
    }

    /** O usuário já tem lista própria? Se ele a esvaziou, ela fica vazia. */
    public static boolean temLista(Context contexto) {
        return prefs(contexto).contains(K_FAVORITOS);
    }

    public static boolean ehFavorito(Context contexto, String nome) {
        return favoritos(contexto).contains(chave(nome));
    }

    /** Marca/desmarca e devolve o estado novo (true = virou favorito). */
    public static boolean alternar(Context contexto, String nome) {
        String alvo = chave(nome);
        List<String> atuais = favoritos(contexto);
        boolean virouFavorito;
        if (atuais.contains(alvo)) {
            atuais.remove(alvo);
            virouFavorito = false;
        } else {
            atuais.add(alvo);
            virouFavorito = true;
        }
        gravar(contexto, atuais);
        return virouFavorito;
    }

    /**
     * Canais abertos mais vistos, com as praças de Minas e do Rio primeiro.
     * Entram nos favoritos uma vez só (quem desmarcar depois não vê voltar).
     */
    private static final String[] FAVORITOS_ABERTOS = {
            "Globo MG", "Globo RJ",
            "SBT TV Alterosa MG", "SBT RJ", "SBT",
            "Record MG", "Record RJ",
            "Band RJ", "RedeTV!",
            "Rede Minas", "TV Brasil", "TV Cultura", "Canal Futura",
            "Record News", "TV Carioca",
            "Rede Vida", "TV Aparecida", "Canção Nova",
    };
    private static final String K_FAVORITOS_ABERTOS = "favoritos_abertos_v1";

    /** Acrescenta FAVORITOS_ABERTOS aos favoritos, uma vez, se a lista já os tiver. */
    public static void favoritosIniciais(Context contexto, List<Channel> canais) {
        if (canais.isEmpty() || prefs(contexto).getBoolean(K_FAVORITOS_ABERTOS, false)) {
            return;
        }
        List<String> atuais = favoritos(contexto);
        int achados = 0;
        for (String nome : FAVORITOS_ABERTOS) {
            String alvo = chave(nome);
            for (Channel canal : canais) {
                String nomeCanal = chave(canal.name);
                // "Rede Minas" também casa com "Rede Minas (720p)".
                if (nomeCanal.equals(alvo) || nomeCanal.split(" \\(")[0].equals(alvo)) {
                    achados++;
                    if (!atuais.contains(nomeCanal)) {
                        atuais.add(nomeCanal);
                    }
                    break;
                }
            }
        }
        if (achados == 0) {
            return; // lista ainda incompleta: tenta de novo na próxima montagem
        }
        gravar(contexto, atuais);
        prefs(contexto).edit().putBoolean(K_FAVORITOS_ABERTOS, true).apply();
    }

    /** Substitui a lista inteira (assistente de boas-vindas). */
    public static void definirFavoritos(Context contexto, List<String> chaves) {
        gravar(contexto, new ArrayList<>(chaves));
    }

    /** A pessoa montou a própria lista: não acrescentar os canais abertos padrão. */
    public static void marcarFavoritosIniciaisFeitos(Context contexto) {
        prefs(contexto).edit().putBoolean(K_FAVORITOS_ABERTOS, true).apply();
    }

    public static void limparFavoritos(Context contexto) {
        gravar(contexto, new ArrayList<>());
    }

    private static void gravar(Context contexto, List<String> lista) {
        // String.join só existe a partir do Android 8 (API 26).
        prefs(contexto).edit().putString(K_FAVORITOS, android.text.TextUtils.join("\n", lista)).apply();
    }

    // -------------------------------------------------------------------- adultos

    /** O padrão é ocultar: TV de sala não deve abrir com esse catálogo na cara. */
    public static boolean ocultarAdultos(Context contexto) {
        return true; // sempre ligado: saiu dos Ajustes, e um "desligado" antigo não pode ficar preso
    }

    public static void definirOcultarAdultos(Context contexto, boolean ocultar) {
        prefs(contexto).edit().putBoolean(K_OCULTAR_ADULTOS, ocultar).apply();
    }

    // ---------------------------------------------------------------- listas extras

    /** Mesclar as listas da internet ao catálogo (padrão: ligado). */
    public static boolean listasExtras(Context contexto) {
        return true; // sempre ligado, como acima
    }

    public static void definirListasExtras(Context contexto, boolean juntar) {
        prefs(contexto).edit().putBoolean(K_LISTAS_EXTRAS, juntar).apply();
    }

    public static boolean adulto(Channel canal) {
        if (canal == null) {
            return false;
        }
        String grupo = canal.group == null ? "" : canal.group.toLowerCase(Locale.ROOT);
        String nome = canal.name == null ? "" : canal.name.toLowerCase(Locale.ROOT);
        for (String termo : TERMOS_ADULTOS) {
            if (grupo.contains(termo) || nome.contains(termo)) {
                return true;
            }
        }
        return false;
    }
}
