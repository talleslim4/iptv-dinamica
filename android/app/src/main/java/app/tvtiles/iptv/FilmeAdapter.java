package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Grade de filmes: capa 2:3 e o título embaixo. Sem capa, o título aparece dentro do quadro. */
public class FilmeAdapter extends BaseAdapter {

    /** Largura da coluna em dp; a altura da capa é 1,5x (pôster 2:3). */
    static final int LARGURA_DP = 132;

    private final Context contexto;
    private final List<Channel> filmes;
    private final Set<String> favoritos;

    public FilmeAdapter(Context contexto, List<Channel> filmes, Set<String> favoritos) {
        this.contexto = contexto;
        this.filmes = filmes;
        this.favoritos = favoritos;
    }

    @Override
    public int getCount() {
        return filmes.size();
    }

    @Override
    public Object getItem(int posicao) {
        return filmes.get(posicao);
    }

    @Override
    public long getItemId(int posicao) {
        return posicao;
    }

    @Override
    public View getView(int posicao, View reaproveitada, ViewGroup pai) {
        LinearLayout cartao;
        ImageView capa;
        TextView semCapa;
        TextView titulo;
        if (reaproveitada == null) {
            int largura = Tela.dp(contexto, LARGURA_DP - 12);
            cartao = new LinearLayout(contexto);
            cartao.setOrientation(LinearLayout.VERTICAL);
            cartao.setPadding(Tela.dp(contexto, 6), Tela.dp(contexto, 6), Tela.dp(contexto, 6), Tela.dp(contexto, 8));

            FrameLayout quadro = new FrameLayout(contexto);
            GradientDrawable fundo = new GradientDrawable();
            fundo.setColor(Color.parseColor("#1C1C22"));
            fundo.setCornerRadius(Tela.dp(contexto, 6));
            quadro.setBackground(fundo);

            semCapa = new TextView(contexto);
            semCapa.setTextColor(Color.parseColor("#B0B0B8"));
            semCapa.setTextSize(14);
            semCapa.setGravity(Gravity.CENTER);
            semCapa.setPadding(Tela.dp(contexto, 8), 0, Tela.dp(contexto, 8), 0);
            quadro.addView(semCapa, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            capa = new ImageView(contexto);
            capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
            quadro.addView(capa, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            cartao.addView(quadro, new LinearLayout.LayoutParams(largura, largura * 3 / 2));

            titulo = new TextView(contexto);
            titulo.setTextColor(Color.WHITE);
            titulo.setTextSize(13);
            titulo.setMaxLines(2);
            titulo.setEllipsize(TextUtils.TruncateAt.END);
            titulo.setPadding(0, Tela.dp(contexto, 6), 0, 0);
            LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(
                    largura, ViewGroup.LayoutParams.WRAP_CONTENT);
            cartao.addView(titulo, lt);
            titulo.setLines(2);

            cartao.setTag(new Object[]{capa, semCapa, titulo});
        } else {
            cartao = (LinearLayout) reaproveitada;
            Object[] v = (Object[]) cartao.getTag();
            capa = (ImageView) v[0];
            semCapa = (TextView) v[1];
            titulo = (TextView) v[2];
        }

        Channel filme = filmes.get(posicao);
        boolean favorito = favoritos.contains(filme.name.trim().toLowerCase(Locale.ROOT));
        titulo.setText(favorito ? "★ " + filme.name : filme.name);
        titulo.setTextColor(favorito ? Color.parseColor("#E8B33A") : Color.WHITE);
        // Fica atrás da capa: aparece enquanto ela carrega ou se não houver capa.
        semCapa.setText(filme.name);
        LogoLoader.get().carregar(filme.logo, capa);
        return cartao;
    }
}
