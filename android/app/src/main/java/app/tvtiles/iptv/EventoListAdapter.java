package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Linhas da agenda de jogos. */
public class EventoListAdapter extends BaseAdapter {

    private final Context contexto;
    private final List<Evento> eventos;

    public EventoListAdapter(Context contexto, List<Evento> eventos) {
        this.contexto = contexto;
        this.eventos = eventos;
    }

    @Override
    public int getCount() {
        return eventos.size();
    }

    @Override
    public Object getItem(int posicao) {
        return eventos.get(posicao);
    }

    @Override
    public long getItemId(int posicao) {
        return posicao;
    }

    @Override
    public View getView(int posicao, View reaproveitada, ViewGroup pai) {
        LinearLayout linha = (LinearLayout) reaproveitada;
        TextView hora;
        TextView confronto;
        TextView detalhe;

        if (linha == null) {
            linha = new LinearLayout(contexto);
            linha.setOrientation(LinearLayout.HORIZONTAL);
            linha.setPadding(Tela.dp(contexto, 24), Tela.dp(contexto, 14), Tela.dp(contexto, 24), Tela.dp(contexto, 14));

            hora = new TextView(contexto);
            hora.setTextSize(15);
            hora.setTypeface(Typeface.DEFAULT_BOLD);
            hora.setTextColor(Color.parseColor("#65D7FB"));
            hora.setPadding(0, Tela.dp(contexto, 4), Tela.dp(contexto, 22), 0);
            hora.setWidth((int) (120 * contexto.getResources().getDisplayMetrics().density));
            linha.addView(hora);

            LinearLayout textos = new LinearLayout(contexto);
            textos.setOrientation(LinearLayout.VERTICAL);
            confronto = new TextView(contexto);
            confronto.setTextSize(19);
            confronto.setTypeface(Typeface.DEFAULT_BOLD);
            confronto.setTextColor(Color.WHITE);
            detalhe = new TextView(contexto);
            detalhe.setTextSize(13);
            detalhe.setTextColor(Color.parseColor("#A9C4F5"));
            textos.addView(confronto);
            textos.addView(detalhe);
            linha.addView(textos);

            linha.setTag(new Object[]{hora, confronto, detalhe});
        } else {
            Object[] v = (Object[]) linha.getTag();
            hora = (TextView) v[0];
            confronto = (TextView) v[1];
            detalhe = (TextView) v[2];
        }

        Evento evento = eventos.get(posicao);
        hora.setText(evento.dia() + " " + evento.hora());
        confronto.setText(evento.confronto());
        String estado = (evento.status == null || evento.status.isEmpty()) ? "" : " · " + evento.status;
        detalhe.setText(evento.liga + estado);
        return linha;
    }
}