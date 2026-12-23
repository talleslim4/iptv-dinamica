package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Barra de progresso fina; no player ganha a bolinha que marca a posição. Não recebe foco. */
final class BarraTempo extends View {

    private final Paint tinta = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF caixa = new RectF();
    private final boolean bolinha;
    private float fracao;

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
