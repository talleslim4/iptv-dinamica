package app.tvtiles.iptv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Filmes, Séries, Infantil e Minha lista em fileiras, como na Roku: atalhos (Buscar, A a Z),
 * Em alta, Lançamentos e uma fileira por gênero. O catálogo inteiro fica no "A a Z".
 */
final class Prateleiras {

    interface Acoes extends Inicio.Abrir {
        void buscar();

        void verTodos(Section secao);

        void verTodosRelevancia(Section secao);
    }

    private static final int POR_FILEIRA = 15;

    private Prateleiras() {
    }

    /** Recortes de um catálogo com dezenas de milhares de títulos: caro demais para a hora de abrir. */
    static final class Resumo {
        final List<Channel> doAno = new ArrayList<>(), emAlta = new ArrayList<>();
        List<Channel> recentes;
        List<String> generos;
    }

    /** Filmes e Séries: precisam do resumo antes de montar. */
    static boolean pesada(Section secao) {
        return secao.titulo.equals(CatalogoRemoto.GRUPO_FILMES) || secao.titulo.equals(CatalogoRemoto.GRUPO_SERIES);
    }

    /** Fora da thread principal. */
    static void preparar(Section secao) {
        synchronized (secao) {
            if (secao.resumo != null) return;
            Resumo r = new Resumo();
            if (Loader.aparelhoFraco()) {
                r.generos = new ArrayList<>();
                r.recentes = Inicio.recentes(secao);
                r.emAlta.addAll(r.recentes);
                r.doAno.addAll(r.recentes);
                secao.resumo = r;
                return;
            }
            int ano = Calendar.getInstance().get(Calendar.YEAR);
            for (Channel c : secao.canais) if (anoDe(c) == ano) r.emAlta.add(c);
            r.doAno.addAll(r.emAlta);
            java.util.Collections.sort(r.doAno, (a, b) -> a.name.compareToIgnoreCase(b.name));
            r.generos = generosComuns(secao.canais);
            if (!secao.titulo.equals(CatalogoRemoto.GRUPO_FILMES)) {
                r.recentes = Inicio.recentes(secao);
            }
            secao.resumo = r;
        }
    }

