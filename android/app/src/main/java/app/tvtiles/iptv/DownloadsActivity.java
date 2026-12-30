package app.tvtiles.iptv;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tela "Meus downloads": fila, progresso e o que já está no aparelho.
 * OK assiste (pronto), pausa (baixando) ou retoma (pausado/com erro);
 * segurar OK abre o menu com excluir.
 */
public class DownloadsActivity extends BaseActivity {

    private ListView lista;
    private TextView vazio;
    private Adaptador adaptador;
    private final Handler relogio = new Handler(Looper.getMainLooper());
    private final Runnable atualizar = new Runnable() {
        @Override
        public void run() {
            if (adaptador != null) adaptador.notifyDataSetChanged();
            atualizarVazio();
            relogio.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);
        corpo.setPadding(Tema.margemX(this), Tema.margemY(this), Tema.margemX(this), dp(18));

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.addView(Tema.voltar(this, v -> finish()));
        TextView titulo = Tema.texto(this, "Meus downloads", 24, Tema.TEXTO, Tema.display(this));
        titulo.setSingleLine(true);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, -2, 1f);
        lt.leftMargin = dp(14);
        topo.addView(titulo, lt);
        corpo.addView(topo);

        TextView dica = Tema.texto(this,
                (Tela.televisao(this) ? "OK assiste, pausa ou retoma · segure OK para excluir" : "Toque assiste, pausa ou retoma · ⋮ para excluir"),
                13, Tema.TEXTO_2, Tema.corpo(this));
        dica.setPadding(0, dp(8), 0, dp(12));
        corpo.addView(dica);

        lista = new ListView(this);
        lista.setDivider(null);
        lista.setDividerHeight(dp(8));
        lista.setVerticalScrollBarEnabled(false);
        lista.setSelector(R.drawable.row_selector);
        lista.setDrawSelectorOnTop(true);
        lista.setItemsCanFocus(false);
        adaptador = new Adaptador();
        lista.setAdapter(adaptador);
        lista.setOnItemClickListener((pai, v, pos, id) -> tocar(adaptador.item(pos)));
        lista.setOnItemLongClickListener((pai, v, pos, id) -> {
            menu(adaptador.item(pos));
            return true;
        });
        corpo.addView(lista, new LinearLayout.LayoutParams(-1, 0, 1f));
        raiz.addView(corpo, new FrameLayout.LayoutParams(-1, -1));

        vazio = Tema.texto(this,
                "Nada baixado ainda.\n\n"
                        + "Num filme, toque em “Baixar”. Numa série, “Baixar temporada”.\n"
                        + "Numa novelinha, toque no ⬇ e escolha este episódio ou todos.\n"
                        + "Depois é só assistir aqui, mesmo sem internet.",
                16, Tema.TEXTO_2, Tema.corpo(this));
        vazio.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lv = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        lv.leftMargin = dp(24);
        lv.rightMargin = dp(24);
        raiz.addView(vazio, lv);

