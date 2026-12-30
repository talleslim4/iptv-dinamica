package app.tvtiles.iptv;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "Ao vivo" estilo grade de programação, simplificada: abas de categoria no alto e, por canal,
 * número, logo, nome, o programa de agora (com barra de progresso) e o próximo.
 * Canal sem guia mostra a categoria no lugar do programa.
 */
final class GradeAoVivo extends LinearLayout {

    interface Ouvinte {
        void abrir(Channel canal);

        void alternarFavorito(Channel canal);
    }

    /** Espaço entre as colunas Canal, Agora e A seguir. */
    private static final int VAO = 18;

    private final LinearLayout abas;
    private final HorizontalScrollView rolagemAbas;
    private final ListView lista;
    private final TextView relogio;
    private final Ouvinte ouvinte;
    private Section aoVivo;
    private int abaAtual = 1;              // "Todos" (ou a primeira aba, se não houver favoritos)
    private List<Channel> canais = new ArrayList<>();
    private Set<String> favoritos;
    private final Runnable tique = new Runnable() {
        @Override
        public void run() {
            atualizarRelogio();
            if (lista.getAdapter() != null) ((BaseAdapter) lista.getAdapter()).notifyDataSetChanged();
            postDelayed(this, 30_000);
        }
    };

    GradeAoVivo(Context ctx, Ouvinte ouvinte) {
        super(ctx);
        this.ouvinte = ouvinte;
        setOrientation(VERTICAL);
        setBackgroundColor(Tema.MARINHO);
        setPadding(Tema.margemX(ctx), Tema.margemY(ctx), Tema.margemX(ctx), Tela.dp(ctx, 18));

        LinearLayout topo = new LinearLayout(ctx);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.addView(Tema.texto(ctx, "Ao vivo", 26, Tema.TEXTO, Tema.display(ctx)));
        LayoutParams ls = new LayoutParams(-2, -2);
        ls.leftMargin = Tela.dp(ctx, 12);
        topo.addView(Tema.seloVivo(ctx), ls);
        topo.addView(new View(ctx), new LayoutParams(0, 1, 1f));
        relogio = Tema.texto(ctx, "", 18, Tema.TEXTO_2, Tema.mono(ctx));
        topo.addView(relogio);
        addView(topo);

        HorizontalScrollView rolagem = new HorizontalScrollView(ctx);
        rolagemAbas = rolagem;
        rolagem.setHorizontalScrollBarEnabled(false);
        abas = new LinearLayout(ctx);
        abas.setPadding(0, Tela.dp(ctx, 12), 0, Tela.dp(ctx, 12));
        rolagem.addView(abas);
        addView(rolagem);

        // Cabeçalho das colunas, alinhado com as linhas (mesmos pesos).
        LinearLayout colunas = new LinearLayout(ctx);
        colunas.setPadding(Tela.dp(ctx, 12), 0, Tela.dp(ctx, 12), Tela.dp(ctx, 6));
        LayoutParams lc = new LayoutParams(0, -2, 1f);
        lc.rightMargin = Tela.dp(ctx, VAO);
        colunas.addView(texto(ctx, "CANAL", 12, Tema.TEXTO_2, true), lc);
        lc = new LayoutParams(0, -2, 1.1f);
        lc.rightMargin = Tela.dp(ctx, VAO);
        colunas.addView(texto(ctx, "AGORA", 12, Tema.CIANO, true), lc);
        colunas.addView(texto(ctx, "A SEGUIR", 12, Tema.TEXTO_2, true), new LayoutParams(0, -2, 0.9f));
        addView(colunas);

        lista = new ListView(ctx);
        lista.setDivider(null);
        lista.setDividerHeight(Tela.dp(ctx, 6));
        lista.setSelector(R.drawable.row_selector);
        lista.setDrawSelectorOnTop(true);
        lista.setVerticalScrollBarEnabled(false);
        lista.setOnItemClickListener((p, v, pos, id) -> ouvinte.abrir(canais.get(pos)));
        lista.setOnItemLongClickListener((p, v, pos, id) -> {
            ouvinte.alternarFavorito(canais.get(pos));
            return true;
        });
        // Da 1ª linha, ▲ volta para a aba aberta (não para a que estiver acima da coluna).
        lista.setOnKeyListener((v, tecla, ev) -> {
            if (tecla == android.view.KeyEvent.KEYCODE_DPAD_UP && ev.getAction() == android.view.KeyEvent.ACTION_DOWN
                    && lista.getSelectedItemPosition() <= 0 && abaAtual < abas.getChildCount()) {
                abas.getChildAt(abaAtual).requestFocus();
                return true;
            }
            return false;
        });
        addView(lista, new LayoutParams(-1, 0, 1f));
        boolean toque = !Tela.televisao(ctx);
        TextView dica = Tema.texto(ctx, toque
                        ? "Toque no canal para assistir  ·  Toque e segure para favoritar"
                        : "OK assiste ao canal  ·  Segure OK para favoritar  ·  ◀ Volta ao menu",
                12, Tema.TEXTO_2, Tema.forte(ctx));
        dica.setPadding(0, Tela.dp(ctx, 9), 0, 0);
        addView(dica);
    }

