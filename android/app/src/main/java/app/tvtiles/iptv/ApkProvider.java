package app.tvtiles.iptv;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Entrega ao instalador do Android o APK baixado pela central (Android 7+ não aceita
 * file://). Só serve arquivos "atualizacao-*.apk" do cache do app.
 */
public class ApkProvider extends ContentProvider {

    static Uri uri(Context contexto, File apk) {
        return Uri.parse("content://" + contexto.getPackageName() + ".apks/" + apk.getName());
    }

    private File arquivo(Uri uri) throws FileNotFoundException {
        String nome = uri.getLastPathSegment();
        if (nome == null || !nome.startsWith("atualizacao-") || !nome.endsWith(".apk") || nome.contains("/")) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        File pasta = getContext().getExternalCacheDir();
        File f = pasta == null ? null : new File(pasta, nome);
        if (f == null || !f.exists()) f = new File(getContext().getCacheDir(), nome);
        if (!f.exists()) throw new FileNotFoundException(nome);
        return f;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String modo) throws FileNotFoundException {
        return ParcelFileDescriptor.open(arquivo(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] colunas, String selecao, String[] args, String ordem) {
        try {
            File f = arquivo(uri);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Uri insert(Uri uri, ContentValues valores) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selecao, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues valores, String selecao, String[] args) {
        return 0;
    }
}
