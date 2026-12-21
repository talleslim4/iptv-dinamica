package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.TextView;

/**
 * Visual 8 bit do app, com as cores do mascote (a TV azul do ícone).
 * Fonte pixelada só em títulos, menus e botões; texto corrido fica na fonte do sistema.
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

    private Tema() {
    }

    /** Pixelify Sans (OFL), embutida no APK; se falhar, a negrita do sistema. */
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

    static void titulo(TextView t) {
        t.setTypeface(pixel(t.getContext()));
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
