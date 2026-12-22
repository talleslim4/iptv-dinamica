package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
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

    private final LinearLayout abas;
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
        setPadding(Tela.dp(ctx, 24), Tela.dp(ctx, 18), Tela.dp(ctx, 24), 0);

        LinearLayout topo = new LinearLayout(ctx);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        TextView titulo = texto(ctx, "Ao vivo", 28, Tema.TEXTO, true);
        topo.addView(titulo, new LayoutParams(0, -2, 1f));
        relogio = texto(ctx, "", 22, Tema.TEXTO_2, true);
        topo.addView(relogio);
        addView(topo);

        HorizontalScrollView rolagem = new HorizontalScrollView(ctx);
        rolagem.setHorizontalScrollBarEnabled(false);
        abas = new LinearLayout(ctx);
        abas.setPadding(0, Tela.dp(ctx, 10), 0, Tela.dp(ctx, 10));
        rolagem.addView(abas);
        addView(rolagem);

        // Cabeçalho das colunas, alinhado com as linhas (mesmos pesos).
        LinearLayout colunas = new LinearLayout(ctx);
        colunas.setPadding(Tela.dp(ctx, 12), Tela.dp(ctx, 4), Tela.dp(ctx, 12), Tela.dp(ctx, 6));
        colunas.addView(texto(ctx, "CANAL", 13, Tema.TEXTO_2, true),
                new LayoutParams(Tela.dp(ctx, 44 + 76 + 12), -2));
        colunas.addView(new View(ctx), new LayoutParams(0, 1, 0.9f));
        colunas.addView(texto(ctx, "AGORA", 13, Tema.CORAL, true), new LayoutParams(0, -2, 1.3f));
        colunas.addView(texto(ctx, "A SEGUIR", 13, Tema.TEXTO_2, true), new LayoutParams(0, -2, 1f));
        addView(colunas);
        View linha = new View(ctx);
        linha.setBackgroundColor(Tema.CARTAO);
        addView(linha, new LayoutParams(-1, Tela.dp(ctx, 3)));

        lista = new ListView(ctx);
        lista.setDivider(null);
        lista.setDividerHeight(Tela.dp(ctx, 2));
        lista.setSelector(R.drawable.row_selector);
        lista.setClipToPadding(false);
        lista.setPadding(0, Tela.dp(ctx, 6), 0, Tela.dp(ctx, 24));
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
            TextView t = texto(getContext(), aba.titulo.replace("★ ", ""), 18, Tema.TEXTO, true);
            t.setPadding(Tela.dp(getContext(), 14), Tela.dp(getContext(), 6), Tela.dp(getContext(), 14), Tela.dp(getContext(), 6));
            t.setFocusable(true);
            t.setClickable(true);
            // Escolher a aba no simples mover do foco: como trocar de canal na grade.
            t.setOnFocusChangeListener((v, foco) -> {
                if (foco && qual != abaAtual) escolher(qual);
            });
            t.setOnClickListener(v -> lista.requestFocus());
            LayoutParams lp = new LayoutParams(-2, -2);
            lp.rightMargin = Tela.dp(getContext(), 6);
            abas.addView(t, lp);
        }
        pintarAbas();
        mostrarAba();
    }

    private void escolher(int qual) {
        abaAtual = qual;
        pintarAbas();
        mostrarAba();
    }

    private void pintarAbas() {
        for (int i = 0; i < abas.getChildCount(); i++) {
            TextView t = (TextView) abas.getChildAt(i);
            boolean ativa = i == abaAtual;
            t.setBackground(fundoAba(ativa));
            t.setTextColor(ativa ? Tema.MARINHO : Tema.TEXTO);
        }
    }

    private StateListDrawable fundoAba(boolean ativa) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable foco = new GradientDrawable();
        foco.setColor(ativa ? Tema.CIANO : Tema.CARTAO);
        foco.setStroke(Tela.dp(getContext(), 3), Tema.TEXTO);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(ativa ? Tema.CIANO : Tema.CARTAO);
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{}, normal);
        return s;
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

    private static TextView texto(Context ctx, String s, int sp, int cor, boolean pixel) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (pixel) t.setTypeface(Tema.forte(ctx));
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
            Context ctx = getContext();
            Object[] v;
            LinearLayout linha;
            if (velha == null) {
                linha = new LinearLayout(ctx);
                linha.setGravity(Gravity.CENTER_VERTICAL);
                linha.setPadding(Tela.dp(ctx, 12), Tela.dp(ctx, 8), Tela.dp(ctx, 12), Tela.dp(ctx, 8));
                TextView num = texto(ctx, "", 16, Tema.TEXTO_2, true);
                linha.addView(num, new LayoutParams(Tela.dp(ctx, 44), -2));
                FrameLayout bloco = new FrameLayout(ctx);
                bloco.setBackgroundColor(Tema.CARTAO);
                int m = Tela.dp(ctx, 4);
                bloco.setPadding(m, m, m, m);
                ImageView logo = new ImageView(ctx);
                logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                bloco.addView(logo, new FrameLayout.LayoutParams(-1, -1));
                LayoutParams lb = new LayoutParams(Tela.dp(ctx, 76), Tela.dp(ctx, 44));
                lb.rightMargin = Tela.dp(ctx, 12);
                linha.addView(bloco, lb);
                LinearLayout cNome = new LinearLayout(ctx);
                cNome.setOrientation(VERTICAL);
                TextView nome = texto(ctx, "", 17, Tema.TEXTO, true);
                TextView sub = texto(ctx, "", 12, Tema.TEXTO_2, false);
                cNome.addView(nome);
                cNome.addView(sub);
                LayoutParams ln = new LayoutParams(0, -2, 0.9f);
                ln.rightMargin = Tela.dp(ctx, 10);
                linha.addView(cNome, ln);
                LinearLayout cAgora = new LinearLayout(ctx);
                cAgora.setOrientation(VERTICAL);
                TextView agora = texto(ctx, "", 15, Tema.TEXTO, false);
                cAgora.addView(agora);
                FrameLayout trilho = new FrameLayout(ctx);
                trilho.setBackgroundColor(Tema.CARTAO);
                View feito = new View(ctx);
                feito.setBackgroundColor(Tema.CORAL);
                trilho.addView(feito, new FrameLayout.LayoutParams(0, -1));
                LayoutParams lt = new LayoutParams(-1, Tela.dp(ctx, 5));
                lt.topMargin = Tela.dp(ctx, 4);
                lt.rightMargin = Tela.dp(ctx, 16);
                cAgora.addView(trilho, lt);
                LayoutParams la = new LayoutParams(0, -2, 1.3f);
                la.rightMargin = Tela.dp(ctx, 10);
                linha.addView(cAgora, la);
                TextView depois = texto(ctx, "", 14, Tema.TEXTO_2, false);
                linha.addView(depois, new LayoutParams(0, -2, 1f));
                v = new Object[]{num, logo, nome, sub, agora, trilho, feito, depois};
                linha.setTag(v);
            } else {
                linha = (LinearLayout) velha;
                v = (Object[]) linha.getTag();
            }
            Channel c = canais.get(pos);
            ((TextView) v[0]).setText(String.format(Locale.ROOT, "%03d", pos + 1));
            LogoLoader.get().carregar(c.logo, (ImageView) v[1]);
            boolean fav = favoritos != null && favoritos.contains(c.name.trim().toLowerCase(Locale.ROOT));
            TextView nome = (TextView) v[2];
            nome.setText((fav ? "★ " : "") + nomeLimpo(c.name));
            nome.setTextColor(fav ? Tema.CIANO : Tema.TEXTO);
            String cat = Sections.categoria(c);
            int n = c.fontes.size();
            ((TextView) v[3]).setText(cat + (n > 1 ? " · " + n + " fontes" : ""));
            Guia.Programa[] p = Guia.agoraEDepois(c);
            TextView agora = (TextView) v[4];
            FrameLayout trilho = (FrameLayout) v[5];
            View feito = (View) v[6];
            TextView depois = (TextView) v[7];
            if (p[0] != null) {
                agora.setText(p[0].hora() + "  " + p[0].titulo);
                agora.setTextColor(Tema.TEXTO);
                trilho.setVisibility(VISIBLE);
                final float prog = p[0].progresso(System.currentTimeMillis() / 1000L);
                trilho.post(() -> {
                    ViewGroup.LayoutParams lp = feito.getLayoutParams();
                    lp.width = (int) (trilho.getWidth() * Math.max(0.03f, prog));
                    feito.setLayoutParams(lp);
                });
            } else {
                agora.setText("Ao vivo");
                agora.setTextColor(Tema.TEXTO_2);
                trilho.setVisibility(INVISIBLE);
            }
            depois.setText(p[1] != null ? p[1].hora() + "  " + p[1].titulo : "");
            return linha;
        }
    }
}
