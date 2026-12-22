package app.tvtiles.iptv;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.TextView;

/**
 * Visual 8 bit do app, com as cores do mascote (a TV azul do ícone).
 * Tipografia: a fonte pixelada é só a "voz da marca" — fica apenas no logo.
 * Todo o resto (menus, títulos, fileiras, botões, texto) usa uma sans legível,
 * para boa leitura a distância na TV: forte() para realce, a padrão do sistema no corpo.
 */
final class Tema {

    static final int MARINHO = 0xFF010D3C;   // fundo
    static final int PAINEL = 0xFF02195C;    // menu lateral e painéis
    static final int CARTAO = 0xFF0A2466;    // cartões e itens
    static final int ROYAL = 0xFF0048D4;     // sombras de bloco
    static final int ELETRICO = 0xFF017BFC;  // marca
    static final int CIANO = 0xFF65D7FB;     // foco e destaque
    static final int CORAL = 0xFFFA4A62;     // progresso e "ao vivo"
    static final int TEXTO = 0xFFFFFFFF;
    static final int TEXTO_2 = 0xFFA9C4F5;   // texto secundário

    private static Typeface pixel;
    private static Typeface forte;

    private Tema() {
    }

    /** Pixelify Sans (OFL), embutida no APK; só no logo. Se falhar, a negrita do sistema. */
    static Typeface pixel(Context ctx) {
        if (pixel == null) {
            try {
                pixel = Typeface.createFromAsset(ctx.getAssets(), "fonts/pixelify.ttf");
            } catch (RuntimeException e) {
                pixel = Typeface.DEFAULT_BOLD;
            }
        }
        return pixel;
    }

    /** Sans de realce (Roboto Medium) para títulos, fileiras, menus e botões. */
    static Typeface forte(Context ctx) {
        if (forte == null) {
            forte = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
        return forte;
    }

    static void titulo(TextView t) {
        t.setTypeface(forte(t.getContext()));
    }

    /** Cor do texto do botão: branco (ou coral, se destrutivo); vira marinho quando focado. */
    static ColorStateList textoBotao(boolean perigo) {
        int normal = perigo ? CORAL : TEXTO;
        return new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_focused}, new int[]{}},
                new int[]{MARINHO, normal});
    }

    /** Fundo do botão: cartão navy com borda; preenche de ciano (coral se destrutivo) ao focar. */
    static StateListDrawable fundoBotao(Context ctx, boolean perigo) {
        int raio = Tela.dp(ctx, 6);
        GradientDrawable foco = new GradientDrawable();
        foco.setColor(perigo ? CORAL : CIANO);
        foco.setCornerRadius(raio);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(CARTAO);
        normal.setCornerRadius(raio);
        normal.setStroke(Tela.dp(ctx, 1), perigo ? CORAL : ROYAL);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{android.R.attr.state_pressed}, foco);
        s.addState(new int[]{android.R.attr.state_selected}, foco);
        s.addState(new int[]{}, normal);
        return s;
    }

    /** Quadro de foco: canto reto, borda ciano grossa e fundo levemente azul. */
    static StateListDrawable seletor(Context ctx) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable foco = new GradientDrawable();
        foco.setColor(0x3365D7FB);
        foco.setStroke(Tela.dp(ctx, 3), CIANO);
        s.addState(new int[]{android.R.attr.state_focused}, foco);
        s.addState(new int[]{android.R.attr.state_selected}, foco);
        s.addState(new int[]{android.R.attr.state_pressed}, foco);
        s.addState(new int[]{}, new GradientDrawable());
        return s;
    }
}