    static void montar(Context ctx, ScrollView tela, Section secao, Acoes acoes) {
        tela.removeAllViews();
        Inicio.Preguica pre = new Inicio.Preguica(tela);
        LinearLayout coluna = new LinearLayout(ctx);
        coluna.setOrientation(LinearLayout.VERTICAL);
        coluna.setPadding(0, Tema.margemY(ctx), 0, Tema.margemY(ctx));
        tela.addView(coluna, new ViewGroup.LayoutParams(-1, -2));

        TextView titulo = Tema.texto(ctx, SectionAdapter.limpo(secao.titulo), 26, Tema.TEXTO, Tema.display(ctx));
        titulo.setPadding(Tema.margemX(ctx), 0, 0, Tela.dp(ctx, 12));
        coluna.addView(titulo);
        LinearLayout chips = new LinearLayout(ctx);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.setPadding(Tema.margemX(ctx), 0, Tema.margemX(ctx), 0);
        android.widget.HorizontalScrollView rolagem = new android.widget.HorizontalScrollView(ctx);
        rolagem.setHorizontalScrollBarEnabled(false);
        rolagem.addView(chips);
        coluna.addView(rolagem);

        if (secao.titulo.equals(Sections.TITULO_MINHA_LISTA) || secao.titulo.equals(Sections.GRUPO_INFANTIL)) {
            List<Channel> filmes = new ArrayList<>(), series = new ArrayList<>(), vivos = new ArrayList<>();
            for (Channel c : secao.canais) {
                if (CatalogoRemoto.GRUPO_FILMES.equals(c.group)) filmes.add(c);
                else if (CatalogoRemoto.GRUPO_SERIES.equals(c.group)) series.add(c);
                else vivos.add(c);
            }
            boolean infantil = secao.titulo.equals(Sections.GRUPO_INFANTIL);
            // Atalhos: buscar e o catálogo inteiro em ordem alfabética.
            chip(chips, "Buscar", R.drawable.ic_buscar, acoes::buscar);
            if (secao.canais.size() > POR_FILEIRA) {
                chip(chips, "Todos de A a Z", 0, () -> acoes.verTodos(secao));
            }
            if (!infantil && !secao.canais.isEmpty()) {
                TextView dica = Tema.texto(ctx, Tela.segurar(ctx) + " num item para remover", 13, Tema.TEXTO_2, Tema.corpo(ctx));
                dica.setPadding(Tela.dp(ctx, 9), 0, 0, 0);
                chips.addView(dica);
            }
            fileira(ctx, coluna, infantil ? "Canais infantis ao vivo" : "Canais", vivos, acoes, pre);
            fileira(ctx, coluna, infantil ? "Filmes infantis" : "Filmes", filmes, acoes, pre);
            fileira(ctx, coluna, infantil ? "Séries e desenhos" : "Séries", series, acoes, pre);
            if (secao.canais.isEmpty()) {
                TextView vazio = Tema.texto(ctx, "Nada guardado ainda. Num canal, filme ou série, segure OK "
                        + "para guardar aqui.", 16, Tema.TEXTO_2, Tema.corpo(ctx));
                vazio.setPadding(Tema.margemX(ctx), Tela.dp(ctx, 24), Tema.margemX(ctx), 0);
                coluna.addView(vazio);
            }
            pre.ativar();
            return;
        }

        // Filmes ou Séries: seções no lugar da ordenação alfabética
        // (ano vigente, no cinema/lançamento, todos por relevância).
        List<Channel> todos = secao.canais;
        boolean ehFilmes = !todos.isEmpty() && CatalogoRemoto.GRUPO_FILMES.equals(todos.get(0).group);
        preparar(secao); // normalmente já pronto
        final Resumo resumo = secao.resumo;
        final int ano = Calendar.getInstance().get(Calendar.YEAR);

        chip(chips, "Ver todos", 0, () -> acoes.verTodosRelevancia(secao));
        chip(chips, "Lançamentos " + ano, 0, () -> acoes.verTodosRelevancia(
                filtrada("Lançamentos " + ano, todos, c -> anoDe(c) == ano)));
        for (String g : resumo.generos) {
            chip(chips, g, 0, () -> acoes.verTodosRelevancia(filtrada(g, todos, c -> temGenero(c, g))));
        }

        // Uma fileira por quadro: montar todas de uma vez congelava o menu.
        // Do ano vigente. "No cinema" usa a ordem de relevância do catálogo (em alta primeiro);
        // "Ano vigente" mostra o mesmo recorte em ordem alfabética, pra não repetir os cartões.
        emEtapas(tela, coluna, pre,
                () -> fileiraTodos(ctx, coluna, secao, acoes, pre),
                () -> fileira(ctx, coluna, "Lançamentos " + ano, resumo.doAno, acoes, pre),
                () -> fileira(ctx, coluna, ehFilmes ? "No cinema" : "Séries recentes",
                        ehFilmes ? resumo.emAlta : resumo.recentes, acoes, pre));
    }

    /** Roda um passo por quadro; para se a tela já mostra outra coisa. */
    private static void emEtapas(ScrollView tela, View coluna, Inicio.Preguica pre, Runnable... passos) {
        tela.postDelayed(new Runnable() {
            private int i;

            @Override
            public void run() {
                if (coluna.getParent() != tela) return;
                passos[i++].run();
                if (i == 1) pre.ativar();
                else pre.maisItens();
                if (i < passos.length) tela.postDelayed(this, 32);
            }
        }, ESPERA_MS);
    }

    /** Passar direto pelo menu não monta fileira nenhuma. */
    private static final int ESPERA_MS = 120;

    private static void fileiraTodos(Context ctx, LinearLayout coluna, Section secao, Acoes acoes, Inicio.Preguica pre) {
        List<Channel> todos = secao.canais;
        // Todos: os mais relevantes + acesso ao catálogo completo (sem índice A a Z).
        LinearLayout rowTodos = Inicio.fileira(ctx, coluna, "Todos");
        java.util.Set<String> vistosTodos = new java.util.HashSet<>();
        for (int i = 0; i < todos.size() && vistosTodos.size() < POR_FILEIRA; i++) {
            Channel c = todos.get(i);
            if (!vistosTodos.add(c.name.replaceAll("\\s*[\\[(][^)\\]]*[)\\]]", "").trim()
                    .toLowerCase(java.util.Locale.ROOT))) continue;
            rowTodos.addView(Inicio.poster(ctx, c, null, -1f, acoes, pre));
        }
        if (secao.canais.size() > POR_FILEIRA) {
            rowTodos.addView(atalho(ctx, "Ver tudo",
                    () -> acoes.verTodosRelevancia(secao)));
        }
    }

