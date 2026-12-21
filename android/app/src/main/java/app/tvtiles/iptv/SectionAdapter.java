package app.tvtiles.iptv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.List;

/**
 * Menu lateral 8 bit: item escolhido em bloco ciano com ▶; categorias de canais
 * ao vivo vêm depois do título "AO VIVO".
 */
public class SectionAdapter extends BaseAdapter {

    private final Context contexto;
    private final List<Section> secoes;
    private int selecionado = -1;

    public SectionAdapter(Context contexto, List<Section> secoes) {
        this.contexto = contexto;
        this.secoes = secoes;
    }

    void selecionar(int posicao) {
        if (posicao != selecionado) {
            selecionado = posicao;
            notifyDataSetChanged();
        }
    }

    @Override
    public int getCount() {
        return secoes.size();
    }

    @Override
    public Object getItem(int posicao) {
        return secoes.get(posicao);
    }

    @Override
    public long getItemId(int posicao) {
        return posicao;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int posicao) {
        return !secoes.get(posicao).esCabecalho;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int posicao) {
        return secoes.get(posicao).esCabecalho ? 1 : 0;
    }

    /** Tira o emoji do começo ("🎬 Filmes" vira "Filmes"): no 8 bit o ▶ é o único ícone. */
    static String limpo(String titulo) {
        int i = 0;
        while (i < titulo.length() && !Character.isLetterOrDigit(titulo.codePointAt(i))) {
            i += Character.charCount(titulo.codePointAt(i));
        }
        return titulo.substring(i);
    }

    @Override
    public View getView(int posicao, View reaproveitada, ViewGroup pai) {
        Section secao = secoes.get(posicao);
        TextView texto = (TextView) reaproveitada;
        if (texto == null) {
            texto = new TextView(contexto);
            texto.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            texto.setSingleLine(true);
            texto.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texto.setTypeface(Tema.pixel(contexto));
        }
        if (secao.esCabecalho) {
            texto.setPadding(Tela.dp(contexto, 22), Tela.dp(contexto, 22), Tela.dp(contexto, 12), Tela.dp(contexto, 6));
            texto.setTextSize(14);
            texto.setTextColor(Tema.TEXTO_2);
            texto.setBackgroundColor(0);
            texto.setText(secao.titulo);
            return texto;
        }
        boolean ativo = posicao == selecionado;
        texto.setPadding(Tela.dp(contexto, 14), Tela.dp(contexto, 10), Tela.dp(contexto, 12), Tela.dp(contexto, 10));
        texto.setTextSize(20);
        texto.setBackgroundColor(ativo ? Tema.CIANO : 0);
        texto.setTextColor(ativo ? Tema.MARINHO : 0xFFDCE8FF);
        String nome = limpo(secao.titulo);
        boolean menu = secao.esInicio || secao.esBusca || secao.esAjustes || secao.esGrade
                || secao.esAoVivo || secao.esPrateleira
                || secao.titulo.startsWith("★") || secao.titulo.startsWith("✨");
        if (secao.titulo.startsWith("★")) nome = secao.esPrateleira ? "Minha lista" : "Favoritos";
        if (secao.esBusca) nome = "Buscar";
        String conta = menu || secao.canais.isEmpty() ? "" : "  " + secao.canais.size();
        texto.setText((ativo ? "▶ " : "   ") + nome + conta);
        return texto;
    }
}
