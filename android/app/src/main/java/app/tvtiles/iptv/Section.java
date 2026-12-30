package app.tvtiles.iptv;

import java.util.List;

/** Uma seção da lista (Favoritos, Pluto TV, ou um grupo de conteúdo). */
public class Section {

    public final String titulo;
    public final List<Channel> canais;
    public final boolean esEventos;
    public final boolean esAjustes;
    public final boolean esBusca;
    /** Filmes do catálogo: mostrados em grade de capas, não em lista. */
    public boolean esGrade;
    /** Tela inicial com fileiras (Continuar assistindo, Ao vivo, Filmes...). */
    public boolean esInicio;
    /** Só um título no menu ("AO VIVO"): não recebe foco. */
    public boolean esCabecalho;
    /** "Ao vivo": abas de categoria e a grade Agora / A seguir. */
    public boolean esAoVivo;
    /** As abas do "Ao vivo" (Favoritos, Todos, TV Aberta, Notícias...). */
    public List<Section> abas;
    /** Filmes, Séries, Infantil e Minha lista: fileiras (Em alta, gêneros) e A a Z. */
    public boolean esPrateleira;
    /** Aba Novelinhas (API do CineVS, com reserva no novelinhas.tv): abre NovelinhasActivity. */
    public boolean esNovelinhas;
    /** Aba Downloads: abre DownloadsActivity (assistir offline). */
    public boolean esDownloads;
    /** O que Prateleiras.preparar calculou em segundo plano (null = ainda não). */
    volatile Prateleiras.Resumo resumo;
    /** Os mais novos, do Inicio.recentes (null = ainda não calculado). */
    volatile List<Channel> recentes;

    public Section(String titulo, List<Channel> canais) {
        this(titulo, canais, false, false);
    }

    public Section(String titulo, List<Channel> canais, boolean esEventos) {
        this(titulo, canais, esEventos, false);
    }

    public Section(String titulo, List<Channel> canais, boolean esEventos, boolean esAjustes) {
        this(titulo, canais, esEventos, esAjustes, false);
    }

    public Section(String titulo, List<Channel> canais, boolean esEventos, boolean esAjustes, boolean esBusca) {
        this.titulo = titulo;
        this.canais = canais;
        this.esEventos = esEventos;
        this.esAjustes = esAjustes;
        this.esBusca = esBusca;
    }
}