    /** O "(AAAA)" no fim do nome; 0 se não tem. Sem regex: roda em dezenas de milhares de itens. */
    private static int anoDe(Channel c) {
        String n = c.name;
        int f = n.length();
        if (f < 6 || n.charAt(f - 1) != ')' || n.charAt(f - 6) != '(') return 0;
        int ano = 0;
        for (int i = f - 5; i < f - 1; i++) {
            int d = n.charAt(i) - '0';
            if (d < 0 || d > 9) return 0;
            ano = ano * 10 + d;
        }
        return ano;
    }

    private static void fileira(Context ctx, LinearLayout coluna, String titulo, List<Channel> itens, Acoes acoes, Inicio.Preguica pre) {
        if (itens.isEmpty()) return;
        LinearLayout fila = Inicio.fileira(ctx, coluna, titulo);
        java.util.Set<String> vistos = new java.util.HashSet<>();
        for (int i = 0; i < itens.size() && vistos.size() < POR_FILEIRA; i++) {
            Channel c = itens.get(i);
            // O catálogo traz o mesmo título mais de uma vez (fontes diferentes): um cartão só.
            if (!vistos.add(c.name.replaceAll("\\s*[\\[(][^)\\]]*[)\\]]", "").trim().toLowerCase(java.util.Locale.ROOT))) continue;
            boolean vod = CatalogoRemoto.GRUPO_FILMES.equals(c.group) || CatalogoRemoto.GRUPO_SERIES.equals(c.group);
            fila.addView(vod ? Inicio.poster(ctx, c, null, -1f, acoes, pre) : Inicio.canal(ctx, c, acoes, pre));
        }
    }

    // ------------------------------------------------------------ chips de gênero

    private interface Filtro {
        boolean serve(Channel c);
    }

    private static Section filtrada(String titulo, List<Channel> todos, Filtro filtro) {
        List<Channel> itens = new ArrayList<>();
        for (Channel c : todos) if (filtro.serve(c)) itens.add(c);
        return new Section(titulo, itens);
    }

    private static boolean temGenero(Channel c, String genero) {
        String[] f = CatalogoRemoto.ficha(c);
        return f != null && java.util.Arrays.asList(Poster.generos(f[3])).contains(genero);
    }

    /** Os 8 gêneros com mais títulos, do maior para o menor. */
    private static List<String> generosComuns(List<Channel> todos) {
        final java.util.Map<String, Integer> quantos = new java.util.HashMap<>();
        for (Channel c : todos) {
            String[] f = CatalogoRemoto.ficha(c);
            if (f == null) continue;
            for (String g : Poster.generos(f[3])) {
                if (g.isEmpty()) continue;
                Integer n = quantos.get(g);
                quantos.put(g, n == null ? 1 : n + 1);
            }
        }
        List<String> nomes = new ArrayList<>(quantos.keySet());
        java.util.Collections.sort(nomes, (a, b) -> quantos.get(b) - quantos.get(a));
        return nomes.subList(0, Math.min(8, nomes.size()));
    }

    private static void chip(LinearLayout chips, String rotulo, int icone, Runnable acao) {
        Context ctx = chips.getContext();
        TextView t = Tema.novoChip(ctx, rotulo, false);
        Tema.icone(t, icone, t.getTextColors(), 16);
        t.setOnClickListener(v -> acao.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Tela.dp(ctx, 6);
        chips.addView(t, lp);
    }

    /** Cartão de ação no fim da fileira, do tamanho de um pôster. */
    private static View atalho(Context ctx, String texto, Runnable acao) {
        TextView t = Tema.texto(ctx, texto, 15, Tema.TEXTO, Tema.forte(ctx));
        t.setGravity(Gravity.CENTER);
        t.setBackground(Tema.fundoCartao(ctx));
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnClickListener(v -> acao.run());
        t.setLayoutParams(Inicio.medida(ctx, Poster.LARGURA_DP, Poster.ALTURA_DP));
        return t;
    }
}
