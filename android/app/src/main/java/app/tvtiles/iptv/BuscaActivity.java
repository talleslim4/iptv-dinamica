package app.tvtiles.iptv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.ListView;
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
public class BuscaActivity extends Activity {

    private final List<Channel> todos = new ArrayList<>();
    /** Nome normalizado de cada item de {@link #todos}, na mesma ordem (null = preparando). */
    private String[] chaves;
    private final List<Channel> resultados = new ArrayList<>();
    private final StringBuilder consulta = new StringBuilder();

    private EditText campo;
    private TextView dica;
    private ListView lista;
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
        raiz.setBackgroundColor(Color.parseColor("#0A0A0A"));
        int margem = dp(28);
        raiz.setPadding(margem, dp(18), margem, dp(12));

        TextView titulo = new TextView(this);
        titulo.setText("Buscar canal");
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        titulo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titulo.setTextColor(Color.WHITE);
        raiz.addView(titulo);

        // Clique do mouse ou OK no campo abre o teclado do aparelho.
        campo = new EditText(this);
        campo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        campo.setTextColor(Color.WHITE);
        campo.setHintTextColor(Color.parseColor("#6E6E78"));
        campo.setHint("Digite o nome do canal");
        campo.setBackground(fundoCampo());
        campo.setPadding(dp(20), dp(10), dp(20), dp(10));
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
        LinearLayout.LayoutParams lpCampo = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpCampo.topMargin = dp(10);
        raiz.addView(campo, lpCampo);

        dica = new TextView(this);
        dica.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dica.setTextColor(Color.parseColor("#6E6E78"));
        dica.setPadding(0, dp(4), 0, 0);
        raiz.addView(dica);

        lista = new ListView(this);
        lista.setBackgroundColor(Color.parseColor("#0A0A0A"));
        lista.setDivider(null);
        lista.setDividerHeight(0);
        lista.setSelector(R.drawable.row_selector);
        lista.setPadding(0, dp(6), 0, dp(6));
        lista.setClipToPadding(false);
        LinearLayout.LayoutParams lpLista = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lpLista.topMargin = dp(6);
        raiz.addView(lista, lpLista);

        rodape = new TextView(this);
        rodape.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        rodape.setTextColor(Color.parseColor("#B5B5BE"));
        rodape.setGravity(Gravity.START);
        rodape.setPadding(0, dp(8), 0, 0);
        raiz.addView(rodape);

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
                if (tecla == KeyEvent.KEYCODE_DPAD_DOWN && !resultados.isEmpty()) {
                    esconderTecladoSistema();
                    irParaLista();
                    return true;
                }
                return super.dispatchKeyEvent(evento);
            }

            // Sobe do topo da lista para o campo de texto.
            if (lista.hasFocus() && tecla == KeyEvent.KEYCODE_DPAD_UP
                    && lista.getSelectedItemPosition() <= 0) {
                campo.requestFocus();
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
            dica.setText("Clique no campo ou aperte OK para abrir o teclado");
        } else {
            dica.setText("Seta para baixo vai aos canais · Voltar sai da busca");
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
        StateListDrawable fundo = new StateListDrawable();
        GradientDrawable focado = new GradientDrawable();
        focado.setColor(Color.parseColor("#1A1A20"));
        focado.setStroke(dp(2), Color.parseColor("#E8B33A"));
        focado.setCornerRadius(dp(8));
        fundo.addState(new int[]{android.R.attr.state_focused}, focado);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#1A1A20"));
        normal.setCornerRadius(dp(8));
        fundo.addState(new int[]{}, normal);
        return fundo;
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
            boolean combina = true;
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
            rodape.setText("A lista ainda está carregando. Volte e tente de novo.");
            return;
        }
        if (resultados.isEmpty()) {
            rodape.setText("Nenhum canal encontrado para \"" + texto.trim() + "\"");
        } else {
            rodape.setText(resultados.size() + (resultados.size() == 1 ? " canal" : " canais")
                    + " · OK abre · OK longo favorita");
        }
    }

    private void alternarFavorito(Channel canal) {
        boolean virou = Preferencias.alternar(this, canal.name);
        Toast.makeText(this, virou ? "★ " + canal.name + " nos favoritos"
                : canal.name + " saiu dos favoritos", Toast.LENGTH_SHORT).show();
        favoritos = Preferencias.conjuntoFavoritos(this);
        adaptador = new ChannelAdapter(this, resultados, favoritos, this::alternarFavorito);
        lista.setAdapter(adaptador);
    }

    private void abrirCanal(Channel canal) {
        int total = canal.fontes.size();
        String[] urls = new String[total];
        String[] referers = new String[total];
        String[] agentes = new String[total];
        String[] qualidades = new String[total];
        for (int i = 0; i < total; i++) {
            Fonte fonte = canal.fontes.get(i);
            urls[i] = fonte.url;
            referers[i] = fonte.referer;
            agentes[i] = fonte.userAgent;
            qualidades[i] = fonte.qualidade;
        }
        Intent abrir = new Intent(this, PlayerActivity.class);
        abrir.putExtra(PlayerActivity.EXTRA_NOME, canal.name);
        abrir.putExtra(PlayerActivity.EXTRA_URLS, urls);
        abrir.putExtra(PlayerActivity.EXTRA_REFERERS, referers);
        abrir.putExtra(PlayerActivity.EXTRA_AGENTES, agentes);
        abrir.putExtra(PlayerActivity.EXTRA_QUALIDADES, qualidades);
        startActivity(abrir);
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
