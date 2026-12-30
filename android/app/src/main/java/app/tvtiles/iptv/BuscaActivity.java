package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.GridView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Busca de canais: campo no topo, resultados abaixo.
 *
 * Digita-se pelo teclado do aparelho (abre sozinho ao entrar; OK ou clique no
 * campo reabre). Teclado físico/USB também funciona. Seta para baixo vai aos
 * resultados, seta para cima no topo da lista volta ao campo.
 *
 * OK longo num resultado marca/desmarca favorito.
 */
public class BuscaActivity extends BaseActivity {

    private final List<Channel> todos = new ArrayList<>();
    /** Nome normalizado de cada item de {@link #todos}, na mesma ordem (null = preparando). */
    private String[] chaves;
    private final List<Channel> resultados = new ArrayList<>();
    private final StringBuilder consulta = new StringBuilder();

    private EditText campo;
    private TextView dica;
    private GridView lista;
    private static final String[] FILTROS = {"Tudo", "Canais", "Filmes", "Séries", "Novelinhas"};
    private LinearLayout chips;
    /** Posição em {@link #FILTROS}. */
    private int filtro;
    private TextView rodape;
    private Set<String> favoritos;
    private ChannelAdapter adaptador;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        todos.addAll(MainActivity.canaisParaBusca());
        favoritos = Preferencias.conjuntoFavoritos(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Tema.MARINHO);
        raiz.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), dp(18));

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.addView(Tema.voltar(this, v -> finish()));

        // Clique do mouse ou OK no campo abre o teclado do aparelho.
        campo = new EditText(this);
        campo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        campo.setTypeface(Tema.forte(this));
        campo.setTextColor(Tema.TEXTO);
        campo.setHintTextColor(Tema.DICA);
        campo.setHint(Preferencias.novelinhasLiberadas(this)
                ? "Buscar canais, filmes, séries e novelinhas"
                : "Buscar canais, filmes e séries");
        campo.setBackground(fundoCampo());
        campo.setPadding(dp(15), dp(9), dp(15), dp(9));
        Tema.icone(campo, R.drawable.ic_buscar, android.content.res.ColorStateList.valueOf(Tema.CIANO), 20);
        campo.setCompoundDrawablePadding(dp(10));
        campo.setSingleLine(true);
        campo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        campo.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        campo.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int i, int a, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int i, int a, int d) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                consulta.setLength(0);
                consulta.append(s);
                atualizarDica();
                filtrar(consulta.toString());
            }
        });
        // "Buscar"/Enter do teclado do sistema: fecha o teclado e desce para os resultados.
        campo.setOnEditorActionListener((v, acao, evento) -> {
            esconderTecladoSistema();
            irParaLista();
            return true;
        });
        LinearLayout.LayoutParams lpCampo = new LinearLayout.LayoutParams(0, dp(45), 1f);
        lpCampo.leftMargin = dp(15);
        lpCampo.rightMargin = dp(15);
        topo.addView(campo, lpCampo);
        dica = Tema.texto(this, "", 13, Tema.TEXTO_2, Tema.forte(this));
        topo.addView(dica);
        raiz.addView(topo);

        LinearLayout linhaChips = new LinearLayout(this);
        linhaChips.setGravity(Gravity.CENTER_VERTICAL);
        linhaChips.setPadding(0, dp(15), 0, dp(12));
        chips = new LinearLayout(this);
        int totalFiltros = Preferencias.novelinhasLiberadas(this) ? FILTROS.length : FILTROS.length - 1;
        for (int i = 0; i < totalFiltros; i++) {
            final int qual = i;
            TextView t = Tema.novoChip(this, FILTROS[i], i == 0);
            t.setOnClickListener(v -> {
                filtro = qual;
                for (int j = 0; j < chips.getChildCount(); j++) Tema.chip((TextView) chips.getChildAt(j), j == qual);
                filtrar(consulta.toString());
            });
            LinearLayout.LayoutParams lpChip = new LinearLayout.LayoutParams(-2, -2);
            lpChip.rightMargin = dp(6);
            chips.addView(t, lpChip);
        }
        linhaChips.addView(chips, new LinearLayout.LayoutParams(0, -2, 1f));
        rodape = Tema.texto(this, "", 13, Tema.TEXTO_2, Tema.forte(this));
        linhaChips.addView(rodape);
        raiz.addView(linhaChips);

        lista = new GridView(this);
        lista.setNumColumns(2);
        lista.setHorizontalSpacing(dp(12));
        lista.setVerticalSpacing(dp(9));
        lista.setSelector(R.drawable.row_selector);
        lista.setDrawSelectorOnTop(true);
        lista.setVerticalScrollBarEnabled(false);
        raiz.addView(lista, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView ajuda = Tema.texto(this, (Tela.televisao(this) ? "OK abre  ·  Segure OK para guardar na Minha lista  ·  Voltar sai da busca" : "Toque abre  ·  Toque e segure para guardar na Minha lista"),
                12, Tema.TEXTO_2, Tema.forte(this));
        ajuda.setPadding(0, dp(9), 0, 0);
        raiz.addView(ajuda);

        setContentView(raiz);

        adaptador = new ChannelAdapter(this, resultados, favoritos, this::alternarFavorito);
        lista.setAdapter(adaptador);

        lista.setOnItemClickListener((pai, view, posicao, id) -> {
            if (posicao >= 0 && posicao < resultados.size()) {
                abrirCanal(resultados.get(posicao));
            }
        });

        lista.setOnItemLongClickListener((pai, view, posicao, id) -> {
            if (posicao >= 0 && posicao < resultados.size()) {
                alternarFavorito(resultados.get(posicao));
            }
            return true;
        });

        atualizarDica();
        rodape.setText("Preparando a busca…");

        // Nome sem acento de cada canal, calculado uma vez fora da thread da tela.
        // Antes era refeito a cada letra e em cada comparação da ordenação: ANR no S805.
        new Thread(() -> {
            final String[] prontas = new String[todos.size()];
            for (int i = 0; i < prontas.length; i++) {
                prontas[i] = normalizar(todos.get(i).name);
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                chaves = prontas;
                filtrar(consulta.toString());
            });

            // Novelinhas entram na mesma busca, só com o código liberado.
            if (!Preferencias.novelinhasLiberadas(this)) return;
            final List<Channel> extras = new ArrayList<>();
            try {
                for (Novelinhas.Item n : Novelinhas.carregar(this)) extras.add(paraChannel(n));
            } catch (Exception ignorada) {
            }
            try {
                for (Novelinhas.Item n : NovelinhasIA.carregar(this)) extras.add(paraChannel(n));
            } catch (Exception ignorada) {
            }
            if (extras.isEmpty()) return;
            final String[] todasChaves = new String[prontas.length + extras.size()];
            System.arraycopy(prontas, 0, todasChaves, 0, prontas.length);
            for (int i = 0; i < extras.size(); i++) {
                todasChaves[prontas.length + i] = normalizar(extras.get(i).name);
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                todos.addAll(extras);
                chaves = todasChaves;
                filtrar(consulta.toString());
            });
        }).start();

        // Entra já no campo, com o teclado do aparelho aberto.
        campo.requestFocus();
        raiz.postDelayed(this::mostrarTecladoSistema, 300);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent evento) {
        if (evento.getAction() == KeyEvent.ACTION_DOWN) {
            int tecla = evento.getKeyCode();

            // Campo em foco: o EditText / teclado do sistema cuida da digitação.
            if (campo.hasFocus()) {
                if (tecla == KeyEvent.KEYCODE_DPAD_DOWN) {
                    esconderTecladoSistema();
                    chips.getChildAt(filtro).requestFocus();
                    return true;
                }
                return super.dispatchKeyEvent(evento);
            }

            // Da primeira linha sobe para os filtros; dos filtros, para o campo de texto.
            if (lista.hasFocus() && tecla == KeyEvent.KEYCODE_DPAD_UP
                    && lista.getSelectedItemPosition() < 2) {
                chips.getChildAt(filtro).requestFocus();
                return true;
            }
            if (chips.hasFocus() && tecla == KeyEvent.KEYCODE_DPAD_UP) {
                campo.requestFocus();
                return true;
            }
            if (chips.hasFocus() && tecla == KeyEvent.KEYCODE_DPAD_DOWN) {
                irParaLista();
                return true;
            }

            // Teclado físico/USB com a lista em foco: a letra vai para o campo.
            int caractere = evento.getUnicodeChar(evento.getMetaState());
            if (caractere >= ' ' && caractere != 127) {
                campo.requestFocus();
                campo.append(new String(Character.toChars(caractere)));
                return true;
            }
        }
        return super.dispatchKeyEvent(evento);
    }

    private void irParaLista() {
        if (!resultados.isEmpty()) {
            lista.requestFocus();
            lista.setSelection(0);
        }
    }

    private void atualizarDica() {
        if (consulta.length() == 0) {
            dica.setText("Aperte OK para digitar");
        } else {
            dica.setText("▼ vai aos resultados");
        }
    }

    private void mostrarTecladoSistema() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && campo.hasFocus()) imm.showSoftInput(campo, InputMethodManager.SHOW_IMPLICIT);
    }

    private void esconderTecladoSistema() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(campo.getWindowToken(), 0);
    }

    private Drawable fundoCampo() {
        int raio = Tema.raioBotao(this);
        StateListDrawable fundo = new StateListDrawable();
        fundo.addState(new int[]{android.R.attr.state_focused},
                Tema.forma(this, Tema.CARTAO_ALTO, raio, Tema.CIANO, 2));
        fundo.addState(new int[]{}, Tema.forma(this, Tema.CARTAO, raio, Tema.CONTORNO, 1));
        return fundo;
    }

    private Channel paraChannel(Novelinhas.Item n) {
        String url = "novelinha:" + n.id + "|" + n.episodios + "|" + (n.dublada ? "1" : "0");
        return new Channel(n.titulo, n.poster, Novelinhas.GRUPO_BUSCA, url);
    }

    /** O item é do tipo escolhido nos chips? */
    private boolean serve(Channel c) {
        boolean filme = CatalogoRemoto.GRUPO_FILMES.equals(c.group);
        boolean serie = CatalogoRemoto.GRUPO_SERIES.equals(c.group);
        boolean novelinha = Novelinhas.GRUPO_BUSCA.equals(c.group);
        if (filtro == 0) return true;
        if (filtro == 1) return !filme && !serie && !novelinha;
        if (filtro == 2) return filme;
        if (filtro == 3) return serie;
        return novelinha;
    }

    /** Filtra por todos os termos digitados, ignorando acento e caixa. */
    private void filtrar(String texto) {
        if (chaves == null) {
            return; // ainda preparando; filtra assim que as chaves ficarem prontas
        }
        resultados.clear();

        String limpa = normalizar(texto);
        String[] termos = limpa.isEmpty() ? new String[0] : limpa.split(" ");

        // Índices dos que combinam; ordenar índices usa as chaves prontas.
        List<Integer> achados = new ArrayList<>();
        for (int i = 0; i < chaves.length; i++) {
            String nome = chaves[i];
            boolean combina = serve(todos.get(i));
            for (String termo : termos) {
                if (!nome.contains(termo)) {
                    combina = false;
                    break;
                }
            }
            if (combina) {
                achados.add(i);
            }
        }

        // Quem começa com o que foi digitado vem antes; o resto em ordem alfabética.
        final String inicio = limpa;
        final boolean comTermo = termos.length > 0;
        Collections.sort(achados, (a, b) -> {
            if (comTermo) {
                boolean aInicio = chaves[a].startsWith(inicio);
                boolean bInicio = chaves[b].startsWith(inicio);
                if (aInicio != bInicio) {
                    return aInicio ? -1 : 1;
                }
            }
            return chaves[a].compareTo(chaves[b]);
        });

        for (int i : achados) {
            resultados.add(todos.get(i));
        }
        adaptador.notifyDataSetChanged();
        if (!lista.hasFocus()) {
            lista.setSelection(0);
        }

        if (todos.isEmpty()) {
            rodape.setText("Ainda carregando. Volte e tente de novo.");
            return;
        }
        if (resultados.isEmpty()) {
            rodape.setText("Nada encontrado");
        } else {
            rodape.setText(resultados.size() + (resultados.size() == 1 ? " resultado" : " resultados"));
        }
    }

    private void alternarFavorito(Channel canal) {
        boolean virou = Preferencias.alternar(this, canal.name);
        Toast.makeText(this, virou ? "★ " + canal.name + " na Minha lista"
                : canal.name + " saiu da Minha lista", Toast.LENGTH_SHORT).show();
        favoritos = Preferencias.conjuntoFavoritos(this);
        adaptador = new ChannelAdapter(this, resultados, favoritos, this::alternarFavorito);
        lista.setAdapter(adaptador);
    }

    private void abrirCanal(Channel canal) {
        if (Novelinhas.GRUPO_BUSCA.equals(canal.group)) {
            String u = canal.url();
            if (u.startsWith("novelinha:")) {
                String[] p = u.substring("novelinha:".length()).split("\\|");
                if (p.length >= 1 && !p[0].isEmpty()) {
                    int eps = 1;
                    try {
                        if (p.length > 1) eps = Integer.parseInt(p[1]);
                    } catch (Exception ignorada) {
                    }
                    boolean dub = p.length > 2 && "1".equals(p[2]);
                    Intent i = new Intent(this, NovelinhaPlayerActivity.class);
                    i.putExtra(NovelinhaPlayerActivity.EXTRA_ID, p[0]);
                    i.putExtra(NovelinhaPlayerActivity.EXTRA_TITULO, canal.name);
                    i.putExtra(NovelinhaPlayerActivity.EXTRA_EPISODIOS, Math.max(1, eps));
                    i.putExtra(NovelinhaPlayerActivity.EXTRA_DUBLADA, dub);
                    i.putExtra(NovelinhaPlayerActivity.EXTRA_POSTER, canal.logo);
                    startActivity(i);
                }
            }
            return;
        }
        if (CatalogoRemoto.GRUPO_FILMES.equals(canal.group)) {
            FilmeActivity.filme = canal;
            startActivity(new Intent(this, FilmeActivity.class));
            return;
        }
        if (!canal.fontes.isEmpty() && canal.url().startsWith(CatalogoRemoto.PREFIXO_SERIE)) {
            Intent serie = new Intent(this, SerieActivity.class);
            serie.putExtra(SerieActivity.EXTRA_MARCA, canal.url());
            serie.putExtra(SerieActivity.EXTRA_CAPA, canal.logo);
            serie.putExtra(SerieActivity.EXTRA_NOME, canal.name);
            startActivity(serie);
            return;
        }
        PlayerActivity.zapLista = null;
        startActivity(PlayerActivity.intentPara(this, canal));
    }

    private static final java.util.regex.Pattern ACENTOS = java.util.regex.Pattern.compile("\\p{M}+");
    private static final java.util.regex.Pattern ESPACOS = java.util.regex.Pattern.compile("\\s+");

    /** Minúsculo e sem acento, para "globonews" achar "GloboNews". */
    private static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        String limpo = ACENTOS.matcher(Normalizer.normalize(texto.trim().toLowerCase(Locale.ROOT),
                Normalizer.Form.NFD)).replaceAll("");
        return ESPACOS.matcher(limpo).replaceAll(" ").trim();
    }

    private int dp(int valor) {
        return (int) (valor * getResources().getDisplayMetrics().density);
    }
}
