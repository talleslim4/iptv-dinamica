package app.tvtiles.iptv;

import android.content.Context;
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
        LinearLayout linha = reaproveitada != null ? (LinearLayout) reaproveitada : novaLinha();
        Object[] v = (Object[]) linha.getTag();
        ImageView logo = (ImageView) v[0];
        TextView nome = (TextView) v[1];

        Channel canal = canais.get(posicao);
        boolean filme = CatalogoRemoto.GRUPO_FILMES.equals(canal.group);
        boolean serie = CatalogoRemoto.GRUPO_SERIES.equals(canal.group);
        boolean novelinha = Novelinhas.GRUPO_BUSCA.equals(canal.group);
        boolean vod = filme || serie;
        boolean favorito = favoritos.contains(canal.name.trim().toLowerCase(Locale.ROOT));
        nome.setText((favorito ? "★ " : "") + (vod ? Poster.semAno(canal.name) : canal.name));
        nome.setTextColor(favorito ? Tema.CIANO : Tema.TEXTO);
        ((TextView) v[2]).setText(novelinha ? dadosNovelinha(canal.url())
                : vod ? Poster.dados(canal, 2) : rotuloGrupo(canal.group));
        ((TextView) v[3]).setText(filme ? "Filme" : serie ? "Série"
                : novelinha ? "Novelinha" : "Canal");
        logo.setScaleType(vod || novelinha ? ImageView.ScaleType.CENTER_CROP
                : ImageView.ScaleType.FIT_CENTER);
        int m = (vod || novelinha) ? 0 : Tela.dp(contexto, 5);
        logo.setPadding(m, m, m, m);
        if (novelinha) {
            String id = "";
            String u = canal.url();
            if (u.startsWith("novelinha:")) {
                int corte = u.indexOf('|', "novelinha:".length());
                id = corte < 0 ? u.substring("novelinha:".length())
                        : u.substring("novelinha:".length(), corte);
            }
            String local = CapaLoader.urlLocal(id);
            CapaLoader.get().carregar(local.isEmpty() ? canal.logo : local, canal.logo, logo);
        } else {
            LogoLoader.get().carregar(canal.logo, logo);
        }

        // Nada de listener na linha: uma linha clicável engole o clique do mouse/toque e o
        // OnItemClickListener da lista nunca dispara. O toque longo (favorito) fica com o
        // OnItemLongClickListener da lista, que vale para OK longo e para clique longo.
        return linha;
    }

    private LinearLayout novaLinha() {
        LinearLayout linha = new LinearLayout(contexto);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setBackground(Tema.cartao(contexto));
        int p = Tela.dp(contexto, 9);
        linha.setPadding(p, p, Tela.dp(contexto, 12), p);

        ImageView logo = new ImageView(contexto);
        logo.setBackground(Tema.forma(Tema.TRILHO, Tela.dp(contexto, 7)));
        Tema.arredondar(logo, Tela.dp(contexto, 7));
        linha.addView(logo, new LinearLayout.LayoutParams(Tela.dp(contexto, 87), Tela.dp(contexto, 60)));

        LinearLayout textos = new LinearLayout(contexto);
        textos.setOrientation(LinearLayout.VERTICAL);
        TextView nome = Tema.umaLinha(Tema.texto(contexto, "", 16, Tema.TEXTO, Tema.forte(contexto)));
        TextView grupo = Tema.umaLinha(Tema.texto(contexto, "", 13, Tema.TEXTO_2, Tema.corpo(contexto)));
        textos.addView(nome);
        textos.addView(grupo);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, -2, 1f);
        lt.leftMargin = Tela.dp(contexto, 12);
        lt.rightMargin = Tela.dp(contexto, 9);
        linha.addView(textos, lt);
        TextView tipo = Tema.selo(contexto, "", Tema.TRILHO, Tema.TEXTO_2);
        linha.addView(tipo);
        linha.setTag(new Object[]{logo, nome, grupo, tipo});
        return linha;
    }

    private String dadosNovelinha(String url) {
        try {
            String[] p = url.substring("novelinha:".length()).split("\\|");
            int eps = p.length > 1 ? Integer.parseInt(p[1]) : 0;
            boolean dub = p.length > 2 && "1".equals(p[2]);
            String s = eps + " ep · " + (dub ? "Dublado" : "Legendado");
            if (p.length > 0 && p[0].startsWith(NovelinhasIA.PREFIXO)) s += " · IA";
            return s;
        } catch (Exception erro) {
            return "Novelinha";
        }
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
}
