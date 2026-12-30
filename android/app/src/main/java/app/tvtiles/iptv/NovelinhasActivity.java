package app.tvtiles.iptv;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Aba Novelinhas do celular (retrato): lista direto da API do CineVS. */
public class NovelinhasActivity extends BaseActivity {
    private GridView grade;
    private TextView status;
    private TextView titulo;
    private final List<Novelinhas.Item> itens = new ArrayList<>();
    private Adaptador adaptador;
    private int alturaPoster;
    private boolean carregando;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.setPadding(Tela.dp(this, 12), Tela.dp(this, 8), Tela.dp(this, 12), Tela.dp(this, 8));
        topo.addView(Tema.voltar(this, v -> finish()));
        titulo = Tema.texto(this, "Novelinhas", 24, Tema.TEXTO, Tema.display(this));
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, -2, 1f);
        lt.leftMargin = Tela.dp(this, 10);
        topo.addView(titulo, lt);
        corpo.addView(topo);

        grade = new GridView(this);
        grade.setBackgroundColor(Color.TRANSPARENT);
        grade.setVerticalScrollBarEnabled(false);
        grade.setNumColumns(colunas());
        grade.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grade.setHorizontalSpacing(Tela.dp(this, 8));
        grade.setVerticalSpacing(Tela.dp(this, 12));
        int margem = Tela.dp(this, 12);
        grade.setPadding(margem, Tela.dp(this, 4), margem, Tela.dp(this, 14));
        grade.setClipToPadding(false);
        adaptador = new Adaptador(this);
        grade.setAdapter(adaptador);
        grade.setOnItemClickListener((pai, view, pos, id) -> {
            if (pos < 0 || pos >= itens.size()) return;
            Novelinhas.Item n = itens.get(pos);
            Intent i = new Intent(this, NovelinhaPlayerActivity.class);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_ID, n.id);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_TITULO, n.titulo);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_EPISODIOS, n.episodios);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_DUBLADA, n.dublada);
            i.putExtra(NovelinhaPlayerActivity.EXTRA_POSTER, n.poster);
            startActivity(i);
        });
        corpo.addView(grade, new LinearLayout.LayoutParams(-1, 0, 1f));
        raiz.addView(corpo, new FrameLayout.LayoutParams(-1, -1));

        status = Tema.texto(this, "Carregando novelinhas...", 18, Tema.TEXTO_2, Tema.corpo(this));
        status.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        raiz.addView(status, lp);
        setContentView(raiz);
        carregar();
    }

    private int colunas() {
        int larguraDp = getResources().getConfiguration().screenWidthDp;
        if (larguraDp <= 0) larguraDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int cols = Math.max(2, Math.min(8, Math.round(larguraDp / 118f)));
        float celula = (larguraDp - 24f - (cols - 1) * 8f) / cols;
        alturaPoster = Math.max(110, Math.round(celula * 1.5f));
        return cols;
    }

    private void carregar() {
        if (carregando) return;
        carregando = true;
        status.setVisibility(View.VISIBLE);
        status.setText("Carregando novelinhas...");
        grade.setVisibility(View.INVISIBLE);
        new Thread(() -> {
            try {
                final List<Novelinhas.Item> lidas = Novelinhas.carregar(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    carregando = false;
                    itens.clear();
                    itens.addAll(lidas);
                    adaptador.notifyDataSetChanged();
                    status.setVisibility(View.GONE);
                    grade.setVisibility(View.VISIBLE);
                    titulo.setText("Novelinhas  ·  " + lidas.size());
                    grade.requestFocus();
                });
            } catch (final Exception erro) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    carregando = false;
                    status.setVisibility(View.VISIBLE);
                    status.setText("Não foi possível carregar as novelinhas agora.\n"
                            + (erro.getMessage() == null ? "" : erro.getMessage()));
                });
            }
        }, "novelinhas").start();
    }

    private final class Adaptador extends BaseAdapter {
        private final Context ctx;

        Adaptador(Context ctx) {
            this.ctx = ctx;
        }

        @Override
        public int getCount() {
            return itens.size();
        }

        @Override
        public Object getItem(int pos) {
            return itens.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            LinearLayout caixa;
            ImageView capa;
            TextView tit, meta;
            if (reuso instanceof LinearLayout) {
                caixa = (LinearLayout) reuso;
                Object[] v = (Object[]) caixa.getTag();
                capa = (ImageView) v[0];
                tit = (TextView) v[1];
                meta = (TextView) v[2];
            } else {
                caixa = new LinearLayout(ctx);
                caixa.setOrientation(LinearLayout.VERTICAL);
                capa = new ImageView(ctx);
                capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
                capa.setBackground(Tema.forma(Tema.TRILHO, Tela.dp(ctx, 9)));
                Tema.arredondar(capa, Tela.dp(ctx, 9));
                caixa.addView(capa, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Tela.dp(ctx, alturaPoster)));
                tit = Tema.texto(ctx, "", 12, Tema.TEXTO, Tema.forte(ctx));
                tit.setMaxLines(2);
                tit.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-1, -2);
                lt.topMargin = Tela.dp(ctx, 5);
                caixa.addView(tit, lt);
                meta = Tema.texto(ctx, "", 11, Tema.TEXTO_2, Tema.corpo(ctx));
                meta.setMaxLines(1);
                meta.setEllipsize(TextUtils.TruncateAt.END);
                caixa.addView(meta);
                caixa.setTag(new Object[]{capa, tit, meta});
            }
            Novelinhas.Item n = itens.get(pos);
            tit.setText(n.titulo);
            String extra = n.audio();
            if (!n.generos.isEmpty()) extra = n.generos + "  ·  " + extra;
            meta.setText(n.episodios + " ep  ·  " + extra);
            if (n.poster != null && n.poster.startsWith("http")) {
                LogoLoader.get().carregar(n.poster, capa);
            } else {
                capa.setImageDrawable(null);
            }
            return caixa;
        }
    }
}
