package app.tvtiles.iptv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Agenda esportiva a partir da API pública do ESPN (a mesma fonte que o site usa).
 * Endpoint: /apis/site/v2/sports/soccer/{liga}/scoreboard?dates=YYYYMMDD
 *
 * Busca hoje e amanhã de cada liga em paralelo e descarta o que já terminou há
 * mais de 3 horas.
 */
public final class EspnEventos {

    private static final String[][] LIGAS = {
            {"bra.1", "Brasileirão Série A"},
            {"bra.2", "Série B"},
            {"bra.copa_do_brazil", "Copa do Brasil"},
            {"conmebol.libertadores", "Libertadores"},
            {"conmebol.sudamericana", "Sul-Americana"},
            {"uefa.champions", "Champions League"},
            {"eng.1", "Premier League"},
            {"esp.1", "La Liga"},
            {"ita.1", "Serie A (Itália)"},
            {"ger.1", "Bundesliga"},
            {"fra.1", "Ligue 1"},
    };

    private static final String BASE = "https://site.api.espn.com/apis/site/v2/sports/soccer/";

    private EspnEventos() {
    }

    public static List<Evento> buscar() {
        final List<Evento> todos = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<?>> tarefas = new ArrayList<>();

        for (final String[] liga : LIGAS) {
            for (int dia = 0; dia < 2; dia++) {
                final int deslocamento = dia;
                tarefas.add(pool.submit(() -> {
                    try {
                        todos.addAll(buscarLiga(liga[0], liga[1], deslocamento));
                    } catch (Exception ignored) {
                        // uma liga fora do ar não derruba as outras
                    }
                }));
            }
        }
        for (Future<?> tarefa : tarefas) {
            try {
                tarefa.get(15, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // segue com o que já chegou
            }
        }
        pool.shutdownNow();

        long limite = System.currentTimeMillis() - 3L * 60 * 60 * 1000;
        List<Evento> futuros = new ArrayList<>();
        for (Evento evento : todos) {
            if (evento.inicioMillis >= limite) {
                futuros.add(evento);
            }
        }
        // Comparator.comparingLong só existe a partir do Android 7 (API 24).
        Collections.sort(futuros, new Comparator<Evento>() {
            @Override
            public int compare(Evento a, Evento b) {
                return a.inicioMillis < b.inicioMillis ? -1 : (a.inicioMillis == b.inicioMillis ? 0 : 1);
            }
        });
        return futuros;
    }

    private static List<Evento> buscarLiga(String caminho, String rotulo, int diasFrente) throws Exception {
        List<Evento> eventos = new ArrayList<>();

        Calendar dia = Calendar.getInstance();
        dia.add(Calendar.DAY_OF_MONTH, diasFrente);
        String data = new SimpleDateFormat("yyyyMMdd", Locale.US).format(dia.getTime());

        String texto = baixar(BASE + caminho + "/scoreboard?dates=" + data);
        JSONObject raiz = new JSONObject(texto);
        JSONArray lista = raiz.optJSONArray("events");
        if (lista == null) {
            return eventos;
        }

        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        for (int i = 0; i < lista.length(); i++) {
            JSONObject item = lista.optJSONObject(i);
            if (item == null) {
                continue;
            }
            Date quando;
            try {
                quando = iso.parse(item.optString("date"));
            } catch (Exception e) {
                continue;
            }
            JSONArray competicoes = item.optJSONArray("competitions");
            if (competicoes == null || competicoes.length() == 0) {
                continue;
            }
            JSONObject competicao = competicoes.optJSONObject(0);
            JSONArray concorrentes = competicao.optJSONArray("competitors");
            String casa = null;
            String fora = null;
            if (concorrentes != null) {
                for (int j = 0; j < concorrentes.length(); j++) {
                    JSONObject c = concorrentes.optJSONObject(j);
                    if (c == null) {
                        continue;
                    }
                    JSONObject time = c.optJSONObject("team");
                    String nome = time != null ? time.optString("displayName") : "?";
                    if ("home".equalsIgnoreCase(c.optString("homeAway"))) {
                        casa = nome;
                    } else {
                        fora = nome;
                    }
                }
            }
            if (casa == null || fora == null) {
                continue;
            }
            String estado = "";
            JSONObject status = item.optJSONObject("status");
            if (status != null && status.optJSONObject("type") != null) {
                estado = status.optJSONObject("type").optString("description");
            }
            eventos.add(new Evento(quando.getTime(), rotulo, casa, fora, estado));
        }
        return eventos;
    }

    private static String baixar(String endereco) throws Exception {
        HttpURLConnection conexao = (HttpURLConnection) new URL(endereco).openConnection();
        conexao.setConnectTimeout(8000);
        conexao.setReadTimeout(12000);
        conexao.setRequestProperty("User-Agent", "tvtiles/1.0");
        StringBuilder texto = new StringBuilder();
        try (InputStream entrada = conexao.getInputStream();
             BufferedReader leitor = new BufferedReader(new InputStreamReader(entrada, StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = leitor.readLine()) != null) {
                texto.append(linha);
            }
        } finally {
            conexao.disconnect();
        }
        return texto.toString();
    }
}
