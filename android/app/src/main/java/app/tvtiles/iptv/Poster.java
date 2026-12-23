package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Cartão 2:3 de filme ou série: a capa, com título e dados sobre um escurecimento embaixo. */
final class Poster extends FrameLayout {

    static final int LARGURA_DP = 129;
    static final int ALTURA_DP = 194;

    final ImageView capa;
    private final TextView titulo;
    private final TextView dados;
    private final BarraTempo barra;

    Poster(Context ctx) {
        super(ctx);
        int raio = Tema.raioCartao(ctx);
        setBackground(Tema.forma(Tema.CARTAO, raio));
        Tema.arredondar(this, raio);

        capa = new ImageView(ctx);
        addView(capa, new LayoutParams(-1, -1));
        View veu = new View(ctx);
        veu.setBackground(Tema.veu(GradientDrawable.Orientation.BOTTOM_TOP, Tema.RAIL));
        addView(veu, new LayoutParams(-1, Tela.dp(ctx, 104), Gravity.BOTTOM));

        LinearLayout textos = new LinearLayout(ctx);
        textos.setOrientation(LinearLayout.VERTICAL);
        int p = Tela.dp(ctx, 10);
        textos.setPadding(p, 0, p, p);
        titulo = Tema.texto(ctx, "", 14, Tema.TEXTO, Tema.forte(ctx));
        titulo.setMaxLines(2);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        textos.addView(titulo);
        dados = Tema.umaLinha(Tema.texto(ctx, "", 12, Tema.TEXTO_2, Tema.forte(ctx)));
        textos.addView(dados);
        barra = new BarraTempo(ctx, false);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, Tela.dp(ctx, 4));
        lb.topMargin = Tela.dp(ctx, 5);
        textos.addView(barra, lb);
        addView(textos, new LayoutParams(-1, -2, Gravity.BOTTOM));
    }

    /** @param sub texto no lugar de "ano · gênero" (ex.: "T2 · Episódio 4"); progresso &lt; 0 esconde a barra. */
    void mostrar(Channel c, String sub, float progresso, boolean favorito) {
        boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group);
        // Canal ao vivo no meio dos pôsteres (Infantil): o logo aparece inteiro.
        capa.setScaleType(vod ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int m = vod ? 0 : Tela.dp(getContext(), 14);
        capa.setPadding(m, m, m, vod ? 0 : Tela.dp(getContext(), 60));
        titulo.setText((favorito ? "★ " : "") + (vod ? semAno(c.name) : GradeAoVivo.nomeLimpo(c.name)));
        String d = sub != null ? sub : vod ? dados(c, 1) : "Ao vivo";
        dados.setText(d);
        dados.setVisibility(d.isEmpty() ? GONE : VISIBLE);
        barra.setVisibility(progresso < 0 ? GONE : VISIBLE);
        barra.setFracao(progresso);
    }

    static String semAno(String nome) {
        return nome.replaceAll(" \\(\\d{4}\\)$", "");
    }

    /** "2026 · Drama, História": ano e até maxGeneros gêneros, do que o catálogo souber. */
    static String dados(Channel c, int maxGeneros) {
        StringBuilder t = new StringBuilder();
        int ano = Inicio.ano(c);
        if (ano > 0) t.append(ano);
        String[] f = CatalogoRemoto.ficha(c);
        if (f != null && !f[3].isEmpty()) {
            String[] g = generos(f[3]);
            for (int i = 0; i < g.length && i < maxGeneros; i++) {
                if (i > 0) t.append(", ");
                else if (t.length() > 0) t.append(" · ");
                t.append(g[i]);
            }
        }
        return t.toString();
    }

    static String[] generos(String lista) {
        return lista.split("\\s*[,|/]\\s*");
    }
}
