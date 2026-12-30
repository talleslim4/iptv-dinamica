package app.tvtiles.iptv;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Aba Novelinhas do celular (retrato): CineVS + novelinhas de IA completas
 * do Huangguo Drama, com busca, filtro por fonte, capas e progresso salvo.
 */
public class NovelinhasActivity extends BaseActivity {
    private static final String[] ROTULOS_FONTES = {"Todas", "CineVS", "IA · Completas"};

    private GridView grade;
    private TextView status;
    private TextView titulo;
    private TextView contagem;
    private EditText busca;
    private TextView limpar;
    private LinearLayout chips;
    private final TextView[] chipsFonte = new TextView[3];
    private final List<Novelinhas.Item> todos = new ArrayList<>();
    private final List<Novelinhas.Item> filtrados = new ArrayList<>();
    private String[] chaves = new String[0];
    private Adaptador adaptador;
    private int alturaPoster;
    private boolean carregando;
    private boolean carregado;
    private int filtroFonte;
    private String consulta = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Tema.MARINHO);

        LinearLayout corpo = new LinearLayout(this);
        corpo.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.setPadding(Tela.dp(this, 12), Tela.dp(this, 8), Tela.dp(this, 12), Tela.dp(this, 4));
        topo.addView(Tema.voltar(this, v -> finish()));
        titulo = Tema.texto(this, "Novelinhas", 22, Tema.TEXTO, Tema.display(this));
        titulo.setSingleLine(true);
        titulo.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(0, -2, 1f);
        lt.leftMargin = Tela.dp(this, 10);
        topo.addView(titulo, lt);
        contagem = Tema.selo(this, "", Tema.ATIVO, Tema.SOBRE_ATIVO);
        topo.addView(contagem);
        corpo.addView(topo);

        LinearLayout linhaBusca = new LinearLayout(this);
        linhaBusca.setGravity(Gravity.CENTER_VERTICAL);
        linhaBusca.setPadding(Tela.dp(this, 12), Tela.dp(this, 4), Tela.dp(this, 12), Tela.dp(this, 4));

        busca = new EditText(this);
        busca.setTextSize(15);
        busca.setTypeface(Tema.forte(this));
        busca.setTextColor(Tema.TEXTO);
        busca.setHintTextColor(Tema.DICA);
        busca.setHint("Buscar novelinha...");
        busca.setBackground(Tema.forma(this, Tema.CARTAO, Tema.raioBotao(this), Tema.CONTORNO, 1));
        busca.setPadding(Tela.dp(this, 12), Tela.dp(this, 9), Tela.dp(this, 10), Tela.dp(this, 9));
        Tema.icone(busca, R.drawable.ic_buscar, ColorStateList.valueOf(Tema.CIANO), 18);
        busca.setCompoundDrawablePadding(Tela.dp(this, 8));
        busca.setSingleLine(true);
        busca.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        busca.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        busca.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int i, int a, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int i, int a, int d) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                consulta = s == null ? "" : s.toString();
                if (limpar != null) limpar.setVisibility(consulta.isEmpty() ? View.GONE : View.VISIBLE);
                aplicarFiltro();
            }
        });
        busca.setOnEditorActionListener((v, acao, evento) -> {
            esconderTeclado();
            return true;
        });
        linhaBusca.addView(busca, new LinearLayout.LayoutParams(0, Tela.dp(this, 44), 1f));

        limpar = Tema.texto(this, "✕", 16, Tema.TEXTO, Tema.forte(this));
        limpar.setGravity(Gravity.CENTER);
        limpar.setBackground(Tema.forma(Tema.CARTAO_ALTO, Tela.dp(this, 20)));
        limpar.setVisibility(View.GONE);
        limpar.setOnClickListener(v -> {
            busca.setText("");
            esconderTeclado();
        });
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(Tela.dp(this, 40), Tela.dp(this, 40));
        ll.leftMargin = Tela.dp(this, 8);
        linhaBusca.addView(limpar, ll);
        corpo.addView(linhaBusca);

        HorizontalScrollView rolagemChips = new HorizontalScrollView(this);
        rolagemChips.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.setPadding(Tela.dp(this, 12), Tela.dp(this, 2), Tela.dp(this, 12), Tela.dp(this, 8));
        for (int i = 0; i < ROTULOS_FONTES.length; i++) {
            final int qual = i;
            TextView chip = Tema.novoChip(this, ROTULOS_FONTES[i], i == 0);
            chip.setOnClickListener(v -> {
                filtroFonte = qual;
                for (int j = 0; j < chipsFonte.length; j++) {
                    Tema.chip(chipsFonte[j], j == qual);
                }
                aplicarFiltro();
            });
            chipsFonte[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Tela.dp(this, 6);
            chips.addView(chip, lp);
        }
        rolagemChips.addView(chips);
        corpo.addView(rolagemChips);

        grade = new GridView(this);
        grade.setBackgroundColor(Color.TRANSPARENT);
        grade.setVerticalScrollBarEnabled(false);
        grade.setNumColumns(colunas());
        grade.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grade.setHorizontalSpacing(Tela.dp(this, 10));
        grade.setVerticalSpacing(Tela.dp(this, 14));
        grade.setPadding(Tela.dp(this, 12), Tela.dp(this, 4), Tela.dp(this, 12), Tela.dp(this, 16));
        grade.setClipToPadding(false);
        grade.setSelector(R.drawable.row_selector);
        grade.setDrawSelectorOnTop(true);
        adaptador = new Adaptador(this);
        grade.setAdapter(adaptador);
        grade.setOnItemClickListener((pai, view, pos, id) -> {
            if (pos < 0 || pos >= filtrados.size()) return;
            abrirPlayer(filtrados.get(pos));
        });
        grade.setOnItemLongClickListener((pai, view, pos, id) -> {
            if (pos < 0 || pos >= filtrados.size()) return true;
            menuNovelinha(filtrados.get(pos));
            return true;
        });
        corpo.addView(grade, new LinearLayout.LayoutParams(-1, 0, 1f));
        raiz.addView(corpo, new FrameLayout.LayoutParams(-1, -1));

        status = Tema.texto(this, "Carregando novelinhas...", 16, Tema.TEXTO_2, Tema.corpo(this));
        status.setGravity(Gravity.CENTER);
        status.setBackground(Tema.forma(0xCC0B1233, Tela.dp(this, 16)));
        status.setPadding(Tela.dp(this, 18), Tela.dp(this, 12), Tela.dp(this, 18), Tela.dp(this, 12));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        raiz.addView(status, lp);
        setContentView(raiz);
        carregar();
    }

    private void menuNovelinha(Novelinhas.Item n) {
        String[] opcoes = {"Assistir", "Baixar todos os episódios (" + n.episodios + ")",
                "Meus downloads"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(n.titulo)
                .setItems(opcoes, (d, qual) -> {
                    if (qual == 0) {
                        abrirPlayer(n);
                    } else if (qual == 1) {
                        baixarTodos(n);
                    } else {
                        startActivity(new Intent(this, DownloadsActivity.class));
                    }
                })
                .show();
    }

    private void baixarTodos(Novelinhas.Item n) {
        Downloads.pedirPermissaoNotificacao(this);
        int novos = 0;
        for (int ep = 1; ep <= n.episodios; ep++) {
            Downloads.Item existente = Downloads.porChave(this,
                    Downloads.chaveNovelinha(n.id, ep));
            if (existente != null && existente.estado == Downloads.CONCLUIDO) continue;
            Downloads.enfileirar(this, Downloads.novoItemNovelinha(
                    n.id, n.titulo, n.poster, n.dublada, ep, n.episodios));
            novos++;
        }
        Toast.makeText(this, novos + " episódio(s) de “" + n.titulo
                + "” na fila de downloads", Toast.LENGTH_LONG).show();
        adaptador.notifyDataSetChanged();
    }

    private void abrirPlayer(Novelinhas.Item n) {
        esconderTeclado();
        Intent i = new Intent(this, NovelinhaPlayerActivity.class);
        i.putExtra(NovelinhaPlayerActivity.EXTRA_ID, n.id);
        i.putExtra(NovelinhaPlayerActivity.EXTRA_TITULO, n.titulo);
        i.putExtra(NovelinhaPlayerActivity.EXTRA_EPISODIOS, n.episodios);
        i.putExtra(NovelinhaPlayerActivity.EXTRA_DUBLADA, n.dublada);
        i.putExtra(NovelinhaPlayerActivity.EXTRA_POSTER, n.poster);
        startActivity(i);
    }

    private void esconderTeclado() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(busca.getWindowToken(), 0);
        busca.clearFocus();
    }

    private int colunas() {
        int larguraDp = getResources().getConfiguration().screenWidthDp;
        if (larguraDp <= 0) {
            larguraDp = Math.round(getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density);
        }
        int cols;
        if (larguraDp < 420) cols = 2;
        else if (larguraDp < 680) cols = 3;
        else if (larguraDp < 900) cols = 4;
        else cols = Math.max(4, Math.min(8, Math.round(larguraDp / 190f)));
        float celula = (larguraDp - 24f - (cols - 1) * 10f) / cols;
        alturaPoster = Math.max(120, Math.round(celula * 1.5f));
        return cols;
    }

    private void carregar() {
        if (carregando) return;
        carregando = true;
        status.setVisibility(View.VISIBLE);
        status.setText("Carregando novelinhas...");
        grade.setVisibility(View.INVISIBLE);
        new Thread(() -> {
            final List<Novelinhas.Item> lidas = new ArrayList<>();
            Exception erro = null;
            ExecutorService pool = Executors.newFixedThreadPool(2);
            Future<List<Novelinhas.Item>> fCine = pool.submit(() -> Novelinhas.carregar(this));
            Future<List<Novelinhas.Item>> fIA = pool.submit(() -> NovelinhasIA.carregar(this));
            try {
                lidas.addAll(fCine.get(60, TimeUnit.SECONDS));
            } catch (Exception e) {
                erro = e;
            }
            try {
                lidas.addAll(fIA.get(30, TimeUnit.SECONDS));
            } catch (Exception e) {
                if (erro == null) erro = e;
            }
            pool.shutdownNow();
            final Exception ferr = erro;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                carregando = false;
                if (lidas.isEmpty()) {
                    status.setVisibility(View.VISIBLE);
                    status.setText("Não foi possível carregar as novelinhas agora.\n"
                            + (ferr == null || ferr.getMessage() == null ? "" : ferr.getMessage()));
                    return;
                }
                carregado = true;
                todos.clear();
                todos.addAll(lidas);
                chaves = new String[todos.size()];
                for (int i = 0; i < todos.size(); i++) {
                    Novelinhas.Item n = todos.get(i);
                    chaves[i] = Novelinhas.normalizar(n.titulo + " " + n.generos);
                }
                atualizarRotulosChips();
                aplicarFiltro();
            });
        }, "novelinhas").start();
    }

    private void atualizarRotulosChips() {
        int cine = 0;
        int ia = 0;
        for (Novelinhas.Item n : todos) {
            if (Novelinhas.ehIA(n.id)) ia++;
            else cine++;
        }
        chipsFonte[0].setText("Todas (" + todos.size() + ")");
        chipsFonte[1].setText("CineVS (" + cine + ")");
        chipsFonte[2].setText("IA · Completas (" + ia + ")");
    }

    private void aplicarFiltro() {
        if (!carregado || carregando) return;
        String limpa = Novelinhas.normalizar(consulta);
        String[] termos = limpa.isEmpty() ? new String[0] : limpa.split(" ");
        filtrados.clear();
        for (int i = 0; i < todos.size(); i++) {
            Novelinhas.Item n = todos.get(i);
            boolean ia = Novelinhas.ehIA(n.id);
            if (filtroFonte == 1 && ia) continue;
            if (filtroFonte == 2 && !ia) continue;
            boolean ok = true;
            for (String termo : termos) {
                if (!chaves[i].contains(termo)) {
                    ok = false;
                    break;
                }
            }
            if (ok) filtrados.add(n);
        }
        adaptador.notifyDataSetChanged();
        contagem.setText(String.valueOf(filtrados.size()));
        if (filtrados.isEmpty()) {
            grade.setVisibility(View.INVISIBLE);
            status.setVisibility(View.VISIBLE);
            status.setText(consulta.trim().isEmpty()
                    ? "Nenhuma novelinha nesta fonte."
                    : "Nenhuma novelinha encontrada para \"" + consulta.trim() + "\".");
        } else {
            status.setVisibility(View.GONE);
            grade.setVisibility(View.VISIBLE);
            grade.setSelection(0);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adaptador != null) adaptador.notifyDataSetChanged();
    }

    private static String tempo(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static final class Holder {
        ImageView capa;
        TextView badgeIA;
        ProgressBar progresso;
        TextView badgeProgresso;
        TextView tit;
        TextView meta;
        TextView generos;
    }

    private final class Adaptador extends BaseAdapter {
        private final Context ctx;

        Adaptador(Context ctx) {
            this.ctx = ctx;
        }

        @Override
        public int getCount() {
            return filtrados.size();
        }

        @Override
        public Object getItem(int pos) {
            return filtrados.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View reuso, ViewGroup pai) {
            LinearLayout caixa;
            Holder h;
            if (reuso instanceof LinearLayout) {
                caixa = (LinearLayout) reuso;
                h = (Holder) caixa.getTag();
            } else {
                caixa = new LinearLayout(ctx);
                caixa.setOrientation(LinearLayout.VERTICAL);
                h = new Holder();

                FrameLayout capaBox = new FrameLayout(ctx);
                capaBox.setBackground(Tema.forma(Tema.TRILHO, Tela.dp(ctx, 12)));
                Tema.arredondar(capaBox, Tela.dp(ctx, 12));

                h.capa = new ImageView(ctx);
                h.capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
                capaBox.addView(h.capa, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                h.badgeIA = Tema.texto(ctx, "IA", 9, Tema.SOBRE_CIANO, Tema.forte(ctx));
                h.badgeIA.setBackground(Tema.forma(Tema.CIANO, Tela.dp(ctx, 6)));
                h.badgeIA.setPadding(Tela.dp(ctx, 6), Tela.dp(ctx, 2), Tela.dp(ctx, 6), Tela.dp(ctx, 2));
                FrameLayout.LayoutParams lIA = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.START);
                lIA.setMargins(Tela.dp(ctx, 6), Tela.dp(ctx, 6), 0, 0);
                capaBox.addView(h.badgeIA, lIA);

                h.progresso = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
                h.progresso.setMax(1000);
                if (Build.VERSION.SDK_INT >= 21) {
                    h.progresso.setProgressTintList(ColorStateList.valueOf(Tema.CIANO));
                    h.progresso.setProgressBackgroundTintList(ColorStateList.valueOf(0x66FFFFFF));
                }
                FrameLayout.LayoutParams lProg = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Tela.dp(ctx, 4), Gravity.BOTTOM);
                capaBox.addView(h.progresso, lProg);

                h.badgeProgresso = Tema.texto(ctx, "", 10, Color.WHITE, Tema.forte(ctx));
                h.badgeProgresso.setBackground(Tema.forma(0xCC000000, Tela.dp(ctx, 8)));
                h.badgeProgresso.setPadding(Tela.dp(ctx, 6), Tela.dp(ctx, 3),
                        Tela.dp(ctx, 6), Tela.dp(ctx, 3));
                h.badgeProgresso.setMaxLines(1);
                h.badgeProgresso.setEllipsize(TextUtils.TruncateAt.END);
                FrameLayout.LayoutParams lBP = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.START);
                lBP.setMargins(Tela.dp(ctx, 6), 0, Tela.dp(ctx, 6), Tela.dp(ctx, 7));
                capaBox.addView(h.badgeProgresso, lBP);

                LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Tela.dp(ctx, alturaPoster));
                caixa.addView(capaBox, lc);

                h.tit = Tema.texto(ctx, "", 13, Tema.TEXTO, Tema.forte(ctx));
                h.tit.setMaxLines(2);
                h.tit.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lt.topMargin = Tela.dp(ctx, 6);
                caixa.addView(h.tit, lt);

                h.meta = Tema.texto(ctx, "", 11, Tema.TEXTO_2, Tema.corpo(ctx));
                h.meta.setMaxLines(1);
                h.meta.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lm.topMargin = Tela.dp(ctx, 2);
                caixa.addView(h.meta, lm);

                h.generos = Tema.texto(ctx, "", 10, Tema.DICA, Tema.corpo(ctx));
                h.generos.setMaxLines(1);
                h.generos.setEllipsize(TextUtils.TruncateAt.END);
                caixa.addView(h.generos);
                caixa.setTag(h);
            }

            Novelinhas.Item n = filtrados.get(pos);
            h.tit.setText(n.titulo);
            int baixados = Downloads.concluidosDaNovelinha(ctx, n.id);
            h.meta.setText(n.episodios + " ep  ·  " + n.audio()
                    + (baixados > 0 ? "  ·  ⬇ " + baixados + "/" + n.episodios : ""));
            h.generos.setText(n.generos == null ? "" : n.generos);
            h.badgeIA.setVisibility(Novelinhas.ehIA(n.id) ? View.VISIBLE : View.GONE);
            if ((n.poster != null && n.poster.startsWith("http")) || !CapaLoader.urlLocal(n.id).isEmpty()) {
                String local = CapaLoader.urlLocal(n.id);
                CapaLoader.get().carregar(local.isEmpty() ? n.poster : local, n.poster, h.capa);
            } else {
                h.capa.setImageDrawable(null);
            }

            int ep = Novelinhas.episodioSalvo(ctx, n.id, n.episodios);
            long ms = Novelinhas.msSalvo(ctx, n.id);
            long dur = Novelinhas.duracaoSalva(ctx, n.id);
            boolean temProgresso = ep > 1 || ms > 0;
            if (temProgresso) {
                h.badgeProgresso.setVisibility(View.VISIBLE);
                String txt = "Ep. " + ep;
                if (ms > 0) txt += "  ·  " + tempo(ms);
                h.badgeProgresso.setText(txt);
                if (dur > 0) {
                    int pct = (int) Math.max(0, Math.min(1000,
                            Math.round(ms * 1000.0 / dur)));
                    h.progresso.setProgress(pct);
                    h.progresso.setVisibility(View.VISIBLE);
                } else {
                    h.progresso.setVisibility(View.GONE);
                }
            } else {
                h.badgeProgresso.setVisibility(View.GONE);
                h.progresso.setVisibility(View.GONE);
            }
            return caixa;
        }
    }
}
