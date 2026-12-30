package app.tvtiles.iptv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Endereços atuais dos sites de canais e de filmes, lidos de docs/fontes.json no
 * GitHub (o descobrir_fontes.py mantém em dia, ou a pessoa edita lá). Quando o
 * site muda de domínio, os aparelhos passam a usar o novo sem reinstalar.
 */
final class Fontes {

    static final String URL = "https://talleslim4.github.io/iptv-dinamica/fontes.json";
    private static final long VALIDADE_MS = 2L * 60L * 60L * 1000L;
    private static final String[] CANAIS_PADRAO = {
            "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/main/"
    };
    // Reserva pronta também na primeira abertura (antes de ler o fontes.json):
    // o espelho do próprio repositório e o aandradem/Central, nunca um site morto.
    private static final String[] FILMES_PADRAO = {
            "https://raw.githubusercontent.com/talleslim4/iptv-dinamica/filmes/",
            "https://raw.githubusercontent.com/aandradem/Central/main/vod/"
    };
    private static volatile String[] canaisLista = CANAIS_PADRAO;
    private static volatile String[] filmesLista = FILMES_PADRAO;
    private static volatile String canais = CANAIS_PADRAO[0];
    private static volatile String filmes = FILMES_PADRAO[0];
    private static volatile String pessoal = "";
    private static volatile boolean lido;

    private Fontes() {
    }

    static String canais() {
        return canais;
    }

    /** Link dos filmes informado pelo dono do app (Central); vale até alguém trocar. */
    static String filmes() {
        return pessoal.isEmpty() ? filmes : pessoal;
    }

    /** Segunda opção quando o primeiro endereço de filmes não responde. */
    static String filmesReserva() {
        if (!pessoal.isEmpty()) {
            // Preferência da pessoa falhou: cai para o primeiro endereço oficial.
            return filmes;
        }
        for (String f : filmesLista) {
            if (!f.equals(filmes)) return f;
        }
        return filmes;
    }

    static boolean filmesTemReserva() {
        return !filmes().equals(filmesReserva());
    }

    /** Atualiza os endereços (rede; chamar fora da thread da tela). Usa a cópia se a rede falhar. */
    static synchronized void atualizar(Context contexto) {
        pessoal = Links.trocado(contexto, Links.FILMES);
        File copia = new File(contexto.getFilesDir(), "fontes.json");
        String texto = null;
        boolean fresca = copia.exists() && System.currentTimeMillis() - copia.lastModified() < VALIDADE_MS;
        if (lido && fresca) return;
        if (!fresca) {
            texto = CatalogoRemoto.baixar(URL + "?v=" + (System.currentTimeMillis() / 600000));
            if (texto != null && texto.contains("\"filmes\"")) {
                try (FileOutputStream saida = new FileOutputStream(copia)) {
                    saida.write(texto.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignorada) {
                }
            } else {
                texto = null;
            }
        }
        if (texto == null && copia.exists()) {
            texto = lerAntigo(copia);
        }
        if (texto == null) return;
        try {
            JSONObject raiz = new JSONObject(texto);
            String[] novasCanais = lista(raiz.optJSONArray("canais"), canaisLista);
            String[] novasFilmes = lista(raiz.optJSONArray("filmes"), filmesLista);
            canaisLista = novasCanais;
            filmesLista = novasFilmes;
            canais = novasCanais[0];
            filmes = novasFilmes[0];
            lido = true;
        } catch (Exception e) {
            android.util.Log.w("Fontes", "fontes.json inválido", e);
        }
    }

    /** Lista em ordem de prioridade, sem entradas vazias/repetidas e sempre com barra no fim. */
    private static String[] lista(JSONArray array, String[] atual) {
        if (array == null || array.length() == 0) return atual;
        java.util.ArrayList<String> saida = new java.util.ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            String url = array.optString(i, "").trim();
            if (url.isEmpty()) continue;
            if (!url.endsWith("/")) url += "/";
            if (!saida.contains(url)) saida.add(url);
        }
        return saida.isEmpty() ? atual : saida.toArray(new String[0]);
    }

    /** Android 5 não tem java.nio.file. */
    private static String lerAntigo(File f) {
        try (java.io.FileInputStream e = new java.io.FileInputStream(f)) {
            byte[] dados = new byte[(int) f.length()];
            int lidos = 0;
            while (lidos < dados.length) {
                int n = e.read(dados, lidos, dados.length - lidos);
                if (n < 0) break;
                lidos += n;
            }
            return new String(dados, 0, lidos, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return null;
        }
    }
}
