package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.List;

/** Coluna da esquerda: as seções (Favoritos, Pluto TV, Notícias, ...). */
public class SectionAdapter extends BaseAdapter {

    private final Context contexto;
    private final List<Section> secoes;

    public SectionAdapter(Context contexto, List<Section> secoes) {
        this.contexto = contexto;
        this.secoes = secoes;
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
    public View getView(int posicao, View reaproveitada, ViewGroup pai) {
        TextView texto = (TextView) reaproveitada;
        if (texto == null) {
            texto = new TextView(contexto);
            texto.setPadding(Tela.dp(contexto, 28), Tela.dp(contexto, 22), Tela.dp(contexto, 20), Tela.dp(contexto, 22));
            texto.setTextSize(18);
            texto.setTypeface(Typeface.DEFAULT_BOLD);
            texto.setGravity(Gravity.START);
            texto.setTextColor(Color.WHITE);
        }
        Section secao = secoes.get(posicao);
        if (secao.esEventos || secao.esAjustes || secao.esBusca) {
            texto.setText(secao.titulo);
        } else {
            texto.setText(secao.titulo + "  ·  " + secao.canais.size());
        }
        return texto;
    }
}