    /** Mostra a seção "Ao vivo" (refeita quando os favoritos mudam). */
    void mostrar(Section secao, Set<String> favoritos) {
        String abaAntes = aoVivo != null && abaAtual < aoVivo.abas.size() ? aoVivo.abas.get(abaAtual).titulo : null;
        this.aoVivo = secao;
        this.favoritos = favoritos;
        abas.removeAllViews();
        abaAtual = Math.min(1, secao.abas.size() - 1);
        if (!secao.abas.isEmpty() && !secao.abas.get(0).titulo.startsWith("★")) abaAtual = 0;
        for (int i = 0; i < secao.abas.size(); i++) {
            if (secao.abas.get(i).titulo.equals(abaAntes)) abaAtual = i;
        }
        for (int i = 0; i < secao.abas.size(); i++) {
            final int qual = i;
            Section aba = secao.abas.get(i);
            TextView t = Tema.novoChip(getContext(), aba.titulo.replace("★ ", ""), i == abaAtual);
            // Escolher a aba no simples mover do foco: como trocar de canal na grade.
            t.setOnFocusChangeListener((v, foco) -> {
                if (foco && qual != abaAtual) escolher(qual);
            });
            t.setOnClickListener(v -> {
                if (qual != abaAtual) escolher(qual);
                lista.requestFocus();
            });
            LayoutParams lp = new LayoutParams(-2, -2);
            lp.rightMargin = Tela.dp(getContext(), 6);
            abas.addView(t, lp);
        }
        pintarAbas();
        mostrarAba();
        rolarAba(abaAtual);
    }

    private void escolher(int qual) {
        abaAtual = qual;
        pintarAbas();
        mostrarAba();
        rolarAba(qual);
    }

    /** Mantem a aba ativa visivel na faixa horizontal (no celular as vezes ela fica cortada). */
    private void rolarAba(int qual) {
        if (rolagemAbas == null || qual < 0 || qual >= abas.getChildCount()) return;
        final View chip = abas.getChildAt(qual);
        rolagemAbas.post(() -> {
            int x = Math.max(0, chip.getLeft() - Tela.dp(getContext(), 20));
            rolagemAbas.smoothScrollTo(x, 0);
        });
    }

    private void pintarAbas() {
        for (int i = 0; i < abas.getChildCount(); i++) {
            Tema.chip((TextView) abas.getChildAt(i), i == abaAtual);
        }
    }

    private void mostrarAba() {
        if (aoVivo == null || aoVivo.abas.isEmpty()) return;
        canais = aoVivo.abas.get(abaAtual).canais;
        lista.setAdapter(new Linhas());
        lista.setSelection(0);
    }

    /** Lista da aba aberta: o ▲ ▼ do player anda por ela. */
    List<Channel> listaAtual() {
        return canais;
    }

    void focarLista() {
        if (!canais.isEmpty()) lista.requestFocus();
        else if (abas.getChildCount() > 0) abas.getChildAt(abaAtual).requestFocus();
    }

