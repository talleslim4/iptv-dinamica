package app.tvtiles.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tela inicial leve no estilo do Projectivy, feita para a TV box S805 (Android 5.1, 850 MB de RAM):
 * relogio grande, area de destaque com o app em foco, cartoes 16:9 com zoom e botoes rapidos.
 * Nada de imagem de fundo nem bibliotecas: o fundo e um degrade desenhado.
 */
public class HomeActivity extends Activity {

    private static final int TEXTO = 0xFFFFFFFF;
    private static final int SUAVE = 0xFF9BA0AA;
    private static final int DESTAQUE = 0xFFE8B33A;
    private static final int CARTAO = 0xFF1B1E26;

    private static final Locale PT_BR = new Locale("pt", "BR");

    /** pacote, atividade (null = principal), titulo, descricao, cor do cartao sem banner, usar banner do app, imagem propria (0 = nenhuma) */
    private static final Object[][] FAVORITOS = {
            {"app.tvtiles.iptv", "app.tvtiles.iptv.MainActivity", "Canais TV",
                    "Canais ao vivo, filmes, séries e esportes", 0xFF8A5A10, true, 0},
            // Abre o SmartTube, mas a pessoa ve um cartao "YouTube" que reconhece na hora
            {"org.smarttube.stable", null, "YouTube",
                    "Vídeos, músicas e canais, sem propagandas", 0xFFB3261E, false, R.drawable.card_youtube},
    };

    /** Pacotes que nao aparecem na fileira de aplicativos. */
    private static final Set<String> OCULTOS = new HashSet<>();

    static {
        OCULTOS.add("com.android.tv.settings");
        OCULTOS.add("com.android.settings");
        OCULTOS.add("com.droidlogic.mboxlauncher");
        OCULTOS.add("com.android.launcher");
        OCULTOS.add("com.droidlogic.appinstall");
    }

    private float dp;
    private TextView relogio, data, titulo, descricao, dica;
    private ImageView botaoRede;
    private String nomeRede = "Wi-Fi";
    private LinearLayout fileiraFavoritos, fileiraApps;
    private TextView rotuloApps;
    private View primeiroCartao;

