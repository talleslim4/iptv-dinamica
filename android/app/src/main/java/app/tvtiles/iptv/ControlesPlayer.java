package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Aparência dos controles, igual nos dois players (ExoPlayer e MediaPlayer): escurecimento em
 * cima e embaixo, pílula Voltar e o cartão com título, andamento e botões. Nada aqui recebe
 * foco: ◀ ▶ ▲ ▼ e OK continuam tratados pela Activity, e os ícones mostram o que cada um faz.
 */
final class ControlesPlayer extends FrameLayout {

    final TextView titulo;
    final TextView sub;
    final TextView tempo;
    final TextView dica;
    final BarraTempo progresso;
    private final ImageView pausa;
    private final ImageView recuar;
    private final ImageView avancar;
    private final TextView voltar;
    private final TextView opcoes;

    ControlesPlayer(Context ctx) {
        super(ctx);
        View cima = new View(ctx);
        cima.setBackground(Tema.veu(GradientDrawable.Orientation.TOP_BOTTOM, 0xB3010A32));
        addView(cima, new LayoutParams(-1, Tela.dp(ctx, 110), Gravity.TOP));
        View baixo = new View(ctx);
        baixo.setBackground(Tema.veu(GradientDrawable.Orientation.BOTTOM_TOP, Tema.RAIL));
        addView(baixo, new LayoutParams(-1, Tela.dp(ctx, 270), Gravity.BOTTOM));

        LayoutParams lv = new LayoutParams(-2, -2);
        lv.leftMargin = Tema.margemX(ctx);
        lv.topMargin = Tema.margemY(ctx);
        voltar = Tema.voltar(ctx, null);
        addView(voltar, lv);

        LinearLayout cartao = new LinearLayout(ctx);
        cartao.setOrientation(LinearLayout.VERTICAL);
        cartao.setBackground(Tema.painel(ctx));
        int p = Tela.dp(ctx, 20);
        cartao.setPadding(p, Tela.dp(ctx, 15), p, Tela.dp(ctx, 15));
        LayoutParams lc = new LayoutParams(-1, -2, Gravity.BOTTOM);
        lc.setMargins(Tema.margemX(ctx), 0, Tema.margemX(ctx), Tema.margemY(ctx));
        addView(cartao, lc);

        LinearLayout topo = new LinearLayout(ctx);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nomes = new LinearLayout(ctx);
        nomes.setOrientation(LinearLayout.VERTICAL);
        titulo = Tema.umaLinha(Tema.texto(ctx, "", 20, Tema.TEXTO, Tema.subtitulo(ctx)));
        nomes.addView(titulo);
        sub = Tema.umaLinha(Tema.texto(ctx, "", 14, Tema.TEXTO_2, Tema.corpo(ctx)));
        nomes.addView(sub);
        topo.addView(nomes, new LinearLayout.LayoutParams(0, -2, 1f));
        tempo = Tema.texto(ctx, "", 15, Tema.TEXTO, Tema.mono(ctx));
        tempo.setPadding(p, 0, 0, 0);
        topo.addView(tempo);
        cartao.addView(topo);

        progresso = new BarraTempo(ctx, true);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, Tela.dp(ctx, 30));
        lb.topMargin = Tela.dp(ctx, 9);
        cartao.addView(progresso, lb);

