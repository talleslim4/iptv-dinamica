package app.tvtiles.iptv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Central de atualizações dos apps feitos para as TVs da casa.
 *
 * Lê docs/atualizacoes.json do iptv-dinamica (GitHub Pages): a lista de aparelhos
 * (TV box, Mi Stick, TV 4K, outras) e, para cada um, quais apps e qual APK. O aparelho
 * é reconhecido pelo modelo (Build.MODEL) ou pela tela; dá para trocar na tela da central.
 */
final class Atualizacoes {

    static final String URL_MANIFESTO = "https://talleslim4.github.io/iptv-dinamica/atualizacoes.json";
    private static final String PREFS = "central";

    private Atualizacoes() {
    }

    static final class Aparelho {
        final String id;
        final String nome;
        final List<String> modelos = new ArrayList<>();
        final List<String> apps = new ArrayList<>();
        boolean tela4k;

        Aparelho(String id, String nome) {
            this.id = id;
            this.nome = nome;
        }
    }

    static final class App {
        String id;
        String nome;
        String pacote;
        int versao;
        String rotulo;
        String apk;
        String notas;

        /** versionCode instalado, ou -1. */
        int instalada(Context contexto) {
            try {
                PackageInfo info = contexto.getPackageManager().getPackageInfo(pacote, 0);
                return info.versionCode;
            } catch (PackageManager.NameNotFoundException e) {
                return -1;
            }
        }

        String rotuloInstalado(Context contexto) {
            try {
                return contexto.getPackageManager().getPackageInfo(pacote, 0).versionName;
            } catch (PackageManager.NameNotFoundException e) {
                return null;
            }
        }
    }

    static final class Manifesto {
        final List<Aparelho> aparelhos = new ArrayList<>();
        final List<App> apps = new ArrayList<>();

        Aparelho aparelho(String id) {
            for (Aparelho a : aparelhos) {
                if (a.id.equals(id)) return a;
            }
            return aparelhos.isEmpty() ? null : aparelhos.get(aparelhos.size() - 1);
        }

        /** Apps deste aparelho, já com o APK específico dele quando houver. */
        List<App> appsDe(Aparelho aparelho) {
            List<App> lista = new ArrayList<>();
            if (aparelho == null) return lista;
            for (String id : aparelho.apps) {
                for (App app : apps) {
                    if (app.id.equals(id)) lista.add(app);
                }
            }
            return lista;
        }
    }

    /** Baixa e lê o manifesto. Rede: chamar fora da thread da tela. */
    static Manifesto carregar(Context contexto) {
        String texto = CatalogoRemoto.baixar(URL_MANIFESTO);
        if (texto == null) return null;
        try {
            JSONObject raiz = new JSONObject(texto);
            Manifesto m = new Manifesto();
            JSONArray apps = raiz.getJSONArray("apps");
            for (int i = 0; i < apps.length(); i++) {
                JSONObject o = apps.getJSONObject(i);
                App app = new App();
                app.id = o.getString("id");
                app.nome = o.getString("nome");
                app.pacote = o.getString("pacote");
                app.versao = o.getInt("versao");
                app.rotulo = o.optString("rotulo", String.valueOf(app.versao));
                app.apk = o.getString("apk");
                app.notas = o.optString("notas", "");
                m.apps.add(app);
            }
            JSONObject aparelhos = raiz.getJSONObject("aparelhos");
            Iterator<String> ids = aparelhos.keys();
            while (ids.hasNext()) {
                String id = ids.next();
                JSONObject o = aparelhos.getJSONObject(id);
                Aparelho a = new Aparelho(id, o.getString("nome"));
                JSONArray modelos = o.optJSONArray("modelos");
                for (int i = 0; modelos != null && i < modelos.length(); i++) a.modelos.add(modelos.getString(i));
                JSONArray lista = o.getJSONArray("apps");
                for (int i = 0; i < lista.length(); i++) a.apps.add(lista.getString(i));
                a.tela4k = o.optBoolean("tela4k", false);
                m.aparelhos.add(a);
            }
            // APK específico de um aparelho: "apks": {"tvbox": "https://..."}
            Aparelho meu = m.aparelho(idDoAparelho(contexto, m));
            for (int i = 0; i < apps.length(); i++) {
                JSONObject especificos = apps.getJSONObject(i).optJSONObject("apks");
                if (especificos != null && meu != null && especificos.has(meu.id)) {
                    m.apps.get(i).apk = especificos.getString(meu.id);
                }
            }
            return m;
        } catch (Exception e) {
            android.util.Log.w("Atualizacoes", "manifesto inválido", e);
            return null;
        }
    }

