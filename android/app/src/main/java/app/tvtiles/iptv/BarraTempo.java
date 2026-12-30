package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Barra de progresso fina; no player ganha a bolinha que marca a posição. Não recebe foco. */
final class BarraTempo extends View {

    private final Paint tinta = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF caixa = new RectF();
    private final boolean bolinha;
    private float fracao;
    private float fracaoBuffer;

    /** Arrastar com o dedo (celular): fração 0..1 e se soltou. */
    interface AoArrastar {
        void arrastou(float fracao, boolean soltou);
    }

    private AoArrastar aoArrastar;

    void setAoArrastar(AoArrastar a) {
        aoArrastar = a;
        setClickable(a != null);
    }

    void setFracaoBuffer(float f) {
        f = Math.max(0f, Math.min(1f, f));
        if (f == fracaoBuffer) return;
        fracaoBuffer = f;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (aoArrastar == null) return super.onTouchEvent(ev);
        float inicio = getHeight() / 2f;
        float largura = Math.max(1f, getWidth() - 2 * inicio);
        float f = Math.max(0f, Math.min(1f, (ev.getX() - inicio) / largura));
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                aoArrastar.arrastou(f, false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                aoArrastar.arrastou(f, true);
                return true;
            default:
                return true;
        }
    }

    BarraTempo(Context ctx, boolean bolinha) {
        super(ctx);
        this.bolinha = bolinha;
    }

    void setFracao(float f) {
        f = Math.max(0f, Math.min(1f, f));
        if (f == fracao) return;
        fracao = f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float h = getHeight(), meio = h / 2f;
        float grossura = bolinha ? h * 0.4f : h;
        float inicio = bolinha ? meio : 0f;
        float largura = getWidth() - 2 * inicio;
        float x = inicio + largura * fracao;
        caixa.set(inicio, meio - grossura / 2, inicio + largura, meio + grossura / 2);
        tinta.setColor(Tema.TRILHO);
        canvas.drawRoundRect(caixa, grossura / 2, grossura / 2, tinta);
        if (fracaoBuffer > fracao) {
            float xb = inicio + largura * fracaoBuffer;
            caixa.right = Math.max(xb, inicio + grossura);
            tinta.setColor(0xFF5A6FA8);
            canvas.drawRoundRect(caixa, grossura / 2, grossura / 2, tinta);
            caixa.right = inicio + largura;
        }
        if (fracao > 0) {
            caixa.right = Math.max(x, inicio + grossura);
            tinta.setColor(Tema.CIANO);
            canvas.drawRoundRect(caixa, grossura / 2, grossura / 2, tinta);
        }
        if (bolinha) {
            tinta.setColor(Tema.CIANO);
            canvas.drawCircle(x, meio, meio, tinta);
            tinta.setColor(Tema.SOBRE_ATIVO);
            canvas.drawCircle(x, meio, meio * 0.7f, tinta);
        }
    }
}
