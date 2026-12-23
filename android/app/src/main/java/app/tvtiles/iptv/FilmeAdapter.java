package app.tvtiles.iptv;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Grade de pôsteres do catálogo. */
public class FilmeAdapter extends BaseAdapter {

    private final Context contexto;
    private final List<Channel> filmes;
    private final Set<String> favoritos;

    public FilmeAdapter(Context contexto, List<Channel> filmes, Set<String> favoritos) {
        this.contexto = contexto;
        this.filmes = filmes;
        this.favoritos = favoritos;
    }

    @Override
    public int getCount() {
        return filmes.size();
    }

    @Override
    public Object getItem(int posicao) {
        return filmes.get(posicao);
    }

    @Override
    public long getItemId(int posicao) {
        return posicao;
    }

    @Override
    public View getView(int posicao, View reaproveitada, ViewGroup pai) {
        Poster cartao = (Poster) reaproveitada;
        if (cartao == null) {
            cartao = new Poster(contexto);
            cartao.setLayoutParams(new AbsListView.LayoutParams(
                    Tela.dp(contexto, Poster.LARGURA_DP), Tela.dp(contexto, Poster.ALTURA_DP)));
        }
        Channel filme = filmes.get(posicao);
        cartao.mostrar(filme, null, -1f, favoritos.contains(filme.name.trim().toLowerCase(Locale.ROOT)));
        LogoLoader.get().carregar(filme.logo, cartao.capa);
        return cartao;
    }
}
