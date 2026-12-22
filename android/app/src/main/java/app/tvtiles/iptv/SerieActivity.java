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
import android.widget.FrameLayout;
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
    private TextView continuar;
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
        raiz.setBackgroundColor(0xFF010D3C);
        int m = dp(40);
        raiz.setPadding(m, dp(28), m, dp(20));

        LinearLayout topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(0xFF0A2466);
        android.graphics.drawable.GradientDrawable borda = new android.graphics.drawable.GradientDrawable();
        borda.setColor(Tema.CARTAO);
        borda.setStroke(dp(4), 0xFF000000);
        poster.setBackground(borda);
        poster.setPadding(dp(4), dp(4), dp(4), dp(4));
        topo.addView(poster, new LinearLayout.LayoutParams(dp(120), dp(180)));
        if (capa != null) LogoLoader.get().carregar(capa, poster);

        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        textos.setPadding(dp(24), dp(10), 0, 0);
        TextView voltar = texto("◀ Voltar", 14, Tema.TEXTO_2);
        voltar.setTypeface(Tema.forte(this));
        textos.addView(voltar);
        TextView nomeView = texto(nome == null ? titulo : nome.replaceAll(" \\(\\d{4}\\)$", ""), 34, 0xFFFFFFFF);
        nomeView.setTypeface(Tema.forte(this));
        nomeView.setSingleLine(true);
        nomeView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nomeView.setPadding(0, dp(6), 0, 0);
        textos.addView(nomeView);
        info = texto("Carregando episódios…", 16, 0xFFA9C4F5);
        info.setPadding(0, dp(6), 0, 0);
        textos.addView(info);
        continuar = texto("", 19, Tema.MARINHO);
        continuar.setTypeface(Tema.forte(this));
        continuar.setFocusable(true);
        continuar.setClickable(true);
        continuar.setPadding(dp(20), dp(10), dp(20), dp(10));
        android.graphics.drawable.StateListDrawable sb = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable bf = new android.graphics.drawable.GradientDrawable();
        bf.setColor(Tema.CIANO);
        bf.setStroke(dp(4), 0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable bn = new android.graphics.drawable.GradientDrawable();
        bn.setColor(0xFF3FB4E0);
        bn.setStroke(dp(4), 0xFF000000);
        sb.addState(new int[]{android.R.attr.state_focused}, bf);
        sb.addState(new int[]{}, bn);
        continuar.setBackground(sb);
        continuar.setVisibility(View.GONE);
        continuar.setOnClickListener(v -> {
            if (atual != null) escolher(atual[0], atual[1]);
        });
        LinearLayout.LayoutParams lpCont = new LinearLayout.LayoutParams(-2, -2);
        lpCont.topMargin = dp(16);
        textos.addView(continuar, lpCont);
        topo.addView(textos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        raiz.addView(topo);

        LinearLayout listas = new LinearLayout(this);
        listas.setOrientation(LinearLayout.HORIZONTAL);
        listas.setPadding(0, dp(18), 0, 0);
        listaTemporadas = lista();
        listaEpisodios = lista();
        listas.addView(listaTemporadas, new LinearLayout.LayoutParams(dp(230), ViewGroup.LayoutParams.MATCH_PARENT));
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
        FrameLayout moldura = new FrameLayout(this);
        moldura.addView(raiz, new FrameLayout.LayoutParams(-1, -1));
        camada = moldura;
        setContentView(moldura);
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
            Qualidade.carregar(this);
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
        // Servidor de melhor resolução (medida no 1º episódio) primeiro.
        for (Episodio e : lista) {
            Qualidade.ordenar(e.dub, titulo, bases.values());
            Qualidade.ordenar(e.leg, titulo, bases.values());
        }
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
        List<Fonte> primeiras = new ArrayList<>(episodios.get(0).dub);
        primeiras.addAll(episodios.get(0).leg);
        String q = Qualidade.selo(primeiras, titulo);
        info.setText(temporadas.size() + (temporadas.size() == 1 ? " temporada" : " temporadas")
                + "  ·  " + episodios.size() + " episódios" + (q.isEmpty() ? "" : "  ·  " + q) + "\n◀ ▶ temporadas e episódios  ·  OK assiste");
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
        if (salvo != null) {
            atual = new int[]{ti, Math.max(0, Math.min(ei, porTemporada.get(temporadas.get(ti)).size() - 1))};
            atualizarContinuar();
            continuar.requestFocus();
        } else {
            listaEpisodios.requestFocus();
        }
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
        abrir.putExtra(PlayerActivity.EXTRA_CHAVE, getIntent().getStringExtra(EXTRA_NOME));
        abrir.putExtra(PlayerActivity.EXTRA_CAPA, getIntent().getStringExtra(EXTRA_CAPA));
        abrir.putExtra(PlayerActivity.EXTRA_ROTULO, "T" + e.temporada + " · Episódio " + e.numero);
        abrir.putExtra(PlayerActivity.EXTRA_URLS, urls);
        abrir.putExtra(PlayerActivity.EXTRA_REFERERS, refs);
        abrir.putExtra(PlayerActivity.EXTRA_AGENTES, uas);
        abrir.putExtra(PlayerActivity.EXTRA_QUALIDADES, qs);
        abrir.putExtra(PlayerActivity.EXTRA_VOD, true); // episódio acaba e chama o próximo
        startActivityForResult(abrir, PEDIDO_EPISODIO);
    }

    private FrameLayout camada;
    private Runnable tique;
    private final android.os.Handler relogio = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * Cartão 8 bit "Próximo episódio em N": começa sozinho no fim da contagem;
     * OK assiste já, Voltar cancela. Segundos em Ajustes (prefs "series", "contagem"; 0 desliga).
     */
    private void contagemProximo(Episodio prox, List<Fonte> fontes, int ti, int ei) {
        int segundos = progresso().getInt("contagem", 10);
        if (segundos <= 0) {
            tocar(prox, fontes);
            return;
        }
        LinearLayout cartao = new LinearLayout(this);
        cartao.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable fundo = new android.graphics.drawable.GradientDrawable();
        fundo.setColor(Tema.PAINEL);
        fundo.setStroke(Tela.dp(this, 4), 0xFF000000);
        cartao.setBackground(fundo);
        int p = Tela.dp(this, 20);
        cartao.setPadding(p, p, p, p);
        TextView rotulo = texto("PRÓXIMO EPISÓDIO", 13, Tema.TEXTO_2);
        rotulo.setTypeface(Tema.forte(this));
        cartao.addView(rotulo);
        TextView nomeEp = texto("T" + prox.temporada + " · Episódio " + prox.numero, 24, Tema.TEXTO);
        nomeEp.setTypeface(Tema.forte(this));
        cartao.addView(nomeEp);
        TextView conta = texto("", 17, Tema.CIANO);
        conta.setTypeface(Tema.forte(this));
        conta.setPadding(0, Tela.dp(this, 6), 0, Tela.dp(this, 10));
        cartao.addView(conta);
        LinearLayout blocos = new LinearLayout(this);
        final View[] b = new View[segundos];
        for (int i = 0; i < segundos; i++) {
            b[i] = new View(this);
            b[i].setBackgroundColor(Tema.CIANO);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Tela.dp(this, 10), 1f);
            lp.rightMargin = Tela.dp(this, 3);
            blocos.addView(b[i], lp);
        }
        cartao.addView(blocos, new LinearLayout.LayoutParams(-1, -2));
        TextView agora = texto("▶ Assistir agora", 20, Tema.MARINHO);
        agora.setTypeface(Tema.forte(this));
        agora.setBackgroundColor(Tema.CIANO);
        agora.setGravity(Gravity.CENTER);
        agora.setFocusable(true);
        agora.setPadding(p, Tela.dp(this, 10), p, Tela.dp(this, 10));
        LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(-1, -2);
        lpA.topMargin = Tela.dp(this, 14);
        cartao.addView(agora, lpA);
        TextView dica = texto("Voltar cancela", 13, Tema.TEXTO_2);
        dica.setPadding(0, Tela.dp(this, 8), 0, 0);
        cartao.addView(dica);
        FrameLayout.LayoutParams lpc = new FrameLayout.LayoutParams(Tela.dp(this, 380), -2);
        lpc.gravity = Gravity.BOTTOM | Gravity.END;
        lpc.rightMargin = Tela.dp(this, 32);
        lpc.bottomMargin = Tela.dp(this, 32);
        camada.addView(cartao, lpc);
        final int[] resta = {segundos};
        final Runnable fechar = () -> {
            relogio.removeCallbacks(tique);
            camada.removeView(cartao);
        };
        agora.setOnClickListener(v -> {
            fechar.run();
            tocar(prox, fontes);
        });
        agora.setOnKeyListener((v, codigo, ev) -> {
            if (codigo == android.view.KeyEvent.KEYCODE_BACK && ev.getAction() == android.view.KeyEvent.ACTION_UP) {
                fechar.run();
                listaEpisodios.requestFocus();
                return true;
            }
            return codigo == android.view.KeyEvent.KEYCODE_BACK;
        });
        tique = new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                conta.setText("Começa em " + resta[0] + " s");
                for (int i = 0; i < b.length; i++) {
                    b[i].setBackgroundColor(i < resta[0] ? Tema.CIANO : 0xFF12306E);
                }
                if (resta[0]-- <= 0) {
                    fechar.run();
                    tocar(prox, fontes);
                    return;
                }
                relogio.postDelayed(this, 1000);
            }
        };
        tique.run();
        agora.requestFocus();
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
                contagemProximo(prox, fontes, ti, ei);
                return;
            }
        }
        listaTemporadas.setSelection(atual[0]);
        mostrarTemporada(atual[0], atual[1]);
        atualizarContinuar();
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
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            if (deTemporadas) {
                TextView t = reuso instanceof TextView ? (TextView) reuso : texto("", 19, 0xFFDCE8FF);
                t.setPadding(dp(16), dp(12), dp(16), dp(12));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setTypeface(Tema.forte(SerieActivity.this));
                int n = temporadas.get(pos);
                boolean aberta = pos == temporadaAberta;
                t.setText((aberta ? "▶ " : "   ") + (n == 0 ? "Especiais" : "Temporada " + n)
                        + "  " + porTemporada.get(n).size() + " ep");
                t.setTextColor(aberta ? Tema.MARINHO : 0xFFDCE8FF);
                t.setBackgroundColor(aberta ? Tema.CIANO : 0);
                return t;
            }
            return linhaEpisodio(episodiosAbertos().get(pos), reuso);
        }
    }

    /** Linha do esboço: bloco "E4", título + versões, barra coral e situação à direita. */
    private View linhaEpisodio(Episodio e, View reuso) {
        LinearLayout linha;
        if (reuso instanceof LinearLayout) {
            linha = (LinearLayout) reuso;
        } else {
            linha = new LinearLayout(this);
            linha.setOrientation(LinearLayout.HORIZONTAL);
            linha.setGravity(Gravity.CENTER_VERTICAL);
            linha.setPadding(dp(10), dp(8), dp(16), dp(8));
            TextView num = texto("", 18, Tema.TEXTO);
            num.setTypeface(Tema.forte(this));
            num.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable q = new android.graphics.drawable.GradientDrawable();
            q.setColor(Tema.CARTAO);
            q.setStroke(dp(3), 0xFF000000);
            num.setBackground(q);
            linha.addView(num, new LinearLayout.LayoutParams(dp(64), dp(52)));
            LinearLayout meio = new LinearLayout(this);
            meio.setOrientation(LinearLayout.VERTICAL);
            meio.setPadding(dp(16), 0, dp(12), 0);
            TextView tit = texto("", 19, Tema.TEXTO);
            tit.setTypeface(Tema.forte(this));
            meio.addView(tit);
            TextView sub = texto("", 14, Tema.TEXTO_2);
            meio.addView(sub);
            FrameLayout trilho = new FrameLayout(this);
            trilho.setBackgroundColor(0xFF12306E);
            View feito = new View(this);
            feito.setBackgroundColor(Tema.CORAL);
            trilho.addView(feito, new FrameLayout.LayoutParams(0, -1));
            LinearLayout.LayoutParams lpT = new LinearLayout.LayoutParams(-1, dp(5));
            lpT.topMargin = dp(6);
            meio.addView(trilho, lpT);
            linha.addView(meio, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView estado = texto("", 15, Tema.TEXTO_2);
            estado.setTypeface(Tema.forte(this));
            linha.addView(estado, new LinearLayout.LayoutParams(dp(150), -2));
            estado.setGravity(Gravity.END);
        }
        TextView num = (TextView) linha.getChildAt(0);
        LinearLayout meio = (LinearLayout) linha.getChildAt(1);
        TextView tit = (TextView) meio.getChildAt(0);
        TextView sub = (TextView) meio.getChildAt(1);
        FrameLayout trilho = (FrameLayout) meio.getChildAt(2);
        TextView estado = (TextView) linha.getChildAt(2);

        num.setText("E" + e.numero);
        tit.setText("Episódio " + e.numero);
        sub.setText(!e.dub.isEmpty() && !e.leg.isEmpty() ? "Dublado e legendado"
                : (!e.dub.isEmpty() ? "Só dublado" : "Só legendado"));
        android.content.SharedPreferences pos = getSharedPreferences("posicoes", MODE_PRIVATE);
        long parou = pos.getLong(e.nomeCurto, 0), total = pos.getLong(e.nomeCurto + "#d", 0);
        boolean visto = progresso().getBoolean("visto_" + e.nomeCurto, false);
        float fracao = visto && parou == 0 ? 1f : (parou > 0 && total > 0 ? parou / (float) total : 0f);
        int largura = trilho.getWidth() > 0 ? trilho.getWidth() : dp(560);
        trilho.getChildAt(0).getLayoutParams().width = (int) (largura * fracao);
        trilho.getChildAt(0).requestLayout();
        trilho.setVisibility(fracao > 0 ? View.VISIBLE : View.INVISIBLE);
        if (parou > 0) {
            long s = parou / 1000;
            estado.setText(String.format(java.util.Locale.ROOT, "Parou em %d:%02d", s / 60, s % 60));
            estado.setTextColor(Tema.CORAL);
        } else if (visto) {
            estado.setText("✓ Visto");
            estado.setTextColor(Tema.CIANO);
        } else {
            estado.setText("");
        }
        return linha;
    }

    /** Botão "▶ Continuar T2 · E4" no topo, para o último episódio aberto. */
    private void atualizarContinuar() {
        if (continuar == null || atual == null || temporadas.isEmpty()) return;
        List<Episodio> l = porTemporada.get(temporadas.get(atual[0]));
        if (l == null || atual[1] >= l.size()) return;
        Episodio e = l.get(atual[1]);
        long parou = getSharedPreferences("posicoes", MODE_PRIVATE).getLong(e.nomeCurto, 0);
        String rot = "T" + e.temporada + " · E" + e.numero;
        continuar.setText(parou > 0 ? "▶ Continuar " + rot : "▶ Assistir " + rot);
        continuar.setVisibility(View.VISIBLE);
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
