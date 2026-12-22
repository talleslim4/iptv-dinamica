package app.tvtiles.iptv;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Contrato só-leitura que expõe a lista "Continuar assistindo" (o que ficou pela
 * metade) para o launcher da casa. NÃO toca no player nem na reprodução: só lê as
 * mesmas preferências que o Início já usa ({@link Inicio#PREFS}).
 *
 * Protegido por permissão de assinatura (ver AndroidManifest): só apps assinados
 * com a mesma chave — os apps da casa — conseguem ler.
 *
 * Colunas (contrato unificado da casa): chave (id na lista), titulo, rotulo,
 * progresso (0..1), quando (millis), capa (URL do pôster), pacote (quem gravou).
 */
public class ContinuarProvider extends ContentProvider {

    public static final String AUTORIDADE = "app.tvtiles.iptv.continuar";
    private static final String PACOTE = "app.tvtiles.iptv";
    private static final String[] COLUNAS =
            {"chave", "titulo", "rotulo", "progresso", "quando", "capa", "pacote", "aovivo"};

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] proj, String sel, String[] args, String ordem) {
        MatrixCursor c = new MatrixCursor(COLUNAS);
        Context ctx = getContext();
        if (ctx == null) return c;
        SharedPreferences p = ctx.getSharedPreferences(Inicio.PREFS, Context.MODE_PRIVATE);

        // VOD: "progresso(0-1)|rótulo|quando(millis)|capa" (entradas antigas têm só 3 campos).
        List<String[]> lista = new ArrayList<>();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            if (Inicio.CHAVE_AOVIVO.equals(e.getKey())) continue; // tratado à parte, abaixo
            String[] v = String.valueOf(e.getValue()).split("\\|", -1);
            if (v.length < 3) continue;
            String capa = v.length >= 4 ? v[3] : "";
            lista.add(new String[]{e.getKey(), v[0], v[1], v[2], capa}); // chave, prog, rotulo, quando, capa
        }
        Collections.sort(lista, (a, b) -> b[3].compareTo(a[3])); // mais recentes primeiro
        for (String[] v : lista) {
            // No Canais TV o título na lista é a própria chave. aovivo = 0.
            c.addRow(new Object[]{v[0], v[0], v[2], v[1], v[3], v[4], PACOTE, "0"});
        }

        // Último canal AO VIVO (um só): "nome|logo|quando". Vira uma linha ao vivo.
        String aoVivo = p.getString(Inicio.CHAVE_AOVIVO, null);
        if (aoVivo != null) {
            String[] v = aoVivo.split("\\|", -1);
            if (v.length >= 3 && !v[0].isEmpty()) {
                // chave, titulo, rotulo, progresso, quando, capa, pacote, aovivo
                c.addRow(new Object[]{v[0], v[0], "Canal ao vivo", "0", v[2], v[1], PACOTE, "1"});
            }
        }
        return c;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.dir/vnd.app.tvtiles.iptv.continuar";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    /** Limpar do "Continuar assistindo": args = chaves a remover. Devolve quantas saíram. */
    @Override
    public int delete(Uri uri, String sel, String[] args) {
        Context ctx = getContext();
        if (ctx == null || args == null || args.length == 0) return 0;
        SharedPreferences p = ctx.getSharedPreferences(Inicio.PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = p.edit();
        String aoVivo = p.getString(Inicio.CHAVE_AOVIVO, null);
        String nomeAoVivo = aoVivo == null ? null : aoVivo.split("\\|", -1)[0];
        int n = 0;
        for (String chave : args) {
            if (chave == null) continue;
            if (p.contains(chave)) { // item VOD
                e.remove(chave);
                n++;
            } else if (chave.equals(nomeAoVivo)) { // card do canal ao vivo
                e.remove(Inicio.CHAVE_AOVIVO);
                n++;
            }
        }
        e.apply();
        return n;
    }

    @Override
    public int update(Uri uri, ContentValues values, String sel, String[] args) {
        return 0;
    }
}