    /** O escolhido na central; senão pelo modelo; senão tela 4K; senão o último ("outros"). */
    static String idDoAparelho(Context contexto, Manifesto m) {
        String salvo = contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("aparelho", null);
        if (salvo != null) return salvo;
        if (m == null) return "outros";
        String modelo = Build.MODEL == null ? "" : Build.MODEL.trim();
        for (Aparelho a : m.aparelhos) {
            for (String mod : a.modelos) {
                if (modelo.equalsIgnoreCase(mod)) return a.id;
            }
        }
        if (tela4k(contexto)) {
            for (Aparelho a : m.aparelhos) {
                if (a.tela4k) return a.id;
            }
        }
        return m.aparelhos.isEmpty() ? "outros" : m.aparelhos.get(m.aparelhos.size() - 1).id;
    }

    /** Tela ou saída 4K (o Mi Stick desenha a interface em 1080p, mas o modo é 2160p). */
    static boolean tela4k(Context contexto) {
        if (Build.VERSION.SDK_INT < 23) return false;
        android.view.WindowManager wm =
                (android.view.WindowManager) contexto.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return false;
        for (android.view.Display.Mode modo : wm.getDefaultDisplay().getSupportedModes()) {
            if (Math.min(modo.getPhysicalWidth(), modo.getPhysicalHeight()) >= 2160) return true;
        }
        return false;
    }

    static void escolherAparelho(Context contexto, String id) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("aparelho", id).apply();
    }

    /** Já avisamos desta versão na abertura do app? (avisa uma vez por versão) */
    static boolean jaAvisou(Context contexto, App app) {
        SharedPreferences p = contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getInt("avisou_" + app.id, 0) >= app.versao;
    }

    static void marcarAvisado(Context contexto, App app) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("avisou_" + app.id, app.versao).apply();
    }

    interface Progresso {
        void porcentagem(int valor);
    }

    /** Baixa o APK para o cache do app. Rede: fora da thread da tela. */
    static File baixarApk(Context contexto, App app, Progresso progresso) throws Exception {
        File pasta = contexto.getExternalCacheDir();
        if (pasta == null) pasta = contexto.getCacheDir();
        File destino = new File(pasta, "atualizacao-" + app.id + ".apk");
        String endereco = app.apk;
        HttpURLConnection conexao = null;
        // O GitHub redireciona para outro servidor; segue até 5 vezes à mão (https -> https).
        for (int salto = 0; salto < 5; salto++) {
            conexao = (HttpURLConnection) new URL(endereco).openConnection();
            conexao.setInstanceFollowRedirects(false);
            conexao.setConnectTimeout(10000);
            conexao.setReadTimeout(30000);
            conexao.setRequestProperty("User-Agent", "CanaisTV-Central");
            int codigo = conexao.getResponseCode();
            if (codigo >= 300 && codigo < 400) {
                endereco = new URL(new URL(endereco), conexao.getHeaderField("Location")).toString();
                conexao.disconnect();
                continue;
            }
            if (codigo != 200) throw new Exception("HTTP " + codigo);
            break;
        }
        long total = conexao.getContentLength();
        try (InputStream entrada = conexao.getInputStream();
             FileOutputStream saida = new FileOutputStream(destino)) {
            byte[] bloco = new byte[64 * 1024];
            long lidos = 0;
            int n;
            while ((n = entrada.read(bloco)) > 0) {
                saida.write(bloco, 0, n);
                lidos += n;
                if (total > 0 && progresso != null) progresso.porcentagem((int) (lidos * 100 / total));
            }
        } finally {
            conexao.disconnect();
        }
        destino.setReadable(true, false);
        return destino;
    }

    /** Abre o instalador do Android para o APK baixado. */
    static void instalar(Context contexto, File apk) {
        Intent abrir = new Intent(Intent.ACTION_VIEW);
        Uri uri;
        if (Build.VERSION.SDK_INT >= 24) {
            uri = ApkProvider.uri(contexto, apk);
            abrir.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            uri = Uri.fromFile(apk);
        }
        abrir.setDataAndType(uri, "application/vnd.android.package-archive");
        abrir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        contexto.startActivity(abrir);
    }
}