        setContentView(raiz);
        atualizarVazio();
        lista.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Downloads.retomarPendentes(this);
        relogio.post(atualizar);
    }

    @Override
    protected void onPause() {
        relogio.removeCallbacks(atualizar);
        super.onPause();
    }

    private void atualizarVazio() {
        boolean tem = adaptador != null && adaptador.getCount() > 0;
        if (vazio != null) vazio.setVisibility(tem ? View.GONE : View.VISIBLE);
        if (lista != null) lista.setVisibility(tem ? View.VISIBLE : View.INVISIBLE);
    }

    private void tocar(Downloads.Item item) {
        if (item == null) return;
        switch (item.estado) {
            case Downloads.CONCLUIDO:
                Downloads.abrir(this, item);
                break;
            case Downloads.BAIXANDO:
            case Downloads.FILA:
                Downloads.pausar(this, item);
                Toast.makeText(this, "Download pausado", Toast.LENGTH_SHORT).show();
                break;
            default:
                Downloads.retomar(this, item);
                Toast.makeText(this, "Retomando o download…", Toast.LENGTH_SHORT).show();
                break;
        }
        adaptador.notifyDataSetChanged();
    }

    private void menu(Downloads.Item item) {
        if (item == null) return;
        List<String> opcoes = new ArrayList<>();
        if (item.estado == Downloads.CONCLUIDO) opcoes.add("Assistir offline");
        if (item.estado == Downloads.BAIXANDO || item.estado == Downloads.FILA) opcoes.add("Pausar");
        if (item.estado == Downloads.PAUSADO || item.estado == Downloads.ERRO) opcoes.add("Retomar");
        opcoes.add(item.estado == Downloads.CONCLUIDO ? "Excluir do aparelho" : "Cancelar e excluir");
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(item.titulo + (item.rotulo.isEmpty() ? "" : "\n" + item.rotulo))
                .setItems(opcoes.toArray(new String[0]), (d, qual) -> {
                    String opcao = opcoes.get(qual);
                    if (opcao.startsWith("Assistir")) Downloads.abrir(this, item);
                    else if (opcao.equals("Pausar")) Downloads.pausar(this, item);
                    else if (opcao.equals("Retomar")) Downloads.retomar(this, item);
                    else {
                        Downloads.excluir(this, item);
                        Toast.makeText(this, "Excluído", Toast.LENGTH_SHORT).show();
                    }
                    adaptador.notifyDataSetChanged();
                })
                .show();
    }

    private int dp(int valor) {
        return Tela.dp(this, valor);
    }

    private final class Adaptador extends BaseAdapter {
        private List<Downloads.Item> ordem = new ArrayList<>();

        Downloads.Item item(int pos) {
            return pos >= 0 && pos < ordem.size() ? ordem.get(pos) : null;
        }

        @Override
        public void notifyDataSetChanged() {
            ordem = Downloads.todos(DownloadsActivity.this);
            // Baixando e fila primeiro (na ordem da fila), depois prontos e erros.
            Collections.sort(ordem, (a, b) -> {
                int pa = prioridade(a), pb = prioridade(b);
                if (pa != pb) return Integer.compare(pa, pb);
                if (a.estado == Downloads.CONCLUIDO && b.estado == Downloads.CONCLUIDO) {
                    return Long.compare(b.concluidoEm, a.concluidoEm);
                }
                return Long.compare(a.criado, b.criado);
            });
            super.notifyDataSetChanged();
        }

        private int prioridade(Downloads.Item it) {
            switch (it.estado) {
                case Downloads.BAIXANDO: return 0;
                case Downloads.FILA: return 1;
                case Downloads.PAUSADO: return 2;
                case Downloads.ERRO: return 3;
                default: return 4;
            }
        }

        @Override
        public int getCount() {
            if (ordem.isEmpty()) ordem = Downloads.todos(DownloadsActivity.this);
            return ordem.size();
        }

        @Override
        public Object getItem(int pos) {
            return item(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            LinearLayout linha;
            if (reuso instanceof LinearLayout) {
                linha = (LinearLayout) reuso;
            } else {
                linha = new LinearLayout(DownloadsActivity.this);
                linha.setOrientation(LinearLayout.HORIZONTAL);
                linha.setGravity(Gravity.CENTER_VERTICAL);
                linha.setPadding(dp(10), dp(8), dp(16), dp(8));
                linha.setBackground(Tema.cartao(DownloadsActivity.this));

                ImageView capa = new ImageView(DownloadsActivity.this);
                capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
                capa.setBackground(Tema.forma(Tema.TRILHO, dp(8)));
                Tema.arredondar(capa, dp(8));
                linha.addView(capa, new LinearLayout.LayoutParams(dp(52), dp(72)));

                LinearLayout meio = new LinearLayout(DownloadsActivity.this);
                meio.setOrientation(LinearLayout.VERTICAL);
                meio.setPadding(dp(14), 0, dp(12), 0);
                TextView tit = Tema.texto(DownloadsActivity.this, "", 16, Tema.TEXTO,
                        Tema.forte(DownloadsActivity.this));
                tit.setMaxLines(1);
                tit.setEllipsize(TextUtils.TruncateAt.END);
                meio.addView(tit);
                TextView sub = Tema.texto(DownloadsActivity.this, "", 13, Tema.TEXTO_2,
                        Tema.corpo(DownloadsActivity.this));
                sub.setMaxLines(1);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                sub.setPadding(0, dp(2), 0, 0);
                meio.addView(sub);
                ProgressBar barra = new ProgressBar(DownloadsActivity.this, null,
                        android.R.attr.progressBarStyleHorizontal);
                barra.setMax(1000);
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                    barra.setProgressTintList(android.content.res.ColorStateList.valueOf(Tema.CIANO));
                    barra.setProgressBackgroundTintList(
                            android.content.res.ColorStateList.valueOf(Tema.TRILHO));
                }
                LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, dp(5));
                lb.topMargin = dp(7);
                meio.addView(barra, lb);
                linha.addView(meio, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView menuBotao = Tema.texto(DownloadsActivity.this, "⋮", 22, Tema.TEXTO,
                        Tema.forte(DownloadsActivity.this));
                menuBotao.setGravity(Gravity.CENTER);
                menuBotao.setClickable(true);
                menuBotao.setFocusable(false);
                menuBotao.setContentDescription("Opções do download");
                menuBotao.setBackground(Tema.forma(Tema.TRILHO, dp(22)));
                linha.addView(menuBotao, new LinearLayout.LayoutParams(dp(44), dp(44)));
                linha.setTag(menuBotao);
                TextView estado = Tema.texto(DownloadsActivity.this, "", 20, Tema.CIANO,
                        Tema.forte(DownloadsActivity.this));
                estado.setGravity(Gravity.CENTER);
                linha.addView(estado, new LinearLayout.LayoutParams(dp(40), -2));
            }

            Downloads.Item item = item(pos);
            if (item == null) return linha;
            ImageView capa = (ImageView) linha.getChildAt(0);
            LinearLayout meio = (LinearLayout) linha.getChildAt(1);
            TextView tit = (TextView) meio.getChildAt(0);
            TextView sub = (TextView) meio.getChildAt(1);
            ProgressBar barra = (ProgressBar) meio.getChildAt(2);
            TextView estado = (TextView) linha.getChildAt(3);
            TextView menuBotao = (TextView) linha.getTag();
            menuBotao.setOnClickListener(v -> menu(item));

            tit.setText(item.titulo);
            StringBuilder sb = new StringBuilder();
            if (!item.rotulo.isEmpty()) sb.append(item.rotulo).append("  ·  ");
            sb.append(Downloads.rotuloEstado(item));
            sub.setText(sb.toString());
            sub.setTextColor(item.estado == Downloads.ERRO ? Tema.SOBRE_ERRO : Tema.TEXTO_2);

            float p = Downloads.progresso(item);
            if (item.estado == Downloads.BAIXANDO && p < 0) {
                barra.setIndeterminate(true);
                barra.setVisibility(View.VISIBLE);
            } else if (p > 0 && item.estado != Downloads.CONCLUIDO) {
                barra.setIndeterminate(false);
                barra.setProgress(Math.round(p * 1000));
                barra.setVisibility(View.VISIBLE);
            } else {
                barra.setVisibility(View.GONE);
            }

            switch (item.estado) {
                case Downloads.CONCLUIDO:
                    estado.setText("▶");
                    break;
                case Downloads.BAIXANDO:
                    estado.setText("⏸");
                    break;
                case Downloads.PAUSADO:
                case Downloads.ERRO:
                    estado.setText("↻");
                    break;
                default:
                    estado.setText("⬇");
                    break;
            }
            if (item.capa != null && item.capa.startsWith("http")) {
                LogoLoader.get().carregar(item.capa, capa);
            } else {
                capa.setImageDrawable(null);
            }
            return linha;
        }
    }
}
