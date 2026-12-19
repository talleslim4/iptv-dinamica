package app.tvtiles.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Tela de uma série: temporadas à esquerda, episódios da temporada à direita.
 * Mostra o que já foi visto e onde parou, abre no último episódio escolhido e,
 * quando um episódio termina, já começa o próximo.
 */
public class SerieActivity extends Activity {

    static final String EXTRA_MARCA = "marca";
    static final String EXTRA_CAPA = "capa";
    static final String EXTRA_NOME = "nome";
    private static final int PEDIDO_EPISODIO = 7;

    private static final class Episodio {
        int temporada;
        int numero;
        final List<Fonte> dub = new ArrayList<>();
        final List<Fonte> leg = new ArrayList<>();
        String nomeCurto;
    }

    private final Handler tela = new Handler(Looper.getMainLooper());
    private String titulo;
    private String letra;
    private String parte;
    private TextView info;
    private ListView listaTemporadas;
    private ListView listaEpisodios;
    private final List<Integer> temporadas = new ArrayList<>();
    private final Map<Integer, List<Episodio>> porTemporada = new TreeMap<>();
    private int temporadaAberta;
    private int[] atual;
    private String versao;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String marca = getIntent().getStringExtra(EXTRA_MARCA);
        String[] partes = marca.substring(CatalogoRemoto.PREFIXO_SERIE.length()).split("\\|", 3);
        letra = partes[0];
        parte = partes[1];
        titulo = partes[2];
        versao = getSharedPreferences("filmes", MODE_PRIVATE).getString("versao", "dub");
        montarTela(getIntent().getStringExtra(EXTRA_NOME), getIntent().getStringExtra(EXTRA_CAPA));
        carregar();
    }

    private void montarTela(String nome, String capa) {
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(0xFF0A0A0A);
        int m = dp(40);
        raiz.setPadding(m, dp(28), m, dp(20));

        LinearLayout topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0xFF1C1C22);
        topo.addView(poster, new LinearLayout.LayoutParams(dp(96), dp(144)));
        if (capa != null) LogoLoader.get().carregar(capa, poster);

        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(dp(24), dp(10), 0, 0);
        TextView nomeView = texto(nome == null ? titulo : nome, 30, 0xFFFFFFFF);
        nomeView.setTypeface(Typeface.DEFAULT_BOLD);
        textos.addView(nomeView);
        info = texto("Carregando episódios…", 16, 0xFF9BA0AA);
        info.setPadding(0, dp(8), 0, 0);
        textos.addView(info);
        topo.addView(textos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        raiz.addView(topo);

        LinearLayout listas = new LinearLayout(this);
        listas.setOrientation(LinearLayout.HORIZONTAL);
        listas.setPadding(0, dp(18), 0, 0);
        listaTemporadas = lista();
        listaEpisodios = lista();
        listas.addView(listaTemporadas, new LinearLayout.LayoutParams(dp(250), ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams lpEp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lpEp.leftMargin = dp(20);
        listas.addView(listaEpisodios, lpEp);
        raiz.addView(listas, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        listaTemporadas.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> pai, View v, int pos, long id) {
                if (pos != temporadaAberta) mostrarTemporada(pos, 0);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> pai) {
            }
        });
        listaTemporadas.setOnItemClickListener((pai, v, pos, id) -> listaEpisodios.requestFocus());
        listaEpisodios.setOnItemClickListener((pai, v, pos, id) -> escolher(temporadaAberta, pos));
        setContentView(raiz);
    }

    private ListView lista() {
        ListView l = new ListView(this);
        l.setDivider(null);
        l.setDividerHeight(dp(4));
        l.setSelector(R.drawable.row_selector);
        l.setDrawSelectorOnTop(false);
        l.setItemsCanFocus(false);
        return l;
    }

    private void carregar() {
        new Thread(() -> {
            Map<String, String> bases = CatalogoRemoto.basesFilmes(this);
            String arquivo = "series-" + letra + "-" + parte + ".txt";
            String texto = CatalogoRemoto.arquivoFilmes(this, arquivo);
            List<Episodio> episodios = texto == null ? new ArrayList<>() : ler(texto, bases);
            tela.post(() -> mostrar(episodios));
        }, "serie").start();
    }

    /** Bloco "@Título[TAB ano]" seguido de "temporada TAB episódio TAB dub|leg TAB links". */
    private List<Episodio> ler(String texto, Map<String, String> bases) {
        Map<String, Episodio> porChave = new java.util.LinkedHashMap<>();
        boolean dentro = false;
        for (String l : texto.split("\n")) {
            if (l.startsWith("@")) {
                if (dentro) break;
                String nome = l.substring(1);
                int t = nome.indexOf('\t');
                if (t >= 0) nome = nome.substring(0, t);
                dentro = nome.trim().equals(titulo);
            } else if (dentro) {
                String[] c = l.split("\t");
                if (c.length < 4) continue;
                try {
                    String chave = c[0] + "x" + c[1];
                    Episodio e = porChave.get(chave);
                    if (e == null) {
                        e = new Episodio();
                        e.temporada = Integer.parseInt(c[0].trim());
                        e.numero = Integer.parseInt(c[1].trim());
                        e.nomeCurto = titulo + " T" + e.temporada + "E" + e.numero;
                        porChave.put(chave, e);
                    }
                    String v = c[2].trim().toLowerCase();
                    List<Fonte> destino = "leg".equals(v) ? e.leg : "dub".equals(v) ? e.dub : null;
                    if (destino == null) continue;
                    String rotulo = destino == e.dub ? CatalogoFilmesSaimo.DUBLADO : CatalogoFilmesSaimo.LEGENDADO;
                    for (String url : CatalogoFilmesSaimo.links(c[3], bases)) {
                        destino.add(new Fonte(url, null, null, rotulo));
                    }
                } catch (NumberFormatException ignorada) {
                }
            }
        }
        List<Episodio> lista = new ArrayList<>(porChave.values());
        Collections.sort(lista, (a, b) -> a.temporada != b.temporada
                ? Integer.compare(a.temporada, b.temporada) : Integer.compare(a.numero, b.numero));
        return lista;
    }

    private void mostrar(List<Episodio> episodios) {
        if (episodios.isEmpty()) {
            info.setText("Não achei os episódios desta série agora.");
            return;
        }
        for (Episodio e : episodios) {
            List<Episodio> l = porTemporada.get(e.temporada);
            if (l == null) {
                l = new ArrayList<>();
                porTemporada.put(e.temporada, l);
            }
            l.add(e);
        }
        temporadas.addAll(porTemporada.keySet());
        info.setText(temporadas.size() + (temporadas.size() == 1 ? " temporada" : " temporadas")
                + "  ·  " + episodios.size() + " episódios\n◀ ▶ temporadas e episódios  ·  OK assiste");
        listaTemporadas.setAdapter(new Adaptador(true));
        // Abre onde parou: última temporada/episódio escolhidos nesta série.
        int ti = 0, ei = 0;
        String salvo = progresso().getString("ultimo_" + titulo, null);
        if (salvo != null) {
            String[] p = salvo.split("\\|");
            try {
                ti = Math.min(Integer.parseInt(p[0]), temporadas.size() - 1);
                ei = Integer.parseInt(p[1]);
            } catch (Exception ignorada) {
            }
        }
        temporadaAberta = -1;
        listaTemporadas.setSelection(ti);
        mostrarTemporada(ti, ei);
        listaEpisodios.requestFocus();
    }

    private void mostrarTemporada(int ti, int ei) {
        temporadaAberta = ti;
        listaEpisodios.setAdapter(new Adaptador(false));
        if (listaTemporadas.getAdapter() != null) {
            ((BaseAdapter) listaTemporadas.getAdapter()).notifyDataSetChanged();
        }
        int total = porTemporada.get(temporadas.get(ti)).size();
        listaEpisodios.setSelection(Math.max(0, Math.min(ei, total - 1)));
    }

    private List<Episodio> episodiosAbertos() {
        return porTemporada.get(temporadas.get(temporadaAberta));
    }

    private String rotulo(Episodio e) {
        StringBuilder t = new StringBuilder("Episódio ").append(e.numero);
        if (!e.dub.isEmpty() && !e.leg.isEmpty()) t.append("   ·  dublado e legendado");
        else if (!e.dub.isEmpty()) t.append("   ·  dublado");
        else t.append("   ·  legendado");
        long parou = getSharedPreferences("posicoes", MODE_PRIVATE).getLong(e.nomeCurto, 0);
        if (parou > 0) {
            long s = parou / 1000;
            t.append(String.format(java.util.Locale.ROOT, "   ·  parou em %d:%02d", s / 60, s % 60));
        } else if (progresso().getBoolean("visto_" + e.nomeCurto, false)) {
            t.append("   ·  ✓ visto");
        }
        return t.toString();
    }

    private void escolher(int ti, int ei) {
        Episodio e = porTemporada.get(temporadas.get(ti)).get(ei);
        atual = new int[]{ti, ei};
        progresso().edit().putString("ultimo_" + titulo, ti + "|" + ei).apply();
        if (e.dub.isEmpty() || e.leg.isEmpty()) {
            tocar(e, e.dub.isEmpty() ? e.leg : e.dub);
            return;
        }
        boolean legPrimeiro = "leg".equals(versao);
        String[] opcoes = legPrimeiro
                ? new String[]{"Legendado (português)", "Dublado em português"}
                : new String[]{"Dublado em português", "Legendado (português)"};
        new AlertDialog.Builder(this)
                .setTitle(e.nomeCurto)
                .setItems(opcoes, (d, qual) -> {
                    boolean dub = opcoes[qual].startsWith("Dublado");
                    versao = dub ? "dub" : "leg";
                    getSharedPreferences("filmes", MODE_PRIVATE).edit().putString("versao", versao).apply();
                    tocar(e, dub ? e.dub : e.leg);
                })
                .show();
    }

    private void tocar(Episodio e, List<Fonte> fontes) {
        int n = fontes.size();
        String[] urls = new String[n], refs = new String[n], uas = new String[n], qs = new String[n];
        for (int i = 0; i < n; i++) {
            urls[i] = fontes.get(i).url;
            qs[i] = fontes.get(i).qualidade;
        }
        Intent abrir = new Intent(this, PlayerActivity.class);
        abrir.putExtra(PlayerActivity.EXTRA_NOME, e.nomeCurto);
        abrir.putExtra(PlayerActivity.EXTRA_URLS, urls);
        abrir.putExtra(PlayerActivity.EXTRA_REFERERS, refs);
        abrir.putExtra(PlayerActivity.EXTRA_AGENTES, uas);
        abrir.putExtra(PlayerActivity.EXTRA_QUALIDADES, qs);
        startActivityForResult(abrir, PEDIDO_EPISODIO);
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        super.onActivityResult(pedido, resultado, dados);
        if (pedido != PEDIDO_EPISODIO || atual == null) return;
        boolean terminou = resultado == RESULT_OK && dados != null && dados.getBooleanExtra("terminou", false);
        if (terminou) {
            Episodio e = porTemporada.get(temporadas.get(atual[0])).get(atual[1]);
            progresso().edit().putBoolean("visto_" + e.nomeCurto, true).apply();
            int ti = atual[0], ei = atual[1] + 1;
            if (ei >= porTemporada.get(temporadas.get(ti)).size()) {
                ti++;
                ei = 0;
            }
            if (ti < temporadas.size()) {
                // Próximo episódio direto, na mesma versão (dublado/legendado).
                Episodio prox = porTemporada.get(temporadas.get(ti)).get(ei);
                atual = new int[]{ti, ei};
                progresso().edit().putString("ultimo_" + titulo, ti + "|" + ei).apply();
                List<Fonte> fontes = "leg".equals(versao) && !prox.leg.isEmpty() ? prox.leg
                        : (prox.dub.isEmpty() ? prox.leg : prox.dub);
                listaTemporadas.setSelection(ti);
                mostrarTemporada(ti, ei);
                tocar(prox, fontes);
                return;
            }
        }
        listaTemporadas.setSelection(atual[0]);
        mostrarTemporada(atual[0], atual[1]);
        listaEpisodios.requestFocus();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && listaEpisodios.hasFocus()) {
            listaTemporadas.requestFocus();
            listaTemporadas.setSelection(temporadaAberta);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && listaTemporadas.hasFocus() && listaEpisodios.getCount() > 0) {
            listaEpisodios.requestFocus();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private SharedPreferences progresso() {
        return getSharedPreferences("series", MODE_PRIVATE);
    }

    private final class Adaptador extends BaseAdapter {
        private final boolean deTemporadas;

        Adaptador(boolean deTemporadas) {
            this.deTemporadas = deTemporadas;
        }

        @Override
        public int getCount() {
            return deTemporadas ? temporadas.size() : episodiosAbertos().size();
        }

        @Override
        public Object getItem(int pos) {
            return pos;
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            TextView t = reuso instanceof TextView ? (TextView) reuso : texto("", 19, 0xFFE6E6EA);
            t.setPadding(dp(18), dp(14), dp(18), dp(14));
            t.setGravity(Gravity.CENTER_VERTICAL);
            if (deTemporadas) {
                int n = temporadas.get(pos);
                t.setText((n == 0 ? "Especiais" : "Temporada " + n)
                        + "  ·  " + porTemporada.get(n).size() + " ep");
                t.setTextColor(pos == temporadaAberta ? 0xFFFDD500 : 0xFFE6E6EA);
            } else {
                t.setText(rotulo(episodiosAbertos().get(pos)));
            }
            return t;
        }
    }

    private TextView texto(String conteudo, int tamanho, int cor) {
        TextView t = new TextView(this);
        t.setText(conteudo);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, tamanho);
        t.setTextColor(cor);
        return t;
    }

    private int dp(int valor) {
        return Tela.dp(this, valor);
    }
}