    private final BroadcastReceiver tempo = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            atualizarRelogio();
        }
    };

    private final BroadcastReceiver pacotes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            montarFileiras();
        }
    };

    private final BroadcastReceiver rede = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            atualizarRede();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Janela de 32 bits: em 16 bits (padrao dessa TV box) o fundo escuro fica em faixas/pixelado
        getWindow().setFormat(PixelFormat.RGBA_8888);
        dp = getResources().getDisplayMetrics().density;
        setContentView(montarTela());
        montarFileiras();

        IntentFilter fp = new IntentFilter();
        fp.addAction(Intent.ACTION_PACKAGE_ADDED);
        fp.addAction(Intent.ACTION_PACKAGE_REMOVED);
        fp.addAction(Intent.ACTION_PACKAGE_CHANGED);
        fp.addDataScheme("package");
        registerReceiver(pacotes, fp);
        registerReceiver(rede, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter ft = new IntentFilter(Intent.ACTION_TIME_TICK);
        ft.addAction(Intent.ACTION_TIME_CHANGED);
        ft.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(tempo, ft);
        atualizarRelogio();
        atualizarRede();
        if (getCurrentFocus() == null && primeiroCartao != null) primeiroCartao.requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(tempo);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(pacotes);
        unregisterReceiver(rede);
        super.onDestroy();
    }

    /** Apertar Home ja estando aqui volta o foco para o primeiro cartao. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (primeiroCartao != null) {
            ((HorizontalScrollView) fileiraFavoritos.getParent()).smoothScrollTo(0, 0);
            primeiroCartao.requestFocus();
        }
    }

    @Override
    public void onBackPressed() {
        // E a tela inicial: Voltar nao sai daqui.
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            abrirAjustes();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------- Tela ----------

    private View montarTela() {
        FrameLayout raiz = new FrameLayout(this);
        // Fundo: foto abstrata desfocada (arte/gerar_launcher.py). O degrade desenhado formava
        // faixas na tela de 16 bits da TV box; a imagem tem granulado leve que esconde isso.
        raiz.setBackgroundColor(0xFF06070A);
        ImageView fundo = new ImageView(this);
        fundo.setImageResource(R.drawable.fundo);
        fundo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        raiz.addView(fundo, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(48), px(28), 0, px(16));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        raiz.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // Topo: relogio e data a esquerda, botoes rapidos a direita
        LinearLayout topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        topo.setPadding(0, 0, px(48), 0);

        LinearLayout hora = new LinearLayout(this);
        hora.setOrientation(LinearLayout.VERTICAL);
        relogio = texto(46, TEXTO);
        relogio.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        relogio.setIncludeFontPadding(false);
        data = texto(16, SUAVE);
        hora.addView(relogio);
        hora.addView(data);
        topo.addView(hora, new LinearLayout.LayoutParams(0, -2, 1));

        // Botoes redondos so com icone; o nome aparece embaixo quando ganham foco
        LinearLayout lado = new LinearLayout(this);
        lado.setOrientation(LinearLayout.VERTICAL);
        lado.setGravity(Gravity.END);
        LinearLayout icones = new LinearLayout(this);
        icones.setOrientation(LinearLayout.HORIZONTAL);
        icones.setGravity(Gravity.END);
        // o botao em foco cresce 12%: sem isso o circulo era cortado em cima
        icones.setPadding(0, px(4), px(4), 0);
        icones.setClipChildren(false);
        icones.setClipToPadding(false);
        lado.setClipChildren(false);
        topo.setClipChildren(false);
        dica = texto(14, TEXTO);
        dica.setGravity(Gravity.END);
        botaoRede = botaoIcone(R.drawable.ic_wifi, () -> nomeRede, v -> abrirWifi());
        icones.addView(botaoRede);
        icones.addView(botaoIcone(R.drawable.ic_memoria, () -> "Liberar memória", v -> liberarMemoria()));
        ImageView ajustes = botaoIcone(R.drawable.ic_ajustes, () -> "Configurações", v -> abrirAjustes());
        // Segurar OK: configuracoes completas (as de celular), unicas que listam apps desativados
        ajustes.setOnLongClickListener(v -> {
            if (!tentar(new Intent().setComponent(new ComponentName("com.android.settings",
                    "com.android.settings.Settings")))) abrirAjustes();
            return true;
        });
        icones.addView(ajustes);
        lado.addView(icones);
        LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(-2, -2);
        ld.topMargin = px(8);
        lado.addView(dica, ld);
        // largura fixa: com wrap_content o relogio (peso 1) ficava com tudo e os botoes com 0 px
        topo.addView(lado, new LinearLayout.LayoutParams(px(300), -2));
        col.addView(topo);

        // Destaque: nome e descricao do cartao em foco
        titulo = texto(32, TEXTO);
        titulo.setTypeface(Typeface.DEFAULT_BOLD);
        titulo.setSingleLine(true);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
        lt.topMargin = px(40);
        col.addView(titulo, lt);
        descricao = texto(16, SUAVE);
        descricao.setSingleLine(true);
        descricao.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(descricao);

        col.addView(rotulo("Favoritos"), margemTopo(px(18)));
        fileiraFavoritos = fileira();
        col.addView((View) fileiraFavoritos.getParent());

        rotuloApps = rotulo("Aplicativos");
        col.addView(rotuloApps, margemTopo(px(4)));
        fileiraApps = fileira();
        col.addView((View) fileiraApps.getParent());

        return raiz;
    }

    private void montarFileiras() {
        PackageManager pm = getPackageManager();
        fileiraFavoritos.removeAllViews();
        fileiraApps.removeAllViews();
        primeiroCartao = null;

        Set<String> usados = new HashSet<>();
        usados.add(getPackageName());

        for (Object[] f : FAVORITOS) {
            String pkg = (String) f[0];
            Intent abrir = intentPara(pm, pkg, (String) f[1]);
            if (abrir == null) continue;
            usados.add(pkg);
            int imagem = (Integer) f[6];
            Drawable banner = imagem != 0 ? getResources().getDrawable(imagem)
                    : (Boolean) f[5] ? bannerDe(pm, abrir.getComponent()) : null;
            View c = cartao(px(320), px(180), banner, iconeDe(pm, abrir.getComponent()),
                    (String) f[2], (String) f[3], (Integer) f[4], abrir, banner == null);
            fileiraFavoritos.addView(c);
            if (primeiroCartao == null) primeiroCartao = c;
        }

        // Demais apps instalados que aparecem em launcher de TV ou de celular
        List<ResolveInfo> lista = new ArrayList<>();
        Intent tv = new Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.LEANBACK_LAUNCHER");
        Intent cel = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        lista.addAll(pm.queryIntentActivities(tv, 0));
        lista.addAll(pm.queryIntentActivities(cel, 0));

        final Collator col = Collator.getInstance(PT_BR);
        List<Object[]> apps = new ArrayList<>();
        for (ResolveInfo r : lista) {
            String pkg = r.activityInfo.packageName;
            if (usados.contains(pkg) || OCULTOS.contains(pkg)) continue;
            usados.add(pkg);
            String nome = String.valueOf(r.loadLabel(pm));
            apps.add(new Object[]{nome, r.activityInfo});
        }
        Collections.sort(apps, (a, b) -> col.compare((String) a[0], (String) b[0]));

        for (Object[] a : apps) {
            ActivityInfo ai = (ActivityInfo) a[1];
            ComponentName cn = new ComponentName(ai.packageName, ai.name);
            Intent abrir = pm.getLeanbackLaunchIntentForPackage(ai.packageName);
            if (abrir == null) abrir = new Intent(Intent.ACTION_MAIN).setComponent(cn)
                    .addCategory(Intent.CATEGORY_LAUNCHER);
            Drawable banner = bannerDe(pm, cn);
            View c = cartao(px(176), px(99), banner, ai.loadIcon(pm), (String) a[0],
                    "Aplicativo instalado", CARTAO, abrir, true);
            fileiraApps.addView(c);
            if (primeiroCartao == null) primeiroCartao = c;
        }

        boolean temApps = fileiraApps.getChildCount() > 0;
        rotuloApps.setVisibility(temApps ? View.VISIBLE : View.GONE);
        ((View) fileiraApps.getParent()).setVisibility(temApps ? View.VISIBLE : View.GONE);

        if (primeiroCartao != null) {
            primeiroCartao.requestFocus();
        } else {
            titulo.setText("Nenhum app encontrado");
            descricao.setText("Instale o Canais TV ou o SmartTube");
        }
    }

    // ---------- Pecas ----------

    private LinearLayout fileira() {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFillViewport(false);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        // folga para o zoom do cartao em foco nao ser cortado
        l.setPadding(px(4), px(14), px(60), px(14));
        hs.addView(l);
        return l;
    }

    private View cartao(int w, int h, Drawable banner, Drawable icone, String nome, String desc,
                        int cor, Intent abrir, boolean mostrarNome) {
        FrameLayout c = new FrameLayout(this);
        c.setFocusable(true);
        c.setFocusableInTouchMode(true);
        c.setClickable(true);

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{cor, escurecer(cor)});
        bg.setCornerRadius(px(10));
        bg.setStroke(px(3), Color.TRANSPARENT);
        c.setBackground(bg);
        c.setPadding(px(3), px(3), px(3), px(3));
        if (Build.VERSION.SDK_INT >= 21) c.setClipToOutline(true);

        if (banner != null) {
            ImageView img = new ImageView(this);
            img.setImageDrawable(banner);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            c.addView(img, new FrameLayout.LayoutParams(-1, -1));
        } else {
            LinearLayout meio = new LinearLayout(this);
            meio.setOrientation(LinearLayout.VERTICAL);
            meio.setGravity(Gravity.CENTER);
            ImageView ic = new ImageView(this);
            ic.setImageDrawable(icone);
            int tam = Math.min(h / 2, px(72));
            meio.addView(ic, new LinearLayout.LayoutParams(tam, tam));
            if (mostrarNome) {
                TextView n = texto(h > px(120) ? 20 : 14, TEXTO);
                n.setText(nome);
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.END);
                n.setGravity(Gravity.CENTER);
                n.setPadding(px(8), px(6), px(8), 0);
                meio.addView(n);
            }
            c.addView(meio, new FrameLayout.LayoutParams(-1, -1));
        }

        c.setOnFocusChangeListener((v, foco) -> {
            bg.setStroke(px(3), foco ? DESTAQUE : Color.TRANSPARENT);
            float s = foco ? 1.1f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            if (Build.VERSION.SDK_INT >= 21) v.setElevation(foco ? px(12) : 0);
            if (foco) {
                titulo.setText(nome);
                descricao.setText(desc);
            }
        });
        c.setOnClickListener(v -> abrir(abrir));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.rightMargin = px(22);
        c.setLayoutParams(lp);
        return c;
    }

    private interface Nome {
        String agora();
    }

    private ImageView botaoIcone(int icone, Nome nome, View.OnClickListener acao) {
        ImageView b = new ImageView(this);
        b.setImageResource(icone);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setClickable(true);
        b.setPadding(px(12), px(12), px(12), px(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x26FFFFFF);
        b.setBackground(bg);
        b.setOnFocusChangeListener((v, foco) -> {
            bg.setColor(foco ? DESTAQUE : 0x26FFFFFF);
            if (foco) b.setColorFilter(0xFF111111);
            else b.clearColorFilter();
            v.animate().scaleX(foco ? 1.12f : 1f).scaleY(foco ? 1.12f : 1f).setDuration(120).start();
            dica.setText(foco ? nome.agora() : "");
        });
        b.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(48), px(48));
        lp.leftMargin = px(14);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView rotulo(String s) {
        TextView t = texto(15, SUAVE);
        t.setText(s.toUpperCase(PT_BR));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        return t;
    }

    private TextView texto(float sp, int cor) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(cor);
        return t;
    }

    private LinearLayout.LayoutParams margemTopo(int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = m;
        return lp;
    }

    // ---------- Acoes ----------

    private void abrir(Intent i) {
        try {
            startActivity(new Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception e) {
            Toast.makeText(this, "Não foi possível abrir", Toast.LENGTH_SHORT).show();
        }
    }

    // A TV box tem as configuracoes de celular e as de TV respondendo ao mesmo pedido: o Android
    // abria uma janela de escolha que travava no controle. Abre direto a de TV pelo nome.
    private static final String TV_SETTINGS = "com.android.tv.settings";

    private void abrirWifi() {
        if (!tentar(new Intent().setComponent(new ComponentName(TV_SETTINGS,
                TV_SETTINGS + ".connectivity.NetworkActivity")))) abrirAjustes();
    }

    private void abrirAjustes() {
        if (!tentar(new Intent().setComponent(new ComponentName(TV_SETTINGS,
                TV_SETTINGS + ".MainSettings")))) {
            tentar(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private boolean tentar(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Fecha apps parados em segundo plano para devolver RAM ao proximo app. */
    private void liberarMemoria() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        Set<String> fechados = new HashSet<>();
        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs != null) {
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) continue;
                for (String pkg : p.pkgList) {
                    if (pkg.equals(getPackageName())) continue;
                    am.killBackgroundProcesses(pkg);
                    fechados.add(pkg);
                }
            }
        }
        Toast.makeText(this, fechados.isEmpty() ? "Memória já está livre"
                : "Memória liberada: " + fechados.size() + " app(s) fechados", Toast.LENGTH_SHORT).show();
    }

    // ---------- Estado ----------

    private void atualizarRelogio() {
        Date agora = new Date();
        relogio.setText(new SimpleDateFormat("HH:mm", PT_BR).format(agora));
        String d = new SimpleDateFormat("EEEE, d 'de' MMMM", PT_BR).format(agora);
        data.setText(Character.toUpperCase(d.charAt(0)) + d.substring(1));
    }

    private void atualizarRede() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        if (ni == null || !ni.isConnected()) {
            botaoRede.setImageResource(R.drawable.ic_wifi_off);
            nomeRede = "Sem internet";
        } else {
            botaoRede.setImageResource(R.drawable.ic_wifi);
            if (ni.getType() == ConnectivityManager.TYPE_ETHERNET) {
                nomeRede = "Internet a cabo";
            } else {
                String ssid = nomeWifi();
                nomeRede = ssid == null ? "Wi-Fi conectado" : "Wi-Fi: " + ssid;
            }
        }
        if (botaoRede.hasFocus()) dica.setText(nomeRede);
    }

    /** Nome da rede Wi-Fi, sem as aspas que o Android poe em volta. */
    private String nomeWifi() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            String s = info == null ? null : info.getSSID();
            if (s == null || s.isEmpty() || s.contains("unknown ssid") || s.equals("0x")) return null;
            if (s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- Utilidades ----------

    private static Intent intentPara(PackageManager pm, String pkg, String atividade) {
        if (atividade != null) {
            Intent i = new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(pkg, atividade));
            return pm.resolveActivity(i, 0) != null ? i : null;
        }
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : pm.getLaunchIntentForPackage(pkg);
    }

    private static Drawable bannerDe(PackageManager pm, ComponentName cn) {
        if (cn == null || Build.VERSION.SDK_INT < 20) return null;
        try {
            Drawable d = pm.getActivityBanner(cn);
            if (d == null) d = pm.getApplicationBanner(cn.getPackageName());
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    private static Drawable iconeDe(PackageManager pm, ComponentName cn) {
        try {
            return pm.getActivityIcon(cn);
        } catch (Exception e) {
            return pm.getDefaultActivityIcon();
        }
    }

    private static int escurecer(int cor) {
        return Color.argb(255, (int) (Color.red(cor) * 0.55f), (int) (Color.green(cor) * 0.55f),
                (int) (Color.blue(cor) * 0.55f));
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