    /** Chegou o guia de programação: redesenha as linhas. */
    void guiaAtualizado() {
        if (lista.getAdapter() != null) ((BaseAdapter) lista.getAdapter()).notifyDataSetChanged();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(tique);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tique);
        super.onDetachedFromWindow();
    }

    private void atualizarRelogio() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        relogio.setText(String.format(Locale.ROOT, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY),
                c.get(java.util.Calendar.MINUTE)));
    }

    private static TextView texto(Context ctx, String s, int sp, int cor, boolean forte) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        t.setTypeface(forte ? Tema.forte(ctx) : Tema.corpo(ctx));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Nome sem "(720p)", "[Geo-blocked]", "HD"... para caber na coluna. */
    static String nomeLimpo(String nome) {
        return nome.replaceAll("(?i)\\s*[\\[(][^)\\]]*[)\\]]", "")
                .replaceAll("(?i)\\s+(fhd|uhd|hd|sd|h\\.?265)\\b", "").trim();
    }

    private final class Linhas extends BaseAdapter {
        @Override
        public int getCount() {
            return canais.size();
        }

        @Override
        public Object getItem(int i) {
            return canais.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View velha, ViewGroup pai) {
            LinearLayout linha = velha != null ? (LinearLayout) velha : novaLinha();
            Object[] v = (Object[]) linha.getTag();
            Channel c = canais.get(pos);
            LogoLoader.get().carregar(c.logo, (ImageView) v[0]);
            boolean fav = favoritos != null && favoritos.contains(c.name.trim().toLowerCase(Locale.ROOT));
            TextView nome = (TextView) v[1];
            nome.setText((fav ? "★ " : "") + nomeLimpo(c.name));
            nome.setTextColor(fav ? Tema.CIANO : Tema.TEXTO);
            String q = qualidade(c.name);
            ((TextView) v[2]).setText(Sections.categoria(c) + (q.isEmpty() ? "" : " · " + q));

            Guia.Programa[] p = Guia.agoraEDepois(c);
            TextView agora = (TextView) v[3];
            LinearLayout andamento = (LinearLayout) v[4];
            if (p[0] != null) {
                agora.setText(p[0].titulo);
                agora.setTextColor(Tema.TEXTO);
                ((TextView) andamento.getChildAt(0)).setText(p[0].hora());
                ((BarraTempo) andamento.getChildAt(1)).setFracao(p[0].progresso(System.currentTimeMillis() / 1000L));
                andamento.setVisibility(VISIBLE);
            } else {
                agora.setText("Programação não informada");
                agora.setTextColor(Tema.TEXTO_2);
                andamento.setVisibility(GONE);
            }
            ((TextView) v[5]).setText(p[1] != null ? p[1].titulo : "");
            ((TextView) v[6]).setText(p[1] != null ? p[1].hora() : "");
            return linha;
        }
    }

    /** Cartão de um canal: logo, nome e categoria | programa, hora e andamento | o próximo. */
    private LinearLayout novaLinha() {
        Context ctx = getContext();
        LinearLayout linha = new LinearLayout(ctx);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setBackground(Tema.cartao(ctx));
        linha.setPadding(Tela.dp(ctx, 12), 0, Tela.dp(ctx, 12), 0);
        linha.setMinimumHeight(Tela.dp(ctx, 57));

        LinearLayout cCanal = new LinearLayout(ctx);
        cCanal.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout bloco = new FrameLayout(ctx);
        bloco.setBackground(Tema.forma(Tema.TRILHO, Tela.dp(ctx, 7)));
        int m = Tela.dp(ctx, 4);
        bloco.setPadding(m, m, m, m);
        ImageView logo = new ImageView(ctx);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        bloco.addView(logo, new FrameLayout.LayoutParams(-1, -1));
        LayoutParams lb = new LayoutParams(Tela.dp(ctx, 60), Tela.dp(ctx, 39));
        lb.rightMargin = Tela.dp(ctx, 12);
        cCanal.addView(bloco, lb);
        TextView nome = texto(ctx, "", 15, Tema.TEXTO, true);
        TextView sub = texto(ctx, "", 12, Tema.TEXTO_2, true);
        cCanal.addView(coluna(nome, sub), new LayoutParams(0, -2, 1f));
        LayoutParams lp = new LayoutParams(0, -2, 1f);
        lp.rightMargin = Tela.dp(ctx, VAO);
        linha.addView(cCanal, lp);

        TextView agora = texto(ctx, "", 14, Tema.TEXTO, true);
        LinearLayout andamento = new LinearLayout(ctx);
        andamento.setGravity(Gravity.CENTER_VERTICAL);
        andamento.addView(texto(ctx, "", 12, Tema.TEXTO_2, true));
        ((TextView) andamento.getChildAt(0)).setTypeface(Tema.mono(ctx));
        LayoutParams lt = new LayoutParams(0, Tela.dp(ctx, 4), 1f);
        lt.leftMargin = Tela.dp(ctx, 9);
        andamento.addView(new BarraTempo(ctx, false), lt);
        lp = new LayoutParams(0, -2, 1.1f);
        lp.rightMargin = Tela.dp(ctx, VAO);
        linha.addView(coluna(agora, andamento), lp);

        TextView depois = texto(ctx, "", 14, Tema.TEXTO_2, true);
        TextView hora = texto(ctx, "", 12, Tema.TEXTO_2, true);
        hora.setTypeface(Tema.mono(ctx));
        linha.addView(coluna(depois, hora), new LayoutParams(0, -2, 0.9f));
        linha.setTag(new Object[]{logo, nome, sub, agora, andamento, depois, hora});
        return linha;
    }

    private static LinearLayout coluna(View cima, View baixo) {
        LinearLayout c = new LinearLayout(cima.getContext());
        c.setOrientation(VERTICAL);
        c.addView(cima);
        c.addView(baixo, new LayoutParams(-1, -2));
        return c;
    }

    /** Qualidade que vier no nome do canal ("Globo SP FHD" → "Full HD"). */
    private static String qualidade(String nome) {
        String n = " " + nome.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", " ") + " ";
        if (n.contains(" 4K ") || n.contains(" UHD ")) return "4K";
        if (n.contains(" FHD ") || n.contains(" 1080P ")) return "Full HD";
        return n.contains(" HD ") || n.contains(" 720P ") ? "HD" : "";
    }
}
