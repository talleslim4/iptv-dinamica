package app.tvtiles.iptv;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * Design system do MINHA TV ("Tactile Broadcast Modernism"): superfícies tonais sólidas,
 * contorno fino e foco ciano. Sem blur nem sombra difusa (engasgam no Mi Stick).
 *
 * As medidas da especificação são de um quadro de 1280 px; a TV tem 960 dp de largura.
 * Por isso a geometria aqui é px x 0,75 (rail 224 px = 168 dp). Texto tem piso de 12 sp.
 */
final class Tema {

    // Superfícies, da mais funda para a mais clara.
    static final int RAIL = 0xFF010A32;         // surface-container-lowest
    static final int MARINHO = 0xFF051037;      // surface: fundo das telas
    static final int PAINEL = 0xFF0E183F;       // surface-container-low
    static final int CARTAO = 0xFF121D43;       // surface-container
    static final int CARTAO_ALTO = 0xFF1E274E;  // surface-container-high
    static final int TRILHO = 0xFF29325A;       // surface-container-highest
    static final int CONTORNO = 0xFF2B3766;     // outline-variant

    static final int TEXTO = 0xFFDDE1FF;        // on-surface
    static final int TEXTO_2 = 0xFFBCC9CD;      // on-surface-variant
    static final int DICA = 0xFF869397;         // outline

    static final int CIANO = 0xFF5CE1FF;        // primary-container: foco e marca
    static final int SOBRE_CIANO = 0xFF003640;
    static final int ATIVO = 0xFF214195;        // secondary-container: item ativo
    static final int SOBRE_ATIVO = 0xFFCCF3FF;  // primary
    static final int VIVO = 0xFFE53935;
    static final int SOBRE_VIVO = 0xFF101010;
    static final int ERRO = 0xFF93000A;
    static final int SOBRE_ERRO = 0xFFFFDAD6;

    static final String MARCA = "MINHA <font color='#5CE1FF'>TV</font>";

    /** Área segura da TV (overscan). */
    static int margemX(Context ctx) {
        return Tela.dp(ctx, 36);
    }

    static int margemY(Context ctx) {
        return Tela.dp(ctx, 27);
    }

    static int raioCartao(Context ctx) {
        return Tela.dp(ctx, 12);
    }

    static int raioBotao(Context ctx) {
        return Tela.dp(ctx, 9);
    }

    static int raioPainel(Context ctx) {
        return Tela.dp(ctx, 15);
    }

    static int raioPilula(Context ctx) {
        return Tela.dp(ctx, 100);
    }

    private Tema() {
    }

    // ------------------------------------------------------------ tipografia

    private static final Map<String, Typeface> FONTES = new HashMap<>();

    private static Typeface fonte(Context ctx, String arquivo, Typeface reserva) {
        Typeface t = FONTES.get(arquivo);
        if (t == null) {
            try {
                t = Typeface.createFromAsset(ctx.getAssets(), "fonts/" + arquivo);
            } catch (RuntimeException e) {
                t = reserva;
            }
            FONTES.put(arquivo, t);
        }
        return t;
    }

    /** Sztylet Bold: só no logo "MINHA TV". */
    static Typeface logo(Context ctx) {
        return fonte(ctx, "sztylet.otf", Typeface.DEFAULT_BOLD);
    }

    /** Wix Madefor Display 700: título de tela e de destaque. */
    static Typeface display(Context ctx) {
        return fonte(ctx, "wix-700.ttf", Typeface.DEFAULT_BOLD);
    }

    /** Wix Madefor Display 600: título de fileira. */
    static Typeface subtitulo(Context ctx) {
        return fonte(ctx, "wix-600.ttf", Typeface.DEFAULT_BOLD);
    }

    /** Radio Canada Big 600: rótulos, botões, menus e nomes. */
    static Typeface forte(Context ctx) {
        return fonte(ctx, "radio-600.ttf", Typeface.DEFAULT_BOLD);
    }

