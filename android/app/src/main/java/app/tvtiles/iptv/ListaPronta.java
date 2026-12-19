package app.tvtiles.iptv;

import android.content.Context;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A lista de canais já montada, guardada em disco.
 *
 * Montar a lista (ler 7 listas, juntar 1600 fontes por nome) leva ~20 s no
 * processador da TV. Com esta cópia o app mostra os canais em ~1 s ao abrir e
 * remonta a lista completa em segundo plano, trocando sem o usuário esperar.
 */
final class ListaPronta {

    private static final String TAG = "ListaPronta";
    private static final String ARQUIVO = "lista-pronta.bin";
    private static final int VERSAO = 1;

    static final class Conteudo {
        final List<Channel> canais;
        final String origem;

        Conteudo(List<Channel> canais, String origem) {
            this.canais = canais;
            this.origem = origem;
        }
    }

    private ListaPronta() {
    }

    static void salvar(Context c, List<Channel> canais, String origem) {
        File destino = new File(c.getFilesDir(), ARQUIVO);
        File temp = new File(c.getFilesDir(), ARQUIVO + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp), 64 * 1024))) {
            out.writeInt(VERSAO);
            texto(out, origem);
            out.writeInt(canais.size());
            for (Channel canal : canais) {
                texto(out, canal.name);
                texto(out, canal.logo);
                texto(out, canal.group);
                out.writeInt(canal.fontes.size());
                for (Fonte f : canal.fontes) {
                    texto(out, f.url);
                    texto(out, f.referer);
                    texto(out, f.userAgent);
                    texto(out, f.qualidade);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "não consegui guardar a lista", e);
            temp.delete();
            return;
        }
        if (!temp.renameTo(destino)) {
            temp.delete();
        }
    }

    /** null se não houver cópia (primeira vez) ou se ela estiver estragada. */
    static Conteudo carregar(Context c) {
        File arquivo = new File(c.getFilesDir(), ARQUIVO);
        if (!arquivo.exists()) {
            return null;
        }
        long inicio = System.currentTimeMillis();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(arquivo), 64 * 1024))) {
            if (in.readInt() != VERSAO) {
                return null;
            }
            String origem = texto(in);
            int total = in.readInt();
            List<Channel> canais = new ArrayList<>(total);
            for (int i = 0; i < total; i++) {
                String nome = texto(in);
                String logo = texto(in);
                String grupo = texto(in);
                int nf = in.readInt();
                List<Fonte> fontes = new ArrayList<>(nf);
                for (int j = 0; j < nf; j++) {
                    fontes.add(new Fonte(texto(in), texto(in), texto(in), texto(in)));
                }
                canais.add(new Channel(nome, logo, grupo, fontes));
            }
            Log.i(TAG, total + " canais lidos em " + (System.currentTimeMillis() - inicio) + " ms");
            return new Conteudo(canais, origem);
        } catch (Exception e) {
            Log.w(TAG, "cópia da lista ilegível", e);
            return null;
        }
    }

    private static void texto(DataOutputStream out, String s) throws java.io.IOException {
        out.writeBoolean(s != null);
        if (s != null) {
            out.writeUTF(s.length() > 20000 ? s.substring(0, 20000) : s);
        }
    }

    private static String texto(DataInputStream in) throws java.io.IOException {
        return in.readBoolean() ? in.readUTF() : null;
    }
}