        LinearLayout linha = new LinearLayout(ctx);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setPadding(0, Tela.dp(ctx, 9), 0, 0);
        recuar = botao(linha, R.drawable.ic_recuar, false);
        pausa = botao(linha, R.drawable.ic_pausa, true);
        avancar = botao(linha, R.drawable.ic_avancar, false);
        opcoes = Tema.texto(ctx, "⚙ Opções", 14, Tema.TEXTO, Tema.forte(ctx));
        opcoes.setGravity(Gravity.CENTER);
        opcoes.setPadding(Tela.dp(ctx, 14), Tela.dp(ctx, 9), Tela.dp(ctx, 14), Tela.dp(ctx, 9));
        opcoes.setBackground(Tema.forma(Tema.TRILHO, Tela.dp(ctx, 21)));
        opcoes.setClickable(true);
        opcoes.setFocusable(false);
        opcoes.setContentDescription("Opções: legendas, áudio, velocidade e imagem");
        LinearLayout.LayoutParams lop = new LinearLayout.LayoutParams(-2, -2);
        lop.leftMargin = Tela.dp(ctx, 6);
        linha.addView(opcoes, lop);
        dica = Tema.texto(ctx, "", 13, Tema.TEXTO_2, Tema.forte(ctx));
        dica.setGravity(Gravity.END);
        linha.addView(dica, new LinearLayout.LayoutParams(0, -2, 1f));
        cartao.addView(linha);
    }

    private static ImageView botao(LinearLayout linha, int icone, boolean principal) {
        Context ctx = linha.getContext();
        ImageView b = new ImageView(ctx);
        b.setImageDrawable(Tema.icone(ctx, icone, principal ? Tema.SOBRE_CIANO : Tema.TEXTO, 24));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int lado = Tela.dp(ctx, principal ? 42 : 36), m = Tela.dp(ctx, 9);
        b.setPadding(m, m, m, m);
        b.setBackground(Tema.forma(principal ? Tema.CIANO : Tema.TRILHO, lado / 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(lado, lado);
        lp.rightMargin = Tela.dp(ctx, 9);
        linha.addView(b, lp);
        return b;
    }

    /**
     * Toque no celular: os botões e a barra passam a responder ao dedo.
     * No controle remoto nada muda (nenhum deles recebe foco).
     */
    void setAcoes(View.OnClickListener aoRecuar, View.OnClickListener aoPausar,
                  View.OnClickListener aoAvancar, View.OnClickListener aoVoltar,
                  BarraTempo.AoArrastar aoArrastar) {
        ligar(recuar, aoRecuar, "Voltar 10 segundos");
        ligar(pausa, aoPausar, "Pausar ou continuar");
        ligar(avancar, aoAvancar, "Avançar 10 segundos");
        if (aoVoltar != null) {
            voltar.setClickable(true);
            voltar.setOnClickListener(aoVoltar);
        }
        progresso.setAoArrastar(aoArrastar);
    }

    void setOpcoes(View.OnClickListener acao) {
        if (acao != null) opcoes.setOnClickListener(acao);
    }

    private static void ligar(ImageView b, View.OnClickListener acao, String descricao) {
        if (acao == null) return;
        b.setClickable(true);
        b.setFocusable(false);
        b.setContentDescription(descricao);
        b.setOnClickListener(acao);
    }

    /** O botão do meio mostra o que o OK faz agora. */
    void pausado(boolean sim) {
        pausa.setImageDrawable(Tema.icone(getContext(), sim ? R.drawable.ic_play : R.drawable.ic_pausa,
                Tema.SOBRE_CIANO, 24));
    }

    // ------------------------------------------------------------ painel lateral e avisos

    static LinearLayout painelLateral(FrameLayout raiz) {
        Context ctx = raiz.getContext();
        LinearLayout painel = new LinearLayout(ctx);
        painel.setOrientation(LinearLayout.VERTICAL);
        painel.setBackground(Tema.painel(ctx));
        int p = Tela.dp(ctx, 18);
        painel.setPadding(p, Tela.dp(ctx, 9), p, p);
        painel.setVisibility(View.GONE);
        LayoutParams lp = new LayoutParams(Tela.dp(ctx, 320), -1, Gravity.END);
        lp.setMargins(0, Tema.margemY(ctx), Tema.margemX(ctx), Tema.margemY(ctx));
        raiz.addView(painel, lp);
        return painel;
    }

    static TextView tituloPainel(Context ctx, String t) {
        TextView v = Tema.texto(ctx, t, 13, Tema.TEXTO_2, Tema.forte(ctx));
        v.setPadding(0, Tela.dp(ctx, 12), 0, Tela.dp(ctx, 7));
        return v;
    }

    /** Opção de áudio ou legenda: a escolhida fica no azul ativo com ✓; o foco é o anel ciano. */
    static TextView opcao(Context ctx, String texto, boolean marcada, View.OnClickListener acao) {
        TextView v = Tema.umaLinha(Tema.texto(ctx, texto, 15, marcada ? Tema.SOBRE_ATIVO : Tema.TEXTO, Tema.forte(ctx)));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setFocusable(true);
        v.setClickable(true);
        v.setPadding(Tela.dp(ctx, 14), 0, Tela.dp(ctx, 14), 0);
        int raio = Tema.raioBotao(ctx);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused},
                Tema.forma(ctx, marcada ? Tema.ATIVO : Tema.TRILHO, raio, Tema.CIANO, 2));
        s.addState(new int[]{}, Tema.forma(marcada ? Tema.ATIVO : Tema.CARTAO_ALTO, raio));
        v.setBackground(s);
        if (marcada) {
            v.setCompoundDrawables(null, null, Tema.icone(ctx, R.drawable.ic_certo, Tema.CIANO, 18), null);
        }
        v.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Tela.dp(ctx, 39));
        lp.bottomMargin = Tela.dp(ctx, 6);
        v.setLayoutParams(lp);
        return v;
    }

    /** Aviso flutuante ("Abrindo…", "Pausado", "Sem sinal"). */
    static TextView aviso(FrameLayout raiz) {
        Context ctx = raiz.getContext();
        TextView t = Tema.texto(ctx, "", 16, Tema.TEXTO, Tema.forte(ctx));
        t.setGravity(Gravity.CENTER);
        t.setBackground(Tema.painel(ctx));
        t.setPadding(Tela.dp(ctx, 21), Tela.dp(ctx, 11), Tela.dp(ctx, 21), Tela.dp(ctx, 12));
        LayoutParams lp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Tema.margemY(ctx);
        raiz.addView(t, lp);
        return t;
    }

    /** Faixa da troca de canal: anterior, atual (grande) e seguinte. */
    static LinearLayout faixaCanal(FrameLayout raiz, String anterior, String atual, String seguinte) {
        Context ctx = raiz.getContext();
        LinearLayout faixa = new LinearLayout(ctx);
        faixa.setOrientation(LinearLayout.VERTICAL);
        faixa.setBackground(Tema.painel(ctx));
        int p = Tela.dp(ctx, 18);
        faixa.setPadding(p, Tela.dp(ctx, 12), p, Tela.dp(ctx, 12));
        faixa.addView(Tema.umaLinha(Tema.texto(ctx, "▲  " + anterior, 14, Tema.TEXTO_2, Tema.forte(ctx))));
        LinearLayout linha = new LinearLayout(ctx);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setPadding(0, Tela.dp(ctx, 5), 0, Tela.dp(ctx, 6));
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-2, -2);
        ls.rightMargin = Tela.dp(ctx, 10);
        linha.addView(Tema.seloVivo(ctx), ls);
        linha.addView(Tema.umaLinha(Tema.texto(ctx, atual, 22, Tema.TEXTO, Tema.subtitulo(ctx))));
        faixa.addView(linha);
        faixa.addView(Tema.umaLinha(Tema.texto(ctx, "▼  " + seguinte, 14, Tema.TEXTO_2, Tema.forte(ctx))));
        LayoutParams lp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.leftMargin = Tema.margemX(ctx);
        lp.topMargin = Tema.margemY(ctx);
        raiz.addView(faixa, lp);
        return faixa;
    }
}
