package app.tvtiles.iptv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Lista de canais em linhas grandes, confortáveis a 3 metros. */
public class ChannelAdapter extends BaseAdapter {

    /** Avisa a tela que o usuário marcou/desmarcou um favorito. */
    public interface Alternador {
        void aoAlternar(Channel canal);
    }

    private final Context contexto;
    private final List<Channel> canais;
    private final Set<String> favoritos;
    private final Alternador alternador;

    public ChannelAdapter(Context contexto, List<Channel> canais) {
        this(contexto, canais, Collections.emptySet(), null);
    }

    public ChannelAdapter(Context contexto, List<Channel> canais,
                          Set<String> favoritos, Alternador alternador) {
        this.contexto = contexto;
        this.canais = canais;
        this.favoritos = favoritos == null ? Collections.emptySet() : favoritos;
        this.alternador = alternador;
    }

    @Override
    public int getCount() {
        return canais.size();
    }

    @Override
    public Object getItem(int posicao) {
        return canais.get(posicao);
    }

    @Override
    public long getItemId(int posicao) {
        return posicao;
    }

    @Override
    public View getView(int posicao, View reaproveitada, ViewGroup pai) {
        LinearLayout linha;
        ImageView logo;
        TextView nome;
        TextView grupo;

        if (reaproveitada == null) {
            linha = new LinearLayout(contexto);
            linha.setOrientation(LinearLayout.HORIZONTAL);
            linha.setGravity(Gravity.CENTER_VERTICAL);
            linha.setPadding(Tela.dp(contexto, 28), Tela.dp(contexto, 14), Tela.dp(contexto, 28), Tela.dp(contexto, 14));

            logo = new ImageView(contexto);
            LinearLayout.LayoutParams lpLogo =
                    new LinearLayout.LayoutParams(Tela.dp(contexto, 72), Tela.dp(contexto, 72));
            lpLogo.setMargins(0, 0, Tela.dp(contexto, 24), 0);
            logo.setLayoutParams(lpLogo);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            linha.addView(logo);

            LinearLayout textos = new LinearLayout(contexto);
            textos.setOrientation(LinearLayout.VERTICAL);
            nome = new TextView(contexto);
            nome.setTextSize(19);
            nome.setTypeface(Typeface.DEFAULT_BOLD);
            nome.setTextColor(Color.WHITE);
            grupo = new TextView(contexto);
            grupo.setTextSize(13);
            grupo.setTextColor(Color.parseColor("#B5B5BE"));
            textos.addView(nome);
            textos.addView(grupo);
            linha.addView(textos);

            linha.setTag(new Object[]{logo, nome, grupo});
        } else {
            linha = (LinearLayout) reaproveitada;
            Object[] v = (Object[]) linha.getTag();
            logo = (ImageView) v[0];
            nome = (TextView) v[1];
            grupo = (TextView) v[2];
        }

        Channel canal = canais.get(posicao);
        boolean favorito = favoritos.contains(canal.name.trim().toLowerCase(Locale.ROOT));
        nome.setText(favorito ? "★  " + canal.name : canal.name);
        nome.setTextColor(favorito ? Color.parseColor("#E8B33A") : Color.WHITE);
        grupo.setText(rotuloGrupo(canal.group) + sufixoFontes(canal.fontes.size()));
        LogoLoader.get().carregar(canal.logo, logo);

        // Nada de listener na linha: uma linha clicável engole o clique do mouse/toque e o
        // OnItemClickListener da lista nunca dispara. O toque longo (favorito) fica com o
        // OnItemLongClickListener da lista, que vale para OK longo e para clique longo.
        return linha;
    }

    /** Mostra o grupo em português e esconde rótulos vazios/"Undefined". */
    private String rotuloGrupo(String groupTitle) {
        if (groupTitle == null || groupTitle.trim().isEmpty()) {
            return "";
        }
        String texto = Sections.rotulo(groupTitle);
        if (texto.equalsIgnoreCase("Outros canais") || texto.equalsIgnoreCase("Outros")) {
            return "";
        }
        return texto;
    }

    /** " · 7 fontes" mostra na hora que o canal tem failover configurado. */
    private String sufixoFontes(int total) {
        if (total <= 1) {
            return "";
        }
        return " · " + total + " fontes";
    }
}