    /** Radio Canada Big 400: texto corrido. */
    static Typeface corpo(Context ctx) {
        return fonte(ctx, "radio-400.ttf", Typeface.DEFAULT);
    }

    /** Source Code Pro 600: horários e tempos (algarismos de largura fixa). */
    static Typeface mono(Context ctx) {
        return fonte(ctx, "source-600.ttf", Typeface.MONOSPACE);
    }

    static TextView texto(Context ctx, CharSequence s, int sp, int cor, Typeface fonte) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        t.setTypeface(fonte);
        return t;
    }

    static TextView umaLinha(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    // ------------------------------------------------------------ superfícies

    static GradientDrawable forma(int cor, int raioPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(raioPx);
        return g;
    }

    static GradientDrawable forma(Context ctx, int cor, int raioPx, int contorno, int contornoDp) {
        GradientDrawable g = forma(cor, raioPx);
        g.setStroke(Tela.dp(ctx, contornoDp), contorno);
        return g;
    }

    /**
     * Clipa a view em cantos arredondados (API 21+). No Android 4.4 (box fraca)
     * não há clip por contorno: fica reto, sem quebrar nada.
     */
    static void arredondar(final View v, final int raioPx) {
        if (Build.VERSION.SDK_INT >= 21) {
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), raioPx);
                }
            });
            v.setClipToOutline(true);
        }
    }

    static GradientDrawable painel(Context ctx) {
        return forma(ctx, PAINEL, raioPainel(ctx), CONTORNO, 1);
    }

    static GradientDrawable cartao(Context ctx) {
        return forma(ctx, CARTAO, raioCartao(ctx), CONTORNO, 1);
    }

    /** Escurecimento direcional: de cor cheia até transparente. */
    static GradientDrawable veu(GradientDrawable.Orientation para, int cor) {
        int rgb = cor & 0x00FFFFFF;
        return new GradientDrawable(para, new int[]{cor, ((cor >>> 24) * 4 / 5) << 24 | rgb, rgb});
    }

    // ------------------------------------------------------------ foco e estados

    /** Anel de foco: 2 dp ciano por cima do conteúdo; em repouso, contorno fino. */
    static StateListDrawable anel(Context ctx, int raioPx) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, forma(ctx, 0, raioPx, CIANO, 2));
        s.addState(new int[]{}, forma(ctx, 0, raioPx, CONTORNO, 1));
        return s;
    }

    /** Fundo de cartão focável: sobe um tom e ganha o anel. */
    static StateListDrawable fundoCartao(Context ctx) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, forma(ctx, CARTAO_ALTO, raioCartao(ctx), CIANO, 2));
        s.addState(new int[]{}, cartao(ctx));
        return s;
    }

    private static ColorStateList cores(int foco, int normal) {
        return new ColorStateList(new int[][]{new int[]{android.R.attr.state_focused}, new int[]{}},
                new int[]{foco, normal});
    }

    static ColorStateList textoBotao(boolean perigo) {
        return perigo ? cores(SOBRE_ERRO, SOBRE_ERRO) : cores(SOBRE_CIANO, TEXTO);
    }

    static StateListDrawable fundoBotao(Context ctx, boolean perigo) {
        return fundoBotao(ctx, raioBotao(ctx), CARTAO_ALTO, perigo);
    }

    private static StateListDrawable fundoBotao(Context ctx, int raio, int repouso, boolean perigo) {
        GradientDrawable foco = perigo ? forma(ctx, ERRO, raio, SOBRE_ERRO, 2) : forma(CIANO, raio);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{android.R.attr.state_pressed}, foco);
        s.addState(new int[]{}, forma(ctx, repouso, raio, perigo ? ERRO : CONTORNO, 1));
        return s;
    }

    /**
     * Botão em pílula. Com foco fica cheio de ciano; o principal, sem foco, fica no azul
     * ativo, para nunca haver dois botões cianos na tela.
     */
    static TextView botao(Context ctx, int icone, String rotulo, boolean principal, View.OnClickListener acao) {
        TextView b = umaLinha(texto(ctx, rotulo, 15, TEXTO, forte(ctx)));
        ColorStateList cor = cores(SOBRE_CIANO, principal ? SOBRE_ATIVO : TEXTO);
        b.setTextColor(cor);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setPadding(Tela.dp(ctx, 18), Tela.dp(ctx, 9), Tela.dp(ctx, 20), Tela.dp(ctx, 9));
        b.setBackground(fundoBotao(ctx, raioPilula(ctx), principal ? ATIVO : CARTAO_ALTO, false));
        icone(b, icone, cor, 18);
        b.setOnClickListener(acao);
        return b;
    }

    /** Pílula "Voltar" das telas sem rail. Só enfeita quando acao é null (player). */
    static TextView voltar(Context ctx, View.OnClickListener acao) {
        TextView b = botao(ctx, R.drawable.ic_voltar, "Voltar", false, acao);
        b.setTextSize(14);
        b.setPadding(Tela.dp(ctx, 12), Tela.dp(ctx, 6), Tela.dp(ctx, 15), Tela.dp(ctx, 6));
        if (acao == null) {
            b.setFocusable(false);
            b.setClickable(false);
        }
        return b;
    }

    /** Chip de filtro ou aba: o ativo é azul cheio e vira ciano cheio com foco; ciano = foco, sempre. */
    static void chip(TextView t, boolean ativo) {
        Context ctx = t.getContext();
        int raio = raioPilula(ctx);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, forma(ctx, ativo ? CIANO : CARTAO_ALTO, raio, CIANO, 2));
        s.addState(new int[]{}, forma(ctx, ativo ? ATIVO : CARTAO, raio, ativo ? ATIVO : CONTORNO, 1));
        t.setBackground(s);
        t.setTextColor(ativo ? cores(SOBRE_CIANO, SOBRE_ATIVO) : cores(TEXTO, TEXTO));
    }

    static TextView novoChip(Context ctx, String rotulo, boolean ativo) {
        TextView t = umaLinha(texto(ctx, rotulo, 14, TEXTO, forte(ctx)));
        t.setPadding(Tela.dp(ctx, 14), Tela.dp(ctx, 6), Tela.dp(ctx, 14), Tela.dp(ctx, 7));
        t.setFocusable(true);
        t.setClickable(true);
        chip(t, ativo);
        return t;
    }

    static TextView selo(Context ctx, String rotulo, int fundo, int cor) {
        TextView s = umaLinha(texto(ctx, rotulo, 12, cor, forte(ctx)));
        s.setBackground(forma(fundo, Tela.dp(ctx, 5)));
        s.setPadding(Tela.dp(ctx, 7), Tela.dp(ctx, 2), Tela.dp(ctx, 7), Tela.dp(ctx, 3));
        return s;
    }

    static TextView seloVivo(Context ctx) {
        return selo(ctx, "AO VIVO", VIVO, SOBRE_VIVO);
    }

    // ------------------------------------------------------------ ícones

    static Drawable icone(Context ctx, int res, int cor, int dp) {
        Drawable d = ctx.getResources().getDrawable(res).mutate();
        if (Build.VERSION.SDK_INT >= 21) d.setTint(cor);
        else d.setColorFilter(cor, PorterDuff.Mode.SRC_IN);
        d.setBounds(0, 0, Tela.dp(ctx, dp), Tela.dp(ctx, dp));
        return d;
    }

    /** Ícone à esquerda do texto, seguindo a cor de foco (API 21+; antes disso, cor fixa). */
    static void icone(TextView t, int res, ColorStateList cor, int dp) {
        if (res == 0) return;
        Context ctx = t.getContext();
        Drawable d;
        if (Build.VERSION.SDK_INT >= 21) {
            d = ctx.getResources().getDrawable(res).mutate();
            d.setTintList(cor);
            d.setBounds(0, 0, Tela.dp(ctx, dp), Tela.dp(ctx, dp));
        } else {
            d = icone(ctx, res, cor.getDefaultColor(), dp);
        }
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(Tela.dp(ctx, 7));
    }
}
