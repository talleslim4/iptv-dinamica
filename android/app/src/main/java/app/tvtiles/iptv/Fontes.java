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
    private static volatile String canais = "https://canais-saimo.pages.dev/";
    private static volatile String filmes = "https://filmes-saimo.pages.dev/";
    private static volatile String pessoal = "";
    private static volatile boolean lido;

    private Fontes() {
    }

    static String canais() {
        return canais;
    }

    /** Link de filmes reserva (o mesmo do fontes.json); na Central a pessoa pode trocar. */
    static final String FILMES_PRINCIPAL = "https://filmes-saimo.pages.dev/";

    /** Link dos filmes: o salvo na Central ou o primeiro do fontes.json (o mesmo da TV Samsung). */
    static String filmes() {
        return pessoal.isEmpty() ? filmes : pessoal;
    }

    /** O endereço do fontes.json, usado quando o link em uso está fora do ar. */
    static String filmesReserva() {
        return filmes;
    }

    static boolean filmesTemReserva() {
        return !filmes().equals(filmes);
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
            canais = primeiro(raiz.optJSONArray("canais"), canais);
            filmes = primeiro(raiz.optJSONArray("filmes"), filmes);
            lido = true;
        } catch (Exception e) {
            android.util.Log.w("Fontes", "fontes.json inválido", e);
        }
    }

    private static String primeiro(JSONArray lista, String atual) {
        if (lista == null || lista.length() == 0) return atual;
        String url = lista.optString(0, atual);
        return url.endsWith("/") ? url : url + "/";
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
