package app.tvtiles.iptv;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.List;

/**
 * Rail lateral: ícone e nome; o item ativo fica no azul ativo com ícone cheio e ganha o
 * contorno ciano enquanto o foco está no menu. "Ajustes" vai para o rodapé.
 */
public class SectionAdapter extends BaseAdapter {

    private final Context contexto;
    private final List<Section> secoes;
    private int selecionado = -1;
    private boolean comFoco;
    private int alturaLista;

    static final int LARGURA_DP = 168;
    private static final int ITEM_DP = 35;
    private static final int VAO_DP = 4;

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

    /** O foco está no menu? Só então o item ativo mostra o contorno ciano. */
    void focar(boolean foco) {
        if (foco != comFoco) {
            comFoco = foco;
            notifyDataSetChanged();
        }
    }

    /** Altura útil do menu, para empurrar "Ajustes" até o rodapé. */
    void altura(int px) {
        if (px != alturaLista) {
            alturaLista = px;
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

    /** Tira o emoji do começo ("🎬 Filmes" vira "Filmes"): o rail tem ícones próprios. */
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
        if (secao.esCabecalho) {
            TextView texto = reaproveitada != null ? (TextView) reaproveitada
                    : Tema.umaLinha(Tema.texto(contexto, "", 12, Tema.TEXTO_2, Tema.forte(contexto)));
            texto.setPadding(dp(14), dp(16), dp(12), dp(6));
            texto.setText(secao.titulo);
            return texto;
        }
        LinearLayout caixa = reaproveitada != null ? (LinearLayout) reaproveitada : novoItem();
        View vao = caixa.getChildAt(0);
        View divisa = caixa.getChildAt(1);
        LinearLayout item = (LinearLayout) caixa.getChildAt(2);
        ImageView icone = (ImageView) item.getChildAt(0);
        TextView nome = (TextView) item.getChildAt(1);

        boolean rodape = secao.esAjustes && posicao == secoes.size() - 1;
        int sobra = alturaLista - secoes.size() * dp(ITEM_DP + VAO_DP) - dp(13);
        vao.getLayoutParams().height = rodape ? Math.max(0, sobra) : 0;
        divisa.setVisibility(rodape ? View.VISIBLE : View.GONE);

        boolean ativo = posicao == selecionado;
        item.setBackground(!ativo ? null : comFoco
                ? Tema.forma(contexto, Tema.ATIVO, Tema.raioBotao(contexto), Tema.CIANO, 2)
                : Tema.forma(Tema.ATIVO, Tema.raioBotao(contexto)));
        int cor = ativo ? Tema.SOBRE_ATIVO : Tema.TEXTO_2;
        icone.setImageDrawable(Tema.icone(contexto, iconeDe(secao, ativo), cor, 18));
        nome.setTextColor(cor);
        nome.setText(nomeDe(secao));
        item.getChildAt(2).setVisibility(secao.esAoVivo ? View.VISIBLE : View.GONE);
        return caixa;
    }

    private LinearLayout novoItem() {
        LinearLayout caixa = new LinearLayout(contexto);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setPadding(0, 0, 0, dp(VAO_DP));
        caixa.addView(new View(contexto), new LinearLayout.LayoutParams(-1, 0));
        View divisa = new View(contexto);
        divisa.setBackgroundColor(Tema.CONTORNO);
        LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(-1, dp(1));
        ld.bottomMargin = dp(12);
        caixa.addView(divisa, ld);

        LinearLayout item = new LinearLayout(contexto);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(12), 0, dp(12), 0);
        item.addView(new ImageView(contexto), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView nome = Tema.umaLinha(Tema.texto(contexto, "", 15, Tema.TEXTO_2, Tema.forte(contexto)));
        LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(0, -2, 1f);
        ln.leftMargin = dp(12);
        item.addView(nome, ln);
        View vivo = new View(contexto);
        vivo.setBackground(Tema.forma(Tema.VIVO, dp(3)));
        item.addView(vivo, new LinearLayout.LayoutParams(dp(6), dp(6)));
        caixa.addView(item, new LinearLayout.LayoutParams(-1, dp(ITEM_DP)));
        return caixa;
    }

    private static String nomeDe(Section secao) {
        if (secao.titulo.startsWith("★")) return secao.esPrateleira ? "Minha lista" : "Favoritos";
        return secao.esBusca ? "Buscar" : limpo(secao.titulo);
    }

    private static int iconeDe(Section secao, boolean cheio) {
        if (secao.esInicio) return cheio ? R.drawable.ic_inicio_cheio : R.drawable.ic_inicio;
        if (secao.esBusca) return R.drawable.ic_buscar;
        if (secao.esAoVivo) return cheio ? R.drawable.ic_aovivo_cheio : R.drawable.ic_aovivo;
        if (secao.esAjustes) return R.drawable.ic_ajustes;
        if (secao.esNovelinhas) return cheio ? R.drawable.ic_series_cheio : R.drawable.ic_series;
        if (secao.esDownloads) return R.drawable.ic_download;
        if (secao.titulo.equals(CatalogoRemoto.GRUPO_FILMES)) {
            return cheio ? R.drawable.ic_filmes_cheio : R.drawable.ic_filmes;
        }
        if (secao.titulo.equals(Sections.GRUPO_INFANTIL)) return R.drawable.ic_infantil;
        if (secao.titulo.startsWith("★")) return cheio ? R.drawable.ic_lista_cheio : R.drawable.ic_lista;
        return cheio ? R.drawable.ic_series_cheio : R.drawable.ic_series;
    }

    /** Marca "MINHA TV" do topo do rail. */
    static TextView marca(Context ctx) {
        TextView t = Tema.texto(ctx, android.text.Html.fromHtml(Tema.MARCA), 21, Tema.TEXTO, Tema.logo(ctx));
        if (android.os.Build.VERSION.SDK_INT >= 21) t.setLetterSpacing(0.04f);
        t.setSingleLine(true);
        t.setPadding(Tela.dp(ctx, 24), Tema.margemY(ctx), 0, Tela.dp(ctx, 18));
        return t;
    }

    /** Rail parado (sem foco), para a tela de Ajustes, que é uma Activity à parte. */
    static View railParado(Context ctx) {
        List<Section> itens = new java.util.ArrayList<>();
        Section inicio = new Section(Sections.TITULO_INICIO, new java.util.ArrayList<>());
        inicio.esInicio = true;
        itens.add(inicio);
        itens.add(new Section(Sections.TITULO_BUSCA, new java.util.ArrayList<>(), false, false, true));
        Section vivo = new Section(Sections.TITULO_AO_VIVO, new java.util.ArrayList<>());
        vivo.esAoVivo = true;
        itens.add(vivo);
        for (String t : new String[]{CatalogoRemoto.GRUPO_FILMES, CatalogoRemoto.GRUPO_SERIES,
                Sections.GRUPO_INFANTIL, Sections.TITULO_MINHA_LISTA}) {
            Section s = new Section(t, new java.util.ArrayList<>());
            s.esPrateleira = true;
            itens.add(s);
        }
        itens.add(new Section("Ajustes", new java.util.ArrayList<>(), false, true));
        SectionAdapter a = new SectionAdapter(ctx, itens);
        a.selecionado = itens.size() - 1;

        LinearLayout rail = new LinearLayout(ctx);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setBackgroundColor(Tema.RAIL);
        rail.addView(marca(ctx));
        int lado = Tela.dp(ctx, 12);
        for (int i = 0; i < itens.size(); i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.leftMargin = lado;
            lp.rightMargin = lado;
            if (i == itens.size() - 1) {
                rail.addView(new View(ctx), new LinearLayout.LayoutParams(-1, 0, 1f));
                lp.bottomMargin = Tema.margemY(ctx) - Tela.dp(ctx, VAO_DP);
            }
            rail.addView(a.getView(i, null, rail), lp);
        }
        return rail;
    }

    private int dp(int v) {
        return Tela.dp(contexto, v);
    }
}
