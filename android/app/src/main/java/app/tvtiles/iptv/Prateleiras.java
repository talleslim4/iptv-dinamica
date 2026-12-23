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

        List<Channel> filmes = new ArrayList<>(), series = new ArrayList<>(), vivos = new ArrayList<>();
        for (Channel c : secao.canais) {
            if (CatalogoRemoto.GRUPO_FILMES.equals(c.group)) filmes.add(c);
            else if (CatalogoRemoto.GRUPO_SERIES.equals(c.group)) series.add(c);
            else vivos.add(c);
        }

        if (secao.titulo.equals(Sections.TITULO_MINHA_LISTA) || secao.titulo.equals(Sections.GRUPO_INFANTIL)) {
            boolean infantil = secao.titulo.equals(Sections.GRUPO_INFANTIL);
            // Atalhos: buscar e o catálogo inteiro em ordem alfabética.
            chip(chips, "Buscar", R.drawable.ic_buscar, acoes::buscar);
            if (secao.canais.size() > POR_FILEIRA) {
                chip(chips, "Todos de A a Z", 0, () -> acoes.verTodos(secao));
            }
            if (!infantil && !secao.canais.isEmpty()) {
                TextView dica = Tema.texto(ctx, "Segure OK num item para remover", 13, Tema.TEXTO_2, Tema.corpo(ctx));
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
        final int ano = Calendar.getInstance().get(Calendar.YEAR);

        chip(chips, "Todos", 0, () -> acoes.verTodosRelevancia(secao));
        chip(chips, "Lançamentos " + ano, 0, () -> acoes.verTodosRelevancia(
                filtrada("Lançamentos " + ano, todos, c -> anoDe(c, null) == ano)));
        for (String g : generosComuns(todos)) {
            chip(chips, g, 0, () -> acoes.verTodosRelevancia(filtrada(g, todos, c -> temGenero(c, g))));
        }

        // Do ano vigente. "No cinema" usa a ordem de relevância do catálogo (em alta primeiro);
        // "Ano vigente" mostra o mesmo recorte em ordem alfabética, pra não repetir os cartões.
        List<Channel> doAno = new ArrayList<>();
        List<Channel> emAlta = new ArrayList<>();
        for (Channel c : todos) {
            if (anoDe(c, null) == ano) {
                emAlta.add(c);
                doAno.add(c);
            }
        }
        java.util.Collections.sort(doAno, (a, b) -> a.name.compareToIgnoreCase(b.name));
        fileira(ctx, coluna, "Lançamentos " + ano, doAno, acoes, pre);
        if (ehFilmes) {
            fileira(ctx, coluna, "No cinema", emAlta, acoes, pre);
        } else {
            fileira(ctx, coluna, "Séries recentes", Inicio.recentes(todos, POR_FILEIRA), acoes, pre);
        }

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
        pre.ativar();
    }

    private static int anoDe(Channel c, String[] ficha) {
        try {
            if (ficha != null && ficha[0].length() == 4) return Integer.parseInt(ficha[0]);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\((\\d{4})\\)$").matcher(c.name);
            if (m.find()) return Integer.parseInt(m.group(1));
        } catch (NumberFormatException ignorada) {
            // sem ano
        }
        return 0;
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
