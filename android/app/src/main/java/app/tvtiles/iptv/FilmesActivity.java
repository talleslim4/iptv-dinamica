package app.tvtiles.iptv;

/**
 * Atalho "Filmes e Séries" na tela inicial da TV: o mesmo app, já aberto na
 * grade de filmes e séries, numa tarefa à parte.
 */
public class FilmesActivity extends MainActivity {

    @Override
    protected boolean modoFilmes() {
        return true;
    }
}
