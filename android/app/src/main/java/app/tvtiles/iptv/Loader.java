package app.tvtiles.iptv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Loader personalizado do Minha TV: logo no centro, anel girando e mensagem.
 * Usado na abertura do app enquanto carrega canais, filmes e series.
 */
final class Loader extends FrameLayout {

    private final TextView mensagem;
    private final Anel anel;
    private boolean saindo;

    Loader(Context ctx, String texto) {
        super(ctx);
        setClickable(true);
        setFocusable(false);
        GradientDrawable fundo = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF07143B, Tema.MARINHO, 0xFF030A22});
        setBackground(fundo);

        LinearLayout caixa = new LinearLayout(ctx);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setGravity(Gravity.CENTER_HORIZONTAL);

        int lado = Tela.dp(ctx, 148);
        FrameLayout topo = new FrameLayout(ctx);
        anel = new Anel(ctx);
        topo.addView(anel, new FrameLayout.LayoutParams(lado, lado, Gravity.CENTER));
        ImageView logo = new ImageView(ctx);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setContentDescription("Minha TV");
        int logoLado = Tela.dp(ctx, 92);
        topo.addView(logo, new FrameLayout.LayoutParams(logoLado, logoLado, Gravity.CENTER));
        caixa.addView(topo, new LinearLayout.LayoutParams(lado, lado));

        TextView nome = new TextView(ctx);
        nome.setText("MINHA TV");
        nome.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        nome.setTextColor(Tema.TEXTO);
        nome.setTypeface(Tema.logo(ctx));
        if (android.os.Build.VERSION.SDK_INT >= 21) nome.setLetterSpacing(0.12f);
        nome.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(-2, -2);
        ln.topMargin = Tela.dp(ctx, 16);
        caixa.addView(nome, ln);

        mensagem = new TextView(ctx);
        mensagem.setText(texto == null ? "" : texto);
        mensagem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mensagem.setTextColor(Tema.TEXTO_2);
        mensagem.setTypeface(Tema.corpo(ctx));
        mensagem.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(-2, -2);
        lm.topMargin = Tela.dp(ctx, 6);
        caixa.addView(mensagem, lm);

        TextView assinatura = new TextView(ctx);
        assinatura.setText("Canais ao vivo · Filmes · Séries");
        assinatura.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        assinatura.setTextColor(Tema.TEXTO_2);
        assinatura.setAlpha(0.75f);
        assinatura.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-2, -2);
        la.topMargin = Tela.dp(ctx, 10);
        caixa.addView(assinatura, la);

        addView(caixa, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    }

    void mensagem(String texto) {
        mensagem.setText(texto == null ? "" : texto);
    }

    /** Aparelho fraco: sem loader animado, abre direto na lista. */
    static boolean aparelhoFraco() {
        return Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024;
    }

    void mostrar() {
        if (aparelhoFraco()) {
            setVisibility(GONE);
            return;
        }
        saindo = false;
        animate().cancel();
        setAlpha(1f);
        setVisibility(VISIBLE);
        anel.animar(true);
    }

    void esconder() {
        animate().cancel();
        anel.animar(false);
        setVisibility(GONE);
    }

    /** Some suavemente quando a tela principal fica pronta. */
    void sumir() {
        if (saindo) return;
        saindo = true;
        animate().alpha(0f).setDuration(280).withEndAction(() -> {
            setVisibility(GONE);
            anel.animar(false);
        }).start();
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent ev) {
        return true; // enquanto aparece, segura os toques por baixo
    }

    /** Anel do loader: arco ciano girando em volta do logo. */
    private static final class Anel extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF caixa = new RectF();
        private ValueAnimator anim;
        private float angulo;

        Anel(Context ctx) {
            super(ctx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        void animar(boolean ligar) {
            if (ligar) {
                if (anim == null) {
                    anim = ValueAnimator.ofFloat(0f, 360f);
                    anim.setDuration(1150);
                    anim.setRepeatCount(ValueAnimator.INFINITE);
                    anim.setInterpolator(new LinearInterpolator());
                    anim.addUpdateListener(a -> {
                        angulo = (float) a.getAnimatedValue();
                        invalidate();
                    });
                }
                if (!anim.isStarted()) anim.start();
            } else if (anim != null) {
                anim.cancel();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float raio = Math.min(w, h) / 2f - Tela.dp(getContext(), 3);
            float esp = Tela.dp(getContext(), 4);
            caixa.set(cx - raio, cy - raio, cx + raio, cy + raio);

            p.setStrokeWidth(esp);
            p.setColor(Tema.CONTORNO);
            c.drawCircle(cx, cy, raio, p);

            p.setColor(Tema.CIANO);
            c.drawArc(caixa, angulo, 92f, false, p);
            p.setColor(Tema.TEXTO);
            c.drawArc(caixa, angulo + 108f, 26f, false, p);
        }
    }
}
